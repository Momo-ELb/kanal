#!/usr/bin/env bash
# Captures de la fiche Google Play dans les 9 langues, sur l'émulateur déjà démarré (téléphone ou TV).
# Pour chaque langue : StoreShotsSetup enregistre la langue, puis StoreShotsTest (nouveau processus) prend les captures.
set -u
OUT="${1:-shots}"
RUNNER="be.elbejjati.filezz.app.test/androidx.test.runner.AndroidJUnitRunner"
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# Barre d'état propre : 10:00, batterie pleine, Wi-Fi, pas de notifications.
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" > /dev/null; }
demo enter
demo clock -e hhmm 1000
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e fully true
demo network -e mobile hide
demo notifications -e visible false
adb shell cmd uimode night no

for l in fr en nl tr ru ar pt es it; do
  echo "== $l"
  adb shell am instrument -w -e shots "$l" -e class be.elbejjati.filezz.app.StoreShotsSetup "$RUNNER" | tail -3
  adb shell am instrument -w -e shots "$l" -e class be.elbejjati.filezz.app.StoreShotsTest "$RUNNER" | tail -5
done
rm -rf "$OUT"; mkdir -p "$OUT"
adb pull /sdcard/0-FilezzShots/. "$OUT/"
find "$OUT" -name '*.png' | sort
