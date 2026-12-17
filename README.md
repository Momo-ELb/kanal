# Filezz – Explorateur de fichiers

Explorateur de fichiers Android moderne, avec un serveur **FTP** et **SFTP** intégré pour transférer
des fichiers entre le téléphone et le PC sur le Wi-Fi local (FileZilla, WinSCP, explorateur Windows).

Depuis la 0.2 : analyse du stockage, doublons, nettoyage, archives (ZIP, 7z, TAR.GZ, RAR 4, mot de passe)
et partages **SMB** du réseau local (PC Windows, Mac, NAS).
Depuis la 0.3 : corbeille (30 jours), renommage en masse, favoris sur l'accueil, visionneuses intégrées
(photos, texte avec éditeur, PDF, audio et vidéo) et gestionnaire d'apps (extraire un APK).
Depuis la 0.4 : onglets et double volet avec glisser-déposer, connexions **FTP / SFTP / WebDAV** (NAS, VPS, Nextcloud),
page web d'envoi avec QR code (n'importe quel navigateur) et version **Android TV**.
Depuis la 0.5 : **connexion directe téléphone ↔ TV** (Filezz Link) : appairage par code, envoi vers la TV,
parcourir la TV depuis le téléphone, télécommande.
Depuis la 0.6 : **recevoir par Quick Share** : la TV apparaît dans le partage des téléphones Android.
Depuis la 0.8 : l'app s'appelle **Filezz** (anciennement Kanal) : c'est une nouvelle app (`be.elbejjati.filezz.app`),
à installer à côté de Kanal puis désinstaller Kanal ; la corbeille et le coffre sont repris automatiquement.
Depuis la 0.7 : **coffre chiffré** (mot de passe ou empreinte) et **sauvegarde automatique** des photos vers un NAS,
un PC ou un autre appareil Filezz, dès qu'il répond.
Depuis la 1.0 : **9 langues** (français, anglais, néerlandais, turc, russe, arabe, portugais du Brésil, espagnol,
italien ; Réglages › Langue), page **Soutenir Filezz** (dons facultatifs par Google Play) et préparation de la fiche
Google Play (`store/` : textes en 9 langues, déclarations, captures).

- Écrans de référence (Claude Design) : https://claude.ai/artifact/2qgURnK5tN55mEA7AxCvxG
- Feuille de route des phases 2 et 3 : `CLAUDE.md`
- Politique de confidentialité : https://claude.ai/artifact/QnxWt4vtfvxo9NhtzqdpW2
- Mise en production Google Play : `store/play-console.md`

## Installer l'APK

Chaque push sur `main` compile l'app avec GitHub Actions et publie l'APK dans les Releases :

- `Filezz.apk` : version optimisée (R8), à installer en priorité ;
- `Filezz-debug.apk` : sans optimisation, utile si la version optimisée pose problème.

Les deux sont signées avec la même clé : une nouvelle version s'installe par-dessus l'ancienne.

## Se connecter depuis FileZilla

1. Dans Filezz, onglet **Transfert**, appuie sur **Démarrer le serveur**.
2. Dans FileZilla : **Fichier › Gestionnaire de sites › Nouveau site**.
3. Protocole **SFTP** (recommandé) ou **FTP**, hôte = l'adresse affichée (ex. `192.168.1.42`),
   port `2222` pour SFTP ou `2121` pour FTP, identifiant `filezz` et le mot de passe affiché.
4. En FTP, laisse le mode de transfert sur **Passif** (ports 50000 à 50040).

Le PC et le téléphone doivent être sur le même réseau Wi-Fi (ou le PC connecté au point d'accès du téléphone).

## Envoyer depuis un navigateur (page web + QR code)

Avec le serveur démarré, la carte **Page web** de l'onglet Transfert affiche un QR code et une adresse
(ex. `192.168.1.42:8080/?k=7Q4M2X`). Scanne-le avec un autre téléphone ou ouvre l'adresse sur le PC :
la page liste le dossier partagé, permet de télécharger (un fichier ou un dossier en ZIP) et d'envoyer des fichiers
par glisser-déposer. La clé de six caractères change à chaque démarrage ; sans elle, rien n'est accessible.

## Connexions : SMB, FTP, SFTP, WebDAV

1. Accueil › **Connexions** : Filezz cherche aussi les appareils qui partagent des dossiers (SMB) sur le Wi-Fi.
2. **Ajouter une connexion**, choisis le type (SMB, FTP, SFTP ou WebDAV), l'adresse, l'utilisateur, le mot de passe
   et, si besoin, le dossier de départ. **Tester**, puis **Enregistrer**.
   - SFTP : la clé du serveur est retenue à la première connexion ; si elle change, Filezz refuse de se connecter.
   - Nextcloud : adresse `https://ton-cloud/remote.php/dav/files/ton-identifiant`, avec un mot de passe d'application.
3. Touche la connexion pour la parcourir. Copier, puis **Coller ici** : les fichiers passent dans les deux sens,
   et même d'un serveur à un autre.

## Onglets et double volet

Menu **⋮ › Nouvel onglet** pour garder plusieurs dossiers ouverts. Sur tablette, en paysage et sur TV,
les deux volets s'affichent côte à côte (réglable sur l'accueil : **Réglages › Double volet**) : appui long sur
un fichier puis glisser vers l'autre volet, ou **Plus › Vers l'autre volet**, puis **Copier** ou **Déplacer**.

