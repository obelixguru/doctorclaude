import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "jsr:@supabase/supabase-js@2";
import { accessSubject } from "../_shared/access.ts";
import { chatJsonInTurn } from "../_shared/llm.ts";
import {
  agreed, buildPack, byDay, checkPrompt, courseChallenge, type Draft, firstWeekOfChallenge, GREEN, greenMix, HELP_BATCH, helpPrompt, isCourse,
  isCoursePack, isGreen, mergeAnswers, mergeCourse, neverAsked, plainWeek, QUIZ_BATCH, type QuizCat, quizMix, type QuizPack, type QuizParts, type QuizQuestion, quizWeek, readHelps, readQuestions,
  regionalCat, type Results, resultsIn, shuffled, stillToWrite, WEEKS_PER_CHALLENGE, withHelp, withoutHelp, writePrompt,
} from "../_shared/quiz.ts";

// Doctor Claude — THE CHALLENGE'S SETTINGS AND ITS WEEKLY QUIZ.
//
// What was agreed (first day, what each step wins, the school year) lives in `mechabetics_challenge`, one
// row per person, and nowhere in the code. No row, no challenge: the app shows nothing.
//
// One call does everything, so that every phone always reads the same thing: it
// keeps the answers sent along, and gives back the settings and the quizzes open right now. Next week's
// questions are written in the background by the models, one after the other, long before they are due, and
// so is the help that goes with each one (a hint, a short lesson, a second question).
// The extra questions of the green days (_shared/quiz.ts) are written last, and kept as weeks of their own.
// A course (videos and their questions, written by hand) is a row of its own too, put there with SQL: nothing
// is written for it here, its answers are only kept.
// Only the school year, its programme and how the last questions went reach them: no name, no health
// data. The programme is sent as typed in `school_topics`, so it must hold neither a name nor a school.

const db = createClient(
  Deno.env.get("SUPABASE_URL")!,
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  { auth: { persistSession: false } },
);

const LLM = {
  deepseekKey: Deno.env.get("MECHABETICS_DEEPSEEK_API_KEY") ?? "",
  deepseekModel: Deno.env.get("MECHABETICS_DEEPSEEK_MODEL") ?? "deepseek-v4-flash",
};
/** An edge function lives 150 s at most. A week is written over several calls, a few questions at a time, and
 *  every batch is on record as soon as it is checked: nothing is lost when one call runs out of time. */
const LIFE_MS = 140_000;
const WRITE_MS = 58_000;
const CHECK_MS = 40_000;
/** A batch that cannot have this long is left to the next call. */
const BATCH_MIN_MS = 65_000;
/** At once. Kept low on purpose. */
const LANES = 2;
/** The next call goes on from there after this long, or much later when the last one brought nothing. */
const GO_ON_MIN = 3;
const RETRY_MIN = 30;
const RETRY_MAX_MIN = 720;
/** A question without its help is still a question: after this many calls for nothing, it stays as it is. */
const HELP_TRIES = 6;

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type, x-mechabetics-access",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function json(obj: unknown, status = 200): Response {
  return new Response(JSON.stringify(obj), { status, headers: { ...CORS, "content-type": "application/json" } });
}

interface Deal {
  start_date: string;
  rewards: Record<string, number> | null;
  baseline_ref: number | null;
  school_level: string | null;
  school_topics: string | null;
  school_language: string | null;
}
interface Week {
  week: number;
  pack: QuizPack | null;
  parts: QuizParts | null;
  answers: Record<string, number> | null;
  source: string | null;
  claimed_at: string | null;
  tries: number | null;
}

/** Every row of one person: the weeks and their extra questions, then the courses. */
async function rowsOf(subject: string): Promise<Week[]> {
  const { data, error } = await db.from("mechabetics_quiz")
    .select("week, pack, parts, answers, source, claimed_at, tries").eq("subject", subject).order("week", { ascending: true });
  if (error) throw new Error(`quiz not read: ${error.message}`);
  return (data ?? []) as Week[];
}

/** The weeks alone: a course is never written, helped or counted as one. */
async function weeksOf(subject: string): Promise<Week[]> {
  return (await rowsOf(subject)).filter((r) => !isCourse(r.week));
}

