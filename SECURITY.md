# Security Policy

## Reporting a vulnerability

Please report security issues **privately** to **hello@nueveapp.com**. Do not open a public GitHub issue for a vulnerability.

Include, where possible:
- a description of the issue and its impact,
- steps to reproduce,
- affected version / commit,
- any suggested remediation.

We aim to acknowledge reports within a few days and to coordinate a fix and disclosure timeline with you. Please give us reasonable time to address the issue before any public disclosure. We're a small community project — thank you for your patience and for helping keep patients safe.

## Scope

In scope:
- The Android app (`com.drclaude`).
- The Supabase Edge Functions (`supabase/functions/mechabetics-*`) and the dose-safety guard.
- Authentication / data-isolation issues (one user's data leaking to another).
- Anything that could cause the app to surface an unsafe insulin/dose recommendation.

Especially valued: any path by which the **language model could cause a dose above the calculated one, and above any dose on record, to be shown**, or by which a **guard invariant** (no correction when falling, stale or in range; no insulin on food that treats a low; active insulin always deducted; a low answered with sugar, unless it is 54 or above and sugar was just taken or it is already climbing) could be bypassed. These are safety-critical.

## Keys & secrets model

- **No private keys ship in the app.** The only key embedded in a build is the Supabase **anon** key read from your own `server.local.properties`, which is public by design and protected by Row-Level Security + edge-function logic.
- **BYOK:** a user's own Google Gemini key is stored **encrypted on their device** (`EncryptedSharedPreferences`; on a phone whose secure storage fails, the app falls back to its ordinary private storage) and sent only to the project's edge functions. It is never persisted server-side. (The server code ignores it today, see the README.)
- **Server secrets** (LLM keys, voice keys, follower credentials, service-role key) live only in the Supabase project's secret store and are never exposed to clients.
- **Health data** is sent to the Supabase project the app was built with, under a sha256 subject id and never under the name on the CGM account. The optional Telegram alerts are the exception: they carry the first name of the CGM account.
- **Access tokens:** on a server used by more than one household, set `MECHABETICS_REQUIRE_TOKEN` to `true`, so that a request without a valid token is refused.

## Good practice for users

- Use a CGM follower/share account **you own**, with a password you don't reuse elsewhere.
- Build the app with **your own Supabase project** if you want your data to stay with you.
- Keep your meter and your care team in the loop — the app is a companion, not a medical device.
