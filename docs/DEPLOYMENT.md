# Deploying the platform online (test environment)

Goal: run the complete system (12 Java services, Postgres, Kafka, Redis, Angular UI) on one small server with a real HTTPS address,
so you can test it from any browser or phone and let others try it. Estimated time: 1 hour, mostly waiting for the first build.

## 1. Where to host it

The system needs about **6 GB of RAM** when running (12 JVMs + Kafka + Postgres), so a "free tiny VM" (1 GB) does not work.
The simplest and cheapest honest option is **one 8 GB virtual server with Docker Compose**.

| Option | Approx. cost | Verdict |
|---|---|---|
| **Hetzner Cloud CX33** (4 vCPU, 8 GB, Europe/US) | about 9-10 USD per month, billed per hour | **Recommended.** Cheapest paid server that fits; destroy it when you stop testing and you pay only the hours used. |
| Oracle Cloud "Always Free" ARM | 0 USD | Free, but the free allowance was reportedly reduced in June 2026, ARM servers are often "out of capacity", and accounts get suspended. Our images are multi-arch (Temurin), so it works if you obtain a machine. Not recommended for a first deploy. |
| DigitalOcean 8 GB droplet | about 48 USD per month | Easy interface, but 4-5 times more expensive. The free credit is small. |
| AWS Lightsail 8 GB | about 40 USD per month | Same idea, higher price. |

