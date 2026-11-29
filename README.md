# Chrisoflow (inventory and sales platform) - Phase 1 (Infrastructure)

## Run locally (IntelliJ + Docker)
1. Start dependencies only:
   `docker compose up -d postgres kafka kafka-init redis zipkin mailpit kafka-ui`
2. Start in this order from IntelliJ (working directory = the PROJECT ROOT (IntelliJ default)):
   1. `discovery-server`  -> http://localhost:8761
   2. `config-server`     -> http://localhost:8888/application/default
   3. `api-gateway`       -> http://localhost:8080/actuator/health
3. Or fully containerized:
   `mvn clean package -DskipTests && docker compose up --build`

## Verify
- Eureka dashboard lists API-GATEWAY.
- `curl localhost:8888/api-gateway/default` returns merged shared + gateway config.
- `curl localhost:8080/actuator/health` -> {"status":"UP"}
- Kafka UI http://localhost:8090 shows the topics. Zipkin: http://localhost:9411

## Conventions for all future services
- Ports 8081+; Eureka name = route target in config-repo/api-gateway.yml (e.g. AUTH-SERVICE).
- New service = module in parent pom + config-repo/<name>.yml + database in docker/init-databases.sql.
- Events go to `<domain>.events` topics with a `.DLT` dead-letter topic.

---
# Phase 2 - Authentication and User Management

New modules: `libs/common`, `services/auth-service` (8081), `services/user-service` (8082).
Dev JWT keys are in `keys/` (regenerate with `scripts/generate-keys.sh`; never reuse them outside dev).

## Run
1. Dependencies + Phase 1 services as before (postgres must be up: the init script creates `auth_db` and `user_db`).
2. `mvn clean install -DskipTests` at the root (builds `common` first).
3. Start `auth-service` and `user-service` from IntelliJ (working dir = project root).
   `docker compose up --build` runs everything instead.

## Try it (through the gateway)
```bash
# 1. Sign in as the seeded admin (password from ADMIN_INITIAL_PASSWORD, default below)
curl -s localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"ChangeMe#2026x"}'
# -> accessToken, refreshToken, mustChangePassword=true

# 2. Change the initial password (all sessions are revoked, sign in again)
curl -s -X POST localhost:8080/api/v1/auth/change-password -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"currentPassword":"ChangeMe#2026x","newPassword":"My-new-Passw0rd"}'

# 3. Create a cashier who prefers French
curl -s -X POST localhost:8080/api/v1/users -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"username":"marie","email":"marie@example.com","fullName":"Marie Joseph","language":"fr",
       "password":"Temp-Passw0rd-1","roles":["CASHIER"]}'

# 4. Errors are localized: Accept-Language: fr
curl -s localhost:8080/api/v1/auth/login -H 'Accept-Language: fr' -H 'Content-Type: application/json' \
  -d '{"username":"marie","password":"wrong"}'
```
Swagger UI (per service, direct): http://localhost:8081/swagger-ui.html and http://localhost:8082/swagger-ui.html

## Tests
`mvn test` runs unit tests (password policy, login/lockout/refresh-reuse logic).
`SeedDataIT` uses Testcontainers (Docker must be running) and runs the Flyway migrations on real PostgreSQL.

## Troubleshooting
- Gateway fails with "No qualifying bean of type ReactiveJwtDecoder": the Config Server is not serving `config-repo`.
  Open http://localhost:8888/api-gateway/default - `propertySources` must list `application.yml` and `api-gateway.yml`.
  If it is empty, restart config-server with working directory = project root (paths in config are `./config-repo`, `./keys`).

## Postgres port
The Docker Postgres is published on host port **5433** (not 5432) so it cannot clash with a local Windows PostgreSQL.
Inside Docker, services still use 5432. Override the host port with `POSTGRES_PORT`.
After changing credentials or ports, reset dev data with `docker compose down -v`.

---
# Phase 3 - Product and Inventory

New modules: `libs/messaging` (outbox/inbox/event contracts), `services/product-service` (8083),
`services/inventory-service` (8084). Run order: infrastructure -> auth -> user -> product -> inventory.
Kafka must be running (`docker compose up -d kafka kafka-init`).
Reset dev data first if needed (`docker compose down -v`) so `product_db` and `inventory_db` exist.

## How the services talk
- product-service writes a `ProductCreated/Updated/Deleted` event to its **outbox table in the same transaction**;
  a poller publishes it to `product.events`.
- inventory-service consumes it (idempotent inbox) and creates the stock record (quantity 0) for the product.
- Stock changes are saga participants for Phase 4: `StockReservationRequested` -> reserve, `StockCommitRequested` ->
  deduct, `StockReleaseRequested` -> free; reservations also expire after 15 minutes.

