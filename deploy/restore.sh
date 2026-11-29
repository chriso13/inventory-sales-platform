#!/usr/bin/env bash
# Restores ONE database from a dump:  bash deploy/restore.sh sales_db /var/backups/isp/sales_db_2026-11-10_0300.dump
# Stop the services that use it first (docker compose -f docker-compose.prod.yml stop sales-service), start them afterwards.
set -euo pipefail
cd "$(dirname "$0")/.."
DB="${1:?database name}"; FILE="${2:?dump file}"
docker compose -f docker-compose.prod.yml exec -T postgres dropdb -U "${POSTGRES_USER:-isp}" --if-exists "$DB"
docker compose -f docker-compose.prod.yml exec -T postgres createdb -U "${POSTGRES_USER:-isp}" "$DB"
docker compose -f docker-compose.prod.yml exec -T postgres pg_restore -U "${POSTGRES_USER:-isp}" -d "$DB" --no-owner < "$FILE"
echo "Restored $DB from $FILE"
