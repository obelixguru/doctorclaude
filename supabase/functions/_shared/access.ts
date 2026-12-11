// Capability-token access control for per-user auth (S2).
//
// The client proves LibreLinkUp ownership via `mechabetics-claim` and gets a SECRET token, which it
// sends as the `x-mechabetics-access` header on every call. Here we map that token back to its
// subject and enforce it.
//
// Two modes, chosen by the MECHABETICS_REQUIRE_TOKEN setting (set it to "true" on any server used by more
// than one household):
//   - REQUIRE_TOKEN = true:  a request without a valid token is rejected ("forbidden_subject").
//   - REQUIRE_TOKEN = false: a request without a valid token falls back to the subject it names
//     in its body (a SHA-256 of a patient id, which cannot be guessed).
// In both modes a valid token is always enforced: it must match the requested subject, so a token
// holder can only ever reach its own data.

async function sha256hex(s: string): Promise<string> {
  const b = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));
  return [...new Uint8Array(b)].map((x) => x.toString(16).padStart(2, "0")).join("");
}

/** The subject a presented capability token grants, or null if no/invalid token. */
export async function tokenSubject(req: Request, db: any): Promise<string | null> {
  const tok = req.headers.get("x-mechabetics-access");
  if (!tok || tok.length < 16) return null;
  try {
    const h = await sha256hex(tok);
    const { data } = await db.from("mechabetics_access").select("subject").eq("token_hash", h).maybeSingle();
    return (data as any)?.subject ?? null;
  } catch (_) {
    return null;
  }
}

// Tokens are rotated by `mechabetics-claim`, which deletes the previous token of the same phone. An app
// older than 5.4 does not say which phone it is, so a second install sharing its account makes the first one
// send a token that no longer resolves. With the flag at false that device keeps reading its own data
// through the subject it names; with true it would get "forbidden_subject" and empty results.
const REQUIRE_TOKEN = (globalThis as any).Deno?.env.get("MECHABETICS_REQUIRE_TOKEN") === "true";

/**
 * Resolve the subject this request may act on. Throws Error("forbidden_subject") when a token is
 * presented that does not own the requested subject (or, when REQUIRE_TOKEN is true, when no valid token is
 * presented). Otherwise returns the body subject. The caller's existing try/catch
 * turns the throw into an error response.
 */
export async function accessSubject(req: Request, db: any, bodySubject: string | null): Promise<string | null> {
  const ts = await tokenSubject(req, db);
  if (ts) {
    if (bodySubject && bodySubject !== ts) throw new Error("forbidden_subject");
    return ts;
  }
  // No valid token resolved (absent, or stale = rotated away by a peer install). Log which, then
  // fall back to the body subject or reject, depending on REQUIRE_TOKEN.
  console.log(`access: noToken hadHeader=${!!req.headers.get("x-mechabetics-access")} requireToken=${REQUIRE_TOKEN}`);
  if (REQUIRE_TOKEN) throw new Error("forbidden_subject");
  return bodySubject;
}

/**
 * The subject a token grants, with no way around it whatever the flag says: for what must never be answered on
 * the strength of a name in a body (where a child is, a model somebody pays for).
 */
export async function provenSubject(req: Request, db: any, bodySubject: string | null): Promise<string> {
  const ts = await tokenSubject(req, db);
  if (!ts || (bodySubject && bodySubject !== ts)) throw new Error("forbidden_subject");
  return ts;
}
