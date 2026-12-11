import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "jsr:@supabase/supabase-js@2";
import { provenSubject } from "../_shared/access.ts";

// Doctor Claude — WHERE THE CHILD'S PHONE IS, for the parent's phone.
//
// One way only: the app sends a place from a phone set up as the child's, never from a parent's, so there is nothing
// here about a parent for anyone to read. One row per person, the last place, overwritten each time: no history. The
// place arrives encrypted by the phone and leaves the same way; this function cannot read it, and neither can the database.
// Both ends prove who they are with their token, never with a name in the body.

const db = createClient(
  Deno.env.get("SUPABASE_URL")!,
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  { auth: { persistSession: false } },
);

/** A parent who looked this recently is still looking: the child's phone then answers more often. */
const WATCHED_MS = 90_000;
const STATES = ["on", "no_permission", "gps_off"];

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type, x-mechabetics-access",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function json(obj: unknown, status = 200): Response {
  return new Response(JSON.stringify(obj), { status, headers: { ...CORS, "content-type": "application/json" } });
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ ok: false, error: "method" }, 405);
  try {
    const body = await req.json().catch(() => ({}));
    const subject = await provenSubject(req, db, typeof body.subject === "string" ? body.subject : null);
    const now = new Date().toISOString();

    if (body.op === "put") {
      const state = STATES.includes(body.state) ? body.state : "on";
      const row: Record<string, unknown> = { subject, state, seen_at: now };
      // Without a new place the last one stays, with its own time.
      const box = typeof body.box === "string" ? body.box : "";
      const at = Number(body.at);
      if (box && box.length <= 2000 && /^[A-Za-z0-9+/=]+$/.test(box) && at > 0) {
        row.box = box;
        row.box_at = new Date(Math.min(at, Date.now())).toISOString();
      }
      const { data, error } = await db.from("mechabetics_place").upsert(row, { onConflict: "subject" }).select("asked_at").single();
      if (error) throw new Error(`not stored: ${error.message}`);
      return json({ ok: true, watched: !!data?.asked_at && Date.now() - Date.parse(data.asked_at) < WATCHED_MS });
    }

    if (body.op === "get") {
      // An update, not an insert: nobody appears here because someone looked for them.
      const { data, error } = await db.from("mechabetics_place").update({ asked_at: now }).eq("subject", subject)
        .select("state, box, box_at, seen_at").maybeSingle();
      if (error) throw new Error(`not read: ${error.message}`);
      return json({
        ok: true,
        now: Date.now(),
        place: data ? { state: data.state, box: data.box, at: data.box_at ? Date.parse(data.box_at) : null, seen: Date.parse(data.seen_at) } : null,
      });
    }

    if (body.op === "peek") {
      // Only when the child's phone last answered, for the card that says why no reading arrives: no place, and the
      // child's phone is not told that someone is looking.
      const { data, error } = await db.from("mechabetics_place").select("seen_at").eq("subject", subject).maybeSingle();
      if (error) throw new Error(`not read: ${error.message}`);
      return json({ ok: true, now: Date.now(), seen: data ? Date.parse(data.seen_at) : null });
    }
    return json({ ok: false, error: "op" }, 400);
  } catch (e) {
    if ((e as Error)?.message === "forbidden_subject") return json({ ok: false, error: "forbidden_subject" }, 403);
    console.error(`place: ${(e as Error)?.message ?? e}`);
    return json({ ok: false, error: "server" }, 500);
  }
});
