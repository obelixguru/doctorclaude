import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "jsr:@supabase/supabase-js@2";
import { accessSubject } from "../_shared/access.ts";
import { insulinByName } from "../_shared/insulins.ts";
import { currentWeather } from "../_shared/weather.ts";

// Doctor Claude - profil: sauvegarde / chargement (cle = subject, pseudonyme).
// Si les ratios exacts du medecin ne sont pas fournis, on les ESTIME a partir de
// l'age / poids / anciennete / doses d'insuline (regles standard 500 et 1800).
// Ce sont des estimations - toujours presentees "a valider" en aval.

const db = createClient(
  Deno.env.get("SUPABASE_URL")!,
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  { auth: { persistSession: false } },
);

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function json(obj: unknown, status = 200): Response {
  return new Response(JSON.stringify(obj), { status, headers: { ...CORS, "content-type": "application/json" } });
}

const num = (v: unknown): number | null => {
  const n = Number(v);
  return Number.isFinite(n) && n > 0 ? n : null;
};

// PLAUSIBILITY BOUNDS ON THE RATIOS THE GUARD DOSES WITH. Any number above zero used to be stored
// exactly as typed, and these three feed the dose directly: a carb ratio entered as 1 instead of 12
// multiplies every meal bolus by twelve, a correction factor of 5 instead of 50 turns a high into
// tens of units. The ranges below are deliberately WIDE — they hold every real paediatric and adult
// value with room to spare, so they reject typing accidents and never a clinician's number.
// Out of range is REJECTED rather than clamped: a silently corrected ratio is one nobody notices.
const RANGES: Record<string, [number, number]> = {
  carb_ratio: [2, 60],           // g of carbohydrate covered by 1 u
  correction_factor: [10, 300],  // mg/dL dropped by 1 u
  target_mgdl: [80, 180],
  weight_kg: [2, 300],
  age: [0, 120],
  hba1c: [3, 20],
  rapid_units_per_day: [0.5, 200],
  basal_units_per_day: [0.5, 200],
};
const inRange = (field: string, v: number | null): number | null => {
  if (v == null) return null;
  const r = RANGES[field];
  if (!r) return v;
  return v >= r[0] && v <= r[1] ? v : null;
};

// Years elapsed since an ISO date string (for honeymoon recompute on a partial save). null if unparseable.
const yearsSince = (d: unknown): number | null => {
  if (typeof d !== "string" || !d) return null;
  const t = Date.parse(d);
  return Number.isFinite(t) ? (Date.now() - t) / (365.25 * 864e5) : null;
};

// Self-computed ESTIMATED HbA1c = GMI (Glucose Management Indicator) — the same indicator the
// LibreLink/LibreView app shows. GMI(%) = 3.31 + 0.02392 * mean glucose (mg/dL) (Bergenstal 2018).
// The mean is aggregated in the DB (mechabetics_gmi RPC) over up to 90 days of stored CGM readings.
// Best-effort: any error never blocks the profile load. The number is only RETURNED once it is
// trustworthy — the GMI is clinically meaningful only over >=14 days of CGM data (ADA/ATTD
// consensus). Below that we send `ready:false` and NO percentage: an estimate over a few days, shown next to
// a lab value over three months, would mislead. We also require real coverage across the span (~1 reading / 10
// min on average) so a 14-day span riddled with gaps can't masquerade as ready.
const GMI_MIN_DAYS = 14;
const GMI_MIN_PER_DAY = 144;
async function computeGmi(
  subject: string,
): Promise<{ ready: boolean; pct?: number; mean_mgdl?: number; days: number; readings: number } | null> {
  try {
    const { data } = await db.rpc("mechabetics_gmi", { p_subject: subject, p_days: 90 });
    const n = Number(data?.n) || 0;
    if (n <= 0) return null; // no readings at all → client shows a neutral "coming soon" line
    const days = Math.round(Number(data?.days) || 0);
    const mean = Number(data?.mean_mgdl);
    const ready = days >= GMI_MIN_DAYS && n >= days * GMI_MIN_PER_DAY && Number.isFinite(mean) && mean > 0;
    // Not enough yet → report how far along, but never a (misleading) number.
    if (!ready) return { ready: false, days, readings: n };
    return {
      ready: true,
      pct: Math.round((3.31 + 0.02392 * mean) * 10) / 10,
      mean_mgdl: Math.round(mean),
      days,
      readings: n,
    };
  } catch (_) {
    return null;
  }
}

