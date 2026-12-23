#!/bin/sh
# Checks and bundles the server and the Mini App on this machine and (re)starts it on the server over SSH.
# Needs .deploy.env (see .deploy.env.example) and ~/curl-cards/.env on the server.
set -eu
cd "$(dirname "$0")"
. ./.deploy.env

for part in server app; do (cd $part && { [ -d node_modules ] || npm ci; }); done
(cd app && npm run -s typecheck && npm run -s build) & app=$!
(cd server && npm run -s typecheck && npm run -s build) & server=$!
(cd server && npm test --silent >/dev/null) & tests=$!
wait $app; wait $server; wait $tests

if [ -n "$(dig +short "$CARDS_HOST")" ]; then routed=true; else
  routed=false
  echo "NOTE: $CARDS_HOST has no DNS record yet: starting without the public route."
fi

COPYFILE_DISABLE=1 tar -cf - docker-compose.yml Dockerfile -C server/dist server.mjs -C ../../app dist |
  ssh "$CARDS_SSH" "set -eu
    cd ~/curl-cards
    rm -rf dist
    tar -xf -
    grep -q '^CARDS_HOST=' .env || printf '\nCARDS_HOST=%s\n' '$CARDS_HOST' >> .env
    CARDS_ROUTED=$routed docker compose up -d --build --remove-orphans
    sleep 8
    docker compose ps --format '{{.Name}}: {{.Status}}'
    docker compose logs --tail 5 --no-log-prefix"