/** The week is here and not fully written: the models' questions, and the bank for the rest. */
async function openWeek(subject: string, week: number, deal: Deal, rows: Week[]): Promise<void> {
  const { data } = await db.from("mechabetics_quiz_bank").select("id, questions").order("id", { ascending: true });
  const bank = (data ?? []) as { id: string; questions: Draft[] }[];
  const had = new Set(rows.map((r) => (r.source ?? "").split("+")[0]));
  const pick = bank.find((b) => !had.has(b.id)) ?? bank[week % Math.max(1, bank.length)];
  const parts = rows.find((r) => r.week === week)?.parts ?? {};
  const written = Object.values(parts).some((l) => l?.length);
  const pack = buildPack(pick ? `${pick.id}${written ? `-w${week}` : ""}` : `w${week}`, parts, pick?.questions ?? [], quizMix(regionalCat(deal.school_language)));
  if (!pack) return;
  const source = [pick?.id, written ? "ai" : null].filter(Boolean).join("+");
  // Two phones can open at the same second: the first one to write decides, the other reads it.
  await db.from("mechabetics_quiz").upsert({ subject, week, pack, source }, { onConflict: "subject,week", ignoreDuplicates: true });
  await db.from("mechabetics_quiz").update({ pack, source }).eq("subject", subject).eq("week", week).is("pack", null);
}

/** A few questions of one subject: written by one model, then answered blind. Only what both agree on. */
async function writeBatch(cat: QuizCat, missing: number, deal: Deal, weekOf: string, asked: string[], past: Results, ms: number): Promise<{ list: Draft[]; by: string }> {
  const count = Math.min(QUIZ_BATCH, missing + 2);
  const from = Date.now();
  const written = await chatJsonInTurn(
    { ...writePrompt({ level: deal.school_level || "primary school", topics: deal.school_topics, weekOf, cat, count, avoid: asked, past }), maxTokens: 8000, temperature: 0.7 },
    LLM, ms - 15_000, Math.min(WRITE_MS, ms - 15_000), (text) => readQuestions(text).some((q) => q.cat === cat),
  );
  const drafts = neverAsked(readQuestions(written.text).filter((q) => q.cat === cat), asked).map((q) => shuffled(q));
  if (!drafts.length) return { list: [], by: written.by };
  const left = Math.min(CHECK_MS, ms - (Date.now() - from));
  const check = await chatJsonInTurn({ ...checkPrompt(drafts), maxTokens: 6000, temperature: 0 }, LLM, left, left);
  const list = agreed(drafts, check.text).slice(0, missing);
  console.log(`quiz: ${cat}: ${drafts.length} written by ${written.by}, ${list.length} kept after ${check.by}, ${Date.now() - from} ms`);
  return { list, by: `${written.by}/${check.by}` };
}

/** Goes on with one week until it is whole or the time is up. */
async function writeWeek(subject: string, week: number, deal: Deal, rows: Week[], endsAt: number): Promise<void> {
  const mix = (isGreen(week) ? greenMix : quizMix)(regionalCat(deal.school_language));
  const weekOf = new Date(Date.parse(`${deal.start_date.slice(0, 10)}T00:00:00Z`) + plainWeek(week) * 7 * 86400000).toISOString().slice(0, 10);
  const parts: QuizParts = { ...(rows.find((r) => r.week === week)?.parts ?? {}) };
  // The newest weeks first, and what another week has so far.
  const past = rows.filter((r) => r.week !== week).sort((a, b) => plainWeek(b.week) - plainWeek(a.week))
    .flatMap((r) => r.pack?.questions ?? Object.values(r.parts ?? {}).flat());
  const askedIn = (cat: QuizCat) => [...(parts[cat] ?? []), ...past.filter((q) => q.cat === cat)].map((q) => q.q.es);
  const busy = new Set<QuizCat>();
  const failed = new Set<QuizCat>();
  const writers = new Set<string>();
  const lane = async () => {
    while (endsAt - Date.now() >= BATCH_MIN_MS) {
      const job = stillToWrite(parts, mix).find((x) => !busy.has(x.cat) && !failed.has(x.cat));
      if (!job) return;
      busy.add(job.cat);
      try {
        const { list, by } = await writeBatch(job.cat, job.missing, deal, weekOf, askedIn(job.cat), resultsIn(job.cat, rows), endsAt - Date.now());
        if (!list.length) { failed.add(job.cat); continue; }
        parts[job.cat] = [...(parts[job.cat] ?? []), ...list];
        writers.add(by);
        const { error } = await db.from("mechabetics_quiz").update({ parts, tries: 0 }).eq("subject", subject).eq("week", week).is("pack", null);
        if (error) throw new Error(`not saved: ${error.message}`);
      } catch (e) {
        failed.add(job.cat);
        console.error(`quiz: week ${week}, ${job.cat}: ${(e as Error)?.message ?? e}`);
      } finally {
        busy.delete(job.cat);
      }
    }
  };
  await Promise.all(Array.from({ length: LANES }, lane));
  const left = stillToWrite(parts, mix);
  if (left.length) return console.log(`quiz: week ${week}: still ${left.map((x) => `${x.missing} ${x.cat}`).join(", ")}`);
  const whole = buildPack(`w${week}`, parts, [], mix);
  const pack = whole && isGreen(week) ? byDay(whole) : whole;
  const { error } = await db.from("mechabetics_quiz")
    .update({ pack, source: `ai:${[...writers].join(",")}` }).eq("subject", subject).eq("week", week).is("pack", null);
  if (error) console.error(`quiz: week ${week} not saved: ${error.message}`);
  else console.log(`quiz: week ${week} is ready`);
}

