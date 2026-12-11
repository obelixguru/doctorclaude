# Doctor Claude — Politique de confidentialité

_Dernière mise à jour : 2026-12-11_

Cette politique explique ce que Doctor Claude fait de vos données. Elle est écrite de façon honnête et simple, car il s'agit de **données de santé**.

> **En résumé.** Doctor Claude garde votre historique de glycémie sur votre téléphone **et** l'envoie à un serveur, car c'est là que l'analyse est faite. Sur le serveur, vos données sont rangées sous un **pseudonyme** (un hachage irréversible, jamais le nom de votre compte CGM). Vous pouvez les faire supprimer à tout moment, et vous pouvez compiler l'application avec votre propre serveur.

## Qui sommes-nous (responsable de traitement)

**Nueve** — contact : **hello@nueveapp.com**.

## Ce qui est gardé, et où

### Sur votre téléphone
- Vos mesures récentes et leur historique (SQLite).
- Vos identifiants de compte suiveur CGM et, si vous en avez saisi une, votre propre clé Google Gemini : stockés **chiffrés** (sur un téléphone dont le stockage sécurisé échoue, l'app se rabat sur son stockage privé ordinaire).
- Le nom que votre compte CGM donne à la personne suivie, pour l'afficher à l'écran.
- Votre fréquence cardiaque et vos pas sont lus dans Health Connect et affichés seulement si vous l'acceptez. Ils ne sont pas envoyés.
- Vos réglages, la dernière analyse, et votre progression dans le quiz et le défi.
- Votre conversation avec l'assistant (le champ de question sur l'accueil), et les proches ajoutés dans la fenêtre Urgences : noms et numéros. Rien de cela n'est gardé sur le serveur.

### Sur le serveur
Le serveur est le projet Supabase avec lequel l'application a été compilée. Si vous la compilez avec votre propre projet, vos données ne sont gardées que là, et les mainteneurs du projet ne les voient jamais. Les services de la liste *Sous-traitants* reçoivent quand même ce qu'il leur faut pour répondre.

- Un **identifiant pseudonyme** : un hachage sha256 dérivé de l'identifiant patient de votre CGM. Le nom de votre compte CGM n'est **pas stocké**.
- Les **mesures de glycémie** (valeur + horodatage).
- **Ce que vous notez** : repas (description, glucides estimés), doses d'insuline, activité physique, et les questions posées à la voix ou par écrit.
- **Votre profil**, selon ce que vous remplissez : âge, poids, date du diagnostic, insulines et ratios, résultats de laboratoire, ville et pays, notes libres, et un surnom si vous en choisissez un.
- **Ce que le serveur en tire** : les prévisions faites, ce qu'elles ont donné, et un petit modèle réglé sur vos propres mesures.
- Le **texte des analyses IA** et des réponses vocales écrites pour vous, pour pouvoir les relire, les doses que l'app a nommées, et votre décalage horaire.
- Un **hachage de votre compte CGM**, et du jeton d'accès donné à votre téléphone, pour vérifier qu'une demande vient bien de vous. Pour cette vérification, le téléphone envoie sa session CGM et son identifiant patient ; le serveur ne garde ni l'une ni l'autre.
- Le **quiz et le défi de la semaine**, seulement si quelqu'un les a mis en place pour vous : les questions, les réponses, la date de début, les récompenses convenues, l'année scolaire, son programme et la deuxième langue de l'école.
- Pour l'**assistant** : le nombre de questions posées chaque jour. Les questions passent par le serveur et n'y sont pas gardées.
- **Où est le téléphone d'un enfant**, seulement sur un téléphone réglé comme celui de l'enfant, et seulement après que quelqu'un l'a autorisé dessus : une ligne avec la dernière position, remplacée à chaque fois, sans historique. Le téléphone la chiffre, précision et batterie comprises, avec une clé que le serveur ne garde pas. Un téléphone réglé comme celui d'un parent n'envoie jamais sa position. Pour arrêter, retirez l'autorisation de localisation, à tout moment.

Si vous avez saisi votre propre clé Gemini, elle accompagne chaque demande. Elle n'est **jamais stockée** sur le serveur, et le code du serveur ne s'en sert pas aujourd'hui.

### Les alertes envoyées par le serveur
Un serveur peut être réglé pour surveiller un compte suiveur CGM et envoyer des alertes dans une conversation Telegram. C'est éteint tant que la personne qui gère le serveur ne l'a pas mis en place. Ces messages contiennent le prénom donné par le compte CGM, la glycémie, un graphique des dernières 24 heures, et des avertissements sur l'heure qui vient ou un capteur expiré.

