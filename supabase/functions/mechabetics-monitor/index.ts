import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "jsr:@supabase/supabase-js@2";
import { Resvg, initWasm } from "https://esm.sh/@resvg/resvg-wasm@2.6.2";
import { buildGlucoseSvg } from "../_shared/glucoseChart.ts";
import { alertMessage, fastDrop } from "../_shared/alertZones.ts";
import { lookAhead, recordLookAhead } from "../_shared/engineData.ts";

// ── 24/7 hypo/hyper monitor for Mechabetics ──────────────────────────────
// Logs into LibreLinkUp (follower creds in secrets), reads the latest value, and alerts the Telegram
// GROUP following the shared zone rules in _shared/alertZones.ts — the same ones the phone alarm
// obeys, so both fire at the same moments. Each reading is compared against the LAST one we saw,
// remembered in `mechabetics_monitor_state` (the old "stateless" version compared against a stale
// graph point and re-alerted every run). Secrets: MECHABETICS_*.

const db = createClient(
  Deno.env.get("SUPABASE_URL")!,
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  { auth: { persistSession: false } },
);

const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const LLU_EMAIL = Deno.env.get("MECHABETICS_LLU_EMAIL") ?? "";
const LLU_PASSWORD = Deno.env.get("MECHABETICS_LLU_PASSWORD") ?? "";
const TG_TOKEN = Deno.env.get("MECHABETICS_TELEGRAM_BOT_TOKEN") ?? "";
const TG_CHAT = Deno.env.get("MECHABETICS_TELEGRAM_CHAT_ID") ?? "";
// ALERT ZONES: thresholds and re-alerting rules come from _shared/alertZones.ts — the SAME five
// zones the app uses (ALARM_* in data/GlucoseAlert.kt), so the phone alarm and the Telegram message
// fire at the same moments. They are constants, NOT env vars: an overridden setting would make the
// Telegram alerts fire at other values than the phone's.
// A reading older than this can't be alerted on: it is not the current glucose. Mirrors the app's
// FRESHNESS_WINDOW_MS and the guard's STALE_MIN.
const STALE_MIN = 15;
const LOOK_AHEAD_STALE_MIN = 30;
/** No reading for this long: said ONCE on Telegram (the app only goes NO SIGNAL for whoever looks at it). The
 *  cron runs every 5 min, so the message lands 20 to 25 min after the last value. */
const SILENT_MIN = 20;
/** A child's phone (app 5.4 and later) checks in with mechabetics-place every 2 min: quiet longer than this, it
 *  is not reaching the internet. */
const PHONE_GONE_MIN = 10;
/** A new sensor sends nothing during its first hour: that is not a silence worth a message. */
const WARMUP_MIN = 70;

function H(extra: Record<string, string> = {}) {
  return {
    "content-type": "application/json",
    "product": "llu.android",
    "version": "4.16.0",
    "accept": "application/json",
    ...extra,
  };
}

async function sha256hex(s: string): Promise<string> {
  const b = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));
  return [...new Uint8Array(b)].map((x) => x.toString(16).padStart(2, "0")).join("");
}

const sleep = (ms: number) => new Promise((res) => setTimeout(res, ms));

/** A Telegram call that hangs must not hold up the rest of the run, and the next patient's alert with it. */
const TELEGRAM_TIMEOUT_MS = 8000;
/** The chart is a nicety: a CDN that hangs must not stand between a reading and its alert. */
const CHART_FETCH_TIMEOUT_MS = 3000;