/** The help of a few questions: written by one model, the second questions answered blind like the first ones. */
async function helpBatch(list: QuizQuestion[], deal: Deal, ms: number): Promise<QuizQuestion[]> {
  const from = Date.now();
  const written = await chatJsonInTurn(
    { ...helpPrompt(deal.school_level || "primary school", list), maxTokens: 8000, temperature: 0.5 },
    LLM, ms - 15_000, Math.min(WRITE_MS, ms - 15_000), (text) => readHelps(list, text).length > 0,
  );
  const helped = readHelps(list, written.text).map((q) => ({ ...q, again: shuffled(q.again!) }));
  if (!helped.length) return [];
  const left = Math.min(CHECK_MS, ms - (Date.now() - from));
  const check = await chatJsonInTurn({ ...checkPrompt(helped.map((q) => q.again)), maxTokens: 6000, temperature: 0 }, LLM, left, left);
  const good = new Set(agreed(helped.map((q) => q.again), check.text));
  const kept = helped.filter((q) => good.has(q.again));
  console.log(`quiz: help: ${list.length} asked, ${kept.length} kept (${written.by}/${check.by}), ${Date.now() - from} ms`);
  return kept;
}

/** Goes on with the help of one week, batch after batch, each on record as soon as it is checked. */
async function helpWeek(subject: string, week: number, deal: Deal, rows: Week[], endsAt: number): Promise<void> {
  const row = rows.find((r) => r.week === week)!;
  let pack = row.pack!;
  const todo = withoutHelp(pack, row.answers);
  const lane = async () => {
    while (todo.length && endsAt - Date.now() >= BATCH_MIN_MS) {
      const list = todo.splice(0, HELP_BATCH);
      try {
        const helped = await helpBatch(list, deal, endsAt - Date.now());
        if (!helped.length) continue;
        pack = withHelp(pack, helped);
        const { error } = await db.from("mechabetics_quiz").update({ pack, tries: 0 }).eq("subject", subject).eq("week", week);
        if (error) throw new Error(`not saved: ${error.message}`);
      } catch (e) {
        console.error(`quiz: week ${week}, help: ${(e as Error)?.message ?? e}`);
      }
    }
  };
  await Promise.all(Array.from({ length: LANES }, lane));
  console.log(`quiz: week ${week}: ${withoutHelp(pack, row.answers).length} still to help`);
}

/** What comes first: the help of the weeks being played, then next week's questions and their help. The extra
 *  questions come last, so that they never hold a week back. */
async function prepare(subject: string, open: number, now: number, deal: Deal, rows: Week[], endsAt: number): Promise<void> {
  const unhelped = (w: number) => {
    const r = rows.find((x) => x.week === w);
    return !!r && withoutHelp(r.pack, r.answers).length > 0 && (r.tries ?? 0) < HELP_TRIES;
  };
  for (let w = now; w >= open; w--) if (unhelped(w)) return await work(subject, w, deal, rows, endsAt);
  for (const w of [now + 1, GREEN + now, GREEN + now + 1]) {
    if (!rows.find((r) => r.week === w)?.pack || unhelped(w)) return await work(subject, w, deal, rows, endsAt);
  }
}

