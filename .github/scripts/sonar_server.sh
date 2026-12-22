#!/usr/bin/env bash
# Démarre un SonarQube Community jetable sur cette machine (http://127.0.0.1:9000) et affiche son jeton d'analyse.
# Pas de compte, rien n'est envoyé ailleurs : le serveur disparaît avec la machine (runner GitHub ou poste local).
#
# Usage : SONAR_TOKEN=$(.github/scripts/sonar_server.sh)
set -euo pipefail

# SonarQube Community Build 26.12, épinglé par empreinte.
IMAGE="sonarqube:26.12.0.136340-community@sha256:823d10b1fb7b1524c9abd339f13caefbe52a5d1e26f5b3d436099b0aa7e941dc"
URL="http://127.0.0.1:9000"

api() { curl -sS --noproxy '*' --fail "$@"; }

docker rm -f filezz-sonar >/dev/null 2>&1 || true
docker run -d --name filezz-sonar -p 127.0.0.1:9000:9000 -e SONAR_ES_BOOTSTRAP_CHECKS_DISABLE=true "$IMAGE" >&2

for _ in $(seq 1 100); do
  if api "$URL/api/system/status" 2>/dev/null | grep -q '"status":"UP"'; then
    # Compte par défaut du serveur jetable, joignable depuis cette machine seulement.
    api -u admin:admin -X POST "$URL/api/user_tokens/generate" -d name=analyse \
      | python3 -c 'import json, sys; print(json.load(sys.stdin)["token"])'
    exit 0
  fi
  sleep 3
done
echo "SonarQube n'a pas démarré en 5 minutes" >&2
docker logs --tail 60 filezz-sonar >&2
exit 1
