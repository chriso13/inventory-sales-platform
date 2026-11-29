#!/usr/bin/env bash
# One-time step when adding the Purchasing service (Phase 14) to a stack that already has data:
#  - creates purchasing_db (the init script only runs on an empty database volume)
#  - creates the Kafka topics purchasing.events and purchasing.events.DLT
# Safe to run again.
set -euo pipefail
cd "$(dirname "$0")/.."
source .env
C="docker compose -f docker-compose.prod.yml"
if $C exec -T postgres psql -U "${POSTGRES_USER:-isp}" -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='purchasing_db'" | grep -q 1; then
  echo "purchasing_db already exists"
else
  $C exec -T postgres psql -U "${POSTGRES_USER:-isp}" -d postgres -c "CREATE DATABASE purchasing_db"
  echo "purchasing_db created"
fi
$C run --rm kafka-init
echo "Topics ready. Now:  $C up -d --build    (or: bash deploy/up.sh)"
