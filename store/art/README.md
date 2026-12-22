# Visuels de la fiche Google Play

Idée : le dossier de l'icône. Chaque affiche est un dossier dont l'onglet (section de l'app) avance d'un cran d'une affiche à
l'autre, avec l'écran de Filezz glissé dedans ; la carte importante de l'écran est agrandie sur place, sans être redessinée.

1. Captures brutes : lancer le workflow « Captures Google Play » (`store-shots.yml`, à la main ou en poussant sur la branche
   `store-shots`). Elles arrivent dans les pré-releases `shots-phone-N` et `shots-tv-N` (`StoreShotsTest`, 9 langues,
   téléphone Android 14 et TV Android 11). `store-shots.sh` pose les photos de `photos/` et, si l'émulateur accepte root,
   des gros fichiers et des adresses 192.168.1.x plausibles.
2. Affiches : `python3 store/art/gen.py <captures téléphone> <captures TV> <sortie> [langues]` (Python, Pillow, Playwright et
   Chrome ; `CHROME=` pour un autre chemin). Titres dans `captions.json`, noms des onglets repris de `i18n/<langue>.json`.
   Sortie : `feature/<langue>/` (1024 × 500), `phone/<langue>/` (8 affiches 1080 × 1920), `tv/<langue>/` (4 affiches 1920 × 1080).

Les affiches en ligne et le dernier bundle sont sur la branche technique `play-upload`. L'icône 512 × 512 et la bannière TV
1280 × 720 n'ont pas changé depuis la 1.0.0.

Polices : Space Grotesk et Inter (`app/src/main/res/font`), Inter cyrillique et Readex Pro arabe (`fonts/`, licence OFL, via
@fontsource). Photos : `photos/CREDITS.md`.