## Swagger test flow (log in as admin first: Authorize with the accessToken)
Product service http://localhost:8083/swagger-ui.html, inventory http://localhost:8084/swagger-ui.html
1. `POST /api/v1/categories` {"name":"Beverages"}; then a subcategory with `parentId`.
2. `POST /api/v1/suppliers` {"name":"Acme Distribution"}.
3. `POST /api/v1/products` (sku `COLA-330`, barcode `123456789012`, prices, categoryId, supplierId).
4. Wait ~2 seconds, then inventory: `GET /api/v1/inventory/items` shows COLA-330 with quantity 0.
5. `POST /api/v1/inventory/stock-in` (qty 100, unitCost 0.40), another (qty 100, unitCost 0.60) -> average cost 0.50.
6. `PUT /api/v1/inventory/items/{productId}/min-level` {"minStockLevel":20}.
7. `POST /api/v1/inventory/stock-out` qty 85 -> stock 115... use adjustments/stock-out until on-hand <= 20;
   a `LowStockDetected` event appears in Kafka UI (http://localhost:8090, topic `inventory.events`).
8. `POST /api/v1/inventory/stock-out` with a quantity above available -> 409 (try `Accept-Language: fr`).
9. `GET /api/v1/inventory/movements`, `GET /api/v1/inventory/dashboard`.

---
# Phase 4 - Customers and Sales (POS)

New modules: `services/customer-service` (8085), `services/sales-service` (8086).
Start order: infrastructure -> auth -> user -> product -> inventory -> customer -> sales.
Swagger: http://localhost:8085/swagger-ui.html and http://localhost:8086/swagger-ui.html (Authorize with the admin token).

## How a sale works (saga, sales-service is the orchestrator)
```
POST /sales -> PENDING_STOCK --(StockReserved)--> AWAITING_PAYMENT --(payment)--> PAID --(StockCommitted)--> COMPLETED
                   |                                   |  \--check accepted--> AWAITING_CLEARANCE --(check cleared + committed)--> COMPLETED
                   +--shortage--> STOCK_FAILED         +--cancel--> CANCELLED   +--15 min timeout--> EXPIRED
```
- Prices come from sales-service's own copy of the product (kept current from `product.events`); the client never sends a price.
- Stock is only *reserved* when the sale is created and *deducted* after payment, so two cashiers cannot sell the same last unit.
- Cost of goods sold: the average cost at commit time is stored on each sale line (profit reports in Phase 6).
- `Idempotency-Key` header on `POST /sales`: a retried request returns the original sale.
- Payment-service arrives in Phase 5. Until then a dev-only endpoint simulates it (`sales.dev-endpoints.enabled`, default true):
  `POST /api/v1/sales/{id}/dev/payment` with `{"outcome":"PAID"}`, `{"outcome":"AWAITING_CLEARANCE"}` or `{"outcome":"CLEARED"}`.
- Tax: `sales.tax-rate` in `config-repo/sales-service.yml` (0.00 by default). Receipt header: `sales.store.*`.

## Swagger test flow
1. Customers: `POST /api/v1/customers` {"type":"INDIVIDUAL","firstName":"Jane","lastName":"Doe","email":"jane@example.com","phone":"555-0101"} -> `C-000001`.
2. Wait 2-3 seconds (the customer and product copies reach sales-service through Kafka).
3. `GET /api/v1/sales/catalog?q=cola` -> product ids and prices. Make sure the product has stock (Phase 3 stock-in).
4. `POST /api/v1/sales` (header `Idempotency-Key: test-1`):
   `{"customerId":"<id>","items":[{"productId":"<id>","quantity":3}],"discountAmount":0,"notes":"first sale"}` -> 201, status PENDING_STOCK.
5. Send the same request again with the same key -> same sale returned, no second sale.
6. `GET /api/v1/sales/{id}` -> AWAITING_PAYMENT. In inventory, the product now shows reserved 3 (available drops, on-hand unchanged).
7. `POST /api/v1/sales/{id}/dev/payment` {"outcome":"PAID"} -> after a moment the sale is COMPLETED, inventory on-hand drops by 3,
   a SALE movement appears, and `GET /api/v1/customers/{id}` shows orderCount 1 and totalSpent.
8. `GET /api/v1/sales/{id}/receipt` -> receipt data.
9. Failure cases: quantity above stock -> STOCK_FAILED with the shortage in `failureReason`; create then `POST /sales/{id}/cancel`
   {"reason":"changed mind"} -> CANCELLED and the reservation disappears; check flow: outcome AWAITING_CLEARANCE (stock deducted now),
   later CLEARED -> COMPLETED.
10. French errors: add header `Accept-Language: fr` to a failing request.

## Tests
`mvn -pl services/customer-service,services/sales-service -am test` (Docker must be running for the `*IT` tests).

---
# Phase 5 - Payments (cash, check, credit card, debit card), split payments, refunds

New module: `services/payment-service` (8087). Start it after sales-service. Run `docker compose down -v` first if `payment_db`
does not exist yet (it is created with the other databases on a fresh Postgres volume).

## Payment methods
| Method | What happens |
|---|---|
| CASH | Succeeds at once. Send `cashTendered` to get the change. |
| CHECK | Needs `checkNumber` and `checkBank`. Status AWAITING_CLEARANCE: the sale releases the goods (stock deducted) but completes only when you call `POST /payments/{id}/clear`. `POST /payments/{id}/bounce` puts the amount due again. The same bank + check number cannot be taken twice. |
| CREDIT_CARD / DEBIT_CARD | Through Stripe. The server creates a PaymentIntent and returns a `clientSecret`; the browser confirms it with Stripe.js, so **card numbers never touch our servers**. The result arrives by Stripe webhook (or `POST /payments/{id}/sync`). Credit and debit use the same flow; the real card type reported by Stripe is what gets recorded. |

**Split payment**: call `POST /payments` once per method, each with its own amount. The sale completes when the received money
equals the total (cash 40 + debit 60 = 100). Overpaying is rejected, and a pending card amount counts against the balance.

## Card gateway modes (`CARD_GATEWAY`)
- `mock` (default): built-in fake processor, no Stripe account needed. After creating a card payment, decide its fate with the dev
  endpoint `POST /api/v1/payments/{id}/dev/card-result` `{"outcome":"SUCCEEDED","funding":"debit"}` (or `FAILED`).
- `stripe`: real Stripe in test mode. Set `CARD_GATEWAY=stripe`, `STRIPE_SECRET_KEY=sk_test_...`, `STRIPE_PUBLISHABLE_KEY=pk_test_...`
  and `STRIPE_WEBHOOK_SECRET=whsec_...` (IntelliJ run configuration environment variables, or compose `.env`).
  Local webhooks: `stripe listen --forward-to localhost:8087/api/v1/payments/stripe/webhook` prints the `whsec_` secret.
  Test cards: 4242 4242 4242 4242 (credit), 5555 5555 5555 8210 (debit). Never use real cards in test mode.

## Refunds and returns
- `POST /api/v1/sales/{saleId}/returns` (permission REFUND_PROCESS): `{"items":[{"productId":"...","quantity":1}],"reason":"..."}`.
  Stock goes back to inventory at once; the refund (price share incl. discount and tax) is spread over the sale's payments, most recent
  first, to the card through Stripe or recorded as cash/check handed back. The return shows REFUND_PENDING, then REFUNDED.
- `POST /api/v1/payments/{id}/refunds` refunds money only on one payment (no stock movement), partial or full.
- Cancelling an unpaid sale cancels open card payments and automatically refunds any partial payments already taken.

## Swagger test flow (Swagger of payment-service: http://localhost:8087/swagger-ui.html)
1. Create a sale as in Phase 4 and wait for status AWAITING_PAYMENT (the total is in the sale).
2. Cash: `POST /api/v1/payments` {"saleId":"<id>","method":"CASH","amount":<total>,"cashTendered":<more>} -> SUCCEEDED, change returned;
   the sale becomes COMPLETED within a moment and inventory on-hand drops.
3. Split: new sale of 100.00: CASH 40.00, then DEBIT_CARD 60.00 -> PENDING with a `clientSecret`;
   `POST /payments/{cardPaymentId}/dev/card-result` {"outcome":"SUCCEEDED","funding":"debit"} -> sale completes.
4. Check: new sale, `{"method":"CHECK","amount":<total>,"checkNumber":"1001","checkBank":"First Bank","checkPayer":"Jane Doe"}` -> the sale
   shows AWAITING_CLEARANCE and stock is deducted; `POST /payments/{id}/clear` -> COMPLETED. Try `bounce` on another check.
5. Declined card: `dev/card-result` FAILED -> payment stays PENDING with `failureReason`; `POST /payments/{id}/cancel` frees the balance.
6. `GET /api/v1/payments/sale/{saleId}` shows total, received, remaining, all payments and refunds.
7. Return: `POST /api/v1/sales/{saleId}/returns` with one unit -> inventory +1 (movement RETURN), return REFUNDED, payments show the refund.
8. Errors to try: overpay (409), same check number twice (409), refund more than paid (409), `Accept-Language: fr`.

## Reporting (Phase 6, reporting-service on port 8088, Swagger: http://localhost:8088/swagger-ui.html)
- **Read model:** the service listens to `sales.events` (SaleCompleted, SaleReturned) and `payment.events` (successful payments) and keeps its
  own copy of the facts in `reporting_db`. It never reads another service's database, and redelivered events are harmless (idempotent inserts).
- **Automatic reports:** every hour the service checks which week (Mon-Sun), month and year has finished and creates the missing report (PDF + Excel).
  The unique index `uq_scheduled_report` guarantees one report per period even with several instances. Periods that ended before the very first
  start of the service are not back-filled. The report is created from `REPORT_SCHEDULE_HOUR` (default 6) local time of the day after the period.
- **Emails:** after generation a `ReportReady` event (transactional outbox, topic `report.events`) lists the recipients and the files. Phase 7
  (notification-service) sends the email and downloads the files from `GET /internal/reports/{id}/files/{pdf|xlsx}`.
  Recipients = every active user whose role has `REPORT_RECEIVE_EMAIL` (asked from user-service at that moment) + the extra recipients below.
- **Time zone:** `REPORT_TIMEZONE` (default America/New_York) decides which day a sale belongs to. Language of emailed reports: `REPORT_LANGUAGE` (en|fr).
- **What a report shows:** orders, gross sales, discounts, returns, net sales (excl. tax), cost of goods sold, gross profit and margin, tax,
  total collected, refunds, average order, each compared with the previous period of the same length; sales per day (per month for long
  periods); top 10 products; payments per method (cash, check, credit card, debit card); a current inventory snapshot with low-stock items.
- **Known limits:** the inventory section is a snapshot of the moment the report is built; the refunds line counts the full refund amount
  (tax included) on the day of the return; profit uses the average cost at the time of sale.

## Swagger test flow (reporting-service). Log in as admin (or a user with REPORTING_MANAGER) and Authorize.
1. Complete a few sales (Phase 4/5 flow), and return one item, so there is data.
2. `POST /api/v1/reports/generate` `{"type":"CUSTOM","startDate":"<today>","endDate":"<today>","language":"en"}` -> 201, status READY, `summary`, `files`.
   Try `"language":"fr"`, and `{"type":"WEEKLY","referenceDate":"<any day of this week>"}` for the current (unfinished) week.
3. `GET /api/v1/reports` lists reports; `GET /api/v1/reports/{id}` shows one.
4. `GET /api/v1/reports/{id}/download?format=pdf` and `format=xlsx` (Swagger shows a Download link). Open both files.
5. Recipients: `POST /api/v1/reports/recipients` `{"email":"accountant@example.com","name":"Accountant","language":"fr","weekly":false}`; list, `PUT`, `DELETE`.
6. Errors to try: CUSTOM without dates (400), startDate after endDate (400), range over 366 days (400), download `format=doc` (400),
   same recipient email twice (409), a user without REPORT_GENERATE (403), `Accept-Language: fr`.
7. Scheduler without waiting: set `REPORT_SCHEDULE_HOUR=0`; at the next hour check (minute 10) the report of the last finished week/month/year is created
   only if the service was installed before that period ended. To see it today, insert nothing: use step 2 instead.

## Tests (reporting-service)
`ReportPeriodsTest`, `LabelsTest`, `RecipientMergeTest`, `RendererTest` (PDF/Excel open and contain the figures) run without Docker.
`ReportDataIT` (Testcontainers Postgres) checks facts idempotency, time-zone day boundaries, returns and profit.

## Notifications (Phase 7, notification-service on port 8089, Swagger: http://localhost:8089/swagger-ui.html)
- **Emails sent:** scheduled reports (PDF + Excel attached, one email per recipient, in the recipient's language), low-stock alerts (to every
  active user whose role has `INVENTORY_ADJUST`), sale receipts and refund notices (to customers who have an email address).
  Customers have no language setting yet, so they get `NOTIFICATION_LANGUAGE` (default en).
- **How it works:** an event (ReportReady, LowStockDetected, SaleCompleted, RefundCompleted) is turned into rows of the `notifications` table
  in the same transaction that marks the event as processed (idempotent). A sender runs every 5 seconds, takes due rows (`FOR UPDATE SKIP LOCKED`,
  safe with several instances), downloads report files from reporting-service and sends through SMTP. A failure never loses an email:
  retry after 1, 5, 15, 60, 180 minutes, then FAILED (retry by hand: `POST /api/v1/notifications/{id}/retry`). The unique index
  `uq_notification_once` prevents the same email about the same thing twice.
- **Old events are ignored:** a first start replays the whole Kafka history; events older than 48 hours (`notification.max-event-age-hours`)
  do not become emails, so nobody receives receipts of old sales.
- **Development mail server:** Mailpit starts with docker compose. Every email lands in http://localhost:8025 (nothing is delivered for real).
  For real delivery set `MAIL_HOST`, `MAIL_PORT`, `MAIL_USER`, `MAIL_PASSWORD`, `MAIL_AUTH=true`, `MAIL_STARTTLS=true`, `MAIL_FROM`.
  Running from IntelliJ without Docker for Mailpit: `docker compose up -d mailpit` is enough (SMTP localhost:1025).
- **Limits:** emails only (no SMS or push); a receipt needs the customer's email to be known from a CustomerCreated/Updated event that
  notification-service has seen (it reads Kafka from the beginning, so after a reset it learns them again).

## Swagger test flow (notification-service). Log in as admin (permission NOTIFICATION_MANAGE) and Authorize.
1. `POST /api/v1/notifications/test` `{"email":"me@example.com","language":"fr"}` -> 202. Open http://localhost:8025: the email arrives within ~10 s.
2. `GET /api/v1/notifications` shows it as SENT; `GET /api/v1/notifications/summary` counts per status; `GET /{id}` shows the HTML body.
3. Receipt: create a customer **with an email** (customer-service), sell to that customer and pay (Phase 4/5 flow): a receipt arrives
   (type RECEIPT). Return an item (`POST /sales/{id}/returns`): a REFUND email follows when the refund completes.
4. Low stock: set a product's minimum level above its stock (inventory-service), then do a sale: users with INVENTORY_ADJUST get LOW_STOCK.
5. Report: `POST /api/v1/reports/generate` does **not** email (manual). Scheduled reports are emailed; to see one quickly, add yourself as extra
   recipient (`POST /api/v1/reports/recipients`) and run the service with `REPORT_SCHEDULE_HOUR=0` after a week/month boundary, or use
   a user whose role has REPORT_RECEIVE_EMAIL.
6. Failure and retry: stop Mailpit (`docker compose stop mailpit`), send a test email: it stays PENDING with `attempts` growing and `lastError`.
   Start Mailpit again: it is delivered at the next retry. After 5 failures it is FAILED; `POST /{id}/retry` queues it again.
7. Errors to try: retry a SENT email (409), unknown id (404), invalid email (400), a user without NOTIFICATION_MANAGE (403), `Accept-Language: fr`.

## Tests (notification-service)
`EmailTemplatesTest`, `NotificationSenderTest`, `EventNotifierTest` run without Docker. `NotificationQueueIT` (Testcontainers Postgres) checks
duplicates, claiming, retry and the contact book.

# Phase 8 - Web frontend (Angular, folder `frontend/`)

Single-page app for the whole platform: sign in, dashboard, point of sale, sales and payments, products, inventory, customers, reports,
emails, users and roles. English and French (button in the top bar), light and dark theme.

## Run it (Visual Studio Code)
Requirements: Node.js **22.22.3 or newer** (or 24.15.0+, or 26+; older versions are refused by the Angular CLI, e.g. 24.13.1 fails) and npm. Start the backend first (Phase 1 infrastructure + services, the API gateway on port 8080).
```bash
cd frontend
npm install
npm start            # http://localhost:4200
```
Sign in as `admin` with the initial password (`ADMIN_INITIAL_PASSWORD`, default `ChangeMe#2026x`); you are asked to choose a new one.
In VS Code open the `frontend` folder (File > Open Folder), accept the recommended extensions, and press F5 (Chrome launch config) or run the
`npm start` task. `npm run build` creates the production files in `frontend/dist/frontend/browser`.

The API address is in `src/environments/environment.ts` (`apiUrl: http://localhost:8080`, the gateway). The gateway already allows the origin
`http://localhost:4200` (`CORS_ORIGINS`); if you serve the app from another address, add it there. `environment.prod.ts` uses the same origin
(for a reverse proxy in Phase 10); also set `currency` there (default USD).

## Project layout (every component = separate .ts, .html and .css files, one folder per feature)
```
frontend/src/
  styles.css + styles/        global CSS in separate files (variables, base, layout, components, forms, print)
  environments/               API address, currency
  app/
    app.ts|html|css, app.config.ts, app.routes.ts
    core/                     models, services (auth, i18n, api per service), interceptors, guards, pipes
    shared/                   icon, modal, confirm-dialog, pagination, toast, status-badge, page-header, *appCan directive
    layout/                   shell (sidebar, top bar, phone bottom bar), login, not-found
    features/
      dashboard/  products/ (list, form, categories, suppliers)  inventory/ (stock, movements)  customers/ (list, form)
      sales/ (pos, sale-list, sale-detail, payment-panel, return-panel, receipt)  reports/ (list, recipients)
      notifications/  users/ (users, roles)  account/ (profile, change-password)
  public/i18n/en.json, fr.json    all texts
```
Each feature is loaded on demand (lazy routes), so the first page stays small.

## Screens and devices
- Phone (< 640 px): bottom navigation bar, tables turn into cards, dialogs are bottom sheets, the POS cart is a slide-up sheet.
- Tablet (640-1023 px): slide-in menu, two-column forms.
- Laptop / desktop (>= 1024 px): fixed sidebar, POS with product grid + sticky cart. Extra spacing on very large screens (>= 1600 px).
- Touch targets are at least 44 px on touch screens; inputs use 16 px text so iOS does not zoom.
- Menu items and buttons are hidden when the signed-in user lacks the permission (the server still enforces it).

## Things to try
1. Products: create a category, then a product; Inventory > Stock in to receive units.
2. POS: search or scan a barcode (the scanner types the code and presses Enter, the exact match is added), add items, pick a customer, "Create sale".
3. Sale page: it shows "Reserving stock" for a moment (the saga), then payments: cash (change is shown), check (stays "awaiting clearance" until you
   press Mark cleared or Bounced), debit/credit card, split payments, then refunds and returns. Print the receipt from a paid sale.
4. Card payments: with `CARD_GATEWAY=mock` the payment stays pending and users with SETTINGS_MANAGE see Approve / Decline buttons.
   With `CARD_GATEWAY=stripe` the card form of Stripe (Stripe.js, loaded from js.stripe.com) opens; card data goes straight to Stripe.
5. Reports: Generate report, download PDF/Excel. Emails: see the queue, open a message preview, retry failed ones, send a test email.
6. Users / Roles: create a user (a temporary password is emailed), change roles, reset password, edit a role's permissions.

---
# Phase 9 - Testing

| Level | Command |
|---|---|
| Frontend unit tests (Vitest, 53 tests) | `cd frontend && npm install && npm run test:ci` |
| Backend unit tests (no Docker) | `mvn test` |
| Backend integration tests (Docker running) | `mvn verify` |
| End-to-end smoke (stack running) | `cd e2e && npm install && npx playwright install chromium && npm run smoke` |

New in this phase:
- `frontend/src/**/*.spec.ts` and `frontend/src/testing/` - pipes, services (auth, i18n, helpers), interceptors, guard, shared components, POS cart, login.
- `libs/common`: `InternalApiKeyFilterTest`, `PermissionJwtConverterTest`, `GlobalExceptionHandlerTest`, `MessageBundlesTest` (English and French files must have the same keys).
- `payment-service`: `MockCardGatewayTest`, `SaleAccountTest`. `auth-service`: `TokenUtilTest`.
- `e2e/smoke.mjs` - checks the API (login, 401, French errors, gateway rules) and the UI on a phone and a laptop screen size. Env: `APP_URL`, `API_URL`, `ADMIN_USER`, `ADMIN_PASSWORD`.
- `scripts/seed-demo-data.ps1` - fills the running system with demo data (products, stock, customers, a cashier, 7 sales): `powershell -ExecutionPolicy Bypass -File scripts\seed-demo-data.ps1` (add `-Password "..."` if you changed the admin password).
- `docs/TEST-PLAN.md` - manual test cases per phase (Phase 2 Swagger cases are section A). `docs/api.http` - ready-to-run REST requests.

---
# Phase 10 - Deployment and production readiness

| File | Purpose |
|---|---|
| `docs/DEPLOYMENT.md` | Provider comparison and every step to put the system online on one 8 GB server (HTTPS included) |
| `docs/PRODUCTION-READINESS.md` | What is done and what is still needed before real production |
| `docker-compose.prod.yml` | Production stack: memory-limited services, only Caddy exposed (80/443), secrets from `.env` |
| `deploy/` | `server-setup.sh`, `generate-secrets.sh`, `build.sh`, `up.sh`, `backup.sh`, `restore.sh`, `package.ps1`, `Caddyfile` |
| `frontend/Dockerfile`, `frontend/nginx.conf` | Static UI served by nginx, `/api` proxied to the gateway, security headers incl. CSP for Stripe |
| `.github/workflows/ci.yml` | Backend tests, frontend tests and build, compose validation on every push |

Short version on a fresh Ubuntu 24.04 server: `sudo bash deploy/server-setup.sh`, `bash deploy/generate-secrets.sh <domain>`, edit `.env`,
`bash deploy/build.sh`, `bash deploy/up.sh`.

---
## Security notes
- Card data never reaches this system (Stripe.js sends it straight to Stripe); only the PaymentIntent id and the card funding type are stored.
- The Stripe webhook is the only public payment endpoint. It is trusted only after HMAC signature verification (5 minute tolerance), and the
  service re-reads the real status from Stripe instead of believing the webhook body.
- Stripe calls use idempotency keys, so a retry can never charge or refund twice.
- Disable `SALES_DEV_ENDPOINTS` and use `CARD_GATEWAY=stripe` in any shared or production environment.

## Phase 11 - Report headers and column charts

- **Headers** (Reports > Headers, permission `REPORT_GENERATE`): add, update and delete header templates (company name, tagline, address, contact line, footer text, accent colour, default flag). Endpoints: `GET/POST /api/v1/reports/headers`, `PUT/DELETE /api/v1/reports/headers/{id}`.
- The header is chosen in the *Generate report* dialog (`headerId`); empty = default header. Scheduled reports use the default header. The name used is stored on the report.
- **Charts**: PDF has three column charts (net sales per period, top products, payments by method); the Excel file has native column charts on the Trend, Products and Payments sheets, with the header block on the Summary sheet.
- New Flyway migration `V2__report_headers.sql`.

## Phase 12 - Customer credit (buy now, pay later)

New service **credit-service** (port 8091, Swagger http://localhost:8091/swagger-ui.html, database `credit_db`, topic `credit.events`).

**What it does**
- Credit accounts: one per customer, individual limit, approval date, optional expiry, raise/lower the limit (never below what is owed), suspend, reactivate, close (only with a zero balance). Every change is a ledger entry.
- POS: in the sale detail page, a sale of a customer who has an ACTIVE account can be **charged to customer credit**. The system refuses a purchase above the available credit (database constraint `outstanding <= credit_limit` + row lock, so two cashiers cannot overspend). Stock is committed only after the credit purchase is approved. The receipt says "Purchased on credit" with the due date.
- Repayments: **pay in full** or **installments**, by **cash**, **check** (counts when marked cleared; a bounced check restores nothing) or **credit card**. Each repayment is allocated to the oldest purchase first. Only successful repayments restore credit.
- Dashboard (total approved / used / outstanding / available credit, payments received, customers with balance, fully repaid, suspended, near limit), history, statements (screen, CSV, print).
- Notifications (emails): credit purchase, repayment, 80 % and 100 % of the limit, suspension, failed payment, payment reminders. Payment terms (days) and reminder days are set under **Customer credit > Credit settings**.
- Reports (weekly, monthly, annual): a *Customer credit* section in PDF and Excel: credit extended, credit purchases, repayments, outstanding receivables, available credit, overdue customers, utilization by customer, payment history. Sales revenue, credit issued, repayments and receivables are shown as separate figures (credit sales are in the sales revenue; repayments are not revenue).
- Permissions (added by migration V4 of user-service): `CREDIT_VIEW`, `CREDIT_MANAGE`, `CREDIT_PURCHASE`, `CREDIT_PAYMENT`. **Sign out and in again** to get them in your token.

**Limits you should know**
- Card repayments use a *mock gateway*: the payment stays pending until a user with `CREDIT_MANAGE` clicks Approve/Decline on the Repayments tab. Real Stripe charging of credit repayments is not built yet.
- A return on a credit sale reduces what the customer still owes (it fails if more than the unpaid amount is returned); nothing is paid out in cash for it.
- The sale must be charged to credit in full (no mix of cash and credit on one sale).

### Run it locally (existing data: do the first step once)
1. `powershell -ExecutionPolicy Bypass -File scripts\upgrade-credit-local.ps1` (creates `credit_db` and the Kafka topics; on a fresh `docker compose down -v` start this is automatic).
2. Build everything: `mvn clean package -Dmaven.test.skip=true` (all services changed: libs, user, customer, sales, payment, notification, reporting and the new credit-service).
3. `docker compose up -d --build`
4. Sign out and in again, then open **Customer credit** in the menu.

### Quick test flow
1. Customers: make sure a customer exists. Customer credit > Credit accounts > *New credit account*: pick the customer, limit 200.
2. POS: sell products worth $130 to that customer. In the sale page choose **Charge $130.00 to customer credit**. The sale becomes paid, stock goes down, the account shows outstanding $130 / available $70.
3. Try a second sale of $100 for the same customer: the button is disabled and the message says only $70 is available.
4. Open the account and use Repay: choose Installment, enter $50 with cash, then $40, and so on. After each payment the balance and available credit update. *Pay in full* clears the rest.
5. Check: record a check repayment, then *Mark cleared* (balance changes) or *Bounced* (balance does not change).
6. Statement tab: pick dates, *Show*, *CSV*, *Print*. Dashboard: totals and the four customer lists.
7. Emails: http://localhost:8025 (Mailpit).
8. Reports: generate a monthly report, open the PDF and Excel: section *Customer credit*.

### Tests
- `CreditMathTest` (no database): examples 1-3 and the installment table of the requirements, 80/100 % alerts, oldest-first allocation.
- `CreditServiceIT` (Testcontainers PostgreSQL, needs Docker): purchases, limits, rejection above the limit, partial/full/installment repayments, checks, cards, idempotency, suspension, closing, one account per customer, append-only ledger, database refusing a balance above the limit.
- Frontend: `npx ng test` (credit service and account page specs), `e2e/smoke.mjs` has a credit section (API + UI).

## Phase 13a - Branches: business, branches, currencies

Architecture revision 2 (see the architecture document, section 14): there is no "organization"; a business is made of one or more **branches**, and every branch has its own stock. New service **branch-service** (port 8092, Swagger http://localhost:8092/swagger-ui.html, database `branch_db`, topic `branch.events`). Nothing else changes behaviour yet: users, products, stock, sales and reports become branch-aware in 13b to 13e.

**What it does**
- One business profile: name, type (**Retail, Wholesale, Mixed**), multi-branch switch, default currency.
- Branches (code, name, address, phone, **own currency**). Every installation starts with a **Main Branch** with a fixed id (`00000000-0000-0000-0000-0000000000b1`) that later steps use to attach existing stock, sales and users. There are no warehouses: a branch is the stock location.
- The main branch cannot be deactivated. Multi-branch cannot be switched off while two branches are active.
- Manual, dated **exchange rates** between any currencies (ISO 4217 codes). A rate stays in force until a newer one is entered; if only the opposite pair exists, its inverse is used. The same pair and date replaces the earlier entry. Tax rules are not built yet.
- Single shop: `GET /api/v1/branches/context` returns `showBranches: false`, so screens hide branch pickers.
- Events (outbox): `branch.created`, `branch.updated`, `business.settings.updated`.
- Frontend: menu **Branches** with tabs Business, Branches, Exchange rates (English and French).
- Permissions (user-service migration V5): `BRANCH_VIEW`, `BRANCH_MANAGE`, `BUSINESS_MANAGE`. Super admin has all three; sales manager and reporting manager get `BRANCH_VIEW`. **Sign out and in again.**

### Run it locally
If you already ran the earlier "organization" version: delete the folder `services\organization-service` and the files `scripts\upgrade-organization-local.ps1`, `deploy\upgrade-organization.sh`, and remove the `organization-service` block from `docker-compose.yml` (the zip replaces the file). The old `organization_db` database can be dropped: `docker compose exec postgres psql -U isp -d postgres -c "DROP DATABASE IF EXISTS organization_db"`.
1. `powershell -ExecutionPolicy Bypass -File scripts\upgrade-branch-local.ps1` (creates `branch_db` and the topics).
2. `mvn clean package "-Dmaven.test.skip=true"` from the project root.
3. `docker compose up -d --build`
4. Sign out and in, open **Branches**.

## Phase 13b - Users belong to a branch; the branch travels in the token

Changes: user-service (migration V6), auth-service (migration V2), libs/common, frontend. Nothing else changes yet: products, stock, sales and reports become branch-aware in 13c to 13e.

**What it does**
- Every user has **one current branch**. Existing users are attached to the **Main Branch**; a new user defaults to it (single shop: no picker is shown). A **transfer** closes the old assignment and opens a new one, so the history shows every period. Past transactions will stay with the branch they were made in.
- The login token carries `branchId` (the working branch) and `headOffice`. Services read it with `BranchScope` (libs/common) and **never from the request**. A user cannot choose or fake a branch.
- **Head office** = permission `ALL_BRANCHES` (given to Admin and Reporting Manager). They work in a branch of their choice, or in **All branches** (read and reports only; writes are refused with "Choose a working branch first"). Switch with the selector in the top bar, or `POST /api/v1/auth/switch-branch`.
- Branch staff always follow their current assignment: after a transfer the change reaches them at their next token refresh (within the token lifetime, 15 minutes) or sign-in. Asking for a branch other than their own is refused.
- Permissions (migration V6): `USER_TRANSFER` (Admin), `ALL_BRANCHES` (Admin, Reporting Manager). **Sign out and in again.**
- Screens: top bar shows your branch (a selector for head office) when the business has several branches; Users page gets a Branch column, a branch field on new users and a **Transfer** button with the branch history.

### Run it
1. `mvn clean package "-Dmaven.test.skip=true"` (changed: libs, user-service, auth-service, branch-service).
2. `docker compose up -d --build`. The migrations run on start and attach every user to the Main Branch.
3. Sign out and in.

## Phase 13c - Stock and products per branch

Changes: inventory-service (migration V2), product-service (V2), sales-service (V4), user-service (V7), libs/messaging, frontend. Sales payments, refunds, credit and reports become branch-aware in 13d and 13e. **Stock transfers between branches are delivered next (13c-2).**

**What it does**
- **Stock is kept per branch.** A stock row is one product in one branch, with its own quantity, reserved quantity, minimum level and average cost. Existing stock moves to the Main Branch. Stock movements and reservations record their branch.
- **A branch only sees its own products.** The product master (name, SKU, cost, business-wide price) is shared. A product is made available in a branch by assigning it (`product_branches`). Product lists, the POS lookup and stock lists follow the branch in your token. Head office in "All branches" mode sees everything (stock list gets a Branch column) and cannot write.
- **Branch managers create products.** A new product is made available in the creator's working branch. Other branches add it from **Add from catalogue**. A branch can remove a product from itself (stock history is kept). Only head office can delete a product for the whole business.
- **Optional price per branch.** Each assignment has an optional branch price. The POS uses the branch price when there is one, else the business price. Prices are always taken on the server.
- **Sales know their branch.** A sale is stamped with the branch of the user who makes it. The branch travels in the stock messages (`StockReservationRequested`, `StockReturnRequested`), so stock is reserved, committed, released and returned in the right branch. A product not assigned to the branch cannot be sold there ("not available").
- Stock operations (stock in, out, adjust, minimum level) work in the working branch. In All branches mode they are refused with "Choose a working branch first".
- New permission `PRODUCT_ASSIGN` (Super admin, Inventory manager) and new role **BRANCH_MANAGER** (migration V7). **Sign out and in again.**
- Events: `ProductBranchAssigned`, `ProductBranchUnassigned` on `product.events`. `StockMovementRecorded` and `LowStockDetected` now carry `branchId`.

### Run it
1. `mvn clean package "-Dmaven.test.skip=true"` (changed: libs, inventory, product, sales, user).
2. `docker compose up -d --build`. The migrations run on start: existing products and stock are attached to the Main Branch.
3. Sign out and in. Create a role-BRANCH_MANAGER user in a second branch to try it (docs/TEST-PLAN.md, E5).

Known limits: removing a product from a branch does not check remaining stock (the stock row stays and can be re-activated by assigning the product again). Product edits change the shared master for every branch that has it.

## Phase 13c-2 - Stock transfers between branches

Changes: inventory-service (migration V3), user-service (V8), libs, frontend. Menu **Inventory > Transfers**.

**Workflow** (the receiving branch confirms; the sending manager approves):
1. A user of the **sending** branch requests a transfer to another branch (products and quantities, checked against available stock). Nothing moves yet.
2. The sending branch's manager **approves** (or rejects with a reason). On approval the stock **leaves the sender** at its average cost and is **in transit**. Until then the requester can cancel.
3. The **receiving** branch **confirms receipt**, entering the quantity that actually arrived. The stock **enters the receiver** at the sender's cost (weighted average). A shortage is recorded on the transfer line (the missing units are not returned to the sender).

Rules: stock is never in two branches at once. Only the sender can approve, reject or cancel; only the receiver can confirm. The destination must already have the product assigned (add it from the catalogue first), otherwise confirmation is refused with a clear message. Head office sees every transfer, read-only in All branches mode. Movements appear in the ledger as `TRANSFER_OUT` and `TRANSFER_IN`; every state change publishes `StockTransferStatusChanged` on `inventory.events`.

Permissions (migration V8): `TRANSFER_REQUEST`, `TRANSFER_APPROVE`, `TRANSFER_RECEIVE` for Super admin and Branch manager; Inventory manager gets request and receive. **Sign out and in again.**

### Run it
`mvn clean package "-Dmaven.test.skip=true"`, `docker compose up -d --build`, sign out and in. Tests: `TransferFlowIT` (needs Docker).

## Phase 13d - Sales, payments, refunds and credit carry the branch

Changes: sales-service, payment-service (migration V2), credit-service (migration V3), libs/messaging, frontend. Reports per branch and the overall report come in 13e.

**What it does**
- A sale already knows its branch (13c). Now the branch travels with it: `SaleAwaitingPayment`, `SaleCompleted`, `SaleCancelled`, `SaleReturned`, `RefundRequested`, `PaymentStatusChanged`, `CreditPurchaseEvent` and `CreditPaymentEvent` all carry `branchId`.
- **Payments and refunds** are stamped with the branch of the sale. A cashier can take, clear, bounce, cancel, sync and refund payments only for sales of their own branch; another branch gets "not found". Head office in All branches mode can read, not write.
- **Credit stays business-wide.** Customers, credit accounts, limits, balances and statements are shared: a customer can buy on credit in any branch and the same balance and limit apply everywhere. What changes: every credit **purchase, repayment and ledger line records the branch** where it happened (account-level changes such as a new limit have no branch). A credit purchase can only be charged from the branch that made the sale; a repayment is recorded in the branch of the user who takes it.
- The sales list shows a Branch column in All branches mode.
- Existing payments, refunds and credit records belong to the Main Branch.

### Run it
`mvn clean package "-Dmaven.test.skip=true"`, `docker compose up -d --build`. No new permissions: nothing to sign out of.

## Phase 13e - Reports per branch and overall

Changes: reporting-service (migration V3), branch-service (two internal endpoints), frontend.

**What it does**
- Every sale, return and payment fact records its branch (from the events of 13d). Older facts belong to the Main Branch.
- A **manual report follows the branch in your token**. Working in a branch (staff, or head office with a branch chosen): the report covers that branch, in that branch's currency, with its own stock. Head office in **All branches** mode: the **overall report**.
- The **overall report** converts each branch to the business default currency with the manual exchange rate in force on the **last day of the period**, then adds up. One rate per branch is used for the whole report (also for the "previous period" column), so growth reflects sales, not currency moves. It adds a **By branch** table (PDF) and a **Branches** sheet (Excel) showing each branch's currency and rate. If a needed rate is missing the report is refused with a message naming the pair and date; enter the rate under Branches > Exchange rates and generate again.
- **Credit** is business-wide, so only the overall report has the credit section. Amounts there are in the business currency.
- Branch staff list and download only their own branch's reports; the overall report is for head office.
- Scheduled weekly, monthly and annual reports (and their emails) are overall reports in the business currency. A scheduled run that cannot get a rate or reach branch-service is retried on the next run.
- The reports list has a Scope column (branch or All branches, with the currency).

### Run it
`mvn clean package "-Dmaven.test.skip=true"`, `docker compose up -d --build`. No new permissions. Test plan: `docs/TEST-PLAN.md` E8.

## Phase 14a - Purchasing service and suppliers

Changes: new **purchasing-service** (port 8093, Swagger http://localhost:8093/swagger-ui.html, database `purchasing_db`, topic `purchasing.events`), product-service, gateway, libs/messaging, frontend. Purchase orders, approval and receiving come in 14b.

**What it does**
- Suppliers now belong to purchasing-service. The URLs and permissions are the same (`/api/v1/suppliers`, PRODUCT_VIEW / PRODUCT_EDIT / PRODUCT_DELETE), so the screens keep working; the gateway routes them to the new service.
- A supplier gains: tax ID, currency (empty = the ordering branch's currency), payment terms in days (used by accounts payable in Phase 15) and notes. Suppliers are shared by the whole business; each purchase order will belong to one branch.
- **One-time import:** on first start, purchasing-service copies the suppliers that were in product-service, **with the same ids**, so product links keep working. Safe to repeat.
- **Product link stays local:** product-service keeps a small copy of each supplier (name, active) for the product's supplier field, kept up to date from `supplier.upserted` / `supplier.deleted` events. Deleting a supplier that products still use keeps it (inactive) in product-service.
- The old supplier endpoints in product-service are removed.

### Run it (existing stack with data)
1. `powershell -ExecutionPolicy Bypass -File scripts\upgrade-purchasing-local.ps1` (creates `purchasing_db` and the topics).
2. `mvn clean package "-Dmaven.test.skip=true"`, `docker compose up -d --build`.
On the server: `bash deploy/upgrade-purchasing.sh` then `bash deploy/up.sh`. One more service runs (about 400 MB): check `docker stats --no-stream`. Test plan: `docs/TEST-PLAN.md` E9.

## Phase 14b - Purchase orders, approval and receiving

Changes: purchasing-service (migration V2), inventory-service, user-service (migration V9), libs, frontend (Purchasing menu).

**What it does**
- A branch user creates a **purchase order** for a supplier, with lines chosen from the products **assigned to that branch**. The unit cost defaults to the product's purchase price. The order currency is the supplier's currency, or the branch currency when the supplier has none.
- **Approval is tiered** and compares the order total, converted to the business currency with the manual exchange rate, with two limits: up to the first (default 1,000) the **branch manager** approves; up to the second (default 10,000) the branch manager and then **head office**; above that **head office** only. Head office users (Admin) change the limits and the self-approval switch under Approval limits.
- **Separation of duties:** you cannot approve your own order unless the switch is on (default off). A rejected order is corrected and sent again; every decision is kept in the history.
- **Receiving:** partial receipts are allowed, never more than is still due. The cost is converted to the branch currency with the rate of that day, and `goods.received` makes inventory-service add the stock in the receiving branch and update its average cost. A partly received order can be closed. Orders are cancelled before anything is received.
- Branch scoping: the branch comes from your token. Another branch's orders do not exist for you; head office in All branches mode can read everything, and head office can approve any branch's order.
- New permissions: PO_VIEW, PO_CREATE, PO_APPROVE (own branch), PO_APPROVE_HQ, PO_RECEIVE, PO_POLICY. Granted to SUPER_ADMIN; BRANCH_MANAGER gets view, create, approve, receive; INVENTORY_MANAGER gets view, create, receive. **Sign out and in again.**
- `purchase_order.status_changed` events are published for every change: accounts payable (Phase 15) builds on them.

### Run it
`mvn clean package "-Dmaven.test.skip=true"`, `docker compose up -d --build`. No new database. Test plan: `docs/TEST-PLAN.md` E10.

## Phase 15 - Accounts payable (supplier bills)

Changes: purchasing-service (migration V3), user-service (migration V10), libs, gateway route, frontend (Payables menu).

**What it does**
- A branch user records a **supplier bill** (the supplier's own invoice) either **against a purchase order that has received goods**, or as a free bill for a supplier. A bill against an order takes the order's supplier and currency, and the **total billed on an order can never be more than the value of the goods actually received** (the same match you would do by hand: order, receipt, invoice).
- The **due date** is the invoice date plus the supplier's payment terms (Phase 14a), unless you type another date. The same supplier invoice number cannot be entered twice for a supplier (a voided bill frees the number).
- **Payments** are partial or full, never more than what is owed, never dated in the future. Methods: cash, check, bank transfer, card. A payment entered by mistake is **voided** with a reason and the bill's balance comes back; a bill can only be voided when it has no active payments.
- **Aging:** what is owed, by supplier, in buckets: not due, 1-30, 31-60, 61-90 and over 90 days late. **Currencies are shown separately, never added together** (bills are paid in their own currency; the manual-rate conversion stays in reporting).
- Branch scoping: the branch comes from your token. You see and change only your branch's bills; head office in All branches mode can read every branch but must pick a working branch to record or pay.
- New permissions: AP_VIEW, AP_CREATE (record and void bills), AP_PAY (pay and void payments). Granted to SUPER_ADMIN and BRANCH_MANAGER. **Sign out and in again.**
- Events on `purchasing.events`: `supplier_bill.status_changed`, `supplier_payment.recorded`, `supplier_payment.voided` (for later phases and reports).

### Run it
`mvn clean package "-Dmaven.test.skip=true"`, `docker compose up -d --build`. No new database or service. On the server run the usual deploy; the gateway reads the new `/api/v1/payables/**` route from the config repo. Test plan: `docs/TEST-PLAN.md` E11.

## Phase 16 - Accounts receivable (aging and bad-debt write-offs)

Changes: credit-service (migration V4), user-service (migration V11), libs, frontend (Customer credit > Receivables aging). Credit sales, due dates, repayments, statements and reminders already existed (Phase 12); this phase adds what was missing on the receivable side.

**What it does**
- **Receivables aging:** what customers owe, per customer, in buckets: not due, 1-30, 31-60, 61-90, over 90 days late, with totals. Pick any "as of" date. **A branch user sees the credit sales made in their branch; head office in All branches sees every branch.** Credit accounts, limits and balances themselves stay shared by the whole business (Phase 13 decision). Amounts are in the business currency, like the rest of customer credit.
- **Write-off (bad debt):** head office can write off an **overdue** purchase from the customer's account (purchases tab, Write off), with a mandatory reason. The unpaid amount is removed from what the customer owes, shown as *Written off* on the purchase, the statement and a `WRITE_OFF` ledger line. It is **not a repayment** (total repaid does not change). The account is **suspended** so nothing more is sold on credit; reactivating it stays a manual decision. A write-off cannot be undone, and only an open, overdue purchase can be written off.
- New permission **CREDIT_WRITEOFF**, granted to SUPER_ADMIN only, and the user must also be head office. **Sign out and in again.**
- Event `credit.purchase.written_off` on `credit.events`. The customer receives the usual "account suspended" email.

### Run it
`mvn clean package "-Dmaven.test.skip=true"`, `docker compose up -d --build`. No new service or database. Test plan: `docs/TEST-PLAN.md` E12.

## Phase 17 - Cash register (shifts, float, count and variance)

Changes: payment-service (migration V3), user-service (migration V12), libs, gateway route, frontend (Cash register menu).

**What it does**
- A branch has one or more **registers** (the Main Branch starts with "Register 1"; a manager adds more under Registers and rules). A cashier **opens a shift** on a register with the cash already in the drawer (the opening float). **One open shift per register and one per cashier**, enforced by the database.
- **Cash sales and cash refunds are counted automatically** on the cashier's open shift (the payment is tagged with it). Cash handed back by a return is counted on the shift that took it if still open, otherwise on the only open shift of the branch. Cards and checks never count as drawer cash.
- **Paid in / paid out** (change from the bank, a bank drop, petty cash) with a mandatory reason. You cannot take out more than the drawer should hold.
- **Closing is blind:** the cashier counts the drawer and enters the total without seeing the expected amount (managers do see it). Expected = opening float + cash sales - cash refunds + paid in - paid out. The over / short is worked out and shown after closing. A variance larger than the **tolerance** (default 5.00, set under Registers and rules) is flagged and a manager **reviews** it with a note.
- **Rule switch:** "Cash can only be taken during an open shift" (off by default). When on, a cash payment without an open shift is refused.
- Branch scoping from the token: you see and work only in your branch; head office in All branches can read all shifts but must pick a branch to open or close.
- New permissions: REGISTER_OPERATE (CASHIER, BRANCH_MANAGER, SUPER_ADMIN), REGISTER_VIEW and REGISTER_MANAGE (BRANCH_MANAGER, SUPER_ADMIN). **Sign out and in again.**
- Events `register.shift_opened` and `register.shift_closed` on `payment.events`.

### Run it
`mvn clean package "-Dmaven.test.skip=true"`, `docker compose up -d --build`. No new service or database. Test plan: `docs/TEST-PLAN.md` E13.

## Phase 18a - Wholesale pricing

Changes: product-service (migration V3), customer-service (V2), sales-service (V5), libs, frontend (product form, customer form, POS).

**What it does**
- A customer has a **price level**: Retail (default) or Wholesale.
- A product has an optional **wholesale price** and **quantity breaks** ("10 or more at 8.50"). A bigger quantity can never cost more per unit than a smaller one; each quantity appears once.
- The **sales service decides the price on the server**, so the till cannot be tricked: start from the branch price (or business-wide price); a Wholesale customer gets the wholesale price when it is lower; a quantity break applies to everyone once reached. The customer always gets the lowest price that applies.
- The POS reloads prices when you pick or remove a customer and shows the quantity break on each tile; the cart price follows the quantity.
- A branch that has **its own price** for a product (for example a branch in another currency) sells at that price: wholesale prices and quantity breaks apply only where the product has no branch price, because they are in the business currency.
- Prices already on past sales never change.

### Run it
`mvn clean package "-Dmaven.test.skip=true"`, `docker compose up -d --build`. Test plan: `docs/TEST-PLAN.md` E14.

## Phase 18b - Finance section in the overall report

Changes: reporting-service (new Finance section in the PDF and Excel), purchasing-service, credit-service and payment-service (one internal read endpoint each). No migration, no new permission.

**What it shows (overall report, all branches)**
- **Owed to suppliers** at period end, aged (not yet due, 1-30, 31-60, 61-90, over 90 days late), **one line per bill currency**. Supplier bills are never converted.
- **Owed by customers** at period end, same aging buckets, in the report currency.
- **Cash register results by branch**: shifts closed in the period, total over, total short, net, flagged and awaiting review. Each branch is converted with its own rate of the last day of the period, and every branch is listed (zeros when it closed no shift).
- If one of the three services cannot be reached, that part says so instead of showing zeros; the rest of the report is still produced.
- Single-branch reports do not have this section.

### Run it
`mvn clean package "-Dmaven.test.skip=true"`, `docker compose up -d --build`. Test plan: `docs/TEST-PLAN.md` E15.
#   i n v e n t o r y - s a l e s - p l a t f o r m  
 