**Base légale (RGPD) :** la glycémie est une donnée de santé sensible au sens de l'**article 9**. La base est votre **consentement explicite — article 9(2)(a)**. L'app n'a pas encore d'écran pour l'enregistrer : qui fait tourner un serveur pour d'autres personnes doit donc le recueillir avant. Vous pouvez le retirer à tout moment en cessant d'utiliser l'application et en demandant la suppression de vos données.

**Finalité :** fournir un historique au-delà de la courte fenêtre du cloud CGM, l'utilisation sur plusieurs appareils, et les fonctions de coaching que vous avez demandées. Nous n'utilisons **pas** vos données à des fins publicitaires, de profilage étranger au service, ou d'entraînement de modèles tiers.

**Conservation :** gardées jusqu'à ce que vous demandiez leur suppression. Elles sont alors retirées rapidement, et les sauvegardes sont renouvelées sur un cycle court.

**Vos droits :** accès, rectification, effacement, limitation, portabilité et opposition. Pour exercer un droit, écrivez à **hello@nueveapp.com** ; il n'y a pas encore de bouton pour cela dans l'application. Vous avez aussi le droit d'introduire une réclamation auprès de votre autorité de contrôle (par ex. la CNIL en France).

**Sous-traitants :**
- **Supabase** — base de données + hébergement des edge functions pour les données pseudonymes.
- **Les fournisseurs d'IA** — DeepSeek pour le texte, Anthropic ou Google Gemini pour la photo d'un repas, ou un autre modèle réglé sur le serveur. Ils reçoivent ce qu'il faut pour écrire une réponse, sans votre nom : mesures, repas, doses, activité, votre question, la photo, et dans le profil l'âge, le poids, la date du diagnostic, la rémission, le pays, les insulines et les ratios ; aussi vos derniers échanges avec l'app et la température dehors. Pour le quiz : l'année scolaire, son programme, la deuxième langue de l'école et la réussite aux dernières questions.
- **OpenAI** (par ChatGPT), puis Anthropic ou DeepSeek s'il ne répond pas — pour l'assistant : votre question et les derniers messages de cette conversation, sans votre nom et sans aucune de vos données de santé, sauf si vous les écrivez vous-même.
- **OpenStreetMap** — seulement quand un parent ouvre la carte : reçoit la zone affichée et l'adresse Internet de ce téléphone, pour envoyer les images de la carte.
- **Open-Meteo** (météo) — reçoit la ville que vous avez saisie, si vous en avez saisi une.
- **Open Food Facts** — reçoit les mots que vous avez écrits pour un repas, ou son code-barres, et votre pays, pour en chercher les glucides.
- **Telegram** — seulement si les alertes ci-dessus sont activées.
- **La reconnaissance vocale de votre téléphone** (souvent celle de Google) — entend ce que vous dictez et le transforme en texte. L'app envoie le texte, jamais le son.
- **Le fournisseur de voix** (ElevenLabs) — reçoit le texte à synthétiser, uniquement si la voix premium est activée. La voix gratuite est celle de votre téléphone.

Nous n'utilisons **aucun SDK publicitaire ou d'analyse** qui vous profilerait.

## Enfants

Doctor Claude peut être utilisé **par ou pour un mineur** (par exemple un parent suivant un enfant diabétique de type 1). Dans ce cas, le parent/tuteur est responsable du compte et fournit le consentement. Nous rangeons les données sous un pseudonyme et ne stockons jamais sur le serveur le nom du compte CGM de l'enfant. Si vous pensez que des données concernant un enfant ont été collectées sans consentement valable, contactez-nous et nous les supprimerons.

## Sécurité

Pseudonymisation (sha256), chiffrement en transit (HTTPS), Row-Level Security sur la base, stockage chiffré sur l'appareil pour les clés. Aucun système n'est parfaitement sûr ; voir [SECURITY.md](../SECURITY.md) pour signaler un problème.

## La connexion CGM

Doctor Claude lit depuis un **compte suiveur / de partage CGM compatible que vous possédez et contrôlez déjà**, avec des identifiants que vous fournissez. Nous ne sommes **ni affiliés, ni sponsorisés, ni approuvés par un fabricant de CGM.** Votre usage de ce compte est soumis aux conditions de ce fournisseur.

## Modifications

Nous pouvons mettre à jour cette politique ; la date en haut dit quand. Continuer à utiliser l'application après une modification vaut acceptation.

## Contact

**hello@nueveapp.com**
