import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "jsr:@supabase/supabase-js@2";
import { provenSubject } from "../_shared/access.ts";
import { chatJsonInTurn, dominoFrom, llmErrorKind } from "../_shared/llm.ts";
import { chatPrompt, fromTheQuiz, leaksMachine, looksHard, readAnswer, readTalk } from "../_shared/chat.ts";

// Doctor Claude — ANY QUESTION, like a normal assistant.
//
// Open to the people listed in `mechabetics_chat_access` and to nobody else, each with a number of questions a day: the
// caller proves who it is with its token (never with a name in the body), because an open door here would be a free model
// for the whole internet. Easy questions get the quick setting, hard ones the setting that thinks longer (see
// _shared/chat.ts). The models are asked one after the other: the domino's first, then the next, DeepSeek last.
//
// Nothing of the talk is stored or logged: it lives on the phone. No name and no health data are added to it.

const db = createClient(
  Deno.env.get("SUPABASE_URL")!,
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  { auth: { persistSession: false } },
);

/** The whole answer, inside the 150 s an edge function lives. */
const TOTAL_MS = 125_000;
/** One server, before the next one is asked. The door itself hangs up at 60 s. */
const QUICK_MS = 35_000;
const DEEP_MS = 58_000;
const env = (name: string, fallback: string) => Deno.env.get(name) || fallback;

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type, x-mechabetics-access",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function json(obj: unknown, status = 200): Response {
  return new Response(JSON.stringify(obj), { status, headers: { ...CORS, "content-type": "application/json" } });
}

/** The same servers as everywhere else, told how long to think. */
function models(deep: boolean) {
  const ask: Record<string, Record<string, unknown>> = {
    gpt: { model: env("MECHABETICS_CHAT_GPT_MODEL", "gpt-6.2-sol"), reasoning_effort: deep ? env("MECHABETICS_CHAT_DEEP_EFFORT", "xhigh") : "low" },
    claude: { model: "claude-sonnet-5-5", effort: deep ? "high" : "low" },
  };
  return {
    deepseekKey: Deno.env.get("MECHABETICS_DEEPSEEK_API_KEY") ?? "",
    deepseekModel: Deno.env.get("MECHABETICS_DEEPSEEK_MODEL") ?? "deepseek-v4-flash",
    domino: dominoFrom({}).map((l) => ({ ...l, ask: ask[l.name] ?? l.ask })),
  };
}

/** What is left today after one more: below 0, nobody by that name (-1) or nothing left (-2). */
async function take(subject: string, deep: boolean): Promise<number> {
  const { data, error } = await db.rpc("mechabetics_chat_take", { p_subject: subject, p_deep: deep });
  if (error) throw new Error(`not counted: ${error.message}`);
  return Number(data);
}

/** The questions of the quiz this person has not answered yet, in every language. */
async function openQuiz(subject: string): Promise<string[]> {
  const { data } = await db.from("mechabetics_quiz").select("pack, answers").eq("subject", subject).order("created_at", { ascending: false }).limit(8);
  // deno-lint-ignore no-explicit-any
  return ((data ?? []) as any[]).flatMap((w) =>
    // deno-lint-ignore no-explicit-any
    ((w.pack?.questions ?? []) as any[]).flatMap((q) => [
      ...(w.answers?.[q.id] === undefined ? Object.values(q.q ?? {}) : []),
      ...(w.answers?.[`${q.id}/2`] === undefined ? Object.values(q.again?.q ?? {}) : []),
    ])
  ).filter((t): t is string => typeof t === "string");
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ ok: false, error: "method" }, 405);
  const from = Date.now();
  try {
    const body = await req.json().catch(() => ({}));
    const subject = await provenSubject(req, db, typeof body.subject === "string" ? body.subject : null);

    // Is the chat for this person? The app shows its entry only then.
    if (body.ping === true) {
      const { data } = await db.from("mechabetics_chat_access").select("subject").eq("subject", subject).maybeSingle();
      return json({ ok: true, allowed: !!data });
    }

    const talk = readTalk(body.messages);
    if (!talk) return json({ ok: false, error: "no_question" }, 400);
    const left = await take(subject, false);
    if (left < 0) return json({ ok: false, error: left === -1 ? "not_allowed" : "day_full" }, left === -1 ? 403 : 429);

    const question = talk[talk.length - 1].text;
    const quiz = fromTheQuiz(question, await openQuiz(subject).catch(() => []));
    const info = {
      lang: body.lang === "es" ? "es" as const : "fr" as const,
      today: /^\d{4}-\d\d-\d\d$/.test(body.today ?? "") ? body.today : new Date().toISOString().slice(0, 10),
      quiz,
    };
    const ask = async (deep: boolean, mayHandOver: boolean) => {
      const each = deep ? DEEP_MS : QUICK_MS;
      const r = await chatJsonInTurn(
        { plain: true, user: chatPrompt(talk, { ...info, deep, mayHandOver }), maxTokens: 6000, temperature: 0.4 },
        models(deep), TOTAL_MS - (Date.now() - from), each,
        (t) => { const a = readAnswer(t); return !leaksMachine(t) && (a.text.length > 0 || (a.harder && mayHandOver)); },
      );
      return { ...readAnswer(r.text), by: r.by, deep };
    };

    // The long answers have their own share of the day. Once it is gone the quick model answers, and answers for good.
    let deepLeft = 0;
    const wanted = body.think === true || looksHard(question);
    if (wanted) deepLeft = await take(subject, true);
    let answer = await ask(wanted && deepLeft >= 0, !wanted);
    if (answer.harder) {
      deepLeft = await take(subject, true);
      answer = await ask(deepLeft >= 0, false);
    }
    console.log(`chat: ${answer.deep ? "deep" : "quick"} by ${answer.by} in ${Date.now() - from} ms`);
    return json({ ok: true, text: answer.text, deep: answer.deep, urgent: answer.urgent, left });
  } catch (e) {
    if ((e as Error)?.message === "forbidden_subject") return json({ ok: false, error: "forbidden_subject" }, 403);
    console.error(`chat: failed after ${Date.now() - from} ms (${llmErrorKind(e)}): ${(e as Error)?.message ?? e}`);
    return json({ ok: false, error: "no_answer" }, 502);
  }
});