// Sends the hypo/hyper alert to the Telegram group. Returns true ONLY if
// Telegram accepted the message; false (after logging status+body) if it was lost to
// a missing/expired bot token, a rate-limit, or a transient 5xx. NEVER swallows — a
// vanished alert must be visible in the edge-function logs and in the caller's return
// string. ONE retry on a transient 429/5xx with a short backoff; other 4xx (e.g. 401
// bad token) are not retried because they cannot self-heal.
async function telegram(text: string, quiet = false): Promise<boolean> {
  if (!TG_TOKEN || !TG_CHAT) {
    console.error("telegram: missing bot token or chat id — alert NOT sent");
    return false;
  }
  const url = `https://api.telegram.org/bot${TG_TOKEN}/sendMessage`;
  const body = JSON.stringify({ chat_id: TG_CHAT, text, parse_mode: "HTML", ...(quiet ? { disable_notification: true } : {}) });
  for (let attempt = 1; attempt <= 2; attempt++) {
    try {
      const r = await fetch(url, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body,
        signal: AbortSignal.timeout(TELEGRAM_TIMEOUT_MS),
      });
      if (r.ok) return true;
      const detail = (await r.text().catch(() => "")).slice(0, 300);
      console.error(`telegram: HTTP ${r.status} on attempt ${attempt}/2 — ${detail}`);
      // Retry only transient failures; a 4xx like 401 (bad token) won't fix itself.
      if (attempt === 1 && (r.status === 429 || r.status >= 500)) { await sleep(600); continue; }
      return false;
    } catch (e) {
      // Network-level failure (DNS/TLS/timeout): retry once, then give up — logged either way.
      console.error(`telegram: fetch threw on attempt ${attempt}/2 — ${(e as Error)?.message ?? e}`);
      if (attempt === 1) { await sleep(600); continue; }
      return false;
    }
  }
  return false;
}

// ── Glucose chart image for the alert ────────────────────────────────────
// resvg-wasm rasterises our hand-built SVG to a PNG so the reader sees the CURVE,
// not just a number. The wasm is fetched + initialised ONCE per isolate (cached
// promise; cleared on failure so a transient CDN blip can retry next run). Every
// path here is best-effort: any failure returns null and the caller falls back to
// the plain-text alert — an image must NEVER cost us a delivered alert.
// Local-time offset (minutes) for a tz at instant t, computed via Intl — Deno runs in
// UTC, so we can't rely on getTimezoneOffset(). Used to label the x-axis in local time.
function tzOffsetMinFor(tz: string, t: number): number {
  try {
    const d = new Date(t);
    const utc = new Date(d.toLocaleString("en-US", { timeZone: "UTC" }));
    const loc = new Date(d.toLocaleString("en-US", { timeZone: tz }));
    return Math.round((loc.getTime() - utc.getTime()) / 60000);
  } catch (_) {
    return 0;
  }
}

let resvgReady: Promise<void> | null = null;
let fontBytes: Uint8Array | null = null; // Inter Regular, for axis labels (resvg ships no fonts)
function ensureResvg(): Promise<void> {
  if (!resvgReady) {
    resvgReady = (async () => {
      const signal = AbortSignal.timeout(CHART_FETCH_TIMEOUT_MS);
      const [wasmRes, fontRes] = await Promise.all([
        fetch("https://unpkg.com/@resvg/resvg-wasm@2.6.2/index_bg.wasm", { signal }),
        fetch("https://cdn.jsdelivr.net/npm/@expo-google-fonts/inter/Inter_400Regular.ttf", { signal }).catch(() => null),
      ]);
      if (!wasmRes.ok) throw new Error(`wasm fetch HTTP ${wasmRes.status}`);
      await initWasm(await wasmRes.arrayBuffer());
      // Font is best-effort: without it the chart still renders, just without labels.
      if (fontRes?.ok) fontBytes = new Uint8Array(await fontRes.arrayBuffer());
      else console.error(`font fetch failed (${fontRes?.status ?? "no answer"}) — axis labels will be missing`);
    })().catch((e) => { resvgReady = null; throw e; });
  }
  return resvgReady;
}

