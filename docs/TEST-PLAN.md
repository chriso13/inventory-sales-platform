# Test plan

| Level | What | Command | Needs |
|---|---|---|---|
| Frontend unit | pipes, services, interceptors, guard, POS cart, login (Vitest, 53 tests) | `cd frontend && npm run test:ci` | Node 22.22.3+ / 24.15+ / 26 |
| Backend unit | business rules, security filters, i18n bundles | `mvn test` | JDK 21 |
| Backend integration | Flyway + PostgreSQL, Kafka, saga (Testcontainers) | `mvn verify` | Docker running |
| End-to-end smoke | real stack: API + browser (phone and laptop sizes) | `cd e2e && npm install && npx playwright install chromium && npm run smoke` | stack running |
| Manual | sections below (Swagger and UI) | - | stack running |

Mark each case Pass/Fail with the date. IDs are stable so bugs can reference them.

## A. Phase 2 - Authentication and users (Swagger: http://localhost:8081/swagger-ui.html, http://localhost:8082/swagger-ui.html)
Prepare: stack running, seeded admin `admin` / `ChangeMe#2026x` (or your `ADMIN_INITIAL_PASSWORD`). Through the gateway use `http://localhost:8080`.

| ID | Steps | Expected |
|---|---|---|
| A1 | `POST /api/v1/auth/login` admin + initial password | 200, `accessToken`, `refreshToken`, `mustChangePassword=true` |
| A2 | Login with a wrong password | 401, code `error.bad_credentials` (message in English) |
| A3 | Same as A2 with header `Accept-Language: fr` | 401, message in French |
| A4 | Login with empty username/password | 400 `error.validation`, `details` lists the fields |
| A5 | Wrong password 5 times in a row (use a test user), then the right one | Account locked (423/401 with lock code) until the lock time passes |
| A6 | Authorize in Swagger with the access token, `GET /api/v1/users/me` | 200, admin profile with roles and permissions |
| A7 | `POST /api/v1/auth/change-password` with wrong current password | 400/401 error, password unchanged |
| A8 | Change password with a weak new password (`abc`) | 400, password-policy message |
| A9 | Change password correctly | 204; old refresh token no longer works (A12); login with the new password works, `mustChangePassword=false` |
| A10 | `POST /api/v1/users` create `marie` (CASHIER, language fr) | 201, no password in the response |
| A11 | Create the same username/email again | 409 duplicate |
| A12 | `POST /api/v1/auth/refresh` with a valid refresh token | 200, NEW refresh token; the old one is now invalid |
| A13 | Use the OLD refresh token again (reuse) | 401 and all sessions of that user are revoked |
| A14 | `POST /api/v1/auth/logout` with the refresh token, then refresh with it | 204, then 401 |
| A15 | Sign in as marie, `GET /api/v1/users/{id}` of another user | 403 (needs USER_MANAGE) |
| A16 | As marie `POST /api/v1/users` | 403 |
| A17 | As admin `PATCH /api/v1/users/{id}/status` disable marie, then marie logs in | Login refused; existing sessions revoked |
| A18 | `PUT /api/v1/users/{id}/roles` give marie MANAGER | Her NEXT login token has the new permissions |
| A19 | `POST /api/v1/users/{id}/reset-password` | 204, user must change password at next login |
| A20 | `PATCH /api/v1/users/me/language` with `fr` then `de` | `fr` accepted; `de` rejected 400 |
| A21 | `GET /api/v1/roles`, `GET /api/v1/permissions` | Lists include all permission codes |
| A22 | Create a role, set permissions, delete it; delete a role that is in use | Create/update 2xx; deleting a role in use is refused |
| A23 | Call any protected endpoint without / with an expired / tampered token | 401 |
| A24 | Call `/internal/users/{id}/authorities` directly on the service without `X-Internal-Key`, then with it | 401, then 200 |
| A25 | Same internal path through the gateway (port 8080) | Not routed (401/404) |

