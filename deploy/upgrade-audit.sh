#!/usr/bin/env bash
# One-time step when adding the Audit module to a server that already has data:
#  - creates audit_db (the init script only runs on an empty database volume)
#  - makes sure the Kafka topics exist (audit.events and audit.events.DLT)
#  - creates AUDIT_SIGNING_KEY in .env if it is missing (the key that signs the nightly checkpoints; never printed)
# Safe to run again.
set -euo pipefail
cd "$(dirname "$0")/.."
PGUSER_NAME="$(grep -E '^POSTGRES_USER=' .env 2>/dev/null | head -1 | cut -d= -f2- || true)"
PGUSER_NAME="${PGUSER_NAME:-isp}"
C="docker compose -f docker-compose.prod.yml"

if $C exec -T postgres psql -U "$PGUSER_NAME" -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='audit_db'" | grep -q 1; then
  echo "audit_db already exists"
else
  $C exec -T postgres psql -U "$PGUSER_NAME" -d postgres -c "CREATE DATABASE audit_db"
  echo "audit_db created"
fi

if grep -qE '^AUDIT_SIGNING_KEY=.+' .env 2>/dev/null; then
  echo "AUDIT_SIGNING_KEY already set"
else
  printf '\nAUDIT_SIGNING_KEY=%s\n' "$(openssl rand -hex 32)" >> .env
  echo "AUDIT_SIGNING_KEY created in .env (keep a copy of .env somewhere safe, away from this server)"
fi

$C run --rm kafka-init
echo "Done. Now build and start:  $C up -d --build"
