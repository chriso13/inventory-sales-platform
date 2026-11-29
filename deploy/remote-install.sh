#!/usr/bin/env bash
# Runs ON the Google Cloud VM (as root). Called by scripts/deploy-gcp.ps1:  sudo bash /tmp/remote-install.sh <domain>
# Safe to run again: code is refreshed, .env and keys are kept, containers are rebuilt and restarted.
set -euo pipefail
DOMAIN="${1:?usage: remote-install.sh <domain>}"
export DEBIAN_FRONTEND=noninteractive

apt-get update -y
apt-get install -y rsync

rm -rf /opt/isp-incoming && mkdir -p /opt/isp-incoming /opt/isp
tar -xzf /tmp/isp-deploy.tar.gz -C /opt/isp-incoming
SRC="$(ls -d /opt/isp-incoming/*/ | head -1)"
rsync -a --exclude=.env --exclude=keys/ "$SRC" /opt/isp/
rm -rf /opt/isp-incoming /tmp/isp-deploy.tar.gz

cd /opt/isp
find deploy -name '*.sh' -exec sed -i 's/\r$//' {} +     # in case the files were packed on Windows

bash deploy/server-setup.sh
bash deploy/generate-secrets.sh "$DOMAIN"
bash deploy/build.sh
bash deploy/up.sh
