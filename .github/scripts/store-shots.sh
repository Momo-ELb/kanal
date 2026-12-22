#!/usr/bin/env bash
# Captures de la fiche Google Play dans les 9 langues, sur l'émulateur déjà démarré (téléphone ou TV).
# Avant : photos de store/art/photos, gros fichiers et adresses 192.168.1.x (si l'image de l'émulateur accepte root).
# Pour chaque langue : StoreShotsSetup enregistre la langue, puis StoreShotsTest (nouveau processus) prend les captures.
set -u
OUT="${1:-shots}"
RUNNER="be.elbejjati.filezz.app.test/androidx.test.runner.AndroidJUnitRunner"
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# Root (images google_apis et TV) : facultatif, sans lui les captures gardent les adresses et le stockage de l'émulateur.
adb root || true
sleep 5
adb wait-for-device
echo "adb : $(adb shell id -u)"
if [ "$(adb shell id -u | tr -d '\r')" = 0 ]; then
  # Le NAS (Samba, WebDAV) du runner en 192.168.1.10 ; le PC, le Raspberry Pi et la TV sont Filezz lui-même.
  adb shell iptables -t nat -A OUTPUT -d 192.168.1.10 -j DNAT --to-destination 10.0.2.2 || true
  for ip in 20 25 30; do adb shell ip addr add "192.168.1.$ip/32" dev lo || true; done
  # Espace occupé plausible : blocs réservés sans rien écrire.
  if [[ "$OUT" == *phone* ]]; then
    big() { adb shell "mkdir -p /data/media/0/$(dirname "$1") && fallocate -l $2 /data/media/0/$1 && chown -R media_rw:media_rw /data/media/0/$(dirname "$1") && touch -d $3 /data/media/0/$1" || true; }
    big Movies/Film_2026.mkv 3900000000 2026-11-21T20:14:00
    big Movies/GoPro_0815.mp4 2400000000 2026-08-15T17:02:00
    big Movies/Drone_0622.mp4 1300000000 2026-06-22T11:40:00
    big Music/Live_2025.flac 940000000 2026-03-04T09:00:00
    big Documents/Archive_2024.7z 1100000000 2026-01-09T18:30:00
    big Pictures/RAW/Album_ete.tif 760000000 2026-08-30T21:12:00
  fi
fi
adb shell mkdir -p /sdcard/DCIM/Camera
for f in store/art/photos/IMG_*.jpg; do
  n=$(basename "$f"); adb push "$f" "/sdcard/DCIM/Camera/$n" > /dev/null
  adb shell touch -d "${n:4:4}-${n:8:2}-${n:10:2}T${n:13:2}:${n:15:2}:${n:17:2}" "/sdcard/DCIM/Camera/$n" || true
done
adb shell content call --uri content://media --method scan_volume --arg external_primary || true
adb shell ls -la /sdcard/DCIM/Camera | head -5
adb shell df -h /sdcard | tail -1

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
# Nom de l'appareil montré par « Appairer un appareil » (sinon « AOSP TV on x86 »).
if [[ "$OUT" == *tv* ]]; then adb shell settings put global device_name "TV"; fi

for l in fr en nl tr ru ar pt es it; do
  echo "== $l"
  adb shell am instrument -w -e shots "$l" -e class be.elbejjati.filezz.app.StoreShotsSetup "$RUNNER" | tail -3
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null
  adb shell am instrument -w -e shots "$l" -e class be.elbejjati.filezz.app.StoreShotsTest "$RUNNER" | grep -E "OK|FAIL|Error|at be\.|Exception|Tests run" | head -8
done
rm -rf "$OUT"; mkdir -p "$OUT"
adb exec-out run-as be.elbejjati.filezz.app tar -cf - -C files/shots . | tar -xf - -C "$OUT"
find "$OUT" -name '*.png' | sort
