# Doctor Claude — Privacy Policy

_Last updated: 2026-12-11_

This policy explains what Doctor Claude does with your data. It is written to be honest and plain, because we are handling **health data**.

> **The short version.** Doctor Claude keeps your glucose history on your phone **and** sends it to a server, because the analysis runs there. On the server your data is filed under a **pseudonym** (an irreversible hash, never the name on your CGM account). You can have it deleted at any time, and you can build the app with a server of your own.

## Who we are (data controller)

**Nueve** — contact: **hello@nueveapp.com**.

## What is kept, and where

### On your phone
- Your recent glucose readings and their history (SQLite).
- Your CGM follower credentials and, if you typed one, your own Google Gemini key: stored **encrypted** (on a phone whose secure storage fails, the app falls back to its ordinary private storage).
- The name your CGM account gives to the person followed, to show it on screen.
- Your heart rate and steps are read from Health Connect and shown only if you allow it. They are not sent.
- Your settings, the last analysis, and your progress in the quiz and the challenge.
- Your conversation with the assistant (the question field on the home screen), and the relatives you add to the emergency window: names and numbers. Neither is kept on the server.

### On the server
The server is the Supabase project the app was built with. If you build the app yourself with your own project, your data is stored only there and the project's maintainers never see it. The services listed under *Sub-processors* still receive what they need to answer.

- A **pseudonymous subject identifier**: a sha256 hash derived from your CGM patient id. The name on your CGM account is **not stored**.
- **Glucose readings** (value + timestamp).
- **What you record**: meals (description, estimated carbs), insulin doses, physical activity, and the questions you ask by voice or in writing.
- **Your profile**, as far as you fill it in: age, weight, date of diagnosis, insulins and ratios, lab values, city and country, free notes, and a nickname if you choose one.
- **What the server works out from it**: the forecasts it made, how they turned out, and a small model fitted on your own readings.
- **The AI analysis text** and the spoken answers written for you, so you can read them again, the doses the app named, and your time-zone offset.
- A **hash of your CGM account**, and of the access token given to your phone, to check that a request comes from you. For that check the phone sends its CGM session and patient id; the server keeps neither.
- The **weekly quiz and challenge**, only if someone set one up for you: the questions, the answers, the start date, the rewards agreed, the school year, its programme and the second school language.
- For the **assistant**: how many questions were asked each day. The questions pass through the server and are not stored.
- **Where a child's phone is**, only on a phone set up as the child's, and only after someone allowed it there: one line with the last place, overwritten each time, with no history. The phone encrypts it, precision and battery included, with a key the server does not keep. A phone set up as a parent's never sends its place. Stop it at any time by removing the location permission.

If you typed your own Gemini key, it travels with each request. It is **never stored** on the server, and the server code does not use it today.

### Alerts sent by the server
A server can be set up to watch a CGM follower account and send alerts to a Telegram chat. This is off unless whoever runs the server sets it up. Those messages contain the first name given by the CGM account, the glucose value, a chart of the last 24 hours, and warnings about the next hour or an expired sensor.

**Lawful basis (GDPR):** Glucose is special-category health data under **Article 9**. The basis is your **explicit consent — Article 9(2)(a)**. The app does not have a screen to record that consent yet, so whoever runs a server for other people has to collect it first. You can withdraw it at any time by no longer using the app and asking for your data to be deleted.

**Purpose:** to provide history beyond the CGM cloud's short rolling window, use on more than one device, and the coaching features you asked for. We do **not** use your data for advertising, profiling unrelated to the service, or training third-party models.

**Retention:** kept until you ask for its deletion. It is then removed promptly, and backups are rotated on a short cycle.

**Your rights:** access, rectification, erasure, restriction, portability, and objection. To exercise any right, email **hello@nueveapp.com**; there is no button for it in the app yet. You also have the right to lodge a complaint with your data-protection supervisory authority (e.g. the CNIL in France).

**Sub-processors:**
- **Supabase** — database + edge-function hosting for the pseudonymous data.
- **The AI providers** — DeepSeek for text, Anthropic or Google Gemini for the photo of a meal, or another model the server is set up with. They receive what is needed to write a reply, without your name: readings, meals, doses, activity, your question, the photo, and from the profile your age, weight, date of diagnosis, remission, country, insulins and ratios; also your recent exchanges with the app and the outdoor temperature. For the quiz: the school year, its programme, the second school language and how the last questions went.
- **OpenAI** (through ChatGPT), then Anthropic or DeepSeek if it does not answer — for the assistant: your question and the last messages of that conversation, without your name and without any of your health data, unless you write them yourself.
- **OpenStreetMap** — only when a parent opens the map: receives the area shown on screen and the address of that phone on the Internet, to send the map pictures.
- **Open-Meteo** (weather) — receives the city you typed, if you typed one.
- **Open Food Facts** — receives the words you typed for a meal, or its barcode, and your country, to look up its carbs.
- **Telegram** — only if the alerts above are turned on.
- **The speech recognition of your phone** (often Google's) — hears what you dictate and turns it into text. The app sends the text, never the sound.
- **The voice provider** (ElevenLabs) — receives the text to synthesise, only when premium voice is enabled. The free voice is the one of your phone.

We use **no advertising or analytics SDKs** that profile you.

## Children

Doctor Claude may be used **by or for a minor** (for example, a parent following a child with type 1 diabetes). In that case the parent/guardian is responsible for the account and provides consent. We keep the data under a pseudonym and never store the name on the child's CGM account on the server. If you believe data about a child has been collected without proper consent, contact us and we will delete it.

## Security

Pseudonymisation (sha256), encryption in transit (HTTPS), Row-Level Security on the database, encrypted on-device storage for keys. No system is perfectly secure; see [SECURITY.md](../SECURITY.md) to report an issue.

## The CGM connection

Doctor Claude reads from a **compatible CGM follower/share account that you already own and control**, using credentials you provide. We are **not affiliated with, sponsored by, or endorsed by any CGM manufacturer.** Your use of that account is subject to that vendor's own terms.

## Changes

We may update this policy; the date at the top says when. Continued use of the app after a change means you accept the updated policy.

## Contact

**hello@nueveapp.com**
