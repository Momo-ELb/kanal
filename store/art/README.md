# Visuels de la fiche Google Play

1. Captures brutes : pousser sur la branche `store-shots` (workflow « Captures Google Play ») ; les captures arrivent
   dans les pré-releases `shots-phone-N` et `shots-tv-N` (`StoreShotsTest`, 9 langues, téléphone Android 14 et TV Android 11).
2. Cadrage et légendes : `python3 store/art/gen.py <captures téléphone> <captures TV> <sortie>` puis
   `node store/art/render.js <sortie>/_jobs.json` (Playwright + Chromium). Légendes dans `captions.json`.
   Sortie : `icon-512.png`, `feature/<langue>.png` (1024 × 500), `phone/<langue>/` (1080 × 1920),
   `tv/<langue>/` (1920 × 1080), `tv-banner.png` (1280 × 720).

Polices : Space Grotesk et Inter (`app/src/main/res/font`), Noto Sans Arabic (`fonts/`, licence OFL, via @fontsource).