## Relier le téléphone et la TV (Filezz Link)

1. Sur la TV (ou l'autre appareil) : onglet **Transfert › Appairer un appareil**. Le serveur démarre et un code
   à 6 chiffres s'affiche.
2. Sur le téléphone, même Wi-Fi : Accueil › **Connexions** › **Appareils Filezz à proximité** › **Appairer**
   (ou « Ajouter un appareil Filezz par son adresse »), puis tape le code. Une seule fois.
3. Ensuite, depuis l'appareil appairé : **Envoyer des fichiers** (ils arrivent dans `Download/Filezz`),
   **Parcourir**, **Télécommande**. Dans l'explorateur : sélection › **Plus › Envoyer vers…** ;
   depuis la galerie ou une autre app : **Partager › Envoyer avec Filezz**.
4. Pour couper l'accès : sur la TV, **Appairer un appareil › Retirer**.

La TV doit avoir Filezz ouvert avec le serveur démarré pour être joignable.

## Recevoir par Quick Share

Sur la TV, **Quick Share** est activé d'office (ailleurs : Transfert, carte « Quick Share »). Démarre le serveur :
la TV apparaît dans **Partager › Quick Share** de n'importe quel téléphone Android du même Wi-Fi, sans installer Filezz
dessus. La TV affiche « X veut t'envoyer… » avec un code à 4 chiffres (le même que sur le téléphone) : **Accepter**
(touche OK de la télécommande) ou **Refuser**. Les fichiers arrivent dans `Download/Quick Share`.
Si la TV n'apparaît pas : le téléphone doit être sur le même Wi-Fi (pas en données mobiles) et le routeur ne doit pas
isoler les appareils entre eux (option « isolation des clients » des réseaux invités).

Protocole refait d'après la documentation du projet NearDrop (fichiers .proto de Google, licence Apache 2.0).

## Coffre chiffré

Accueil › **Coffre** : choisis un mot de passe (6 caractères au moins), puis, si l'appareil a un lecteur d'empreinte,
Réglages du coffre › **Ouvrir avec l'empreinte**. Pour y mettre des fichiers : sélectionne-les dans l'explorateur,
**Plus › Mettre au coffre**. Ils sont chiffrés (AES-256-GCM, noms compris), relus pour vérification, puis supprimés de
leur emplacement, sans passer par la corbeille. Dans le coffre : ouvrir (copie déchiffrée temporaire, les modifications
de l'éditeur sont rechiffrées), partager, renommer, **Sortir du coffre** (retour au dossier d'origine), supprimer.
Le coffre se verrouille une minute après que tu quittes Filezz ; les captures d'écran y sont bloquées.
Il vit dans le dossier caché `.FilezzVault` du stockage : il survit à une réinstallation, mais **sans le mot de passe,
rien ne peut être récupéré**.

## Sauvegarde automatique

Accueil › **Sauvegarde** : choisis la destination (une connexion enregistrée : NAS en SMB, PC en SFTP, FTP, WebDAV ou
un appareil Filezz appairé) et son dossier, puis les dossiers à sauvegarder (appareil photo, captures, WhatsApp… ou
n'importe quel dossier par son menu › **Sauvegarder automatiquement**). Toutes les 15 minutes (en Wi-Fi par défaut,
en charge si tu le demandes), Filezz regarde si la destination répond et envoie les nouveaux fichiers dans
`dossier choisi/nom de l'appareil/DCIM/Camera/…`. Rien n'est jamais écrasé ni supprimé : un fichier modifié repart
sous « nom (2).ext ». **Sauvegarder maintenant** lance une passe tout de suite.

## Android TV

Le même APK s'installe sur Android TV / Google TV (il apparaît dans le lanceur TV) : navigation à gauche,
double volet, déplacement à la télécommande. Pour envoyer des fichiers sur la TV, démarre le serveur
et scanne le QR code avec ton téléphone. Si la TV n'a pas d'écran « Accès à tous les fichiers », Filezz affiche
la commande `adb` à taper depuis un PC.

## Compiler en local

Android Studio Ladybug ou plus récent, JDK 17 :

```
./gradlew assembleDebug
```

## Bibliothèques

Jetpack Compose, Coil 3, Apache FtpServer 1.2, Apache MINA SSHD 2.14, BouncyCastle,
zip4j, Apache Commons Compress + XZ for Java, junrar, jcifs-ng, Apache Commons Net, OkHttp, ZXing, Protocol Buffers (lite),
AndroidX Media3, ExifInterface, Biometric, WorkManager.
Polices Inter, Space Grotesk et JetBrains Mono (licence SIL OFL, voir `licenses/`).
