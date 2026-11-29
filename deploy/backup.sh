#!/usr/bin/env bash
# Dumps every database to /var/backups/isp (kept 14 days). Run by cron (see docs/DEPLOYMENT.md) or by hand.
set -euo pipefail
cd "$(dirname "$0")/.."
DIR="${BACKUP_DIR:-/var/backups/isp}"; mkdir -p "$DIR"
STAMP="$(date +%F_%H%M)"
for db in auth_db user_db product_db inventory_db sales_db payment_db credit_db branch_db purchasing_db customer_db reporting_db notification_db audit_db; do
  docker compose -f docker-compose.prod.yml exec -T postgres pg_dump -U "${POSTGRES_USER:-isp}" -Fc "$db" > "$DIR/${db}_${STAMP}.dump"
done
find "$DIR" -name '*.dump' -mtime +14 -delete
echo "Backup written to $DIR ($STAMP)"