async function renderGraphPng(points: { t: number; v: number }[], tzOffsetMin: number): Promise<Uint8Array | null> {
  try {
    if (points.length < 2) return null; // nothing meaningful to draw
    await ensureResvg();
    const svg = buildGlucoseSvg(points, { tzOffsetMin });
    const o: Record<string, unknown> = { background: "white", fitTo: { mode: "width", value: 800 } };
    if (fontBytes) o.font = { fontBuffers: [fontBytes], loadSystemFonts: false, defaultFontFamily: "Inter" };
    return new Resvg(svg, o).render().asPng();
  } catch (e) {
    console.error(`graph render failed — ${(e as Error)?.message ?? e}`);
    return null;
  }
}

// sendPhoto twin of telegram(): same retry/log discipline, multipart upload of the
// PNG with the alert text as the (HTML) caption. Returns true only if Telegram
// accepted it; false (logged) on a missing token, rate-limit, or transient 5xx.
async function telegramPhoto(png: Uint8Array, caption: string): Promise<boolean> {
  if (!TG_TOKEN || !TG_CHAT) {
    console.error("telegramPhoto: missing bot token or chat id — photo NOT sent");
    return false;
  }
  const url = `https://api.telegram.org/bot${TG_TOKEN}/sendPhoto`;
  for (let attempt = 1; attempt <= 2; attempt++) {
    try {
      const form = new FormData();
      form.append("chat_id", TG_CHAT);
      form.append("caption", caption);
      form.append("parse_mode", "HTML");
      form.append("photo", new Blob([png], { type: "image/png" }), "glucose.png");
      const r = await fetch(url, { method: "POST", body: form, signal: AbortSignal.timeout(TELEGRAM_TIMEOUT_MS) });
      if (r.ok) return true;
      const detail = (await r.text().catch(() => "")).slice(0, 300);
      console.error(`telegramPhoto: HTTP ${r.status} on attempt ${attempt}/2 — ${detail}`);
      if (attempt === 1 && (r.status === 429 || r.status >= 500)) { await sleep(600); continue; }
      return false;
    } catch (e) {
      console.error(`telegramPhoto: fetch threw on attempt ${attempt}/2 — ${(e as Error)?.message ?? e}`);
      if (attempt === 1) { await sleep(600); continue; }
      return false;
    }
  }
  return false;
}

// The zone rules themselves live in _shared/alertZones.ts (imported above as alertMessage) so they
// are unit-tested and stay identical to the app's alarm engine.

async function login(): Promise<{ host: string; token: string; uid: string } | null> {
  let host = "api.libreview.io";
  for (let i = 0; i < 3; i++) {
    const r = await fetch(`https://${host}/llu/auth/login`, {
      method: "POST",
      headers: H(),
      body: JSON.stringify({ email: LLU_EMAIL, password: LLU_PASSWORD }),
    });
    const j = await r.json().catch(() => null);
    if (!j?.data) return null;
    if (j.data.redirect && j.data.region) {
      host = `api-${j.data.region}.libreview.io`;
      continue;
    }
    const token = j.data.authTicket?.token;
    const uid = j.data.user?.id;
    if (token && uid) return { host, token, uid };
    return null;
  }
  return null;
}

/** WHO MAY START A PASS. Every pass logs into LibreLinkUp for every person followed, and this address ships
 *  inside the app: a stranger could start passes back to back until the follower account is throttled, and
 *  the alerts would stop with it. The cron job sends MECHABETICS_MONITOR_KEY in an x-monitor-key header;
 *  any other caller is turned away before a single login. With no key set the door stays open: a missing
 *  secret must never be what silences the alerts. */
const MONITOR_KEY_HEADER = "x-monitor-key";
function mayStartPass(req: Request): boolean {
  const key = Deno.env.get("MECHABETICS_MONITOR_KEY") ?? "";
  if (!key) return true;
  return sameText(req.headers.get(MONITOR_KEY_HEADER) ?? "", key);
}

