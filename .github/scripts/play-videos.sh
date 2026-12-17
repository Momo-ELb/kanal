#!/usr/bin/env bash
# Vidéos des déclarations Google Play, sur l'émulateur téléphone déjà démarré (workflow play-videos.yml).
# Pour chaque vidéo : screenrecord filme pendant que PlayVideosTest déroule la fonction, puis ffmpeg ajoute
# une légende en anglais. Sortie : <dossier>/apps.mp4, install.mp4, server.mp4.
set -u
OUT="${1:-videos}"
RUNNER="be.elbejjati.filezz.app.test/androidx.test.runner.AndroidJUnitRunner"
PKG="be.elbejjati.filezz.app"
FONT=/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf
rm -rf "$OUT"; mkdir -p "$OUT/raw"

adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure anr_show_background 0
adb shell input keyevent KEYCODE_HOME
sleep 45
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null

# Barre d'état propre (demo mode) et thème clair.
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" > /dev/null; }
demo enter
demo clock -e hhmm 1000
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e fully true
demo network -e mobile hide
adb shell cmd uimode night no

# Anglais, fichiers de démonstration, autorisations (comme pour les captures de la fiche).
adb shell am instrument -w -e shots en -e class be.elbejjati.filezz.app.StoreShotsSetup "$RUNNER" | tail -2
# Un vrai APK dans Download pour la vidéo « install », et Filezz autorisé à demander une installation.
adb shell "cp \$(pm path $PKG | head -1 | cut -d: -f2) /sdcard/Download/Filezz-1.0.0.apk"
adb shell appops set $PKG REQUEST_INSTALL_PACKAGES allow

# Légende en anglais, une ligne par drawtext (pas de « : » ni d'apostrophe : ce sont des séparateurs de ffmpeg).
caption() {
  case "$1" in
    apps) printf '%s\n' "Filezz app manager lists the installed apps" "so the user can extract, share or uninstall them" "(QUERY_ALL_PACKAGES)" ;;
    install) printf '%s\n' "Opening an APK file in the Filezz explorer," "the Android installer asks the user to confirm" "(REQUEST_INSTALL_PACKAGES)" ;;
    server) printf '%s\n' "Local Wi-Fi file server (FTP / SFTP) started" "by the user, it keeps running with a" "notification until the user taps Stop" "(FOREGROUND_SERVICE_SPECIAL_USE)" ;;
  esac
}
filters() {
  local n i=0 vf
  mapfile -t lines < <(caption "$1")
  n=${#lines[@]}
  vf="drawbox=x=0:y=ih-60-$n*34-18:w=iw:h=$n*34+26:color=0x0F1218@0.85:t=fill"
  for l in "${lines[@]}"; do
    vf="$vf,drawtext=fontfile=$FONT:text='$l':fontcolor=white:fontsize=24:x=(w-text_w)/2:y=h-60-$n*34+$i*34"
    i=$((i+1))
  done
  printf '%s' "$vf"
}

for v in apps install server; do
  echo "== $v"
  adb shell am force-stop $PKG
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null
  adb shell input keyevent KEYCODE_HOME
  sleep 3
  adb shell rm -f /sdcard/$v.mp4
  adb shell screenrecord --bit-rate 8000000 --size 720x1280 --time-limit 170 /sdcard/$v.mp4 &
  REC=$!
  sleep 2
  adb shell am instrument -w -e video "$v" -e class be.elbejjati.filezz.app.PlayVideosTest "$RUNNER" \
    | grep -E "OK|FAIL|Error|at be\.|Exception|Tests run" | head -8
  sleep 1
  adb shell pkill -INT screenrecord || true
  wait $REC 2>/dev/null || true
  sleep 3
  adb pull /sdcard/$v.mp4 "$OUT/raw/$v.mp4"
  ffmpeg -loglevel error -y -i "$OUT/raw/$v.mp4" -vf "$(filters "$v")" \
    -c:v libx264 -preset veryfast -crf 23 -pix_fmt yuv420p -movflags +faststart -an "$OUT/$v.mp4"
  ffprobe -v error -show_entries format=duration -of csv=p=0 "$OUT/$v.mp4"
done
ls -la "$OUT"
# Si les vidéos finales manquent, publier au moins les brutes pour comprendre.
ls "$OUT"/*.mp4 >/dev/null 2>&1 || cp "$OUT"/raw/*.mp4 "$OUT"/ 2>/dev/null || true
