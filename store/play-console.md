# Filezz — mise en production sur Google Play

Compte développeur « Mohamed Lb » (le même qu'Albumo). Package `be.elbejjati.filezz.app`.

## 1. Clé d'importation (à faire une seule fois, par Mohamed)

Le plus simple : `bash store/cle-upload.sh` sur son ordinateur (keytool + GitHub CLI connecté). Il crée la clé avec le
mot de passe tapé, enregistre les 4 secrets, relance le build de `main` et télécharge `Filezz.aab`. À la main :

```sh
keytool -genkeypair -v -storetype PKCS12 -keystore filezz-upload.p12 -alias upload \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Mohamed Lb, C=BE"
base64 -w0 filezz-upload.p12 > filezz-upload.b64
```

Puis, dans GitHub › Momo-ELb/kanal › Settings › Secrets and variables › Actions, créer :
`KANAL_KEYSTORE_B64` (contenu de `filezz-upload.b64`), `KANAL_STORE_PASSWORD`, `KANAL_KEY_ALIAS` (= `upload`),
`KANAL_KEY_PASSWORD`. Garder `filezz-upload.p12` et ses mots de passe hors du dépôt (gestionnaire de mots de passe).
Le prochain push sur `main` produit `Filezz.aab` signé (dans la Release GitHub) : c'est lui qu'on envoie dans la Play Console
(« Signature des applications par Google Play » activée par défaut).

## 2. Fiche du Store (9 langues)

Textes prêts dans `store/listings/<langue>/` : `title.txt` (≤ 30), `short_description.txt` (≤ 80),
`full_description.txt` (≤ 4000). Langue par défaut : fr-FR ; traductions : en-US, nl-NL, tr-TR, ru-RU, ar, pt-BR,
es-ES, it-IT. Catégorie : Outils. Adresse e-mail : mohamed.elbejjati.dev@gmail.com.

Visuels (archive `Filezz-Google-Play-1.0.zip`, à refaire avec le workflow « Captures Google Play ») : icône 512 × 512, bannière 1024 × 500 par langue, 6 captures téléphone 1080 × 1920 par
langue, 3 captures TV 1920 × 1080 par langue, bannière TV 1280 × 720.

Politique de confidentialité (page publique, 9 langues) : https://claude.ai/artifact/QnxWt4vtfvxo9NhtzqdpW2

## 3. Contenu de l'application

- **Accès aux applications** : tout est accessible sans compte.
- **Annonces** : non.
- **Classification du contenu** : utilitaire, aucun contenu sensible → PEGI 3 / Tout public.
- **Public cible** : 18 ans et plus (pas destinée aux enfants).
- **Appli d'actualités / santé / finance** : non.

### Sécurité des données
- Collecte de données : **Non** (aucune donnée n'est envoyée au développeur ni à des tiers).
- Partage de données : **Non**.
- Les échanges avec les serveurs de l'utilisateur (FTP, SFTP, SMB, WebDAV, appareils appairés) et la réception
  Quick Share se font entre ses appareils, à sa demande : ce n'est pas une collecte au sens de Google Play.
- Les dons passent par Google Play Billing : pas de données de paiement traitées par l'app.

### Autorisations à déclarer
- **Accès à tous les fichiers** (`MANAGE_EXTERNAL_STORAGE`) — usage : *Gestionnaire de fichiers*.
  Justification : « Filezz est un explorateur de fichiers : il parcourt, copie, déplace, renomme, compresse et supprime
  les fichiers de tout le stockage choisi par l'utilisateur, et les partage sur son réseau local (FTP, SFTP, SMB). »
- **Visibilité de toutes les apps** (`QUERY_ALL_PACKAGES`) — usage : *Gestionnaire de fichiers*.
  Justification : « Le gestionnaire d'apps de Filezz liste les apps installées pour extraire et partager leur APK,
  et le nettoyage repère les fichiers APK déjà installés. »
- **Installation de paquets** (`REQUEST_INSTALL_PACKAGES`) — usage : *Gestion et transfert de fichiers*.
  Justification : « Ouvrir un fichier APK trouvé dans l'explorateur ou reçu par Wi-Fi ; Android demande toujours
  la confirmation de l'utilisateur. »
- **Service de premier plan** `specialUse` (`FOREGROUND_SERVICE_SPECIAL_USE`) — type : serveur de fichiers local.
  Description : « Quand l'utilisateur appuie sur Démarrer le serveur, Filezz garde un serveur FTP/SFTP/HTTP actif
  sur le Wi-Fi local pour que son PC ou sa TV accède aux fichiers. Une notification permanente indique le serveur
  et permet de l'arrêter. Le service ne démarre jamais seul. » Prévoir une courte vidéo (écran Transfert →
  Démarrer le serveur → notification → Arrêter).

## 4. Produits intégrés (Monétiser › Produits intégrés)

Une fois le profil de paiement Google prêt (le même que pour Albumo) : créer trois produits **consommables**,
sans lien avec un contenu :

| ID | Nom | Prix |
|---|---|---|
| `tip_small` | Un café | 0,99 € |
| `tip_medium` | Un déjeuner | 2,99 € |
| `tip_large` | Un grand merci | 4,99 € |

L'app lit les prix depuis Google Play : aucune nouvelle version n'est nécessaire.

## 5. Android TV

Dans Configuration avancée › Facteurs de forme, ajouter **Android TV** : bannière 1280 × 720, captures TV,
et accepter les exigences de qualité TV (navigation au D-pad, pas d'écran tactile requis : déjà fait).

## 6. Version

`versionCode` 10 / `versionName` 1.0.0. Test interne d'abord (piste « Test interne »), puis production.

## État de la Play Console (18 déc. 2026)

App « Filezz – Explorateur fichiers » créée sur le compte « Mohamed Lb » (id d'app 4972414640960487130), gratuite.

Fait :
- Contenu de l'application : politique de confidentialité, annonces (non), accès (sans restriction), identifiant
  publicitaire (non), applis gouvernementales / financières / santé (non), public cible 18+, classification
  (PEGI 3, ESRB Everyone ; « achats numériques » = oui pour les dons), sécurité des données (aucune collecte, aucun partage).
- Paramètres de la fiche : catégorie Outils, e-mail mohamed.elbejjati.dev@gmail.com.
- Fiche par défaut fr-FR + 8 traductions (en-US, nl-NL, tr-TR, ru-RU, ar, pt-BR, es-ES, it-IT) : textes de
  `store/listings/`, icône, bannière, 6 captures téléphone et 3 captures TV par langue, bannière TV ; tous les visuels
  déclarés « créés ou modifiés avec l'IA » (choix de Mohamed).
- Android TV : facteur de forme ajouté, captures importées, distribution activée (même canal que le mobile).
- Production : 176 pays et régions ; brouillon « 1.0.0 » avec les notes de version dans les 9 langues.
- Clé d'importation créée hors dépôt (`filezz-upload.p12`, alias `upload`, mot de passe aléatoire), remise à Mohamed.
  L'App Bundle vient de `play-bundle.yml` puis est re-signé avec `jarsigner` (voir « Re-signer un App Bundle »).
- Profil de paiement déjà lié au compte (compte bancaire « en attente de validation » le 18 déc. 2026).
- Déclaration « Accès à tous les fichiers » enregistrée (gestionnaire de fichiers, sans vidéo).
- Google Play exige `targetSdk 36` : passage à API 36 en 1.0.0 (11) ; le bundle 10 (API 35) reste inutilisé.

- 18 déc. 2026 : bundle 1.0.0 (11) (API 36) dans la release de production (le 10 retiré), déclarations
  QUERY_ALL_PACKAGES, REQUEST_INSTALL_PACKAGES et service de premier plan avec les vidéos de la pré-release
  `play-videos-3`, produits `tip_small` (0,99 €), `tip_medium` (2,99 €), `tip_large` (4,99 €) actifs (option d'achat
  « don » ; prix de base hors TVA 0,82 / 2,48 / 4,16 € pour 0,99 / 2,99 / 4,99 € TTC dans la zone euro, 0,10 € de moins
  au Luxembourg), 12 modifications envoyées pour examen (publication gérée désactivée : en ligne dès l'accord).

Reste à faire : attendre l'examen de Google ; ensuite, mettre les secrets `KANAL_*` (clé `filezz-upload.p12`) pour que
`build.yml` signe lui-même les prochaines versions, et envoyer le fichier de mapping R8 (avertissement de désobscurcissement).

## Mise à jour 1.0.1 (12) — 19 déc. 2026

Version de maintenance (AGP 9.5.3, Compose 2026.12, compileSdk 37.2, bibliothèques à jour, tests de sécurité en CI),
aucun changement fonctionnel. Notes de version dans les 9 langues : `store/listings/<langue>/changelogs/12.txt`
(≤ 500 caractères ; le nom du fichier est le `versionCode`).

Décision de Mohamed (19/12) : les mises à jour se déposent dans la Play Console **avec l'extension Chrome de Claude**
sur son ordinateur (pas de compte de service). Ce qu'il faut avoir sous la main :
1. Le bundle signé avec la clé d'importation. Sans les secrets `KANAL_*`, prendre `Filezz-debugsigned.aab` et
   `Filezz-mapping.txt` dans la pré-release `aab-N` la plus récente (workflow « App Bundle Google Play (à signer) »)
   et re-signer le bundle avec `filezz-upload.p12` (commandes ci-dessous). Avec les secrets (`bash store/cle-upload.sh`
   une fois), `Filezz.aab` signé et `Filezz-mapping.txt` sont directement dans la Release de `main`.
2. Play Console › Production › Créer une version : déposer le bundle (12), « Fichier de désobscurcissement » ›
   `Filezz-mapping.txt`, coller les notes de version des 9 langues, Enregistrer › Vérifier › Lancer le déploiement.
3. Si la 1.0.0 (11) est encore « en cours d'examen », attendre son accord (une nouvelle version relance l'examen).
   Déclarations et fiche inchangées.

## Re-signer un App Bundle avec la clé d'importation

```sh
cp Filezz-debugsigned.aab Filezz.aab
zip -d Filezz.aab 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/MANIFEST.MF'
jarsigner -keystore filezz-upload.p12 -storetype PKCS12 -sigalg SHA256withRSA -digestalg SHA-256 Filezz.aab upload
jarsigner -verify Filezz.aab
```

Une fois les secrets `KANAL_*` en place (`bash store/cle-upload.sh`, ou à la main), `build.yml` produit directement
`Filezz.aab` signé dans la Release de `main`.

## État au 19 déc. 2026 (soir)

1.0.1 (12) envoyée pour examen le 19/12/2026 (bundle de `aab-3` re-signé avec `filezz-upload.p12`, notes de version des
9 langues ; le mapping R8 est déjà dans le bundle, la Console n'en demande pas d'autre). L'examen de la 1.0.0 (11) a été
relancé avec elle (choix de Mohamed). Les secrets `KANAL_*` se créent avec `secrets-github.sh` (fourni dans la conversation)
ou `bash store/cle-upload.sh` ; ensuite `Filezz.aab` signé sort directement de `build.yml`.

Bundle plus gros que la limite de l'extension Chrome (3,8 Mo) : le pousser sur une branche technique (`play-upload`,
`[skip ci]`), puis dans la page de la Console le récupérer par `fetch()` sur raw.githubusercontent.com et le poser sur le
champ fichier `.aab` avec un `DataTransfer` (la CSP de la Console autorise raw.githubusercontent.com, pas les Releases).

## Mise à jour 1.0.2 (13) — 22 déc. 2026

Sécurité, stockage et accessibilité (#7), plus trois bugs vus en refaisant les captures (#10) : connexion SMB en turc, adresses
en arabe, adresse de la page web coupée. Notes de version `changelogs/13.txt`.

- Les secrets `KANAL_*` sont en place : `Filezz.aab` signé sort de `build.yml` dans la Release de `main` (certificat
  `E8:74:A3:04…8E:13:4D`, celui que Google attend). Plus besoin de `play-bundle.yml` ni de `jarsigner`. Les APK des Releases
  sont signés avec cette clé : ils ne s'installent pas par-dessus ceux d'avant la v1.0.2-build102.
- Fiche : nouvelle bannière, 8 affiches téléphone et 4 affiches TV dans chacune des 9 langues (`store/art/`, fichiers sur la
  branche `play-upload`). Nouvelles images non signalées comme créées avec l'IA (choix de Mohamed).
- La 1.0.1 (12) n'avait pas encore été approuvée : l'envoi de la 1.0.2 relance l'examen (choix de Mohamed).

Envoi des images dans la Console : le champ du panneau « Bibliothèque de composants » n'accepte qu'un fichier à la fois et
l'ajoute à l'emplacement ouvert ; retirer d'abord les anciennes. « Enregistrer comme brouillon », puis « Langue suivante ».

## Mise à jour 1.0.4 (15) — 28 déc. 2026, pas encore envoyée

La fiche publique est en 1.0.2 (13). La 1.0.3 (14) n'est jamais partie sur Google Play : les notes `changelogs/15.txt`
annoncent aussi ses deux corrections TV (icône d'actualisation, clavier).
