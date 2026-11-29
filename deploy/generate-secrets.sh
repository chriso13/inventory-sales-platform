#!/usr/bin/env bash
# Creates .env (passwords, domain) and the JWT key pair for THIS server. Run once from the project folder:
#   bash deploy/generate-secrets.sh 203-0-113-10.sslip.io
# Never commit .env or keys/*.pem (they are in .gitignore). Safe to run again: existing files are kept.
set -euo pipefail
cd "$(dirname "$0")/.."
DOMAIN="${1:-}"
[ -n "$DOMAIN" ] || { echo "Usage: bash deploy/generate-secrets.sh <domain>   (e.g. shop.example.com or 203-0-113-10.sslip.io)"; exit 1; }

# JWT keys: a NEW pair for this server (the development keys in the repository must never be used online)
mkdir -p keys
if [ ! -f keys/private.pem ]; then
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out keys/private.pem
  openssl rsa -pubout -in keys/private.pem -out keys/public.pem
  chmod 600 keys/private.pem      # containers run as root, so they can still read it; other users on the host cannot
  chmod 644 keys/public.pem
  echo "Created keys/private.pem and keys/public.pem"
fi

if [ -f .env ]; then
  echo ".env already exists, left untouched. Edit it by hand if needed."
  exit 0
fi

rand()  { openssl rand -base64 48 | tr -dc 'A-Za-z0-9' | head -c "$1"; }
ADMIN_PASSWORD="$(rand 14)-Aa1"

cat > .env <<ENV
# Generated $(date -u +%F). Keep this file private (chmod 600). Never commit it.
DOMAIN=$DOMAIN
TIMEZONE=America/New_York

POSTGRES_USER=isp
POSTGRES_PASSWORD=$(rand 32)
INTERNAL_API_KEY=$(rand 40)

# First login: user "admin" with this password; the system forces a change right away.
ADMIN_INITIAL_PASSWORD=$ADMIN_PASSWORD

# Card payments: mock = Approve/Decline buttons, stripe = real card form (use TEST keys while testing)
CARD_GATEWAY=mock
STRIPE_SECRET_KEY=
STRIPE_PUBLISHABLE_KEY=
STRIPE_WEBHOOK_SECRET=

# Email through a real provider (see docs/DEPLOYMENT.md, step "Email"). Leave empty to skip emails.
MAIL_HOST=smtp.gmail.com
MAIL_PORT=587
MAIL_USER=
MAIL_PASSWORD=
MAIL_AUTH=true
MAIL_STARTTLS=true
MAIL_FROM=
ENV
chmod 600 .env
echo
echo "Created .env for $DOMAIN"
echo "Admin login:  admin  /  $ADMIN_PASSWORD     <-- write it down now; you must change it at the first login."
