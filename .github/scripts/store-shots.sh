#!/usr/bin/env bash
# Captures de la fiche Google Play dans les 9 langues, sur l'émulateur déjà démarré (téléphone ou TV).
# Pour chaque langue : StoreShotsSetup enregistre la langue, puis StoreShotsTest (nouveau processus) prend les captures.
set -u
OUT="${1:-shots}"
RUNNER="be.elbejjati.filezz.app.test/androidx.test.runner.AndroidJUnitRunner"
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# Émulateur lent : on cache les boîtes « … ne répond pas » et on laisse le système se calmer.
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure anr_show_background 0
adb shell input keyevent KEYCODE_HOME
sleep 45
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null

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
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null
  adb shell am instrument -w -e shots "$l" -e class be.elbejjati.filezz.app.StoreShotsTest "$RUNNER" | grep -E "OK|FAIL|Error|at be\.|Exception|Tests run" | head -8
done
rm -rf "$OUT"; mkdir -p "$OUT"
adb pull /sdcard/Android/data/be.elbejjati.filezz.app/files/shots/. "$OUT/"
find "$OUT" -name '*.png' | sort
