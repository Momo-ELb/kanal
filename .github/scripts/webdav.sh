#!/usr/bin/env bash
# Serveur WebDAV de test (rclone) pour RemoteFsTest et les tests E2E.
# Utilisateur « filezz », mot de passe « filezz-dav », port 8081. L'émulateur le voit en 10.0.2.2:8081.
set -euo pipefail

if ! command -v rclone >/dev/null; then
  sudo apt-get update -qq
  sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq rclone netcat-openbsd >/dev/null
fi
mkdir -p /tmp/filezz-dav
nohup rclone serve webdav /tmp/filezz-dav --addr 0.0.0.0:8081 --user filezz --pass filezz-dav > /tmp/rclone-webdav.log 2>&1 &

for _ in $(seq 1 30); do
  nc -z 127.0.0.1 8081 && break
  sleep 1
done
nc -z 127.0.0.1 8081
echo "WebDAV prêt sur le port 8081"