Prices change: check them on the provider page before ordering.
Sources: [Hetzner price adjustment](https://docs.hetzner.com/general/infrastructure-and-availability/price-adjustment/),
[DigitalOcean free credit](https://findstack.com/resources/digitalocean-free-credit),
[Oracle free tier limits](https://infoq.com/news/2026/07/oracle-cloud-free-tier-limits/).

The rest of this guide uses Hetzner; any Ubuntu 24.04 server with 8 GB RAM works the same way.

## 2. Create the server

1. Create an account on https://www.hetzner.com/cloud (identity check and a card are required).
2. New project, then **Add Server**: location nearest to you, image **Ubuntu 24.04**, type **CX33** (4 vCPU / 8 GB), IPv4 enabled.
3. Under **SSH keys** add your public key. On Windows PowerShell:
   ```powershell
   ssh-keygen -t ed25519
   Get-Content $env:USERPROFILE\.ssh\id_ed25519.pub      # paste this into Hetzner
   ```
4. Create the server and copy its public IPv4 address, for example `203.0.113.10`.
5. (Recommended) In the Hetzner **Firewall** menu allow only inbound TCP 22, 80, 443 and UDP 443, and attach it to the server.

## 3. Choose the address (HTTPS needs a name, not a bare IP)

- **With a domain**: create a DNS record `A  test.yourdomain.com  ->  203.0.113.10`. Your address is `test.yourdomain.com`.
- **Without a domain (free)**: use sslip.io, which resolves any IP written in the name. For `203.0.113.10` the address is
  `203-0-113-10.sslip.io`. Let's Encrypt can issue a certificate for it.

Keep this name; it is called `DOMAIN` below.

## 4. Connect and prepare the server

```powershell
ssh root@203.0.113.10
```

## 5. Put the code on the server

Option A, private GitHub repository (best, makes updates easy): push the project, then on the server
`git clone https://github.com/<you>/<repo>.git /opt/isp` (use a personal access token as password for a private repo).

Option B, copy a package from Windows. In the project folder run:
```powershell
powershell -ExecutionPolicy Bypass -File deploy\package.ps1     # creates ..\isp-deploy.tar.gz
scp ..\isp-deploy.tar.gz root@203.0.113.10:/root/
```
Then on the server:
```bash
mkdir -p /opt && tar -xzf /root/isp-deploy.tar.gz -C /opt && mv /opt/inventory-sales-platform /opt/isp
```
The package never contains `.env`, keys or node_modules.

## 6. Install Docker, firewall, swap

```bash
cd /opt/isp
sudo bash deploy/server-setup.sh
```
This installs Docker, enables the firewall (22/80/443), adds 2 GB swap and automatic security updates.

## 7. Generate secrets and configuration

```bash
bash deploy/generate-secrets.sh 203-0-113-10.sslip.io        # your DOMAIN
```
It creates the JWT key pair in `keys/` and the file `.env` with random passwords, and **prints the admin login** (user `admin`).
Write that password down. You must change it at the first login.

Now edit `.env` (`nano .env`):

| Variable | What to put |
|---|---|
| `CARD_GATEWAY` | `mock` (card payments approved by hand in the UI) or `stripe` (real Stripe test cards) |
| `STRIPE_SECRET_KEY`, `STRIPE_PUBLISHABLE_KEY` | Stripe **sandbox** keys `sk_test_...` / `pk_test_...` (only when `CARD_GATEWAY=stripe`) |
| `STRIPE_WEBHOOK_SECRET` | see step 7b |
| `MAIL_USER`, `MAIL_PASSWORD`, `MAIL_FROM` | Gmail address and a 16-character **App password** (Google account, Security, 2-Step Verification, App passwords). Leave empty to keep emails off. |

**7b. Stripe webhook (only for CARD_GATEWAY=stripe).** In the Stripe dashboard (sandbox), Developers, Webhooks, add endpoint
`https://<DOMAIN>/api/v1/payments/stripe/webhook`, events `payment_intent.succeeded`, `payment_intent.payment_failed`,
`payment_intent.canceled`. Copy its signing secret `whsec_...` into `STRIPE_WEBHOOK_SECRET`. Test card: `4242 4242 4242 4242`, any future date, any CVC.
The webhook can only be registered after the site is online, so first deploy with `mock`, then switch (step 11).

## 8. Build

```bash
bash deploy/build.sh
```
Builds all services with Maven in a container and then the Docker images. 8-15 minutes the first time.

## 9. Start

```bash
bash deploy/up.sh
```
The first start takes 3-6 minutes (database migrations, 12 JVMs). The script waits and prints `UP: https://<DOMAIN>`.
Caddy obtains the HTTPS certificate automatically on the first request (ports 80 and 443 must be reachable).

Check everything: `docker compose -f docker-compose.prod.yml ps` (all `running`/`healthy`).

## 10. First test

1. Open `https://<DOMAIN>` and log in as `admin` with the printed password; choose a new password (10+ characters, letter and digit).
2. Optional automatic check from your Windows machine:
   ```powershell
   cd e2e
   $env:APP_URL="https://<DOMAIN>"; $env:API_URL="https://<DOMAIN>"; $env:ADMIN_PASSWORD="<new password>"
   npm install; npx playwright install chromium; npm run smoke
   ```
3. Optional demo data: `powershell -ExecutionPolicy Bypass -File scripts\seed-demo-data.ps1 -Api https://<DOMAIN> -Password "<new password>"`.
4. Follow `docs/TEST-PLAN.md`. Open the site on your phone to test the mobile layout.

## 10b. Adding the Customer Credit module to a server that already runs

```bash
cd ~/inventory-sales-platform          # after uploading and unzipping the phase 12 zip over the project
bash deploy/upgrade-credit.sh          # creates credit_db and the credit.events topics (once; safe to repeat)
bash deploy/build.sh                   # builds all services and images
bash deploy/up.sh                      # recreates the changed containers
```
Then sign out and in again in the browser (new permissions), and open *Customer credit*.
The credit-service database is included in `deploy/backup.sh`.

## 10c. Adding the Branch service (Phase 13a) to a server that already runs

```bash
cd ~/inventory-sales-platform          # after unzipping the phase 13a zip over the project
bash deploy/upgrade-branch.sh          # creates branch_db and the branch.events topics (once; safe to repeat)
bash deploy/build.sh
bash deploy/up.sh
```
Then sign out and in again (new permissions). One more service runs (about 400 MB); `deploy/backup.sh` now includes `branch_db`. Check memory with `docker stats --no-stream` before adding more services.

## 11. Switching to Stripe test cards / email later

Edit `.env`, then `bash deploy/up.sh` (only changed services restart). Then in the app: Emails, Send test email.

## 12. Daily operation

| Task | Command (in `/opt/isp`) |
|---|---|
| Status | `docker compose -f docker-compose.prod.yml ps` |
| Logs of one service | `docker compose -f docker-compose.prod.yml logs -f --tail=100 sales-service` |
| Restart one service | `docker compose -f docker-compose.prod.yml restart sales-service` |
| Memory use | `docker stats --no-stream` |
| Update to new code | upload/pull code, `bash deploy/build.sh`, `bash deploy/up.sh` |
| Backup now | `bash deploy/backup.sh` (dumps to `/var/backups/isp`, keeps 14 days) |
| Nightly backup | `crontab -e` then add `0 3 * * * cd /opt/isp && bash deploy/backup.sh >> /var/log/isp-backup.log 2>&1` |
| Restore one database | stop its service, `bash deploy/restore.sh sales_db <dump file>`, start it |

Rollback: keep the previous code folder (or git tag), check it out, run build and up again. Database migrations only move forward,
so restore a backup if a migration must be undone.

## 13. Troubleshooting

| Symptom | Likely cause and fix |
|---|---|
| Browser shows a certificate error | DNS not pointing to the server yet, or ports 80/443 blocked (Hetzner firewall). Check `docker compose -f docker-compose.prod.yml logs caddy`. Let's Encrypt allows only a few attempts per hour; wait before retrying. |
| `up.sh` says "Not answering yet" | Services are still starting; wait 3 more minutes and run `ps`. Look at `logs --tail=50 api-gateway eureka-server config-server`. |
| A service restarts in a loop | `docker compose ... logs --tail=100 <service>`. Exit by memory (`OutOfMemory`): raise its limit in `docker-compose.prod.yml` (the reporting service is the largest) or use a 16 GB server. |
| Login works but pages show "Cannot reach the server" | Gateway or a downstream service is down; check `ps`. |
| Emails "Service Unavailable" | notification-service not running or not yet registered in Eureka (wait 1 minute), then check `MAIL_*` values (Gmail needs an App password). |
| Stripe card form says processor could not complete | Wrong keys (the publishable key must start with `pk_test_`), or webhook secret missing. |
| Disk full | `docker system prune -f` and delete old dumps in `/var/backups/isp`. |

## 14. Stop paying

Hetzner bills per hour while the server exists, even when powered off. To stop billing: take a backup (`deploy/backup.sh`, copy
`/var/backups/isp` to your PC with `scp`), then **Delete** the server in the console (or make a snapshot, cheap, and delete the server).

## What was and was not verified

The compose file passes `docker compose config`; the production frontend build and its Content-Security-Policy were checked in a browser;
the secrets script was run. The Docker image builds, the nginx configuration and a full run on a real server were **not** executed
in the authoring environment, so expect to fix small things on the first deploy (use the troubleshooting table and send me the logs).

## Adding the purchasing service (Phase 14a)
```bash
bash deploy/upgrade-purchasing.sh    # creates purchasing_db and the purchasing.events topics (once; safe to repeat)
bash deploy/up.sh
```
`deploy/backup.sh` now includes `purchasing_db`. One more service (about 400 MB). Existing suppliers are copied from product-service on first start.

