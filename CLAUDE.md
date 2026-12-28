# Filezz — explorateur de fichiers et transfert Wi-Fi

App Android de Mohamed (dépôt GitHub `Momo-ELb/kanal`), écrite en Kotlin + Jetpack Compose.
Package `be.elbejjati.filezz.app`, minSdk 26, targetSdk 36 (exigé par Google Play), compileSdk 37.2 (exigé par Compose 1.13).
AGP 9.5 (Kotlin intégré : pas de plugin `org.jetbrains.kotlin.android`, la version de Kotlin est celle du plugin Compose),
Kotlin 2.4, Gradle 9.6, Compose BOM 2026.12. Règle du projet : toujours la dernière AGP stable. Les écrans de référence sont sur le canvas Claude Design
« Filezz — explorateur de fichiers et transfert Wi-Fi » : https://claude.ai/artifact/2qgURnK5tN55mEA7AxCvxG

## Règles du projet

- Nom : **Filezz – Explorateur de fichiers** (l'app s'appelait Kanal jusqu'à la v0.7). Le dépôt GitHub garde son nom
  `Momo-ELb/kanal`, les secrets et variables d'environnement leurs noms `KANAL_*`. Au premier lancement, la corbeille
  `.KanalTrash` et le coffre `.KanalVault` de l'ancienne app sont renommés en `.FilezzTrash` / `.FilezzVault`
  (`FilezzApp.migrateFromKanal`). Les constantes de chiffrement du coffre (« kanal-vault-… ») ne changent pas.
- Nom affiché : « File » à l'encre et « zz » en orange `#F26B1D` (`FilezzWordmark`), icône E inchangée (piste D du canvas).

- Interface en français, tutoiement. Termes techniques gardés en anglais dans les docs (FTP, SFTP, passive mode, R8…).
- Langues : fr (source), en, nl, tr, ru, ar (de droite à gauche), pt (Brésil), es (Espagne), it. Façon gettext : le texte
  français du code est la clé, toujours écrit `tr("…", args)` avec `%1\$s`, `%2\$s`… (et `%%` pour « % »), pluriels par
  `trn(n, un, plusieurs)`. Traductions dans `app/src/main/resources/i18n/<langue>.json` (ce qui manque retombe sur
  l'anglais puis le français). Un texte ajouté ou changé = l'ajouter aux 8 fichiers JSON (`I18nTest` échoue sinon).
  Une adresse ou un chemin affiché passe par `ltr(…)`, sinon l'arabe le remet dans le désordre.
  Registre : tutoiement en nl, tr, es, it ; « вы » en russe ; « você » en portugais. Choix de la langue : Réglages ›
  Langue (`AppLanguage`, l'app redémarre). Textes système (nom, canaux de notification) dans `res/values-*/strings.xml`.
- Champs de texte : sur TV, le clavier ne s'ouvre qu'avec OK, jamais au focus : chaque champ passe par
  `rememberKeyboardOnClick()`. Un champ qui n'accepte que des chiffres demande un clavier numérique
  (`KeyboardType.Number`, `Decimal` pour une adresse IP).
- Tirer pour actualiser : jamais sur TV (Compose garde le focus à 30 % de la hauteur et « tire » la liste à chaque appui).
- Icône : piste E « Duo de dossiers » (dossier bleu `#2B59FF` derrière, dossier orange `#F26B1D` devant, fond `#E7EDFF`),
  dans `res/drawable/ic_launcher_*.xml` et `FilezzGlyph` / `FilezzTile` pour l'interface.
- Style visuel : celui du canvas (fond `#F3F4F7`, cartes blanches bordées, accent `#2B59FF`, titres Space Grotesk,
  texte Inter, adresses en JetBrains Mono, icônes au trait de `KIcons`). Pas de Material icons, pas de dégradés.
- Couleurs et styles : `ui/theme/Theme.kt` (`K.c`, `KType`). Thème sombre automatique.
- Chaque lot de fonctions = un APK : bump `versionCode` / `versionName` dans `app/build.gradle.kts`, push sur `main`,
  GitHub Actions compile et publie `Filezz.apk` + `Filezz-debug.apk` dans les Releases.
- Google Play : dépôt à la main dans la Play Console (extension Chrome de Claude sur l'ordinateur de Mohamed). Bundle à
  signer + `Filezz-mapping.txt` dans la pré-release `aab-N` de `play-bundle.yml` (ou `Filezz.aab` signé dans la Release de
  `main` avec les secrets `KANAL_*`) ; notes de version dans `store/listings/<langue>/changelogs/<versionCode>.txt`
  (9 langues, ≤ 500 caractères). État et étapes : `store/play-console.md`.
- Signature : `app/debug.keystore` (dans le dépôt) pour que les builds s'installent l'un sur l'autre.
  Clé de production : secrets `KANAL_KEYSTORE_B64`, `KANAL_STORE_PASSWORD`, `KANAL_KEY_ALIAS`, `KANAL_KEY_PASSWORD`.

## Sécurité (workflow `security.yml`, règle du projet : tests de sécurité entre chaque version)

- CodeQL (`java-kotlin` sur la compilation réelle, `javascript-typescript` pour la page web embarquée, `actions` pour les
  workflows), requêtes `security-extended`, sur `main`, sur chaque PR et chaque lundi. Résultats : Security › Code scanning.
- Scan des dépendances : `gradle/actions/dependency-submission` résout le graphe de la release, puis
  `.github/scripts/osv_check.py` vérifie chaque dépendance contre la base OSV (bloquant ; exceptions justifiées dans
  `.github/osv-ignore.txt`). Le graphe est aussi envoyé à GitHub (alertes Dependabot, `dependency-review-action` sur
  les PR), ce qui ne marche qu'une fois le graphe de dépendances activé dans les réglages du dépôt.
- Secrets : job « Scan des secrets » de `security.yml`, gitleaks sur tout l'historique et toutes les branches (bloquant ;
  les `*-mapping.txt` générés par R8 sont écartés).
- SonarQube (`sonarqube.yml`, sur chaque PR) : SonarQube Community jetable sur le runner, sans compte ni jeton à
  garder, avec Android Lint et la couverture des tests JVM. `.github/scripts/sonar_report.py` échoue sur tout bug ou
  vulnérabilité absent de `.github/sonar-accept.txt` (« règle fichier # raison »), et sous 50 % de couverture hors écrans.
  Rapport dans le résumé du run et l'artefact `sonarqube`. En local, avec Docker :
  `export SONAR_HOST_URL=http://127.0.0.1:9000 SONAR_TOKEN=$(.github/scripts/sonar_server.sh)`, puis
  `./gradlew createDebugUnitTestCoverageReport lintDebug`, `./gradlew sonar` et `python3 .github/scripts/sonar_report.py rapport.md`.
- Règles à garder dans le code : un nom venu d'un serveur, d'une clé USB ou d'un index passe par `FileOps.isPlainName` avant
  de devenir un chemin ; rien de privé dans la sauvegarde Google (`res/xml/data_extraction_rules.xml`, `backup_rules.xml`) ;
  la page web ne sert jamais un document actif (HTML, SVG, XML) dans l'onglet ; le FTP ne parle qu'à l'appareil connecté.
- `dependabot.yml` : PR groupées chaque lundi (Gradle et GitHub Actions) ; `sonarqube.yml` y rejoue les tests JVM.
- Chaque contrôle une seule fois, sur la PR (build, sécurité, SonarQube). Après la fusion, `main` ne refait que le build qui
  publie, la sécurité (référence de Code scanning) et les tests E2E, qui ne tournent pas sur les PR. Ne fusionner que
  quand la PR est verte.
- Côté GitHub (réglages du dépôt, à activer par Mohamed) : alertes Dependabot, secret scanning et push protection.

## Tests (obligatoires à la fin de chaque phase et de chaque lot)

Aucune phase n'est livrée tant que les deux niveaux de tests ne passent pas, et chaque nouvelle fonction
arrive avec ses tests (intégration + parcours E2E).

- **Intégration (JVM)** — `app/src/test/`, lancés par `sonarqube.yml` sur les PR et par `build.yml` avant la compilation
  sur `main` (`./gradlew testDebugUnitTest`).
  S'ils échouent, aucun APK n'est publié.
  - `FileOpsTest` : lister, trier, copier/déplacer récursif avec progression, doublons numérotés, renommer, supprimer, rechercher.
  - `ServersIntegrationTest` : vrais serveurs Filezz + vrais clients (Commons Net, MINA SSHD) : envoi/réception,
    UTF-8, anonyme en lecture seule, mauvais mot de passe, impossible de sortir du dossier partagé, clé d'hôte stable.
  - `FormatTest` : tailles et dates en français, mot de passe généré.
  - `ToolsTest` : analyse (par type, par dossier, plus gros fichiers), doublons (taille → empreinte partielle → SHA-256,
    faux doublons de même taille écartés, dossiers cachés ignorés, règle « garder le plus ancien / récent »),
    nettoyage (vides, journaux, miniatures, APK installés ; `.nomedia`, dossiers standard et `Android/` jamais touchés).
  - `ArchivesTest` : aller-retour ZIP / 7z / TAR.GZ avec noms UTF-8 et dossier vide, ZIP AES-256 et 7z protégés
    (sans / faux / bon mot de passe), extraction partielle, RAR 4 (fixture junrar), RAR 5 refusé proprement, zip slip refusé.
  - `SmbIntegrationTest` : vrai serveur Samba (`.github/scripts/samba.sh`, variable `KANAL_SMB_HOST`) : partages,
    mauvais mot de passe, serveur injoignable, envoi / réception d'un dossier aux noms accentués, renommer, copier,
    déplacer, supprimer sur le serveur. Ignoré si la variable n'est pas définie.
  - `Lot32Test` (phase 3, lot 2) — `RemoteFsTest` : le même parcours (lister, envoyer un dossier aux noms accentués,
    doublon « (2) », télécharger, renommer, copier, déplacer, créer, supprimer) contre le vrai serveur FTP de Filezz,
    le vrai serveur SFTP de Filezz (clé d'hôte retenue, clé changée refusée) et un vrai WebDAV (rclone en CI,
    variable `KANAL_DAV_URL`, ignoré sinon) ; mauvais mot de passe, serveur injoignable.
    `FilezzHttpTest` : sans clé rien n'est accessible, page + cookie, liste, envoi (accents, sans écraser),
    téléchargement entier et par plage, dossier en ZIP, nouveau dossier, impossible de sortir du dossier partagé.
  - `Lot33Test` (phase 3, lot 3) — `LinkPairingTest` : code à 6 chiffres, refus hors appairage, jeton gardé en
    empreinte SHA-256 seulement, code à usage unique, 5 essais puis nouveau code, expiration à 5 min, ré-appairage
    qui remplace le jeton, retrait. `FilezzLinkHttpTest` : /link/info, appairage par HTTP (code faux puis bon),
    demande d'affichage du code (jamais dans la réponse), page web désactivée (seule la liaison répond),
    jeton obligatoire (fichiers, télécommande, fin d'envoi), touches inconnues refusées, garde-fous des opérations
    à distance (racine, sortie du dossier, dossier dans lui-même, nom existant), appareil retiré = accès coupé.
    `PairAsksTest` : code déjà à l'écran inchangé, pause après un refus, plus rien après 3 demandes sans suite.
    Dans `RemoteFsTest` : le parcours complet contre un autre Filezz appairé (`FilezzLinkFs`), dossier d'arrivée.
  - `TransferServiceTest` (Robolectric, vrai service et vrais serveurs) : port FTP ou page web déjà pris (l'appairage marche
    quand même), page web désactivée, cause d'un démarrage raté gardée, arrêt pendant le démarrage sans port resté pris.
  - `Lot34Test` (phase 3, lot 4) — `QsCryptoTest` : HKDF contre le vecteur 1 de la RFC 5869, sels SHA256("D2D") et
    SHA256("SecureMessage"), code à 4 chiffres (valeurs connues), nom de service mDNS et « endpoint info ».
    `QuickShareReceiverTest` : le vrai récepteur contre `QuickShareTestSender` (`src/sharedTest`, l'expéditeur d'Android
    refait d'après le protocole) : accepter (fichiers identiques, accents, fichier vide, code identique, keep-alive,
    déconnexion), noms déjà pris et noms dangereux, refuser, annulation en cours (partiel supprimé), engagement UKEY2
    non tenu, texte et lien, deux envois en parallèle.
  - `Lot31Test` (phase 3, lot 1) — `TrashTest` : mettre à la corbeille, index qui survit au redémarrage, restaurer
    (dossier recréé, sans écraser), supprimer définitivement, vider, purge à 30 jours, une corbeille par volume,
    le nettoyage n'y touche pas. `BulkRenameTest` : jetons {nom} {n} {date} {heure} {dossier}, remplacer, conflits
    (doublons, nom existant, « / », nom vide), échange de noms. `TextDocTest` : UTF-8, BOM, CRLF, Windows-1252, UTF-16,
    binaire et trop grand refusés. `ApkExportTest` : nom propre, APK simple ou .apks pour les APK partiels.
  - `Lot35Test` (phase 3, lot 5) — `VaultTest` : créer / ouvrir, mauvais mot de passe, aller-retour aux limites des
    morceaux de 64 Kio, rien en clair (noms ni contenu), octet changé / dernier morceau retiré / morceaux échangés /
    fichier d'un autre refusés, dossiers et noms uniques, renommer, supprimer, sortir sans écraser (date gardée),
    changer de mot de passe, clé maître, ajout annulé sans reste, remplacer, le nettoyage ne touche pas au coffre.
    `BackupRunnerTest` : vrais serveurs FTP et SFTP de Filezz : première passe, rien de nouveau, nouveau fichier, index
    relu après redémarrage, jamais d'écrasement (« (2) »), déjà présent noté sans renvoi, envoi coupé effacé puis
    renvoyé, injoignable et mot de passe refusé sans rien noter, dossiers créés en cascade, historique borné.
  - `SecurityTest.kt` : attaques jouées contre le vrai code. `HttpAttackTest` (page web : chemins, en-têtes, tailles, plages,
    HTML et SVG piégés, clé devinée), `ServerAttackTest` (FTP et SFTP : rebond PORT, vol de téléchargement, mots de passe en
    série, ni shell ni tunnel), `PairingAttackTest` (codes en série), `HostileFilesTest` (archives, serveur, XML et index de
    corbeille piégés).
  - `ManifestSecurityTest` (Robolectric) : autorisations exactes, composants ouverts aux autres apps, sauvegarde Google,
    dossiers du FileProvider. Une bibliothèque qui ajoute une autorisation le fait échouer : l'accepter ici, ou la retirer.
  - `StorageTest.kt` : Filezz n'a pas de base SQL ; préférences et index JSON abîmés, tronqués ou d'une ancienne version.
  - `UxTest.kt` : `ContrastTest` (WCAG AA, thèmes clair et sombre) et `ScreensUxTest` (11 écrans sous Robolectric, en français,
    en arabe et en grand texte : tout bouton a un nom, 48 dp au toucher, état des interrupteurs annoncé, rien resté en français).
  - `TvFieldsTest` (Robolectric, appareil déclaré TV) : le focus seul n'ouvre pas la saisie, OK, un clic ou TalkBack l'ouvrent,
    les flèches passent d'un champ à l'autre, rien ne change sur téléphone ; chaque champ de l'app utilise `rememberKeyboardOnClick()`.
  - `I18nTest` : chaque `tr("…")` du code traduit dans les 8 langues, mêmes clés partout, mêmes modèles `%N$s` et `%%`,
    formats de date valides, langues non découpées dans le bundle Google Play, retours en anglais puis en français, codes de langue, arabe de droite à gauche, pluriels.
  - `SupportTest` : identifiants des dons (ceux de la Play Console), ordre petit → grand, inconnus et doublons écartés,
    prêt / indisponible (hors Google Play, sans produit, erreur), achat annulé, erreur puis nouvel essai, en attente, merci.
- **E2E (émulateur Android 14)** — `app/src/androidTest/`, lancés par `e2e.yml` (`./gradlew connectedDebugAndroidTest`).
  Autorisations accordées par le shell (`TestEnv`), dossier de test `/sdcard/0-FilezzTest`.
  - `ExplorerE2ETest` : naviguer, créer, renommer, copier-coller, déplacer, supprimer, sélection multiple, grille, tri,
    recherche, menu d'un fichier.
  - `TransferE2ETest` : démarrer le serveur depuis l'interface, se connecter en FTP et SFTP depuis le téléphone,
    vérifier les fichiers sur le disque, l'activité et les appareils connectés à l'écran, arrêter le serveur.
  - `ToolsE2ETest` : analyse (gros fichier repéré), doublons (copie supprimée, original gardé), nettoyage (cases à cocher).
  - `ArchivesE2ETest` : compresser une sélection, parcourir l'archive, « Extraire ici », extraire un fichier ailleurs
    par le presse-papiers, ZIP protégé (mauvais puis bon mot de passe).
  - `SmbE2ETest` : écran Réseau → ajouter un serveur, tester, enregistrer, envoyer un fichier dans le partage,
    le rapatrier dans un dossier du téléphone, retirer le serveur ; mauvais mot de passe. Samba tourne sur le runner
    et l'émulateur le voit en `10.0.2.2` (argument d'instrumentation `smbHost`).
  - `Lot31E2ETest` : corbeille (mettre puis restaurer, supprimer définitivement, vider), renommage en masse,
    épingler un dossier sur l'accueil, éditeur de texte (modifier, enregistrer), images (balayer), PDF, audio,
    extraire l'APK de Filezz depuis le gestionnaire d'apps.
  - `Lot32E2ETest` : connexion FTP (rapatrier un fichier) et SFTP (envoyer, clé retenue, mauvais mot de passe)
    vers le serveur Filezz du téléphone, WebDAV vers rclone en `10.0.2.2:8081` (argument `davHost`),
    onglets (ouvrir, basculer, fermer), double volet (glisser-déposer puis « Vers l'autre volet »),
    page web (QR code, envoi et téléchargement par HTTP, activité à l'écran).
  - `Lot33E2ETest` : l'émulateur s'appaire avec lui-même (127.0.0.1) : code affiché par « Appairer un appareil »,
    saisie par Connexions › adresse, parcourir l'appareil, télécommande (« Accueil » reçue et appliquée), envoi depuis
    l'explorateur (Plus › Envoyer vers…) avec la bannière « fichier reçu » et « Ouvrir », retrait ; code faux refusé ;
    code affiché avec le port FTP déjà pris ; demande d'un autre appareil (code qui s'ouvre tout seul, Refuser).
  - `Lot34E2ETest` : Quick Share : annonce mDNS trouvée sur le réseau (nom de l'appareil), envoi par
    `QuickShareTestSender` → dialogue (nom, code) → Accepter → fichiers sur le disque → bannière « reçus » → Ouvrir ;
    Refuser.
  - `Lot35E2ETest` : coffre (Plus › Mettre au coffre → création par mot de passe, dossier mis au coffre déjà ouvert,
    rien en clair sur le disque, copie ouverte dans l'éditeur puis rechiffrée, verrouiller, mauvais puis bon mot de passe,
    Sortir du coffre) ; sauvegarde (destination = serveur FTP de Filezz en 127.0.0.1, nouveau dossier distant, dossier
    ajouté par son menu, Sauvegarder maintenant, seuls les nouveaux fichiers repartent, tâche planifiée activée puis
    annulée, serveur arrêté = « En attente de la destination »).
  - `SupportE2ETest` : Réglages › Soutenir Filezz, texte d'accueil, « Les dons passent par Google Play » (pas de compte
    Google Play sur l'émulateur), retour à l'accueil.
  - `TvE2ETest` (job `e2e-tv`, émulateur Android TV 11) : lanceur leanback et bannière, navigation à gauche,
    double volet par défaut, focus au D-pad, transfert avec QR code, appairage d'un téléphone puis télécommande
    (« Fichiers », D-pad, « Accueil »), code ouvert à la demande du téléphone, Quick Share accepté avec la touche OK, défilement sans icône d'actualisation,
    clavier fermé au focus et ouvert par OK, numérique pour les ports et adresses (captures dans l'archive du rapport).
    Ignoré sur téléphone.
  - Rapport : artefact `tests-e2e`, pré-releases `e2e-buildN` et `e2e-tv-buildN`.
- **Hors E2E** (ignorés sans leur argument d'instrumentation) : `StoreShotsTest` (captures de la fiche, `store-shots.yml`,
  branche `store-shots` ou à la main ; affiches ensuite avec `store/art/gen.py`) et `PlayVideosTest` (vidéos des déclarations Play, `play-videos.yml`, branche `play-videos`,
  UiAutomator pour l'installeur et le volet des notifications). `play-bundle.yml` (branche `play-bundle`) compile l'App
  Bundle signé avec la clé de debug, à re-signer avec la clé d'importation tant que les secrets `KANAL_*` manquent.
- Les tests trouvent les éléments par leur texte et leurs descriptions d'accessibilité : changer un libellé = mettre à jour le test.

## Architecture

```
be.elbejjati.filezz.app
├── FilezzApp.kt              Application : BouncyCastle complet, canal de notification, Coil (miniatures vidéo)
├── MainActivity.kt          Activité unique, edge-to-edge
├── data/
│   ├── Files.kt             FileItem, Kind, SortBy, FileOps (lister, trier, copier/déplacer avec progression, rechercher)
│   ├── Storage.kt           Volumes (interne, cartes SD, USB) via StorageManager + StatFs
│   ├── Categories.kt        Images, vidéos, audio, documents, APK, archives via MediaStore
│   ├── Tools.kt             Analyzer (espace par type et par dossier), Duplicates, Junk (fichiers inutiles)
│   ├── Archives.kt          ZIP (zip4j, AES-256), 7z / TAR.GZ (Commons Compress + xz), RAR 4 (junrar) : lister, extraire, créer
│   ├── Smb.kt               SmbServer, SmbRepo (jcifs-ng, SMB 2 et 3), LanScanner (port 445 sur le /24)
│   ├── Remote.kt            RemoteFs commun (SMB, FTP/FTPS Commons Net, SFTP MINA SSHD, WebDAV OkHttp), RemoteConn, Remotes
│   ├── Link.kt              Filezz Link côté client : LinkApi (info, appairage), FilezzLinkFs (un autre Filezz comme connexion)
│   ├── LinkSender.kt        Envoi vers « Download/Filezz » d'un appareil appairé (fichiers, ou contenus partagés par une app)
│   ├── Trash.kt             TrashStore : `.FilezzTrash` par volume + index.json, restauration, purge à 30 jours
│   ├── BulkRename.kt        Règles de renommage en masse, aperçu, conflits, application en deux temps
│   ├── TextDoc.kt           Lecture / écriture de texte (encodage, BOM, fins de ligne conservés)
│   ├── Apps.kt              InstalledApp, ApkExport (APK ou .apks)
│   ├── Vault.kt             VaultStore (JVM pur) : `.FilezzVault`, clé maître (PBKDF2), blobs AES-256-GCM par morceaux,
│   │                        index chiffré (noms, dossiers, origine), ajouter / lire / sortir / renommer / remplacer
│   ├── VaultSession.kt      Coffre ouvert pour toute l'app (verrouillage auto 1 min, copies déchiffrées effacées),
│   │                        VaultBiometric (clé Keystore + BiometricPrompt, invalidée par une nouvelle empreinte)
│   ├── Support.kt           SupportTips (JVM pur : ordre des dons, état de l'écran) et SupportBilling (Google Play
│   │                        Billing 8 : produits intégrés consommables tip_small, tip_medium, tip_large)
│   ├── Backup.kt            BackupRunner (JVM pur) : une passe vers un RemoteFs, BackupIndex (journal des envois, envoi
│   │                        en cours, historique), Reach (joignable en TCP)
│   └── Prefs.kt             SharedPreferences : affichage, configuration du serveur, serveurs SMB enregistrés
├── backup/Backups.kt        Sauvegarde côté Android : BackupWorker (WorkManager, 15 min, Wi-Fi / charge), « maintenant »,
│                            dossiers proposés, résumé de l'accueil
├── server/
│   ├── TransferService.kt   Foreground service (type specialUse) : chaque serveur démarre à part, page web et liaison
│   │                        d'abord (le code d'appairage n'attend ni FTP ni SFTP), port de secours, Wi-Fi lock, wake lock
│   ├── FilezzFtp.kt          Apache FtpServer 1.2 : un compte + anonymous en lecture seule, passive ports 50000-50040
│   ├── FilezzSftp.kt         Apache MINA SSHD 2.14 : sous-système SFTP seul, VirtualFileSystemFactory sur le dossier partagé
│   ├── FilezzHttp.kt         Page web (port 8080, clé dans l'adresse) : liste, envoi, téléchargement (plages), ZIP,
│   │                        opérations à distance ; routes « /link/… » et jeton Bearer des appareils appairés ;
│   │                        page dans `resources/filezz-web/index.html`
│   ├── FilezzLink.kt         Filezz Link côté hôte (JVM pur) : LinkIdentity, LinkRegistry (empreintes des jetons),
│   │                        LinkPairing (code à 6 chiffres, 5 min, 5 essais), PairAsks (demandes reçues), LinkHost / LinkEvents
│   ├── LinkHub.kt           Filezz Link côté Android : identité, événements (touches, fichiers reçus + notification),
│   │                        annonce et recherche sur le Wi-Fi (NSD « _filezz._tcp »)
│   └── ServerState.kt       StateFlow partagé (clients connectés, activité), détection de l'IP locale
├── quickshare/              Réception Quick Share (protocole Nearby Share de Google, refait d'après NearDrop)
│   ├── QsCrypto.kt          UKEY2 (P-256, SHA-512), HKDF, SecureMessage (AES-256-CBC + HMAC), code à 4 chiffres
│   ├── QsProtocol.kt        mDNS « _FC9F5ED42C8A._tcp », endpoint info, trames TCP, keep-alive, charges « bytes »
│   ├── QuickShareReceiver.kt Récepteur (JVM pur) : demande → UKEY2 → canal chiffré → présentation → accord → fichiers
│   └── QuickShareHub.kt     Côté Android : annonce NSD, dialogue / notification Accepter-Refuser, Download/Quick Share
│                            (protos dans `src/main/proto`, classes « lite » générées par le plugin protobuf)
├── ui/
│   ├── FilezzRoot.kt         Accueil / Fichiers / Transfert (barre du bas, ou à gauche sur TV et grand écran), écrans
│   │                        plein écran (Overlay), écran d'autorisation (commande adb si la TV n'a pas l'écran)
│   ├── home/                Accueil : stockage, outils, catégories, accès rapide, réglages
│   ├── explorer/            Explorateur : sources Folder / Cat / Archive / Remote, liste/grille, fil d'Ariane, tri, recherche,
│   │                        sélection, presse-papiers commun `KClipboard`, `FilesBus` (les autres onglets se relisent),
│   │                        compresser, mot de passe. `Workspace.kt` : onglets et volets (`WorkspaceViewModel`, un
│   │                        `ExplorerViewModel` par onglet), glisser-déposer entre volets (`DragDrop`), dialogue Copier/Déplacer
│   ├── tools/               Analyse (anneau), Doublons, Nettoyage
│   ├── network/             Connexions : SMB, FTP, SFTP, WebDAV, appareils trouvés, formulaire d'ajout (type, port, dossier de départ)
│   ├── trash/               Corbeille
│   ├── rename/              Renommage en masse
│   ├── viewer/              Visionneuses : images (zoom, diaporama), éditeur de texte, PDF (PdfRenderer), audio/vidéo (Media3)
│   ├── apps/                Gestionnaire d'apps
│   ├── vault/               Coffre : création, verrouillé (mot de passe, empreinte), contenu, réglages
│   ├── support/             Soutenir Filezz (Réglages › Soutenir Filezz) : dons facultatifs, comme dans Albumo
│   ├── backup/              Sauvegarde automatique (état, destination, dossiers, conditions, historique), choix du dossier distant
│   ├── quickshare/          Dialogue « X veut t'envoyer… » (code, Accepter au focus) et progression
│   ├── link/                Filezz Link : « Appairer un appareil » (code), appareil appairé (envoyer, parcourir),
│   │                        télécommande, feuille « Envoyer vers… » ; `ShareActivity` pour « Partager › Envoyer avec Filezz »
│   ├── transfer/            Transfert Wi-Fi (arrêté / actif) et réglages du serveur
│   ├── components/          Composants partagés (tuiles, boutons, cartes, interrupteurs), QR code (ZXing),
│   │                        `FocusRingIndication` (anneau d'accent au focus : TV, clavier), `KeyboardOnClick` (TV : clavier avec OK),
│   │                        `TvScroll` (TV : défilement au pixel entier, sinon il ne s'arrête jamais sur un champ)
│   └── theme/               Couleurs, typo, icônes
├── util/Util.kt             Formats français (tailles, dates), intents (ouvrir, partager), autorisations
└── util/Media.kt            DeviceTrash, MediaScan (prévenir la galerie), TakenDates (EXIF / métadonnées vidéo)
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

### Phase 2 — v0.2 (livrée)
- [x] Tests d'intégration JVM et E2E de la phase (voir « Tests »), Samba réel en CI
- [x] Analyse du stockage : anneau par catégorie, barres des dossiers les plus lourds, 50 plus gros fichiers
      (treemap pas faite : les barres se lisent mieux sur un téléphone)
- [x] Doublons : regroupement par taille puis SHA-256 partiel (début + fin) puis complet, sélection automatique des copies
- [x] Fichiers inutiles : APK déjà installés, miniatures `.thumbnails`, fichiers vides, dossiers vides, journaux
      (les caches des autres apps ne sont plus lisibles depuis Android 11)
- [x] Compression ZIP / 7z / TAR.GZ, décompression ZIP / 7z / TAR / TAR.GZ / RAR 4, archives protégées (ZIP AES-256, 7z)
- [x] Parcourir une archive comme un dossier, extraire tout ou une partie (« Extraire ici », « Extraire vers… »)
- [x] Partages SMB du réseau local (jcifs-ng, SMB 2/3) : découverte, connexion, copie dans les deux sens

### Phase 3 — confort et connexions
Livrée par lots (un APK par lot, avec ses tests).

Lot 1 — v0.3 :
- [x] Corbeille Filezz (30 jours) avant suppression définitive, restauration à l'emplacement d'origine
- [x] Favoris épinglés sur l'accueil (les onglets viendront avec le double volet)
- [x] Visionneuses intégrées : images (zoom, balayage, diaporama), audio et vidéo (Media3), PDF, texte et éditeur de texte
- [x] Gestionnaire d'apps : extraire l'APK (ou .apks) d'une app installée, partager, infos, désinstaller
- [x] Renommage en masse (motifs, numérotation, dates EXIF), utile pour les photos de chantier

Lot 2 — v0.4 :
- [x] Onglets (menu « Nouvel onglet », barre d'onglets dès deux onglets) et double volet (automatique sur tablette,
      paysage et TV ; réglable), glisser-déposer entre volets, « Vers l'autre volet », presse-papiers commun
- [x] Connexions FTP (FTPS explicite), SFTP (clé d'hôte retenue puis vérifiée) et WebDAV (Nextcloud, HTTPS)
      enregistrées, à côté des partages SMB ; copie d'un serveur à un autre via un dossier temporaire
- [x] Page web d'envoi et de réception (port 8080, clé de 6 caractères, QR code, ZIP d'un dossier, reprise par plages)
- [x] Android TV : lanceur leanback, bannière, navigation à gauche, double volet, anneau de focus, repli adb pour l'accès

Lot 3 — v0.5 : connexion directe téléphone ↔ TV (Filezz Link)
- [x] Même Wi-Fi : chaque Filezz dont le serveur tourne s'annonce (NSD) ; ajout possible par l'adresse
- [x] Appairage par code à 6 chiffres affiché par l'hôte (Transfert › Appairer un appareil, ou tout seul quand l'autre
      appareil touche « Appairer » et que Filezz est à l'écran), jeton gardé ensuite
- [x] Envoyer vers la TV : sélection de l'explorateur (Plus › Envoyer vers…), sélecteur de fichiers, « Partager » depuis
      n'importe quelle app ; arrivée dans Download/Filezz, notification et bannière « Ouvrir »
- [x] Parcourir la TV depuis le téléphone (et inversement) : l'appareil appairé est une connexion de type FILEZZ
- [x] Télécommande : D-pad, OK, Retour, Accueil, Fichiers, Transfert (pilote Filezz, pas les autres apps)
- [x] Retirer un appareil coupe son accès

Lot 4 — v0.6 : recevoir par Quick Share
- [x] Filezz (sur la TV, ou tout appareil où on l'active) apparaît dans le Quick Share des téléphones Android du même
      Wi-Fi, sans rien installer sur le téléphone (Filezz s'annonce « visible par tout le monde » : pas de mode Contacts)
- [x] Demande avec nom, fichiers, taille et code à comparer ; Accepter / Refuser (dialogue, ou notification)
- [x] Fichiers, texte et liens ; arrivée dans Download/Quick Share, bannière « Ouvrir », annulation des deux côtés
- [ ] Pas encore : envoyer depuis Filezz vers Quick Share, Wi-Fi Direct (sans box), mode « Contacts » (comptes Google)

Lot 5 — v0.7 : coffre et sauvegarde
- [x] Coffre chiffré : mot de passe (PBKDF2) et empreinte (Keystore), AES-256-GCM, noms chiffrés, Plus › Mettre au coffre
      (vérifié puis supprimé, sans corbeille), ouvrir / partager / sortir / renommer / supprimer, verrouillage auto,
      captures d'écran bloquées (FLAG_SECURE)
- [x] Sauvegarde automatique vers une connexion enregistrée (SMB, FTP, SFTP, WebDAV, appareil Filezz), dès que la
      destination répond (WorkManager, pas d'autorisation de localisation), jamais d'écrasement, envoi coupé repris
- [ ] Pas fait (choix de Mohamed) : cloud (Google Drive, OneDrive, Dropbox)

Lots suivants :
- [ ] Démarrage automatique du serveur sur la TV (au lancement de Filezz ou au démarrage de la TV) pour qu'elle soit
      toujours joignable
- [ ] Glisser-déposer depuis d'autres apps (fenêtres multiples, `dragAndDropTarget`)
- [ ] Clé SSH pour le SFTP, démarrage auto sur un Wi-Fi choisi, envoi au PC par « Partager vers Filezz »
- [x] Traductions : anglais, néerlandais, turc, russe, arabe, portugais (Brésil), espagnol, italien ; choix dans les réglages
- [ ] Widget d'accueil (espace libre, bouton serveur) et tuile de réglages rapides
- [x] Page « Soutenir Filezz » (Réglages) : dons facultatifs par Google Play Billing, consommés aussitôt, rien à
      débloquer ; hors Google Play, la page dit que les dons ne sont pas disponibles
- [ ] Publication Google Play : clé de production, politique « Accès à tous les fichiers » (déclaration file manager),
      déclaration du foreground service `specialUse`, fiche avec les visuels du canvas — état dans `store/play-console.md`
      (« État de la Play Console »)