/** One week's work, by one call at a time, and only by whoever takes the turn. */
async function work(subject: string, week: number, deal: Deal, rows: Week[], endsAt: number): Promise<void> {
  const row = rows.find((r) => r.week === week);
  const tries = row?.tries ?? 0;
  const wait = tries === 0 ? GO_ON_MIN : Math.min(RETRY_MAX_MIN, RETRY_MIN * 2 ** (tries - 1));
  if (row?.claimed_at && Date.now() - Date.parse(row.claimed_at) < wait * 60000) return;
  if (!row) {
    await db.from("mechabetics_quiz").upsert(
      { subject, week, claimed_at: new Date(0).toISOString(), tries: 0 }, { onConflict: "subject,week", ignoreDuplicates: true },
    );
  }
  const { data } = await db.from("mechabetics_quiz").update({ claimed_at: new Date().toISOString(), tries: tries + 1 })
    .eq("subject", subject).eq("week", week).eq("tries", tries).select("week");
  if (!data?.length) return; // someone else has it
  const job = (row?.pack ? helpWeek : writeWeek)(subject, week, deal, rows, endsAt).catch((e) => {
    console.error(`quiz: week ${week} not written: ${(e as Error)?.message ?? e}`);
  });
  // deno-lint-ignore no-explicit-any
  const rt = (globalThis as any).EdgeRuntime;
  if (rt?.waitUntil) rt.waitUntil(job);
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ ok: false, error: "method" }, 405);
  const endsAt = Date.now() + LIFE_MS;
  try {
    const body = await req.json().catch(() => ({}));
    const subject = (await accessSubject(req, db, String(body.subject ?? "") || null)) ?? "";
    if (!/^[a-f0-9]{64}$/.test(subject)) return json({ ok: false, error: "subject" }, 400);

    const { data, error } = await db.from("mechabetics_challenge")
      .select("start_date, rewards, baseline_ref, school_level, school_topics, school_language").eq("subject", subject).maybeSingle();
    if (error) throw new Error(`challenge not read: ${error.message}`);
    const deal = data as Deal | null;
    if (!deal) return json({ ok: true, deal: null, weeks: [] });

    const offset = Number(body.tzOffsetMin);
    const now = quizWeek(deal.start_date, Date.now(), Number.isFinite(offset) && Math.abs(offset) <= 840 ? offset : 60);
    const settings = { start: deal.start_date.slice(0, 10), rewards: deal.rewards ?? {}, ref: deal.baseline_ref };
    if (now < 0) return json({ ok: true, deal: settings, week: now, weeks: [] });

    const all = await rowsOf(subject);
    let rows = all.filter((r) => !isCourse(r.week));
    const courses = all.filter((r) => isCourse(r.week) && isCoursePack(r.pack));
    const open = firstWeekOfChallenge(now);
    const missing = [];
    for (let w = open; w <= now; w++) if (!rows.find((r) => r.week === w)?.pack) missing.push(w);
    for (const w of missing) {
      await openWeek(subject, w, deal, rows);
      rows = await weeksOf(subject);
    }

    // The challenge before this one stays readable: its result is settled from it, and an answer given
    // without network on the last evening still arrives.
    const from = Math.max(0, open - WEEKS_PER_CHALLENGE);
    const shown = (r: Week) => plainWeek(r.week) >= from && plainWeek(r.week) <= now && !!r.pack;
    const sent = (body.answers && typeof body.answers === "object" ? body.answers : {}) as Record<string, unknown>;
    for (const row of rows) {
      if (!row.pack || !shown(row) || !sent[String(row.week)]) continue;
      const known = row.answers ?? {};
      const merged = mergeAnswers(row.pack, known, sent[String(row.week)]);
      if (Object.keys(merged).length === Object.keys(known).length) continue;
      const { error: lost } = await db.from("mechabetics_quiz")
        .update({ answers: merged, updated_at: new Date().toISOString() }).eq("subject", subject).eq("week", row.week);
      if (lost) console.error(`quiz: answers not saved: ${lost.message}`);
      else row.answers = merged; // only what is on record is given back: the phone sends the rest again
    }
    // The course of this challenge and of the one before, like their weeks.
    const courseShown = (r: Week) => {
      const first = courseChallenge(r.week) * WEEKS_PER_CHALLENGE;
      return first >= from && first <= now;
    };
    for (const row of courses) {
      if (!courseShown(row) || !sent[String(row.week)]) continue;
      const known = row.answers ?? {};
      // deno-lint-ignore no-explicit-any
      const merged = mergeCourse(row.pack as any, known, sent[String(row.week)]);
      if (Object.keys(merged).length === Object.keys(known).length) continue;
      const { error: lost } = await db.from("mechabetics_quiz")
        .update({ answers: merged, updated_at: new Date().toISOString() }).eq("subject", subject).eq("week", row.week);
      if (lost) console.error(`quiz: course answers not saved: ${lost.message}`);
      else row.answers = merged;
    }

    await prepare(subject, open, now, deal, rows, endsAt);

    const list = (green: boolean) =>
      rows.filter((r) => shown(r) && isGreen(r.week) === green)
        .map((r) => ({ week: r.week, id: r.pack!.id, questions: r.pack!.questions, answers: r.answers ?? {} }));
    const courseList = courses.filter(courseShown).map((r) => {
      // deno-lint-ignore no-explicit-any
      const p = r.pack as any;
      return { week: r.week, id: p.id, title: p.title, points: p.points, lessons: p.lessons, questions: p.questions, answers: r.answers ?? {} };
    });
    return json({ ok: true, deal: settings, week: now, weeks: list(false), green: list(true), courses: courseList });
  } catch (e) {
    const msg = (e as Error)?.message ?? String(e);
    console.error(`quiz: ${msg}`);
    return json({ ok: false, error: msg === "forbidden_subject" ? msg : "server" }, msg === "forbidden_subject" ? 403 : 500);
  }
});
