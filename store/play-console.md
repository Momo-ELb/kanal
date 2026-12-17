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

## État de la Play Console (17 déc. 2026)

App « Filezz – Explorateur fichiers » créée sur le compte « Mohamed Lb » (id d'app 4972414640960487130), gratuite.

Fait :
- Contenu de l'application : politique de confidentialité, annonces (non), accès (sans restriction), identifiant
  publicitaire (non), applis gouvernementales / financières / santé (non), public cible 18+, classification
  (PEGI 3, ESRB Everyone ; « achats numériques » = oui pour les dons), sécurité des données (aucune collecte, aucun partage).
- Paramètres de la fiche : catégorie Outils, e-mail mohamed.elbejjati.dev@gmail.com.
- Fiche par défaut fr-FR + 8 traductions (en-US, nl-NL, tr-TR, ru-RU, ar, pt-BR, es-ES, it-IT) : textes de
  `store/listings/`, icône, bannière, 6 captures téléphone et 3 captures TV par langue, bannière TV ; tous les visuels
  déclarés « créés ou modifiés avec l'IA » (choix de Mohamed).
- Facteur de forme Android TV ajouté (captures importées) ; Production : 176 pays et régions.
- Release de production en brouillon « 1.0.0 (10) » avec les notes de version dans les 9 langues.

Reste à faire :
1. `bash store/cle-upload.sh` (clé d'importation, 4 secrets `KANAL_*`, build de `main`, téléchargement de `Filezz.aab`).
2. Importer `Filezz.aab` dans le brouillon de production (trop lourd pour l'extension Chrome : glisser-déposer à la main).
3. Après l'import : déclarations des autorisations sensibles (accès à tous les fichiers, visibilité des apps,
   installation de paquets, service de premier plan `specialUse` + vidéo), acceptation des règles Android TV
   (Paramètres avancés › Facteurs de forme › Android TV), produits `tip_small` / `tip_medium` / `tip_large`
   (profil de paiement déjà lié au compte ; compte bancaire « en attente de validation » le 18 déc. 2026), puis envoi pour examen depuis « Vue d'ensemble de la publication ».
