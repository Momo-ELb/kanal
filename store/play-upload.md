# Envoyer Filezz sur Google Play depuis GitHub

Le workflow **Envoi sur Google Play** (`.github/workflows/play-upload.yml`, lancé à la main dans l'onglet Actions)
prend le bundle `Filezz.aab` et son mapping R8 `Filezz-mapping.txt` d'une release GitHub (celles que
`Build APK` publie à chaque push sur `main` ; `Filezz.aab` n'y est que si les secrets `KANAL_*` de la clé d'importation
existent : `bash store/cle-upload.sh` une fois, voir `store/play-console.md`) et les dépose dans la Play Console avec
`fastlane supply` : piste choisie (internal ou production), notes de version
`store/listings/<langue>/changelogs/<versionCode>.txt` et, si demandé, la fiche (titre, descriptions)
de chaque dossier de langue. Les images et captures ne sont jamais touchées.

## Mise en place (une fois, ~10 minutes, par Mohamed)

1. **Google Cloud** : https://console.cloud.google.com › créer un projet (ex. « Play publishing ») ›
   APIs & Services › *Enable APIs* › activer **Google Play Android Developer API**.
2. **Compte de service** : IAM & Admin › Service accounts › *Create service account* (ex. `play-publisher`),
   sans rôle. Puis dans ce compte : Keys › *Add key* › *Create new key* › **JSON**. Garder le fichier téléchargé
   hors de tout dépôt.
3. **Play Console** : https://play.google.com/console › Utilisateurs et autorisations › *Inviter de nouveaux
   utilisateurs* › l'adresse e-mail du compte de service (`play-publisher@….iam.gserviceaccount.com`) ›
   autorisations sur l'app Filezz (ou sur tout le compte, pour servir aussi à Albumo, Lumen et Doğru Şık) :
   **Publier des versions en production**, **Gérer les versions de test**, **Modifier la fiche Play Store**.
   Envoyer l'invitation (elle est active tout de suite pour un compte de service).
4. **GitHub** : Momo-ELb/kanal › Settings › Secrets and variables › Actions › *New repository secret* ›
   nom `PLAY_SERVICE_ACCOUNT_JSON`, valeur = tout le contenu du fichier JSON.
   Le même secret est à créer dans chaque dépôt qui publie (albumo, lumen-launcher, cevabi).

## Envoyer une version

1. Vérifier que `Build APK` est vert sur `main` et que la release GitHub contient `Filezz.aab` et
   `Filezz-mapping.txt` (sinon : secrets `KANAL_*` manquants).
2. Écrire les notes de version dans `store/listings/*/changelogs/<versionCode>.txt` (9 langues : fr-FR, en-US, nl-NL, tr-TR, ru-RU, ar,
   pt-BR, es-ES, it-IT ; 500 caractères maximum) avant le build, ou les pousser avec `[skip ci]`.
3. Actions › **Envoi sur Google Play** › *Run workflow* : release (vide = la dernière), piste, statut
   (`completed` = publiée dès que Google a terminé son examen ; `draft` = à publier depuis la Console),
   fiche oui/non, `validate_only` pour un essai à blanc.
4. Dans la Play Console, la version apparaît dans la piste choisie, « En cours d'examen » ; elle passe en
   ligne seule (la publication gérée est désactivée).

Un bundle déjà envoyé (même `versionCode`) est refusé par Google : il faut alors incrémenter `versionCode`
dans `app/build.gradle.kts` et pousser sur `main`.
