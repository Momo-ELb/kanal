# Fiche Google Play — français

**Nom de l'app** (30 caractères max) : Filezz : fichiers et Wi-Fi

**Description courte** (80 caractères max) :
Explorateur de fichiers clair, avec transfert Wi-Fi vers ton PC en FTP et SFTP.

**Description complète** :

Filezz est un explorateur de fichiers simple et soigné pour Android, avec un serveur de transfert intégré :
envoie tes fichiers du téléphone au PC (et inversement) sur ton Wi-Fi, sans câble ni cloud.

EXPLORER
• Tout ton stockage : mémoire interne, carte SD et clé USB
• Liste ou grille, miniatures des photos et vidéos, icônes des APK
• Catégories : images, vidéos, audio, documents, APK, archives
• Tri par nom, date, taille ou type, fichiers cachés en option
• Recherche par nom dans un dossier et ses sous-dossiers

GÉRER
• Sélection multiple, copier, déplacer et coller avec progression
• Renommer, supprimer, créer un dossier, voir les détails
• Ouvrir avec l'app de ton choix ou partager en un geste

TRANSFÉRER EN WI-FI
• Serveur FTP et SFTP (chiffré) intégré
• Compatible FileZilla, WinSCP, Cyberduck et l'explorateur Windows
• Adresse et identifiants à copier en un geste
• Appareils connectés et fichiers reçus ou envoyés en direct
• Le serveur ne tourne que lorsque tu le lances, et s'arrête depuis la notification

RESPECT DE TA VIE PRIVÉE
• Aucune publicité, aucun traceur, aucun compte
• Tes fichiers ne quittent le téléphone que vers les appareils de ton réseau que tu autorises

Thème clair et sombre, qui suit les réglages de ton téléphone.

**Catégorie** : Outils
**Visuels** : icône 512 × 512, bannière 1024 × 500 et 5 captures 1080 × 1920 sur le canvas Claude Design.

> Fiches à jour dans les 9 langues de la Play Console : `store/listings/<langue>/` (title, short_description, full_description).
> Politique de confidentialité : https://claude.ai/artifact/QnxWt4vtfvxo9NhtzqdpW2

## Déclarations à prévoir dans la Play Console
- Accès à tous les fichiers (MANAGE_EXTERNAL_STORAGE) : usage « Gestionnaire de fichiers ».
- Foreground service `specialUse` : serveur FTP/SFTP local démarré par l'utilisateur.
- REQUEST_INSTALL_PACKAGES : ouvrir les fichiers APK depuis l'explorateur.
- QUERY_ALL_PACKAGES : gestionnaire d'apps (extraire l'APK) et nettoyage (APK déjà installés).
- Sécurité des données : aucune donnée collectée ni partagée (les dons passent par Google Play).
- Produits intégrés consommables : `tip_small` 0,99 €, `tip_medium` 2,99 €, `tip_large` 4,99 € (mêmes que Albumo).
