# Doctor Claude

**An open-source AI coaching companion for people living with type 1 diabetes.**
Reads your CGM data, remembers your history, and talks you through your day — gently, in plain language, in your own voice.

> An AI coach for living with type 1 diabetes, open to everyone.

Doctor Claude started as a personal project: a wish to give people with type 1 diabetes a calmer, smarter companion for the relentless daily work of managing glucose — a thing that watches the trend line, says something kind at 3 a.m., helps log a meal, and reminds you to check with your real doctor. It worked well enough that it felt selfish to keep it private. So here it is, open source, for the whole #WeAreNotWaiting community.

It is **not a doctor** and **not a medical device**. It coaches, visualizes, alerts, and names doses that you have to check yourself. You keep your meter and your care team in the loop. Always.

---

## ⚠️ Important medical disclaimer — please read first

**Doctor Claude is NOT a medical device. It does NOT prescribe, diagnose, or treat anything.**

- This is a **do-it-yourself, community, at-your-own-risk** project — in the same spirit as Nightscout, Loop, AndroidAPS (AAPS), and xDrip+. It is not certified, cleared, or approved by any regulatory authority (FDA, CE/MDR, ANSM, etc.).
- **Any insulin dose you see is calculated by deterministic code from your carb ratio and correction factor.** Enter the ones your doctor gave you. If you leave them empty the app estimates them, says so, and they must be checked with your care team. The line that names the dose is never written by the AI: the model is told to write no dose, and any figure above both the calculated dose and the recent doses on record is removed from its text. It does estimate the carbs of a meal you describe or photograph, and the meal dose is computed from that estimate: correct it when it is wrong.
- **Decisions about insulin, food, and treatment are yours and your medical team's.** Never act on this app alone. **Always confirm with a fingerstick / your meter and your healthcare professional.**
- Insulin is a dangerous drug. Getting it wrong can be life-threatening. If you are unsure, treat conservatively, test, and call your care team or emergency services.
- The app includes safety guardrails (see [Safety model](#safety-model)), a medical disclaimer to accept on first launch, and a reminder to check under the analyses shown on screen. These reduce risk; they do not remove it.

**If you do not accept these terms, do not use this app.**

This project is **not affiliated with, sponsored by, or endorsed by any CGM (continuous glucose monitor) manufacturer or any of their cloud services.** It talks to a generic, compatible CGM follower/share account that *you* already own and control.

---

## Features

- **Live glucose, in context.** Pulls readings from a compatible CGM follower ("share") cloud account and shows the current value, the trend arrow, and where the day is heading.
- **A conversational AI coach (persona "Claude").** Ask it "how was my night?", "why did I spike after lunch?", "what should I watch this afternoon?" — and get a calm, readable answer grounded in *your* data, not generic internet advice.
- **Day analysis & trends.** Time-in-range, the shape of your day, recurring patterns, gentle nudges.
- **Hypo / hyper alarms.** The phone rings when the glucose goes under 60 mg/dL, or over 180, unless it is already coming down, or climbing slowly with at least 0.5 u of insulin still active. Values close to the limits and fast changes are shown on screen, without sound. It can miss one: keep the alarms of your own CGM on.
- **Meal, insulin & activity logging.** Quick capture by text or voice; optionally snap a photo of a plate for a rough carb conversation.
- **Dose *suggestions*.** Computed by code from the correction factor, the carb ratio and the insulin still active, under the safety conditions below.
- **Voice-capable.** Listen hands-free. Default voice is the **free, on-device Android text-to-speech**; an optional premium voice (ElevenLabs) can be turned on if the server has a key for it.
- **Any other question.** A general assistant for homework and curiosity, open to the people listed on the server. Easy questions get a quick answer, hard ones a longer thought. It sees no health data and gives no dose.
- **Emergency numbers**, at the bottom of the settings: one tap calls (112 asks for a second tap, an Android rule).
- **Where is my child?** A phone set up as the child's shares its last place with the parent's phone, encrypted and without history. Never the other way round.
- **Bilingual:** French and Spanish.
- **Pseudonymous by design.** Your data is filed under a one-way hash, never under your name, on the Supabase project the app was built with. You can run your own.

---

## How it works

Doctor Claude is three simple stages wired together:

```
   ┌──────────────────────┐      ┌─────────────────────┐      ┌────────────────────────┐
   │  Your CGM's cloud     │      │  Local history       │      │  AI coach ("Claude")    │
   │  "follower / share"   │ ───▶ │  (on your phone)      │ ───▶ │  reads context, replies │
   │  account (you own it) │      │  SQLite               │      │  in text + voice        │
   └──────────────────────┘      └─────────────────────┘      └────────────────────────┘
            rolling                  full history kept             deterministic dose math
          ~12–24h window             because the cloud             happens HERE, not in
          of readings                only keeps a short            the language model
                                     window
```

1. **Read.** The app authenticates to a *compatible CGM follower account that you already have* and fetches recent glucose readings. (The vendor's cloud only serves a rolling window of roughly the last 12–24 hours — see why history matters below.)
2. **Remember.** Because that window is short, the app stores readings locally so it can talk about your week, not just the last few hours. It keeps them on the phone, and sends them, under a pseudonym, to the Supabase project the app was built with: that is where the coach runs.
3. **Coach.** When you open the app, log something, ask a question or have a low, the app assembles the relevant numbers, your ratios, and recent logs, and asks a low-cost large language model (DeepSeek, or another one set up on the server) to explain it back to you in warm, plain language — and reads it aloud if you want.
4. **The dose math is separate from the AI.** Any insulin-related figure is produced by **deterministic code** using your ratios, then handed to the model only so it can phrase it kindly. The model is never the one doing arithmetic on your insulin.

---

## Safety model

These guardrails are built in and intentional:

- **A correction appears only when** glucose is **> 180 mg/dL** *and* the trend is **stable or rising**. A dose for a meal can also be named in range, and is held back or reduced when the glucose is falling or would land too low.
- **Insulin-on-board (IOB) is deducted** so the app doesn't stack corrections on top of insulin already working.
- **No correction when** glucose is **falling** or when the **data is stale** (too old to trust). Food taken to treat a low gets no insulin.
- **Hypoglycemia → fast sugar.** On a low, the app suggests fast-acting carbohydrate scaled by **body weight**, not a dose of insulin.
- **All dose figures are derived from the ratios in the profile** (correction factor, insulin-to-carb ratio, target). The line that names the dose comes from code. The language model is told to write no dose, and any figure above both the calculated dose and the recent doses on record is removed from its text (figures only: a dose spelled out in words is not caught). It can estimate the carbs of a meal, and the app marks them as an estimate.
- **Medical disclaimer to accept** on first launch, and a **reminder to check** under the analyses shown on screen. A dose spoken aloud, or previewed while you type a meal, does not repeat it.

When in doubt, the app's job is to say: *test, go conservative, and ask your care team.*

---

## Privacy & your data

We try to be honest about this, because it's health data.

- **Glucose is special-category health data** under the GDPR (**Article 9**). We treat it that way.
- **The app talks to a server.** The analysis runs in edge functions, on the Supabase project the app was built with. Your readings, meals, insulin doses, activity, questions and profile are sent there and kept there. Want full control? Put your own project in `server.local.properties` (see [Build from source](#build-from-source)) and your data is stored only there. The outside services your server calls (AI, weather, food database, voice) still receive what they need to answer: they are listed in [docs/PRIVACY.md](docs/PRIVACY.md).
- **Filed under a pseudonym.** The identifier we store is a **sha256 hash, never the name on your CGM account**. (If whoever runs the server turns on the Telegram alerts, those messages do carry the first name of the CGM account.) The nickname field of the profile is optional, and so is everything you write about yourself. This is **pseudonymous, but it is still personal data**, and we say so plainly.
- **The AI provider** that answers receives what it needs to write the reply, without your name: readings, meals, doses, activity, your question, the photo when you scan a plate, and the profile (age, weight, date of diagnosis, remission, country, insulins, ratios).
- **Deletion:** there is no button in the app yet. Write to hello@nueveapp.com, or delete the rows yourself if the server is yours.
- The CGM cloud connection uses credentials *you* provide for an account *you* own.
- Full details: **[docs/PRIVACY.md](docs/PRIVACY.md)** (English) · **[docs/PRIVACY.fr.md](docs/PRIVACY.fr.md)** (Français).

---

## AI keys

The models are called by the edge functions, with keys kept in the secret store of the Supabase project (`MECHABETICS_DEEPSEEK_API_KEY` for text, `MECHABETICS_ANTHROPIC_API_KEY` or `MECHABETICS_GEMINI_API_KEY` for photos).

The profile screen also has a field for **your own Google Gemini key (BYOK)**. It is stored encrypted on the phone and travels with each request, but **the server code does not use it today**: two switches turn it off, `IGNORE_BYOK_FOR_TEXT` in [`_shared/llm.ts`](supabase/functions/_shared/llm.ts) and `IGNORE_BYOK_FOR_VISION` in [`mechabetics-scan`](supabase/functions/mechabetics-scan/index.ts). Set them to `false` on your own server if you want each user to bring a key.

---

## Project status

This is a personal project, shared as it is. There is no public service to sign up for: to use it, build the app and run the backend on your own Supabase project. The screens mention a "Hosted" mode with a premium voice (ElevenLabs); it is a setting, not something on sale.

Donations are appreciated: **https://ko-fi.com/doctorclaude**

---

## Build from source

You'll need the Android SDK and a JDK. The easiest JDK is the one **bundled with Android Studio** (Jellyfish/Koala or newer ships JDK 21).

```bash
git clone https://github.com/obelixguru/doctorclaude.git
cd doctorclaude

# Point JAVA_HOME at the JDK bundled with Android Studio
# (adjust the path to wherever Android Studio is installed on your machine)
#   macOS:   /Applications/Android Studio.app/Contents/jbr/Contents/Home
#   Linux:   ~/android-studio/jbr
#   Windows: "C:\Program Files\Android\Android Studio\jbr"
export JAVA_HOME="/path/to/Android Studio/jbr"   # PowerShell: $env:JAVA_HOME = "...\jbr"

# Build a debug APK
./gradlew assembleDebug                          # Windows: .\gradlew.bat assembleDebug

# Output APK:
#   app/build/outputs/apk/debug/DoctorClaude-debug.apk

# Install onto a connected device / emulator
adb install -r app/build/outputs/apk/debug/DoctorClaude-debug.apk
```

> **The backend.** Copy `server.example.properties` to `server.local.properties` and fill in your own Supabase project. `supabase/functions` holds the edge functions and `supabase/migrations` the changes made since version 4; the script that created the first tables is not in this repository yet, so a new server needs them written from the queries in the functions.

> Tip: `local.properties` must point `sdk.dir` at your Android SDK. Android Studio sets this for you automatically the first time you open the project.

---

## Tech stack

- **App:** Kotlin + Jetpack Compose (Android), local persistence via SQLite.
- **Backend:** Supabase (Postgres + Edge Functions for the coach/ask/scan endpoints), protected by Row-Level Security.
- **AI:** DeepSeek for text; Anthropic or Google Gemini for photos of a meal; other servers with a compatible API are optional.
- **Voice:** Android on-device Text-to-Speech (default, free) with an optional ElevenLabs voice.
- **Languages:** French and Spanish. The docs are in English.

---

## Contributing

Pull requests, issues, translations, and field reports from fellow people-who-aren't-waiting are all welcome. Please read:

- **[CONTRIBUTING.md](CONTRIBUTING.md)** — how to build, test, and submit changes, **and the one non-negotiable safety rule** (the language model must never emit a dose number; all dose math stays in deterministic code).
- **[CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)** — be kind; this is a community of patients and families.
- **[SECURITY.md](SECURITY.md)** — how to report a vulnerability privately.

## Community

Doctor Claude stands on the shoulders of the **#WeAreNotWaiting** movement. If you're new to DIY diabetes tech, go meet the giants:

- **Nightscout** — open-source CGM in the cloud / "CGM in the Cloud".
- **Loop** (iOS) and **AndroidAPS / AAPS** (Android) — open-source automated insulin delivery.
- **xDrip+** — the Swiss-army-knife CGM app.
- **r/diabetes** and **r/Type1Diabetes** on Reddit, and your local **diabetes patient associations** (e.g. Fédération Française des Diabétiques, JDRF/Breakthrough T1D, ADA, and others in your country).

These communities are the reason any of this is possible. Be generous back.

---

## Licence

**GNU Affero General Public License v3.0 (AGPL-3.0).** See **[LICENSE](LICENSE)**.

Copyright (C) 2026 Nueve (hello@nueveapp.com).

The AGPL means: you are free to use, study, share, and modify Doctor Claude — and if you run a modified version as a network service, you must offer your users the corresponding source. We chose it on purpose, to keep this project and its derivatives open for the community that inspired it.

---

## A final word

You know your body better than any app. Doctor Claude is a companion for the long, tiring marathon of type 1 — a second pair of eyes, a calm voice, a memory that doesn't sleep. It is not a replacement for your meter, your judgment, or your medical team. Keep all three close.

Take care of yourselves. 💙

*Built with love for everyone still doing the daily work. — Nueve · hello@nueveapp.com*

*Not affiliated with or endorsed by any CGM manufacturer. "Claude" is the in-app coaching persona of this project.*
