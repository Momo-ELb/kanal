# Kanal — explorateur de fichiers et transfert Wi-Fi

App Android de Mohamed (dépôt GitHub `Momo-ELb/kanal`), écrite en Kotlin + Jetpack Compose.
Package `be.kanal.files`, minSdk 26, targetSdk 35. Les écrans de référence sont sur le canvas Claude Design
« Kanal — explorateur et transfert Wi-Fi » : https://claude.ai/artifact/2qgURnK5tN55mEA7AxCvxG

## Règles du projet

- Interface en français, tutoiement. Termes techniques gardés en anglais dans les docs (FTP, SFTP, passive mode, R8…).
- Icône : piste E « Duo de dossiers » (dossier bleu `#2B59FF` derrière, dossier orange `#F26B1D` devant, fond `#E7EDFF`),
  dans `res/drawable/ic_launcher_*.xml` et `KanalGlyph` / `KanalTile` pour l'interface.
- Style visuel : celui du canvas (fond `#F3F4F7`, cartes blanches bordées, accent `#2B59FF`, titres Space Grotesk,
  texte Inter, adresses en JetBrains Mono, icônes au trait de `KIcons`). Pas de Material icons, pas de dégradés.
- Couleurs et styles : `ui/theme/Theme.kt` (`K.c`, `KType`). Thème sombre automatique.
- Chaque lot de fonctions = un APK : bump `versionCode` / `versionName` dans `app/build.gradle.kts`, push sur `main`,
  GitHub Actions compile et publie `Kanal.apk` + `Kanal-debug.apk` dans les Releases.
- Signature : `app/debug.keystore` (dans le dépôt) pour que les builds s'installent l'un sur l'autre.
  Clé de production : secrets `KANAL_KEYSTORE_B64`, `KANAL_STORE_PASSWORD`, `KANAL_KEY_ALIAS`, `KANAL_KEY_PASSWORD`.

## Tests (obligatoires à la fin de chaque phase et de chaque lot)

Aucune phase n'est livrée tant que les deux niveaux de tests ne passent pas, et chaque nouvelle fonction
arrive avec ses tests (intégration + parcours E2E).

- **Intégration (JVM)** — `app/src/test/`, lancés par `build.yml` avant la compilation (`./gradlew testDebugUnitTest`).
  S'ils échouent, aucun APK n'est publié.
  - `FileOpsTest` : lister, trier, copier/déplacer récursif avec progression, doublons numérotés, renommer, supprimer, rechercher.
  - `ServersIntegrationTest` : vrais serveurs Kanal + vrais clients (Commons Net, MINA SSHD) : envoi/réception,
    UTF-8, anonyme en lecture seule, mauvais mot de passe, impossible de sortir du dossier partagé, clé d'hôte stable.
  - `FormatTest` : tailles et dates en français, mot de passe généré.
- **E2E (émulateur Android 14)** — `app/src/androidTest/`, lancés par `e2e.yml` (`./gradlew connectedDebugAndroidTest`).
  Autorisations accordées par le shell (`TestEnv`), dossier de test `/sdcard/0-KanalTest`.
  - `ExplorerE2ETest` : naviguer, créer, renommer, copier-coller, déplacer, supprimer, sélection multiple, grille, tri,
    recherche, menu d'un fichier.
  - `TransferE2ETest` : démarrer le serveur depuis l'interface, se connecter en FTP et SFTP depuis le téléphone,
    vérifier les fichiers sur le disque, l'activité et les appareils connectés à l'écran, arrêter le serveur.
  - Rapport : artefact `tests-e2e` et pré-release `e2e-buildN`.
- Les tests trouvent les éléments par leur texte et leurs descriptions d'accessibilité : changer un libellé = mettre à jour le test.

## Architecture

