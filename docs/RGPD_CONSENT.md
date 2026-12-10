# Consent & disclaimer copy (in-app)

Two distinct gates. (1) is already implemented (first-launch medical consent in `ui/SafetyScreens.kt`). (2) is the **additional** consent to the storage of health data on the server (GDPR Art. 9 explicit consent). **It is not in the app yet.** The app sends data to the server, so it has to be shown at first launch, before anyone but the person who runs the server uses the app.

---

## 1. Recurring safety disclaimer (already shipped)

Shown under the analyses on screen. The app has it in French and Spanish; the English line is a translation.

- **FR:** « Estimation à vérifier avec ton lecteur et ton médecin — ne suis pas l'IA aveuglément. »
- **ES:** « Estimación a verificar con tu medidor y tu médico — no sigas a la IA a ciegas. »
- **EN:** "An estimate to check against your meter and your doctor — don't follow the AI blindly."

Periodic reminder (written, turned off today):
- **FR:** « Doctor Claude t'aide, mais il peut se tromper. Recoupe toujours ses conseils avec ton lecteur de glycémie et ton ressenti. Pour tout changement important de doses ou de ratios, parle-en à ton médecin. Tu gardes le dernier mot. »
- **EN:** "Doctor Claude helps, but it can be wrong. Always cross-check its advice with your meter and how you feel. For any important change to doses or ratios, talk to your doctor. You keep the final say."

---

## 2. Health-data consent (to build before any distribution)

Checkbox-gated. Nothing may be sent until the box is ticked.

### Français
**Titre :** Tes données de santé

**Corps :**
« Pour analyser ta journée, Dr Claude envoie tes données de glycémie, ton profil et tes journaux (repas, insuline, activité) à son serveur et les y garde, sous forme **pseudonyme** : un identifiant haché, **jamais le nom de ton compte**.

La glycémie est une donnée de santé sensible (RGPD, article 9). Le traitement repose sur ton **consentement explicite**, que tu peux retirer à tout moment en demandant la suppression de tes données. Détails : politique de confidentialité. »

**Case à cocher :** « J'ai lu la politique de confidentialité et je consens à l'enregistrement pseudonyme de mes données de santé. »
**Bouton :** J'ACCEPTE · **Lien :** Politique de confidentialité · **Annuler**

### English
**Title:** Your health data

**Body:**
"To read your day, Dr Claude sends your glucose data, your profile and your logs (meals, insulin, activity) to its server and keeps them there in **pseudonymous** form: a hashed id, **never the name on your account**.

Glucose is special-category health data (GDPR, Article 9). Processing is based on your **explicit consent**, which you can withdraw at any time by asking for your data to be deleted. Details: privacy policy."

**Checkbox:** "I have read the privacy policy and I consent to the pseudonymous storage of my health data."
**Button:** I AGREE · **Link:** Privacy policy · **Cancel**

### Español
**Título:** Tus datos de salud

**Cuerpo:**
"Para leer tu día, Dr Claude envía tus datos de glucosa, tu perfil y tus registros (comidas, insulina, actividad) a su servidor y los guarda allí de forma **seudónima**: un identificador con hash, **nunca el nombre de tu cuenta**.

La glucosa es un dato de salud sensible (RGPD, artículo 9). El tratamiento se basa en tu **consentimiento explícito**, que puedes retirar en cualquier momento pidiendo que se borren tus datos. Detalles: política de privacidad."

**Casilla:** "He leído la política de privacidad y consiento el registro seudónimo de mis datos de salud."
**Botón:** ACEPTO · **Enlace:** Política de privacidad · **Cancelar**

---

## "Delete my data" (to build too)

Button in Profil. Confirms, then calls a delete endpoint that removes all rows for the user's subject hash, in every `mechabetics_` table that has a `subject` column. Show a success toast: FR « Tes données ont été supprimées. » / EN "Your data has been deleted." / ES "Tus datos han sido eliminados."
