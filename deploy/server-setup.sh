#!/usr/bin/env bash
# One-time preparation of a fresh Ubuntu 22.04/24.04 server (run as root:  sudo bash deploy/server-setup.sh).
# Installs Docker, opens only SSH/HTTP/HTTPS, adds 2 GB swap as a safety net, enables automatic security updates.
set -euo pipefail
[ "$(id -u)" -eq 0 ] || { echo "Run as root (sudo)."; exit 1; }

export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get install -y ca-certificates curl git ufw fail2ban unattended-upgrades openssl

# Docker (official convenience script; includes the compose plugin)
if ! command -v docker >/dev/null; then curl -fsSL https://get.docker.com | sh; fi
systemctl enable --now docker

# Firewall: only SSH, HTTP (certificate challenge + redirect) and HTTPS are reachable from the internet.
ufw default deny incoming
ufw default allow outgoing
ufw allow 22/tcp
ufw allow 80/tcp
ufw allow 443/tcp
ufw allow 443/udp
ufw --force enable

# Swap (safety net, not a replacement for RAM)
if ! swapon --show | grep -q swapfile; then
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

systemctl enable --now fail2ban
dpkg-reconfigure -f noninteractive unattended-upgrades || true

echo
echo "Server ready. Memory: $(free -h | awk '/Mem:/ {print $2}')  (8 GB recommended)."
echo "Next: bash deploy/generate-secrets.sh <your-domain>"
