#!/bin/sh
# Bundles the server on this machine and (re)starts it on the server over SSH.
# Needs .deploy.env (see .deploy.env.example) and ~/curl-cards/.env on the server.
set -eu
cd "$(dirname "$0")"
. ./.deploy.env

(cd server && { [ -d node_modules ] || npm ci; } && npm run -s typecheck && npm test --silent >/dev/null && npm run -s build)

if [ -n "$(dig +short "$CARDS_HOST")" ]; then routed=true; else
  routed=false
  echo "NOTE: $CARDS_HOST has no DNS record yet: starting without the public route."
fi

COPYFILE_DISABLE=1 tar -cf - docker-compose.yml Dockerfile -C server/dist server.mjs |
  ssh "$CARDS_SSH" "set -eu
    cd ~/curl-cards
    tar -xf -
    grep -q '^CARDS_HOST=' .env || printf '\nCARDS_HOST=%s\n' '$CARDS_HOST' >> .env
    CARDS_ROUTED=$routed docker compose up -d --build --remove-orphans
    sleep 8
    docker compose ps --format '{{.Name}}: {{.Status}}'
    docker compose logs --tail 5 --no-log-prefix"