/** Equal or not, in a time that does not tell where the first difference was. */
function sameText(a: string, b: string): boolean {
  const x = new TextEncoder().encode(a);
  const y = new TextEncoder().encode(b);
  let diff = x.length ^ y.length;
  for (let i = 0; i < Math.max(x.length, y.length); i++) diff |= (x[i] ?? 0) ^ (y[i] ?? 0);
  return diff === 0;
}

Deno.serve(async (req) => {
  if (!mayStartPass(req)) return new Response("forbidden", { status: 401 });
  try {
    if (!LLU_EMAIL || !LLU_PASSWORD) return new Response("missing LLU creds");
    const s = await login();
    if (!s) return new Response("login failed");

    const auth = H({ authorization: `Bearer ${s.token}`, "account-id": await sha256hex(s.uid) });
    const conn = await (await fetch(`https://${s.host}/llu/connections`, { headers: auth })).json();
    const patients: any[] = Array.isArray(conn?.data) ? conn.data : [];
    if (!patients[0]?.patientId) return new Response("no patient shared");

    // Process EVERY followed patient. A single follower account can follow several people; each has its OWN subject = sha256(patientId), its OWN state
    // row, its OWN stored readings, and is named by its OWN firstName in the alert — so a value is
    // NEVER pushed under the wrong person's name (the reason we don't just read conn.data[0]).
    const out: string[] = [];
    const later: { at: number; who: string; run: LookLater }[] = [];
    for (const [i, patient] of patients.entries()) {
      if (!patient?.patientId) continue;
      const who = `p${i + 1}`; // a position, never a name: the host keeps these logs
      const res = await processPatient(patient, s, auth, (run) => later.push({ at: out.length, who, run }));
      out.push(`${who}=${res}`);
    }
    // THE NEXT HOUR, ONLY ONCE EVERYONE'S PRESENT IS DEALT WITH. Everything above is what this function
    // was built for. Done inside the loop, one person's forecast stood between the next person and
    // their alert: a warning hanging on Telegram would hold back a 55 for whoever comes second.
    for (const job of later) {
      try {
        const status = await job.run();
        if (status) out[job.at] = `${job.who}=${status}`;
      } catch (e) {
        console.error(`look-ahead failed — ${(e as Error)?.message ?? e}`);
      }
    }
    // Neither the log nor the answer contains a name or a value.
    console.log(out.join(" | ") || "no patient");
    return new Response("done");
  } catch (e) {
    console.error(`monitor failed — ${(e as Error)?.message ?? e}`);
    return new Response("error");
  }
});

// One patient's full pass: sensor-expiry alert, chart build, hypo/hyper alert decision, and state +
// readings persistence — keyed by THIS patient's subject and named by THIS patient's firstName. All
// the safety logic (thresholds, wording, snooze via monitor_state) is byte-for-byte the previous
// single-patient behaviour; the only change is it runs per patient instead of only conn.data[0], and
// says the name the account gives for that patient. Returns a short status string, for the logs only.
/** The forecast for one patient, run once every patient's present is dealt with. Its status, if any,
 *  replaces the one from the first pass. */
type LookLater = () => Promise<string | null>;