## B. Products and inventory (Phase 3)
| ID | Steps | Expected |
|---|---|---|
| B1 | Create category, supplier, product (SKU, barcode, price, cost) | 201 each |
| B2 | Create a product with a duplicate SKU or barcode | 409 |
| B3 | Product with negative price | 400 |
| B4 | Stock in 50 units, then adjust -5 with a reason | Stock 45; two movements in history |
| B5 | Adjust below zero | Refused (insufficient stock) |
| B6 | Search by name, SKU, barcode; filter by category | Correct results, paging works |
| B7 | User without INVENTORY_ADJUST tries to adjust | 403 |

## C. Customers and sales (Phase 4)
| ID | Steps | Expected |
|---|---|---|
| C1 | Create a customer; search by name/phone | Found |
| C2 | Create a sale with 2 items | 201, status RESERVING then PENDING_PAYMENT (saga) |
| C3 | Sale for more units than in stock | Sale ends FAILED/CANCELLED, stock unchanged |
| C4 | Cancel an unpaid sale | Stock released |
| C5 | Same `Idempotency-Key` twice for create | One sale only |

## D. Payments (Phase 5)
| ID | Steps | Expected |
|---|---|---|
| D1 | Pay in cash with more than the total | Paid, change shown |
| D2 | Check payment | Stays awaiting clearance; Mark cleared -> sale paid; Bounced -> sale unpaid again |
| D3 | Split: cash part + card part (mock gateway) | Sale paid only when the sum equals the total |
| D4 | Card, mock gateway: Approve / Decline (SETTINGS_MANAGE user) | Succeeded / failed with message, can retry |
| D5 | Pay more than the remaining balance | Refused |
| D6 | Partial refund, then refund more than paid | First ok, second refused |
| D7 | Return items | Stock goes back, refund created |
| D8 | Stripe webhook with a bad signature | 400/401, nothing changes |

## E. Reports and notifications (Phases 6-7)
| ID | Steps | Expected |
|---|---|---|
| E1 | Generate a sales report, download PDF and Excel | Files open, totals match the sales |
| E2 | Add/remove a report recipient | Saved; scheduled mail goes only to recipients |
| E3 | Mailpit http://localhost:8025 after a sale/low stock | Email present, correct language |
| E4 | Stop Mailpit, trigger an email, start it, Retry in the UI | Failed -> Sent |

## E2. Customer credit (Phase 12)
| ID | Steps | Expected |
|---|---|---|
| CR1 | Create a credit account with limit 200 for a customer | Account `CA-…`, available 200, ledger has ACCOUNT_OPENED |
| CR2 | Create a second account for the same customer | Refused (409) |
| CR3 | Sell 130 to the customer and charge it to credit | Sale paid, stock down, outstanding 130, available 70, receipt says purchased on credit + due date |
| CR4 | Sell 100 to the same customer on credit | Refused: only 70 available; stock released/sale not paid |
| CR5 | Two cashiers charge 70 and 70 at the same moment | One approved, one refused; outstanding never above the limit |
| CR6 | Repay 140 in cash on a 300/300 account | Outstanding 160, available 140, payment status SUCCEEDED |
| CR7 | Repay in full | Outstanding 0, available 300 |
| CR8 | Installments 50, 40, 60, 100, 50 on a debt of 300 | Remaining 250, 210, 150, 50, 0 |
| CR9 | Pay more than owed | Refused |
| CR10 | Check repayment: before clearing, then Mark cleared; another one Bounced | Balance unchanged, then reduced; bounced one restores nothing and a notification is sent |
| CR11 | Card repayment: Approve / Decline (mock gateway) | Approved reduces debt; declined does not, notification sent |
| CR12 | Suspend the account, try a credit sale, then repay | Sale refused; repayment accepted; Reactivate allows sales again |
| CR13 | Lower the limit below the balance | Refused; raising works and appears in History |
| CR14 | Close an account with a balance, then with zero balance | Refused, then closed |
| CR15 | Reach 80 % then 100 % of the limit | Two emails (once each, not repeated on every sale) |
| CR16 | Credit settings: term 7 days, reminder 2 days; Send reminders now | Due date = purchase + 7; reminder email for purchases due soon/overdue |
| CR17 | Return items of a credit sale | Outstanding reduced by the returned amount; cash refund NOT created |
| CR18 | Cancel an unpaid credit sale | Purchase reversed, credit available again |
| CR19 | Statement for a period; CSV; print | Opening + purchases − repayments = closing; CSV opens in Excel with accents |
| CR20 | Dashboard | Totals equal the sum of the accounts; lists match |
| CR21 | Monthly report PDF/Excel | Section *Customer credit*; credit sales are in revenue, repayments are not; stop credit-service and generate: report still produced, section says data unavailable |
| CR22 | Try the credit pages as a user without CREDIT_VIEW | Menu hidden, direct URL gives Forbidden |