```
be.kanal.files
├── KanalApp.kt              Application : BouncyCastle complet, canal de notification, Coil (miniatures vidéo)
├── MainActivity.kt          Activité unique, edge-to-edge
├── data/
│   ├── Files.kt             FileItem, Kind, SortBy, FileOps (lister, trier, copier/déplacer avec progression, rechercher)
│   ├── Storage.kt           Volumes (interne, cartes SD, USB) via StorageManager + StatFs
│   ├── Categories.kt        Images, vidéos, audio, documents, APK, archives via MediaStore
│   └── Prefs.kt             SharedPreferences : affichage + configuration du serveur
├── server/
│   ├── TransferService.kt   Foreground service (type specialUse) : démarre FTP et SFTP, Wi-Fi lock, wake lock
│   ├── KanalFtp.kt          Apache FtpServer 1.2 : un compte + anonymous en lecture seule, passive ports 50000-50040
│   ├── KanalSftp.kt         Apache MINA SSHD 2.14 : sous-système SFTP seul, VirtualFileSystemFactory sur le dossier partagé
│   └── ServerState.kt       StateFlow partagé (clients connectés, activité), détection de l'IP locale
├── ui/
│   ├── KanalRoot.kt         Onglets Accueil / Fichiers / Transfert, écran d'autorisation
│   ├── home/                Accueil : stockage, catégories, accès rapide, réglages
│   ├── explorer/            Explorateur : liste/grille, fil d'Ariane, tri, recherche, sélection, presse-papiers, dialogues
│   ├── transfer/            Transfert Wi-Fi (arrêté / actif) et réglages du serveur
│   ├── components/          Composants partagés (tuiles, boutons, cartes, interrupteurs)
│   └── theme/               Couleurs, typo, icônes
└── util/Util.kt             Formats français (tailles, dates), intents (ouvrir, partager), autorisations
```

## Feuille de route

### Phase 1 — v0.1 (livrée)
- [x] Tests d'intégration JVM et tests E2E sur émulateur (voir « Tests »)
- [x] Explorateur : stockage interne + cartes SD, fil d'Ariane, liste et grille, tri (nom, date, taille, type), fichiers cachés
- [x] Miniatures (photos, vidéos, icônes d'APK), catégories MediaStore, accès rapide
- [x] Sélection multiple, copier / déplacer / coller avec progression et annulation, renommer, supprimer, nouveau dossier
- [x] Ouvrir, ouvrir avec, partager, détails, recherche par nom dans le dossier courant
- [x] Serveur FTP (port 2121, passive mode) et SFTP (port 2222) pour FileZilla / WinSCP, identifiants modifiables
- [x] Appareils connectés et activité récente en direct, notification avec bouton « Arrêter »
- [x] Thème clair et sombre, fiche Play Store dessinée sur le canvas

### Phase 2 — analyse et formats
- [ ] Analyse du stockage : graphique par catégorie (anneau), treemap des dossiers, 50 plus gros fichiers
- [ ] Doublons : regroupement par taille puis hash (SHA-1 partiel puis complet), sélection automatique des copies
- [ ] Fichiers inutiles : caches d'apps accessibles, APK déjà installés, fichiers vides, dossiers vides
- [ ] Compression ZIP et décompression ZIP / 7z / RAR / TAR.GZ (Apache Commons Compress, junrar), archives protégées
- [ ] Parcourir une archive comme un dossier
- [ ] Partages SMB du réseau local (smbj) : découverte, connexion, copie dans les deux sens

### Phase 3 — confort et connexions
- [ ] Corbeille Kanal (30 jours) avant suppression définitive, restauration à l'emplacement d'origine
- [ ] Cloud : Google Drive, OneDrive, Dropbox, WebDAV (Nextcloud) comme des volumes de l'explorateur
- [ ] Double volet (tablette, paysage, ou deux fenêtres) avec glisser-déposer entre les volets
- [ ] Onglets et favoris épinglés sur l'accueil
- [ ] Client FTP / SFTP vers d'autres serveurs (NAS, VPS), connexions enregistrées
- [ ] Serveur HTTP : page web pour envoyer et recevoir depuis n'importe quel navigateur, avec QR code
- [ ] Visionneuses intégrées : images (zoom, diaporama), vidéo, audio, PDF, texte et éditeur de texte
- [ ] Gestionnaire d'apps : extraire l'APK d'une app installée, partager, désinstaller
- [ ] Coffre chiffré (AES, déverrouillage biométrique)
- [ ] Renommage en masse (motifs, numérotation, dates EXIF), utile pour les photos de chantier
- [ ] Clé SSH pour le SFTP, démarrage auto sur un Wi-Fi choisi, envoi au PC par « Partager vers Kanal »
- [ ] Traductions néerlandais, anglais et turc (passer les textes dans `strings.xml`)
- [ ] Widget d'accueil (espace libre, bouton serveur) et tuile de réglages rapides
- [ ] Publication Google Play : clé de production, politique « Accès à tous les fichiers » (déclaration file manager),
      déclaration du foreground service `specialUse`, fiche avec les visuels du canvas