async function processPatient(
  patient: any,
  s: { host: string; token: string; uid: string },
  auth: Record<string, string>,
  lookLater: (run: LookLater) => void,
): Promise<string> {
  const name = String(patient.firstName || "").trim() || "Patient";
  try {
  const g = await (await fetch(`https://${s.host}/llu/connections/${patient.patientId}/graph`, { headers: auth })).json();
  const arr: number[] = (g?.data?.graphData ?? [])
    .map((x: any) => Number(x.ValueInMgPerDl))
    .filter((n: number) => n > 0);
  const live = g?.data?.connection?.glucoseMeasurement?.ValueInMgPerDl;
  if (live) arr.push(Number(live));

  const subject = await sha256hex(patient.patientId);
  // tsOf/liveM/nowMs0 are shared by the expiry check, the chart series and the persistence block.
  const tsOf = (x: any): string => (x?.FactoryTimestamp ?? x?.Timestamp ?? "");
  const liveM = g?.data?.connection?.glucoseMeasurement;
  const nowMs0 = Date.now();
  // The sensor's activation (epoch s) and the newest reading LibreLinkUp has, shared by the expiry and silence checks.
  const sensA = Number(g?.data?.connection?.sensor?.a) || 0;
  const lastTs = [...(g?.data?.graphData ?? []), ...(liveM ? [liveM] : [])].reduce((mx: number, x: any) => {
    const t = Date.parse(tsOf(x));
    return Number.isFinite(t) && t > mx ? t : mx;
  }, 0);

    // ── Sensor EXPIRED? ──────────────────────────────────────────────────
    // connection.sensor.a = the sensor's activation time (epoch s); a Libre sensor lives 14 days.
    // Once past expiry AND the readings have stopped, tell the group ONCE PER SENSOR to put a new
    // one on (the phone app may be dead — this cron is the safety net). The marker lives in
    // mechabetics_monitor_state.expired_notified_at: a NEW sensor pushes sensorEndMs past the
    // marker, re-arming the alert for the next expiry. Runs BEFORE the "no reading" early-return —
    // a long-dead sensor returns an empty graph, which is exactly when this must still fire.
    try {
      const sensorEndMs = sensA > 0 ? sensA * 1000 + 14 * 24 * 3600 * 1000 : 0;
      const signalDead = !arr.length || !lastTs || nowMs0 - lastTs > 15 * 60000;
      if (sensorEndMs > 0 && nowMs0 > sensorEndMs && signalDead) {
        const { data: st0 } = await db
          .from("mechabetics_monitor_state")
          .select("expired_notified_at, last_value")
          .eq("subject", subject)
          .maybeSingle();
        const notifiedAt = (st0 as any)?.expired_notified_at ? Date.parse((st0 as any).expired_notified_at) : 0;
        if (!notifiedAt || notifiedAt < sensorEndMs) {
          const sinceMin = lastTs ? Math.round((nowMs0 - lastTs) / 60000) : null;
          const ok = await telegram(
            `🔌 <b>Capteur de ${name} EXPIRÉ</b> — les 14 jours sont atteints${sinceMin != null ? ` (plus de mesure depuis ${sinceMin} min)` : ""}. Il faut poser un NOUVEAU capteur (compter ~1 h de démarrage) ; en attendant, glycémie au doigt.`,
          );
          if (ok) {
            // 🔑 last_value is NOT NULL with no default. Postgres checks NOT NULL on the proposed
            // INSERT tuple BEFORE resolving ON CONFLICT, so an upsert that OMITS last_value fails
            // with a not_null_violation even when the row already exists — and supabase-js returns
            // that as { error } WITHOUT throwing. The old `upsert({ subject, expired_notified_at })`
            // would never persist the marker, and this "once per sensor" alert would go out on every
            // run. Always send
            // last_value too (the stored one, else the latest stale reading, else a mid-normal anchor),
            // and surface any write error.
            const lv = (st0 as any)?.last_value ?? (arr.length ? arr[arr.length - 1] : 100);
            const { error: markErr } = await db
              .from("mechabetics_monitor_state")
              .upsert({ subject, last_value: lv, expired_notified_at: new Date().toISOString() });
            if (markErr) console.error(`expiry marker upsert failed — ${markErr.message ?? markErr}`);
          }
        }
      }
    } catch (e) {
      console.error(`sensor-expiry check failed — ${(e as Error)?.message ?? e}`);
    }

    // ── Readings STOPPED? ────────────────────────────────────────────────
    // A phone that loses the internet takes its readings with it: no value means no hypo/hyper alert either, and
    // the app's NO SIGNAL is only seen by whoever opens it. Past SILENT_MIN, say it once, with the likeliest
    // reason; then say, quietly, when it is back.
    let silence: string | null = null;
    try {
      silence = await silenceCheck(subject, name, g, lastTs, sensA, nowMs0, arr.length ? arr[arr.length - 1] : null);
    } catch (e) {
      console.error(`silence check failed — ${(e as Error)?.message ?? e}`);
    }
    if (!arr.length) return silence ? `no-reading+${silence}` : "no-reading";
    const cur = arr[arr.length - 1];

    // Build the chart series for the Telegram image so it MATCHES the in-app homepage
    // graph: the same 24 h window, sourced from the persisted readings (continuous even
    // when the app is closed) PLUS this run's LibreLinkUp graph + live point, deduped to
    // 5-min buckets. FactoryTimestamp is the true UTC time; drop any future-dated point.
    const dayAgo = nowMs0 - 24 * 60 * 60 * 1000;
    let stored: { t: number; v: number }[] = [];
    try {
      const { data: rd } = await db
        .from("mechabetics_readings")
        .select("ts,value_mgdl")
        .eq("subject", subject)
        .eq("suspect", false)
        .gte("ts", new Date(dayAgo).toISOString())
        .order("ts", { ascending: true });
      stored = (rd ?? []).map((r: any) => ({ t: Date.parse(r.ts), v: Number(r.value_mgdl) }));
    } catch (_) { /* fall back to the LLU graph alone */ }
    const llu = [...(g?.data?.graphData ?? [])]
      .concat(liveM ? [liveM] : [])
      .map((x: any) => ({ t: Date.parse(tsOf(x)), v: Number(x.ValueInMgPerDl) }));
    const bucket = new Map<number, { t: number; v: number }>();
    for (
      const p of [...stored, ...llu]
        .filter((p) => p.v > 0 && Number.isFinite(p.t) && p.t >= dayAgo && p.t <= nowMs0 + 120000)
        .sort((a, b) => a.t - b.t)
    ) {
      bucket.set(Math.floor(p.t / 300000), p); // 5-min buckets, last (newest) wins
    }
    const chartPoints = [...bucket.values()].sort((a, b) => a.t - b.t);
    const tzMin = tzOffsetMinFor("Europe/Paris", nowMs0);

    // Compare against the ACTUAL previous reading (remembered), not a stale graph
    // point — this is what stops the repeated alerts.
    const { data: st, error: stErr } = await db
      .from("mechabetics_monitor_state")
      .select("last_value")
      .eq("subject", subject)
      .maybeSingle();
    if (stErr) {
      // A DB read blip — NOT the same as "no prior state". Log it so the 100-default
      // fallback below (which can cause a harmless duplicate alert) is explainable in
      // the logs instead of looking like a silent first run.
      console.error(`monitor_state read failed — ${stErr.message ?? stErr}`);
    }
    const prev = st?.last_value ?? 100; // mid-normal anchor on first run OR on a read blip (logged above)

    // Never alert on a reading that is no longer the current glucose. Without this the monitor could
    // send "🚨 basse" for a value measured an hour ago, and — worse — a stale value re-entering the
    // comparison could fire a spurious alert once the signal returned. The sensor-expiry path above
    // already had this check; the hypo/hyper path did not.
    const newestTs = [...(g?.data?.graphData ?? []), ...(liveM ? [liveM] : [])].reduce(
      (mx: number, x: any) => { const t = Date.parse(tsOf(x)); return Number.isFinite(t) && t > mx ? t : mx; },
      0,
    );
    const staleMin = newestTs ? (nowMs0 - newestTs) / 60000 : Number.POSITIVE_INFINITY;
    // What fell since the last reading known before this run. Stored rows only: this run's own graph is the news.
    const known = stored.filter((p) => p.t < newestTs - 60000 && p.v > 0).pop();
    const drop = staleMin > STALE_MIN ? null : fastDrop(known, { t: newestTs, v: cur });
    const msg = staleMin > STALE_MIN ? null : alertMessage(prev, cur, name, drop);

    // AN ALERT NOBODY RECEIVED HAS NOT BEEN GIVEN. With the new value stored first, a 55 that Telegram
    // refused, or a run cut off before it could send, stayed silent for the whole episode: the next run saw
    // 55 after 55. The comparison only moves on once the alert is delivered, so the next run tries again.
    const saveState = (value: number) => db.from("mechabetics_monitor_state").upsert({
      subject,
      last_value: value,
      updated_at: new Date().toISOString(),
    });
    if (!msg) await saveState(cur);

    // Persist the fetched readings so the cloud history stays CONTINUOUS even when the app isn't
    // open: the app only saves while running.
    // Use the UTC FactoryTimestamp (Deno runs in UTC) to match how the app stores points; dedupe
    // on (subject, ts). Each 5-min run also re-stores the last ~12 h, so a missed run self-heals.
    try {
      const nowMs = Date.now();
      // LibreLinkUp's FactoryTimestamp IS the true UTC time (the `Timestamp` field is the patient's
      // LOCAL time with no TZ marker — parsing THAT as UTC is what put readings in the "future").
      // FactoryTimestamp parses correctly in Deno's UTC runtime AND preserves a stale reading's real
      // age, so the app's "signal lost" keeps working. Drop any future-dated point as a safety net.
      // (tsOf/liveM are declared once near `cur`, above, and reused here.)
      const items: any[] = [...(g?.data?.graphData ?? [])];
      if (liveM) items.push(liveM);
      const rows = items
        .map((x) => ({ t: Date.parse(tsOf(x)), v: Number(x.ValueInMgPerDl) }))
        .filter((r) => r.v > 0 && Number.isFinite(r.t) && r.t <= nowMs + 120000)
        .map((r) => ({ subject, ts: new Date(r.t).toISOString(), value_mgdl: Math.round(r.v), source: "monitor" }));
      if (rows.length) {
        await db.from("mechabetics_readings").upsert(rows, { onConflict: "subject,ts", ignoreDuplicates: true });
      }
    } catch (_) { /* persistence is best-effort; never block alerting */ }

    let status = "ok";
    if (msg) {
      // Prefer the image (curve + caption); fall back to plain text so a render or
      // sendPhoto failure never costs us the alert. A rare duplicate (photo landed but
      // its response read failed) is acceptable — a missed hypo/hyper alert is not.
      const png = await renderGraphPng(chartPoints, tzMin);
      let sent = png ? await telegramPhoto(png, msg) : false;
      if (!sent) sent = await telegram(msg);
      // Distinguish a delivered alert from a dropped one so a vanished hypo/hyper push
      // shows up in the function's logs, not just silently in Telegram.
      status = sent ? `alert${png ? " +img" : ""}` : "alert-SEND-FAILED";
      await saveState(sent ? cur : prev);
    }

    // Past STALE_MIN nothing is alerted on, but a fall the readings stopped in is still worth saying.
    if (staleMin <= LOOK_AHEAD_STALE_MIN) {
      const alerted = !!msg;
      lookLater(async () => {
        const nowMs = Date.now();
        const look = await lookAhead(db, subject, name, cur, tzMin, nowMs, SUPABASE_URL, SERVICE_KEY, drop);
        if (!look) return null;
        const warning = alerted ? null : look.message;
        if (!warning) {
          await recordLookAhead(db, subject, look, false, nowMs);
          return null;
        }
        const png = await renderGraphPng(chartPoints, tzMin);
        let warned = png ? await telegramPhoto(png, warning) : false;
        if (!warned) warned = await telegram(warning);
        await recordLookAhead(db, subject, look, warned, nowMs);
        return warned ? "warn" : "warn-SEND-FAILED";
      });
    }
    return silence ? `${status}+${silence}` : status;
  } catch (e) {
    // One patient's failure must not abort the others — return an error string, keep looping.
    return `err: ${(e as Error)?.message ?? e}`;
  }
}