## E3. Branches (Phase 13a)

| # | Step | Expected |
|---|---|---|
| BR1 | Open Branches as super admin | Business tab shows the default business, type Retail, multi-branch off, currency USD |
| BR2 | Branches tab | One branch, *Main Branch*, marked Main |
| BR3 | Change name, type to Mixed, currency to EUR, save | Saved; reload shows the new values |
| BR4 | Add branch NORTH with currency HTG | Created with code NORTH |
| BR5 | Add branch with the same code in lower case | Error: code already exists |
| BR6 | Add branch with currency ABC | Error: not a valid currency code |
| BR7 | Deactivate the Main Branch | Error: the main branch cannot be deactivated |
| BR8 | With two active branches, turn multi-branch off | Error: needed while more than one branch is active |
| BR9 | Exchange rates: USD to HTG 130 on 2026-01-01, then 132 on 2026-06-01 | Both listed; `GET /branches/exchange-rates/convert?from=USD&to=HTG&date=2026-03-01` returns 130, with 2026-07-01 returns 132 |
| BR10 | Convert HTG to USD for 2026-07-01 | Rate 0.00757576, `inverse: true` |
| BR11 | Convert USD to EUR with no rate | 404 with the message telling you to enter one |
| BR12 | Save the same pair and date again | Replaces, no duplicate row |
| BR13 | Kafka UI (http://localhost:8090), topic `branch.events` | `branch.created` for NORTH |
| BR14 | Sign in as a cashier | No Branches menu; `/branches` gives Forbidden; POS and credit unchanged |

## E4. User branches (Phase 13b)

| # | Step | Expected |
|---|---|---|
| UB1 | Sign in as admin after the upgrade | Works; the token has `headOffice: true` (decode at jwt.io) and the Main Branch as `branchId` |
| UB2 | Single shop (one branch) | No branch selector in the top bar, no Branch column or picker on the Users page |
| UB3 | Add a second branch (Branches page), turn on multi-branch | Users page shows the Branch column; the top bar selector appears for the admin |
| UB4 | Create user *north.cashier* with role CASHIER in branch NORTH | Created; the Branch column shows NORTH |
| UB5 | Sign in as north.cashier | No branch selector (label only); token `branchId` = NORTH, `headOffice` false |
| UB6 | `POST /auth/login` as north.cashier with another `branchId` | 403 "You can only work in your own branch" |
| UB7 | Admin: Transfer north.cashier to Main Branch, reason "Covering" | Saved; history shows NORTH then Main Branch with dates |
| UB8 | north.cashier keeps working, then refreshes or signs in again | The token now has the Main Branch id |
| UB9 | Transfer to the branch the user is already in | Error: the user already works in this branch |
| UB10 | Admin picks NORTH in the top bar | Page reloads; token `branchId` = NORTH |
| UB11 | Admin picks All branches | Token `branchId` empty; selector shows All branches |
| UB12 | Reporting Manager signs in | Can switch branch and All branches; cannot see the Transfer button |
| UB13 | A user without `USER_TRANSFER` calls `PUT /users/{id}/branch` | 403 |
| UB14 | Transfer to an inactive or unknown branch | Error: the branch does not exist or is not active |

## E5. Stock and products per branch (Phase 13c)

Prepare: branch NORTH exists (E3), users *main.manager* (BRANCH_MANAGER, Main Branch) and *north.manager* (BRANCH_MANAGER, NORTH), a cashier in each branch.

| # | Step | Expected |
|---|---|---|
| PB1 | After the upgrade, sign in as admin (Main Branch) | All existing products and stock are still there |
| PB2 | Sign in as north.manager, open Products | Empty list: NORTH has no products yet |
| PB3 | north.manager creates product *NORTH-1* | Created, appears in the list; Inventory shows it with 0 in stock |
| PB4 | main.manager opens Products | Does not see *NORTH-1* |
| PB5 | main.manager: Add from catalogue, search NORTH-1, Add to my branch | Added; appears in the list with 0 stock |
| PB6 | north.manager: Stock in 10 of NORTH-1 | NORTH stock 10; Main Branch stock still 0 |
| PB7 | main.manager: Stock in 4 of NORTH-1 | Main stock 4; NORTH still 10 |
| PB8 | Sale of 1 NORTH-1 by the NORTH cashier, pay it | NORTH stock 9, Main stock 4 |
| PB9 | Main cashier tries to sell 5 NORTH-1 | Refused: not enough stock (only 4 here) |
| PB10 | north.manager sets a branch price 15.00 (business price 12.00) | List shows 15.00 with "Branch price"; POS in NORTH charges 15.00; Main still 12.00 |
| PB11 | Clear the branch price | Back to 12.00 in NORTH |
| PB12 | north.manager removes NORTH-1 from the branch | Gone from NORTH lists and POS; Main unaffected |
| PB13 | north.manager tries to delete NORTH-1 | Refused: shared product, ask head office |
| PB14 | Admin deletes NORTH-1 (working branch Main) | Product disappears from every branch |
| PB15 | Admin selects All branches, opens Inventory | Branch column; rows for every branch |
| PB16 | Admin in All branches tries Stock in, or New product | Not offered / refused "Choose a working branch first" |
| PB17 | north.manager calls `PUT /products/{id}/branches/{MAIN id}` | 403 "You can only work in your own branch" |
| PB18 | A sale in NORTH, then open it as a Main cashier (`GET /sales/{id}`) | 404 |
| PB19 | Refund a NORTH sale as the NORTH manager | Stock returns to NORTH only |
| PB20 | Cancel an unpaid NORTH sale | Reserved stock released in NORTH only |
| PB21 | Kafka UI: topic `product.events` | `ProductBranchAssigned` for each assignment |

## E6. Stock transfers (Phase 13c-2)

Prepare: Main Branch and NORTH both have product *COLA* assigned; Main has 10 in stock, NORTH has 0. Managers *main.manager* and *north.manager* (BRANCH_MANAGER).

| # | Step | Expected |
|---|---|---|
| TR1 | main.manager: Inventory > Transfers > New transfer to NORTH, 4 x COLA | Status Requested; stock still 10 in Main |
| TR2 | Request 11 x COLA | Error: insufficient stock |
| TR3 | Pick Main as destination | Main is not in the destination list |
| TR4 | north.manager opens Transfers | Sees the transfer, no Approve button |
| TR5 | main.manager: Approve | Status In transit; Main stock 6; NORTH still 0; movement TRANSFER_OUT |
| TR6 | main.manager tries to Cancel after approval | Not offered; the API answers 409 |
| TR7 | north.manager: Receive, quantity 4, confirm | Status Received; NORTH stock 4; movement TRANSFER_IN; cost equals Main's average cost |
| TR8 | Repeat with 5 sent and 3 received | NORTH +3; the line shows Received 3 |
| TR9 | New request, then Reject with a reason | Status Rejected, reason shown, stock unchanged |
| TR10 | Reject without a reason | Error: a reason is required |
| TR11 | New request, then Cancel by the requester | Status Cancelled |
| TR12 | north.manager calls approve on a Main transfer | 404 |
| TR13 | Receive when NORTH has not assigned the product | Error naming the SKU; assign it, then it works |
| TR14 | Admin in All branches opens Transfers | Sees every transfer; no New transfer button |
| TR15 | Kafka UI, topic `inventory.events` | `StockTransferStatusChanged` for each state change |

## E7. Branch on sales, payments and credit (Phase 13d)

Prepare: branches Main and NORTH, a cashier in each, a customer with a credit account (limit 500).

| # | Step | Expected |
|---|---|---|
| BP1 | NORTH cashier sells and pays in cash | Sale and payment recorded; Main cashier does not see the sale |
| BP2 | Main cashier calls `GET /payments/sale/{NORTH sale id}` | 404 |
| BP3 | Main cashier calls `POST /payments` for a NORTH sale | 404 |
| BP4 | NORTH cashier: card payment on a NORTH sale | Works |
| BP5 | Refund a NORTH sale from Main (`POST /sales/{id}/returns`) | 404 |
| BP6 | NORTH manager refunds a NORTH sale | Refund recorded in NORTH; stock back in NORTH |
| BP7 | NORTH cashier charges a NORTH sale to the customer's credit | Approved; balance up by the total |
| BP8 | Main cashier sells to the same customer on credit | Approved; the limit and balance are shared (second purchase counts against the same 500) |
| BP9 | Main cashier tries to charge a NORTH sale to credit | Error: sale not ready for credit |
| BP10 | Customer repays at Main | Balance down everywhere; the repayment is in the Main Branch |
| BP11 | Credit statement | Shows purchases from both branches |
| BP12 | Admin in All branches opens Sales | Branch column; sales of every branch |
| BP13 | Admin in All branches tries to take a payment | Refused: choose a working branch first |
| BP14 | Kafka UI: `sales.events` and `payment.events` | Payloads contain `branchId` |

## E8. Reports per branch and overall (Phase 13e)

Prepare: Main (USD) and NORTH (currency HTG). Under Branches > Exchange rates enter USD -> HTG 130 (or HTG -> USD) dated before the test period. One sale in each branch.

| # | Step | Expected |
|---|---|---|
| RB1 | NORTH manager generates a CUSTOM report | Title names NORTH; amounts show `HTG`; only NORTH sales are counted |
| RB2 | Main manager generates the same period | Amounts in `$`; only Main sales; no By branch table; no credit section |
| RB3 | Admin in All branches generates the same period | By branch table lists Main and NORTH with currency and rate; totals are in USD; NORTH amounts equal HTG / 130 |
| RB4 | Excel of RB3 | Sheet "Branches" with real numbers and a chart; money cells formatted in the report currency |
| RB5 | Admin working in NORTH generates | Same as RB1 (the report follows the working branch) |
| RB6 | NORTH manager lists reports | Sees NORTH reports only; Main's and the overall report are not listed |
| RB7 | NORTH manager opens or downloads a Main report by id | 404 |
| RB8 | Delete the USD/HTG rate, Admin in All branches generates | Error naming the missing rate and the date; no report is created as READY |
| RB9 | Enter the rate again, generate again | Works |
| RB10 | Stock section of RB3 | Value is the sum of each branch converted; low stock names show the branch in brackets |
| RB11 | Reports list | Scope column: branch name, or All branches, plus the currency |
| RB12 | Scheduled weekly/monthly report (or wait for it) | Overall report in the business default currency |
| RB13 | Sales made before this phase | Counted in the Main Branch report |

## E9. Suppliers move to purchasing-service (Phase 14a)

Prepare: run `scripts\upgrade-purchasing-local.ps1` once, then rebuild. Have at least one supplier from before (ideally linked to a product).

| # | Step | Expected |
|---|---|---|
| PU1 | Open Products > Suppliers | The old suppliers are listed (copied once on first start; give it up to a minute) |
| PU2 | Edit an old supplier, add Tax ID, currency `HTG`, terms 45 | Saved; reopening shows the values |
| PU3 | Create a new supplier | Saved; name must be unique (a second one with the same name, any case: error) |
| PU4 | Open a product form, pick the new supplier, save | Works (no error) |
| PU5 | Rename a supplier, open a product that uses it | Product shows the new name |
| PU6 | Make a supplier inactive | Still listed, shown inactive |
| PU7 | Delete an unused supplier, then one used by a product | First: gone; second: gone from the list, product keeps its link (supplier kept inactive in products) |
| PU8 | Cashier (no PRODUCT_EDIT) opens suppliers | Can view, cannot add or edit |
| PU9 | Kafka UI: `purchasing.events` | `supplier.upserted` and `supplier.deleted` events |
| PU10 | Restart purchasing-service | Suppliers are still there, no duplicates |

## E10. Purchase orders (Phase 14b)

Prepare: sign out and in (new permissions). Branches Main (USD) and NORTH (HTG) with USD -> HTG rate 130 entered. Users: a NORTH clerk (INVENTORY_MANAGER role), a NORTH manager (BRANCH_MANAGER), the Admin (head office). A supplier, and a product assigned to NORTH with a purchase price. Default limits: 1,000 and 10,000 (business currency, USD).

| # | Step | Expected |
|---|---|---|
| PO1 | NORTH clerk: Purchasing > New order; pick the supplier, the product, quantity, cost | Draft saved, number PO-000001; only products of NORTH are offered |
| PO2 | Edit the draft (change quantity), save | Updated; still a draft |
| PO3 | Send for approval (total below 1,000 USD, e.g. 50,000 HTG) | Status Awaiting approval, step Branch manager |
| PO4 | The clerk cannot approve (no Approve button); the NORTH manager approves | Status Approved; the approval is in the history |
| PO5 | Order worth about 3,000 USD (390,000 HTG): submit, manager approves | Still Awaiting approval, step Head office |
| PO6 | Admin (head office) approves PO5 | Approved. If Admin created it, expect "cannot approve your own" (separation of duties) |
| PO7 | Order worth about 20,000 USD: submit | Only the Head office step; the NORTH manager gets "waiting for a different approver" |
| PO8 | Reject with an empty reason | Refused; with a reason: Rejected; edit, save, send again | Works, history keeps the rejection |
| PO9 | Admin turns on "approve their own orders" in Approval limits | A user can approve their own order |
| PO10 | Receive part of an approved order | Status Partly received; stock of NORTH up by that quantity; movement STOCK_IN with the receipt reference |
| PO11 | Try to receive more than still due | Refused with the remaining quantity |
| PO12 | Receive the rest | Status Received; stock up; average cost recomputed |
| PO13 | Receive part, then Close | Status Closed; nothing more can be received |
| PO14 | Supplier in a currency different from the branch (e.g. USD supplier, HTG branch) | Order in USD; receipt shows the rate used; stock cost in HTG = USD cost x rate |
| PO15 | Delete the exchange rate, submit or receive | Error naming the missing rate; nothing changes |
| PO16 | Main branch user opens NORTH's order (by id) | Not found; the list shows only Main's orders |
| PO17 | Admin in All branches opens Purchasing | Sees orders of every branch with a Branch column; cannot create or receive |
| PO18 | Cancel a draft and an approved order | Cancelled; a partly received order cannot be cancelled |
| PO19 | Kafka UI: `purchasing.events` | `purchase_order.status_changed` for each step and `goods.received` for receipts |

## E11. Accounts payable (Phase 15)
Sign out and in again first (new permissions). Use a received order from E10 (for example 4 of 10 received at 500 each = 2,000 received).
| ID | Steps | Expected |
|---|---|---|
| AP1 | Payables > Record a bill, pick the received order, enter supplier invoice no. INV-1 and subtotal 1,500 | Bill BL-000001 created in the order's currency; due date = invoice date + supplier payment terms; status Open |
| AP2 | Record a second bill on the same order for 600 | Refused: the bills would be more than the goods received; with 500 it works |
| AP3 | Record another bill for the same supplier with invoice no. `inv-1` | Refused as a duplicate |
| AP4 | Record a bill for an order with nothing received | Refused: nothing received yet |
| AP5 | Record a free bill (no order): choose a supplier, currency, amount | Created; currency defaults to the supplier's |
| AP6 | Enter a due date earlier than the invoice date, or an invoice date in the future | Refused with a clear message |
| AP7 | Pay 400 of a 1,000 bill | Status Partly paid, owed 600; payment SP-000001 listed |
| AP8 | Pay more than is owed, then pay the exact rest | The first is refused; the second makes the bill Paid; a further payment is refused |
| AP9 | Void the first payment with a reason | Payment struck through, bill back to Partly paid with the balance restored |
| AP10 | Void a bill that has payments, then void the payments and void the bill | First refused; then the bill is Void and its invoice number can be entered again |
| AP11 | Tick Overdue only after creating a bill with a past due date | Only late bills show, with days late; paid and void bills never show as late |
| AP12 | Aging tab with bills in two currencies and different lateness | Each supplier and currency row has the right buckets; totals per currency; currencies not added together |
| AP13 | Main branch user opens a NORTH bill by id, or tries to pay it | Not found |
| AP14 | Admin in All branches opens Payables | Sees every branch with a Branch column; cannot record or pay until a working branch is chosen |
| AP15 | A user without AP_PAY (for example a cashier given AP_VIEW) opens a bill | No Pay or Void payment buttons |
| AP16 | Kafka UI: `purchasing.events` | `supplier_bill.status_changed`, `supplier_payment.recorded` and `supplier_payment.voided` as you act |

## E12. Accounts receivable (Phase 16)
Sign out and in again first (new permission). You need a customer with a credit account and some credit purchases; to make one overdue, set a short payment term in Credit settings or wait, or change `due_date` in `credit_db.credit_purchases` for the test.
| ID | Steps | Expected |
|---|---|---|
| AR1 | Customer credit > Receivables aging | Per customer buckets (not due, 1-30, 31-60, 61-90, over 90) and a total row that add up to what customers owe on open purchases |
| AR2 | Change the "As of" date to a later day | Amounts move to later buckets |
| AR3 | Click a customer name | Opens that customer's credit account |
| AR4 | Main branch user opens the aging after a credit sale was made in NORTH | Only Main's credit sales are counted; Admin in All branches sees both |
| AR5 | Admin (head office) opens an account, Purchases tab, on an overdue purchase | A Write off button shows; it does not show on purchases that are not overdue, paid or reversed |
| AR6 | Write off with an empty reason, then with a reason | The first is refused; the second works: purchase status Written off, owed 0, outstanding reduced by that amount |
| AR7 | Look at the account afterwards | Status Suspended; total repaid unchanged; a Write-off line in the Ledger and a Written off figure in the statement |
| AR8 | Try to write off the same purchase again, or one that is not overdue | Refused |
| AR9 | Branch manager (no CREDIT_WRITEOFF) opens the same account | No Write off button; calling the API directly is refused (403) |
| AR10 | Reactivate the account, then charge a new credit sale | Works as before; the written-off purchase stays written off |
| AR11 | Kafka UI: `credit.events` | `credit.purchase.written_off` then `credit.account.suspended` |
| AR12 | Mailpit | The customer receives the usual account-suspended email |

## E13. Cash register (Phase 17)
Sign out and in again first (new permissions). Use a cashier and a branch manager of the same branch.
| ID | Steps | Expected |
|---|---|---|
| CR1 | Cashier: Cash register > choose Register 1, float 100, Open shift | Shift SH-000001 open; stats show float 100 |
| CR2 | Second cashier tries to open Register 1; the first cashier tries to open another | Refused: register busy / you already have an open shift |
| CR3 | Cashier sells 50 in cash at the POS | Shift shows cash sales 50 |
| CR4 | Sell 30 by check or card | Cash sales unchanged |
| CR5 | Refund 20 of the cash sale | Cash refunds 20 on the shift |
| CR6 | Paid in 40 "change from bank", paid out 25 "bank drop" | Both listed with reasons; a paid out above what the drawer holds is refused |
| CR7 | Close the shift as the cashier | The close dialog does not show the expected amount; counted 145 (expected 100+50-20+40-25 = 145) closes with variance 0 |
| CR8 | Repeat and count 10 short | Variance -10 over the tolerance: flagged To review |
| CR9 | Manager: Cash register > Needs review > open the shift > Review with a note | Reviewed by and note shown; the flag disappears |
| CR10 | Manager closes a cashier's open shift | Allowed; a cashier cannot close someone else's shift |
| CR11 | Registers and rules: add "Front desk", switch it off | It cannot be opened while off; a duplicate name is refused |
| CR12 | Turn on "Cash can only be taken during an open shift"; cashier without a shift takes cash | Refused with "Open your cash register shift"; a check is still accepted |
| CR13 | NORTH manager cannot open a Main shift by id; Admin in All branches sees shifts of both | Not found for the first; the second sees a Branch column and cannot open or close |
| CR14 | Kafka UI: `payment.events` | `register.shift_opened` and `register.shift_closed` |

## E14. Wholesale pricing (Phase 18a)

| # | Step | Expected |
|---|---|---|
| WP1 | Edit a product: price 10.00, wholesale 9.00, breaks 10 at 8.50 and 50 at 7.00 | Saved; reopening shows them |
| WP2 | Add two breaks with the same quantity, or 50 at a higher price than 10 | Refused with a clear message |
| WP3 | Customer form: set price level Wholesale | Saved and shown when editing |
| WP4 | POS without customer: add 3 units | 10.00 each; the tile shows "10+ at 8.50" |
| WP5 | Same cart, pick the Wholesale customer | Cart reprices to 9.00 each |
| WP6 | Quantity 10, then 60 (Wholesale customer) | 8.50, then 7.00 each |
| WP7 | Retail customer, quantity 10 | 8.50 each (breaks apply to everyone) |
| WP8 | Wholesale price set above the selling price | Ignored; the lower price is used |
| WP9 | Create the sale, open it | Line prices equal what the POS showed; later price changes do not alter it |
| WP10 | Branch price override of 9.50 with a Wholesale price of 9.00 | Wholesale customer pays 9.00, retail 9.50 |

## E15. Finance section of the overall report (Phase 18b)

| # | Step | Expected |
|---|---|---|
| FS1 | Have unpaid supplier bills in two currencies, one past due | Generate an overall report (All branches): the PDF and Excel (sheet Finance) have one payables line per currency with the right buckets |
| FS2 | Customers with open credit purchases, one overdue by 40 days | Receivables show it in the 31-60 bucket; total equals Receivables aging in the app |
| FS3 | Close a shift in each of two branches, one 10 short, one 5 over | Register table lists both branches with over/short, net converted with each branch's rate |
| FS4 | A branch with no closed shift | Listed with zeros |
| FS5 | A shift needing review, not yet reviewed | Flagged 1 and Awaiting review 1; reviewing it lowers Awaiting review on the next report |
| FS6 | Stop credit-service, generate the report | Report still produced; the receivables part says it was unavailable |
| FS7 | Generate a single-branch report | No Finance section |
| FS8 | Switch the report to French | All Finance labels are French |

## F. Frontend (Phase 8) - repeat on phone (390 px), tablet (768 px), laptop (1366 px)
| ID | Steps | Expected |
|---|---|---|
| F1 | Login, wrong then right password | Error then dashboard (or forced password change) |
| F2 | Language button EN/FR, dark/light | All texts change, choice survives reload |
| F3 | Navigation | Phone: bottom bar; tablet: drawer; laptop: sidebar |
| F4 | POS: scan barcode (type + Enter), change quantity, remove, pick customer, create sale | Cart totals correct, no horizontal scroll |
| F5 | Tables | Phone: cards; larger: table |
| F6 | Sign in as a cashier | Admin menus hidden; typing `/users` in the address bar -> forbidden/redirect |
| F7 | Token expiry (wait or delete access token in storage) | Silent refresh, no logout; invalid refresh -> login page |
| F8 | Print a receipt | Print preview shows only the receipt |

## G. Non-functional spot checks
| ID | Check | Expected |
|---|---|---|
| G1 | 70+ rapid logins from one IP | Gateway answers 429 |
| G2 | Browser from another origin calls the gateway | CORS blocked unless in `CORS_ORIGINS` |
| G3 | `docker compose down` Kafka, create sale, start Kafka | Sale continues (outbox), no duplicate stock moves |
| G4 | Restart a service mid-saga | Saga completes after restart |
