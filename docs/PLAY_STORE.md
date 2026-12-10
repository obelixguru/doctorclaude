# Play Store listing copy (draft)

The app is not on the Play Store. Before any listing it needs the consent screen of [RGPD_CONSENT.md](RGPD_CONSENT.md) and a way to delete one's data from the app.

> ⚠️ **Trademark rule — keywords to AVOID.** Do **not** use any CGM-vendor trademark in the title, short description, or keywords: **"LibreLink", "FreeStyle", "Libre", "Dexcom", "Abbott"**, etc. Removal/trademark risk, and you won't outrank the vendor anyway. Refer generically to a *"compatible CGM (continuous glucose monitor) share/follower account"*. Growth comes from community, not ASO.

## Category & rating
- **Category:** Health & Fitness (or Medical — note that Medical gets stricter review; Health & Fitness is usually appropriate for a non-prescriptive coach).
- **Content rating:** Everyone. The app may be used by a parent for a minor; no objectionable content.
- **Health disclaimer:** include the non-prescriptive / not-a-medical-device disclaimer in the description (below) and in-app (there is a disclaimer to accept on first launch, and a reminder under the analyses).
- **Ads:** none. **In-app purchases:** none today.

---

## English

**Title (≤30 chars):**
`Doctor Claude: Diabetes Coach`

**Short description (≤80 chars):**
`A calm AI coach for type 1 diabetes. Your CGM data, explained — in your voice.`

**Full description (≤4000 chars):**
```
Doctor Claude is an open-source AI coaching companion for people living with type 1 diabetes — and for the families who help them.

Built for daily life with type 1 diabetes, open to everyone.

WHAT IT DOES
• Reads glucose from a compatible CGM share/follower account you already own.
• Explains your day in plain language: time in range, the shape of your curve, what to watch next.
• Talks with you. Ask "how was my night?" or "why did I spike after lunch?" and get a calm, readable answer grounded in YOUR data.
• Hypo / hyper alarms and proactive heads-ups before things drift out of range.
• Quick logging of meals, insulin and activity — by text or voice.
• Voice-capable, with a free on-device voice by default.
• French and Spanish.

NOT A MEDICAL DEVICE
Doctor Claude does not prescribe, diagnose, or treat. It is a do-it-yourself, at-your-own-risk companion in the spirit of the #WeAreNotWaiting community (Nightscout, Loop, AndroidAPS, xDrip+). Any insulin dose is calculated by deterministic code from the ratios in your profile: enter the ones your doctor gave you. The AI does not choose the dose, but it estimates the carbs of a meal, so check them. Always confirm with your meter and your healthcare professional. Insulin is dangerous; never act on this app alone.

PRIVACY FIRST
Your data is stored under a pseudonym, never under your name. No ads, no analytics. You can ask for its deletion at any time, or run your own server: the code is open. Glucose is special-category health data and we treat it that way.

Open source (AGPL-3.0). Not affiliated with or endorsed by any CGM manufacturer.

Take care of yourselves. 💙
```

**Keywords / tags (safe):** diabetes, type 1 diabetes, T1D, CGM, glucose, coach, time in range, hypo, hyper, carb counting, open source.

---

## Français

**Titre (≤30 car.) :**
`Doctor Claude : Coach Diabète`

**Description courte (≤80 car.) :**
`Un coach IA serein pour le diabète type 1. Ta glycémie, expliquée, à ta voix.`

**Description complète (≤4000 car.) :**
```
Doctor Claude est un compagnon de coaching IA open-source pour les personnes vivant avec un diabète de type 1 — et pour les familles qui les accompagnent.

Pensé pour le quotidien avec un diabète de type 1, ouvert à tout le monde.

CE QU'IL FAIT
• Lit la glycémie depuis un compte suiveur/de partage CGM compatible que vous possédez déjà.
• Explique votre journée simplement : temps dans la cible, forme de la courbe, ce qu'il faut surveiller.
• Dialogue avec vous. Demandez « comment s'est passée ma nuit ? » et obtenez une réponse claire, fondée sur VOS données.
• Alarmes hypo / hyper et anticipations avant que ça ne dérive.
• Journal rapide des repas, de l'insuline et de l'activité — au texte ou à la voix.
• Voix intégrée, gratuite et sur l'appareil par défaut.
• Français et espagnol.

PAS UN DISPOSITIF MÉDICAL
Doctor Claude ne prescrit pas, ne diagnostique pas, ne traite pas. C'est un compagnon DIY, à vos risques, dans l'esprit de la communauté #WeAreNotWaiting. Toute dose d'insuline est calculée par du code déterministe à partir des ratios de votre profil : mettez ceux que votre médecin vous a donnés. L'IA ne choisit pas la dose, mais elle estime les glucides d'un repas : vérifiez-les. Vérifiez toujours avec votre lecteur et un professionnel de santé. L'insuline est dangereuse ; n'agissez jamais sur la seule base de l'app.

LA VIE PRIVÉE D'ABORD
Vos données sont rangées sous un pseudonyme, jamais sous votre nom. Pas de publicité, pas de mesure d'audience. Vous pouvez demander leur suppression à tout moment, ou utiliser votre propre serveur : le code est ouvert.

Open source (AGPL-3.0). Non affilié à aucun fabricant de CGM.

Prenez soin de vous. 💙
```

---

## Data safety form (Play Console) — suggested answers

The app sends health data to the server, so it must be declared:
- **Data collected:** Health & fitness info (glucose readings, meal/insulin/activity logs, profile). Photos of meals, when the user takes one. The text of the questions asked by voice or in writing. Identifiers: a **pseudonymous app-generated id** (sha256), **not** name/email tied to health data.
- **Collected, not shared** with third parties for advertising. Processed by sub-processors (hosting, AI, voice) **only to provide the service**.
- **Encryption in transit:** yes.
- **User can request deletion:** yes, by email. Play also asks for an in-app way to do it: to build before any listing.
- **Data is processed on the basis of consent.**

Provide your published **privacy-policy URL** (host `docs/PRIVACY.md`).