/** HH:MM in the family's time zone (Deno runs in UTC). */
function hhmm(ms: number): string {
  return new Date(ms + tzOffsetMinFor("Europe/Paris", ms) * 60000).toISOString().slice(11, 16);
}

/**
 * Says once that a person's readings have stopped, and why it most likely is, then quietly that they are back.
 * The reason comes from the child's own phone: our app on it checks in with mechabetics-place every 2 min, so a
 * phone quiet as well means it has no internet (or is off), and a phone still checking in means LibreLink on it
 * has stopped sending. Without that row (a parent, an older app), it just says what to look at.
 * Returns a status for the logs (never a name or a value), or null when there is nothing to say.
 */
async function silenceCheck(
  subject: string,
  name: string,
  g: any,
  lastTs: number,
  sensA: number,
  nowMs: number,
  latest: number | null,
): Promise<string | null> {
  // An answer without the person's connection is no answer (Abbott hiccup, throttling), not a silence.
  if (!g?.data?.connection) return null;
  const silentMin = lastTs ? (nowMs - lastTs) / 60000 : Number.POSITIVE_INFINITY;
  const { data: st, error } = await db
    .from("mechabetics_monitor_state")
    .select("last_value, silent_notified_at")
    .eq("subject", subject)
    .maybeSingle();
  if (error) throw new Error(`state not read: ${error.message ?? error}`);
  const told = !!(st as any)?.silent_notified_at;

  if (silentMin <= STALE_MIN) {
    if (!told) return null;
    const ok = await telegram(`✅ Les mesures de ${name} reviennent${latest ? ` : ${latest} mg/dL` : ""}.`, true);
    if (!ok) return "back-SEND-FAILED"; // the marker stays: the next run says it again
    const { error: e2 } = await db.from("mechabetics_monitor_state").update({ silent_notified_at: null }).eq("subject", subject);
    if (e2) console.error(`silence marker not cleared — ${e2.message ?? e2}`);
    return "back";
  }
  if (told || silentMin < SILENT_MIN) return null;
  const sensorEndMs = sensA > 0 ? sensA * 1000 + 14 * 24 * 3600 * 1000 : 0;
  if (sensorEndMs && nowMs > sensorEndMs) return null; // CAPTEUR EXPIRÉ has its own message
  if (sensA > 0 && nowMs - sensA * 1000 < WARMUP_MIN * 60000) return null; // a new sensor warming up

  const { data: place } = await db.from("mechabetics_place").select("seen_at").eq("subject", subject).maybeSingle();
  const seen = (place as any)?.seen_at ? Date.parse((place as any).seen_at) : 0;
  const why = !seen
    ? "Regarde son téléphone (Internet, batterie) et LibreLink."
    : nowMs - seen > PHONE_GONE_MIN * 60000
    ? `Son téléphone ne répond plus depuis ${hhmm(seen)} (plus d'Internet, ou éteint). Regarde LibreLink sur son téléphone, ou mesure au doigt.`
    : "Son téléphone a Internet, mais LibreLink n'envoie plus rien. Ouvre LibreLink sur son téléphone et garde-le près de lui.";
  const ok = await telegram(`📵 <b>Plus de mesures de ${name}${lastTs ? ` depuis ${hhmm(lastTs)}` : ""}</b>\n${why}`);
  if (!ok) return "silent-SEND-FAILED"; // nothing marked: the next run tries again
  const at = new Date().toISOString();
  // last_value is NOT NULL: a new row needs one (see the expiry marker above), an existing one keeps its own.
  const { error: e3 } = st
    ? await db.from("mechabetics_monitor_state").update({ silent_notified_at: at }).eq("subject", subject)
    : await db.from("mechabetics_monitor_state").upsert({ subject, last_value: latest ?? 100, silent_notified_at: at });
  if (e3) console.error(`silence marker not stored — ${e3.message ?? e3}`);
  return "silent";
}
