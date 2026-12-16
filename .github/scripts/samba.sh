#!/usr/bin/env bash
# Serveur Samba de test pour les tests SMB (JVM et E2E).
# Partage « partage », utilisateur « kanal », mot de passe « kanal-smb », port 445.
# L'émulateur Android le voit à l'adresse 10.0.2.2.
set -euo pipefail

sudo apt-get update -qq
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq samba netcat-openbsd >/dev/null

sudo mkdir -p /srv/kanal-smb
id kanal >/dev/null 2>&1 || sudo useradd -M -s /usr/sbin/nologin kanal
sudo chown kanal:kanal /srv/kanal-smb
sudo chmod 0775 /srv/kanal-smb

sudo tee /etc/samba/smb.conf >/dev/null <<'EOF'
[global]
   workgroup = WORKGROUP
   server role = standalone server
   server min protocol = SMB2_02
   map to guest = never
   disable netbios = yes
   smb ports = 445
   load printers = no
   printing = bsd
   printcap name = /dev/null
   disable spoolss = yes
   log file = /var/log/samba/log.%m
   log level = 1

[partage]
   path = /srv/kanal-smb
   browseable = yes
   read only = no
   valid users = kanal
   force user = kanal
   create mask = 0664
   directory mask = 0775
EOF

printf 'kanal-smb\nkanal-smb\n' | sudo smbpasswd -s -a kanal
sudo systemctl restart smbd || sudo service smbd restart

for _ in $(seq 1 30); do
  nc -z 127.0.0.1 445 && break
  sleep 1
done
nc -z 127.0.0.1 445
echo "Samba prêt sur le port 445"
