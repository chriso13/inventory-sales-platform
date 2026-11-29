#!/usr/bin/env bash
# Starts (or updates) the whole stack and waits until the gateway answers.
set -euo pipefail
cd "$(dirname "$0")/.."
docker compose -f docker-compose.prod.yml up -d
source .env
echo "Waiting for the application (the first start takes 3-6 minutes: 12 Java services, database migrations)..."
for i in $(seq 1 90); do
  if curl -fsS "https://${DOMAIN}/actuator/health/liveness" >/dev/null 2>&1; then
    echo "UP:  https://${DOMAIN}"; exit 0
  fi
  sleep 5
done
echo "Not answering yet. Check:  docker compose -f docker-compose.prod.yml ps   and   docker compose -f docker-compose.prod.yml logs --tail=50 api-gateway caddy"
exit 1
