# Kanal

Explorateur de fichiers Android moderne, avec un serveur **FTP** et **SFTP** intégré pour transférer
des fichiers entre le téléphone et le PC sur le Wi-Fi local (FileZilla, WinSCP, explorateur Windows).

Depuis la 0.2 : analyse du stockage, doublons, nettoyage, archives (ZIP, 7z, TAR.GZ, RAR 4, mot de passe)
et partages **SMB** du réseau local (PC Windows, Mac, NAS).
Depuis la 0.3 : corbeille (30 jours), renommage en masse, favoris sur l'accueil, visionneuses intégrées
(photos, texte avec éditeur, PDF, audio et vidéo) et gestionnaire d'apps (extraire un APK).

- Écrans de référence (Claude Design) : https://claude.ai/artifact/2qgURnK5tN55mEA7AxCvxG
- Feuille de route des phases 2 et 3 : `CLAUDE.md`

## Installer l'APK

Chaque push sur `main` compile l'app avec GitHub Actions et publie l'APK dans les Releases :

- `Kanal.apk` : version optimisée (R8), à installer en priorité ;
- `Kanal-debug.apk` : sans optimisation, utile si la version optimisée pose problème.

Les deux sont signées avec la même clé : une nouvelle version s'installe par-dessus l'ancienne.

## Se connecter depuis FileZilla

1. Dans Kanal, onglet **Transfert**, appuie sur **Démarrer le serveur**.
2. Dans FileZilla : **Fichier › Gestionnaire de sites › Nouveau site**.
3. Protocole **SFTP** (recommandé) ou **FTP**, hôte = l'adresse affichée (ex. `192.168.1.42`),
   port `2222` pour SFTP ou `2121` pour FTP, identifiant `kanal` et le mot de passe affiché.
4. En FTP, laisse le mode de transfert sur **Passif** (ports 50000 à 50040).

Le PC et le téléphone doivent être sur le même réseau Wi-Fi (ou le PC connecté au point d'accès du téléphone).

## Ouvrir un partage SMB (PC, NAS)

1. Accueil › **Réseau** : Kanal cherche les appareils qui partagent des dossiers sur le Wi-Fi.
2. **Ajouter** sur l'appareil trouvé (ou **Ajouter un serveur à la main** avec son adresse IP),
   puis l'utilisateur et le mot de passe du PC ou du NAS. **Tester**, puis **Enregistrer**.
3. Touche le serveur pour parcourir ses partages. Copier, puis **Coller ici** dans un partage ou dans un dossier
   du téléphone : les fichiers passent dans les deux sens.

## Compiler en local

Android Studio Ladybug ou plus récent, JDK 17 :

```
./gradlew assembleDebug
```

## Bibliothèques

Jetpack Compose, Coil 3, Apache FtpServer 1.2, Apache MINA SSHD 2.14, BouncyCastle,
zip4j, Apache Commons Compress + XZ for Java, junrar, jcifs-ng, AndroidX Media3, ExifInterface.
Polices Inter, Space Grotesk et JetBrains Mono (licence SIL OFL, voir `licenses/`).
