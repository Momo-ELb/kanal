#!/usr/bin/env bash
# Filezz — clé d'importation Google Play, secrets GitHub et Filezz.aab signé, en une commande.
#
# À lancer une seule fois sur ton ordinateur (Linux, macOS, ou Git Bash sous Windows) :
#   bash store/cle-upload.sh
#
# Il faut : keytool (JDK, ou celui d'Android Studio, trouvé tout seul) et GitHub CLI connecté (`gh auth login`).
# Le script :
#   1. réutilise la clé d'importation ~/Filezz-cle-upload/filezz-upload.p12 (et son mot-de-passe.txt) si elle existe :
#      c'est le cas de celle remise par Claude, déjà utilisée pour le premier import — ne pas en créer une autre ;
#      sinon crée une clé avec le mot de passe que tu tapes (il n'est écrit nulle part) ;
#   2. enregistre les 4 secrets KANAL_* dans Momo-ELb/kanal ;
#   3. relance le build de main, attend la fin et télécharge Filezz.aab à côté de la clé.
# Ensuite : glisser Filezz.aab dans la Play Console (Production › brouillon 1.0.0 (10)).
# Garde filezz-upload.p12 et son mot de passe dans ton gestionnaire de mots de passe, jamais dans le dépôt.
set -euo pipefail

REPO="Momo-ELb/kanal"
DIR="${FILEZZ_KEY_DIR:-$HOME/Filezz-cle-upload}"
KS="$DIR/filezz-upload.p12"
ALIAS="upload"

say() { printf '\n\033[1m%s\033[0m\n' "$*"; }
die() { printf '\n\033[31mErreur : %s\033[0m\n' "$*" >&2; exit 1; }

# keytool : dans le PATH, sinon celui d'Android Studio.
KEYTOOL="$(command -v keytool || true)"
if [ -z "$KEYTOOL" ]; then
  for k in "/c/Program Files/Android/Android Studio/jbr/bin/keytool.exe" \
           "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/keytool" \
           "$HOME/android-studio/jbr/bin/keytool" "/opt/android-studio/jbr/bin/keytool" \
           "/snap/android-studio/current/jbr/bin/keytool"; do
    [ -x "$k" ] && KEYTOOL="$k" && break
  done
fi
[ -n "$KEYTOOL" ] || die "keytool introuvable : installe un JDK ou Android Studio."

if [ -z "${FILEZZ_SKIP_GH:-}" ]; then
  command -v gh >/dev/null || die "GitHub CLI (gh) introuvable : https://cli.github.com puis « gh auth login »."
  gh auth status >/dev/null 2>&1 || die "GitHub CLI n'est pas connecté : lance « gh auth login »."
fi

mkdir -p "$DIR"

# 1. Clé d'importation
if [ -f "$KS" ]; then
  say "Clé existante réutilisée : $KS"
  # La clé déjà utilisée pour le premier import dans la Play Console : c'est elle qu'il faut garder.
  if [ -f "$DIR/mot-de-passe.txt" ]; then
    FILEZZ_PW="$(tr -d '\r\n' < "$DIR/mot-de-passe.txt")"
  else
    read -rsp "Mot de passe de la clé : " FILEZZ_PW; echo
  fi
  export FILEZZ_PW
  "$KEYTOOL" -list -keystore "$KS" -storetype PKCS12 -storepass:env FILEZZ_PW -alias "$ALIAS" >/dev/null 2>&1 \
    || die "mot de passe refusé par la clé existante."
else
  say "1/3 — Création de la clé d'importation"
  echo "Choisis un mot de passe solide (12 caractères ou plus) et garde-le dans ton gestionnaire de mots de passe."
  while :; do
    read -rsp "Mot de passe : " FILEZZ_PW; echo
    read -rsp "Encore une fois : " FILEZZ_PW2; echo
    [ "$FILEZZ_PW" = "$FILEZZ_PW2" ] && [ ${#FILEZZ_PW} -ge 12 ] && break
    echo "Les deux ne correspondent pas, ou moins de 12 caractères. Recommence."
  done
  unset FILEZZ_PW2
  export FILEZZ_PW
  "$KEYTOOL" -genkeypair -storetype PKCS12 -keystore "$KS" -alias "$ALIAS" \
    -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Mohamed Lb, C=BE" \
    -storepass:env FILEZZ_PW -keypass:env FILEZZ_PW >/dev/null
  chmod 600 "$KS" 2>/dev/null || true
  echo "Clé créée : $KS"
fi

if [ -n "${FILEZZ_SKIP_GH:-}" ]; then
  "$KEYTOOL" -list -v -keystore "$KS" -storetype PKCS12 -storepass:env FILEZZ_PW | grep -E "Alias|SHA256:" || true
  exit 0
fi

# 2. Secrets GitHub (lus sur l'entrée standard : rien ne passe dans la ligne de commande)
say "2/3 — Secrets GitHub de $REPO"
base64 < "$KS" | tr -d '\n\r' | gh secret set KANAL_KEYSTORE_B64 -R "$REPO"
printf '%s' "$FILEZZ_PW" | gh secret set KANAL_STORE_PASSWORD -R "$REPO"
printf '%s' "$FILEZZ_PW" | gh secret set KANAL_KEY_PASSWORD -R "$REPO"
printf '%s' "$ALIAS"     | gh secret set KANAL_KEY_ALIAS -R "$REPO"
unset FILEZZ_PW
gh secret list -R "$REPO" | grep KANAL_ || true

# 3. Build de main avec la clé, puis téléchargement de Filezz.aab
say "3/3 — Build de main (environ 15 minutes)"
BEFORE="$(gh run list -R "$REPO" -w build.yml -b main -L 1 --json databaseId -q '.[0].databaseId' 2>/dev/null || true)"
gh workflow run build.yml -R "$REPO" --ref main
RUN=""
for _ in $(seq 1 30); do
  sleep 5
  RUN="$(gh run list -R "$REPO" -w build.yml -b main -L 1 --json databaseId -q '.[0].databaseId')"
  [ -n "$RUN" ] && [ "$RUN" != "$BEFORE" ] && break
done
[ -n "$RUN" ] && [ "$RUN" != "$BEFORE" ] || die "le build n'a pas démarré : regarde l'onglet Actions du dépôt."
gh run watch "$RUN" -R "$REPO" --exit-status --interval 30 || die "le build a échoué : https://github.com/$REPO/actions/runs/$RUN"

TAG="$(gh release list -R "$REPO" -L 1 --exclude-pre-releases --json tagName -q '.[0].tagName')"
gh release download "$TAG" -R "$REPO" -p Filezz.aab -D "$DIR" --clobber \
  || die "pas de Filezz.aab dans la release $TAG (étape App Bundle sautée ?)."

say "Terminé"
echo "Filezz.aab : $DIR/Filezz.aab"
echo "Glisse-le dans la Play Console : Tester et publier › Production › brouillon « 1.0.0 (10) » › Importer."