// Estime ratio glucidique / facteur de correction / cible depuis les bases.
function estimateRatios(p: any): { carb_ratio: number; correction_factor: number; target_mgdl: number } | null {
  const rapid = num(p.rapid_units_per_day) ?? 0;
  const basal = num(p.basal_units_per_day) ?? 0;
  const weight = num(p.weight_kg);
  const age = num(p.age);
  const dxYears = num(p.diagnosis_years);
  const honeymoon = dxYears != null && dxYears < 1.5;

  let tdd = 0;
  if (rapid + basal > 0) tdd = rapid + basal;
  else if (basal > 0) tdd = basal * 2;
  else if (weight) {
    let factor = 0.6;
    if (honeymoon) factor = 0.4;
    else if (age != null && age >= 11) factor = 0.9;
    tdd = weight * factor;
  }
  if (tdd <= 0) return null;

  const carb_ratio = Math.max(2, Math.round(500 / tdd));
  const correction_factor = Math.max(10, Math.round(1800 / tdd));
  const target_mgdl = (age != null && age < 6) ? 120 : 110;
  return { carb_ratio, correction_factor, target_mgdl };
}

/** Different letters, same product: "Lantus" retyped as "lantus " is not a change of insulin. */
function sameInsulin(a: unknown, b: unknown): boolean {
  const ia = insulinByName(String(a ?? ""));
  const ib = insulinByName(String(b ?? ""));
  if (ia && ib) return ia.id === ib.id;
  return String(a ?? "").trim().toLowerCase() === String(b ?? "").trim().toLowerCase();
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ error: "Methode non autorisee" }, 405);

  try {
    const body = await req.json().catch(() => ({}));
    const subject = (await accessSubject(req, db, String(body.subject ?? "") || null)) ?? "";
    if (!/^[a-f0-9]{64}$/.test(subject)) return json({ error: "subject invalide (hash attendu)." }, 400);

    if (body.action !== "save") {
      const { data } = await db.from("mechabetics_profiles").select("*").eq("subject", subject).maybeSingle();
      // The resolved temperature travels back so the CITY FIELD CAN PROVE ITSELF. The analysis stays
      // silent between 5 and 30 °C by design, and "silent because the weather is ordinary" looked
      // exactly like "silent because the city was never found". One line under the field settles it.
      const weather = await currentWeather((data as any)?.city, (data as any)?.country);
      return json({ profile: data ?? null, gmi: await computeGmi(subject), weather });
    }

    const provided = body.profile ?? {};
    // MERGE, never blind-overwrite. A PARTIAL save (e.g. applying a suggested ratio from the
    // Insulin page sends ONLY carb_ratio/correction_factor/target_mgdl) must NOT wipe the
    // demographic fields the client didn't include. So load the stored row and fall back to it
    // for every field the request omitted. The client only ever sends real values (it drops
    // blanks), so "key absent" safely means "keep what's already stored".
    const { data: existing } = await db
      .from("mechabetics_profiles").select("*").eq("subject", subject).maybeSingle();
    const base: Record<string, any> = existing ?? {};
    const has = (k: string) => Object.prototype.hasOwnProperty.call(provided, k);
    const pick = (k: string) => (has(k) ? provided[k] : base[k]); // request value wins, else keep stored

    // Diagnosis: a freshly-entered "years since diagnosis" wins and is converted to a date; else
    // keep the stored date. (The app sends diagnosis_years; the column stores diagnosis_date.)
    const newDxYears = has("diagnosis_years") ? num(provided.diagnosis_years) : null;
    const diagnosis_date = newDxYears != null
      ? new Date(Date.now() - newDxYears * 365.25 * 864e5).toISOString().slice(0, 10)
      : (pick("diagnosis_date") ?? null);
    const dxYearsKnown = newDxYears ?? yearsSince(diagnosis_date);
    const honeymoon = dxYearsKnown != null ? (dxYearsKnown < 1.5 ? "en cours" : "finie") : (base.honeymoon ?? null);

    // The user "has" their own ratios as soon as they give the two that matter — carb ratio AND
    // correction factor. Target is optional (defaults to a safe 110, or 120 for under-6s), so a
    // two-field entry sticks as the user's ratios instead of silently staying "estimated".
    const ageN = inRange("age", num(pick("age")));
    const weightN = inRange("weight_kg", num(pick("weight_kg")));
    const rapidPerDay = inRange("rapid_units_per_day", num(pick("rapid_units_per_day")));
    const basalPerDay = inRange("basal_units_per_day", num(pick("basal_units_per_day")));
    const carbN = inRange("carb_ratio", num(pick("carb_ratio")));
    const corrN = inRange("correction_factor", num(pick("correction_factor")));
    const hasDoctorRatios = !!(carbN && corrN);
    // The app sends back what it shows, so an estimate comes back at the next save like something typed.
    // Unchanged, it is still an estimate: calling it the doctor's would be false.
    const stillEstimated = hasDoctorRatios && base.ratios_estimated === true &&
      carbN === num(base.carb_ratio) && corrN === num(base.correction_factor);
    const est = hasDoctorRatios ? null : estimateRatios({
      rapid_units_per_day: rapidPerDay, basal_units_per_day: basalPerDay,
      weight_kg: weightN, age: ageN, diagnosis_years: dxYearsKnown,
    });

    const targetN = inRange("target_mgdl", num(pick("target_mgdl")));
    const defaultTarget = (ageN != null && ageN < 6) ? 120 : 110;
    const row: Record<string, unknown> = {
      subject,
      nickname: pick("nickname") ?? null,
      age: ageN != null ? Math.round(ageN) : null,
      weight_kg: weightN,
      diagnosis_date,
      honeymoon,
      rapid_insulin: pick("rapid_insulin") ?? null,
      basal_insulin: pick("basal_insulin") ?? null,
      // A new background insulin takes days to settle, and the analysis has to say so for those days.
      basal_changed_at: sameInsulin(pick("basal_insulin"), base.basal_insulin)
        ? (base.basal_changed_at ?? null)
        : (base.basal_insulin ? new Date().toISOString() : null),
      rapid_units_per_day: rapidPerDay,
      basal_units_per_day: basalPerDay,
      carb_ratio: carbN ?? est?.carb_ratio ?? null,
      correction_factor: corrN ?? est?.correction_factor ?? null,
      target_mgdl: targetN != null ? Math.round(targetN) : (est?.target_mgdl ?? (hasDoctorRatios ? defaultTarget : null)),
      ratios_estimated: !hasDoctorRatios || stillEstimated,
      // Last lab HbA1c the user typed (%). Merged like the rest: absent in a partial save → keep stored.
      hba1c: inRange("hba1c", num(pick("hba1c"))),
      lang: pick("lang") ?? null,
      // WHERE the person is. Not a formality: the same packaged product can carry up to twice the
      // sugar depending on the market, so an estimate made without a country is a guess about which
      // country. NOT derivable from `lang`.
      country: pick("country") ?? null,
      // The CITY, only so the analysis can look up today's temperature. Heat widens the vessels
      // under the skin and the insulin depot empties faster; cold does the reverse and the dose
      // lands late. It changes NO number — it raises vigilance and says why (see temperatureNote).
      // A city, not a position: nothing about this app tracks where a person is.
      city: pick("city") ?? null,
      notes: pick("notes") ?? null,
      updated_at: new Date().toISOString(),
    };

    const { error } = await db.from("mechabetics_profiles").upsert(row, { onConflict: "subject" });
    if (error) return json({ error: error.message }, 500);
    return json({ profile: row, estimated: row.ratios_estimated });
  } catch (e) {
    return json({ error: `Erreur serveur: ${(e as Error)?.message ?? e}` }, 500);
  }
});
