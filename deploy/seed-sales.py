#!/usr/bin/env python3
"""
Creates demo Point-of-Sale transactions for the 15 products added by deploy/seed-products.sh.

It goes through the real API (the same calls the POS screen makes) and not straight into the databases, because a sale
touches four services: sales (the sale), inventory (stock reservation and cost), payment (the payment and receipt)
and reporting (figures). Inserting rows by hand would leave them out of step. The API keeps stock, payments, receipts and
reports correct.

Run on the server (needs only python3):
  python3 deploy/seed-sales.py --password "YOUR_ADMIN_PASSWORD"
Optional: --api https://35-243-130-77.sslip.io   (default: https://$DOMAIN from .env, or http://localhost:8080 on a dev PC)
"""
import argparse, json, math, os, sys, time, urllib.request, urllib.error, uuid

def default_api():
    env = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".env")
    if os.path.exists(env):
        for line in open(env, encoding="utf-8"):
            if line.startswith("DOMAIN="):
                return "https://" + line.strip().split("=", 1)[1]
    return "http://localhost:8080"

ap = argparse.ArgumentParser()
ap.add_argument("--api", default=default_api())
ap.add_argument("--user", default="admin")
ap.add_argument("--password", default=os.environ.get("ADMIN_PASSWORD"), required=not os.environ.get("ADMIN_PASSWORD"))
a = ap.parse_args()
API, TOKEN = a.api.rstrip("/"), None

class ApiError(SystemExit):
    def __init__(self, code, msg):
        super().__init__(msg); self.code = code

def call(method, path, body=None, headers=None):
    h = {"Content-Type": "application/json"}
    if TOKEN: h["Authorization"] = "Bearer " + TOKEN
    h.update(headers or {})
    req = urllib.request.Request(API + path, method=method, headers=h,
                                 data=json.dumps(body).encode() if body is not None else None)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            raw = r.read().decode()
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as e:
        raise ApiError(e.code, f"HTTP {e.code} on {method} {path}: {e.read().decode()[:300]}")

print(f"Signing in to {API} as {a.user} ...")
TOKEN = call("POST", "/api/v1/auth/login", {"username": a.user, "password": a.password})["accessToken"]

SKUS = ["ELC-101","ELC-102","ELC-103","ELC-104","ELC-105","HOM-101","HOM-102","HOM-103","HOM-104","HOM-105",
        "SPT-101","SPT-102","SPT-103","SPT-104","SPT-105"]
pid = {}
for s in SKUS:
    try:
        pid[s] = call("GET", f"/api/v1/products/by-code/{s}")["id"]
    except SystemExit:
        sys.exit(f"Product {s} not found. Run  bash deploy/seed-products.sh  first.")

def pay(body):
    """The payment service learns about a new sale through an event; wait (up to 30 s) until it is ready."""
    for attempt in range(30):
        try:
            return call("POST", "/api/v1/payments", body)
        except ApiError as e:
            if e.code == 404 and "sale_account_not_found" in str(e) and attempt < 29:
                time.sleep(1); continue
            raise

def new_sale(items, note, expect_ok=True):
    body = {"items": [{"productId": pid[s], "quantity": q} for s, q in items], "notes": note}
    sale = call("POST", "/api/v1/sales", body, {"Idempotency-Key": str(uuid.uuid4())})
    for _ in range(40):                       # stock is reserved asynchronously
        sale = call("GET", f"/api/v1/sales/{sale['id']}")
        if sale["status"] != "PENDING_STOCK": break
        time.sleep(0.5)
    if expect_ok and sale["status"] != "AWAITING_PAYMENT":
        raise SystemExit(f"Sale {sale.get('saleNumber')} is {sale['status']} {sale.get('failureReason','')}")
    return sale

def pay_cash(sale):
    total = float(sale["total"])
    return pay({"saleId": sale["id"], "method": "CASH", "amount": sale["total"],
                "cashTendered": math.ceil(total) + (5 if total % 1 else 0)})

def wait_completed(sale):
    for _ in range(40):
        sale = call("GET", f"/api/v1/sales/{sale['id']}")
        if sale["status"] == "COMPLETED": break
        time.sleep(0.5)
    return sale

made = []
def done(label, sale): made.append((sale.get("saleNumber"), label)); print(f"  {sale.get('saleNumber')}  {label}")

print("Creating sales ...")
s = new_sale([("ELC-101",2),("HOM-102",4)], "Demo POS: cash");               pay_cash(s); done("cash", s)
s = new_sale([("SPT-101",1),("SPT-103",3)], "Demo POS: cash");               pay_cash(s); done("cash", s)
s = new_sale([("ELC-102",1),("ELC-103",2)], "Demo POS: check, cleared")
chk = pay({"saleId": s["id"], "method": "CHECK", "amount": s["total"],
           "checkNumber": "DEMO-" + str(int(time.time()) % 100000), "checkBank": "First Bank", "checkPayer": "Demo Customer"})
call("POST", f"/api/v1/payments/{chk['id']}/clear"); done("check, cleared", s)
s = new_sale([("HOM-103",2),("HOM-104",3)], "Demo POS: cash");               pay_cash(s); done("cash", s)
s = new_sale([("SPT-102",4),("SPT-104",1)], "Demo POS: cash");               pay_cash(s); done("cash", s)
s = new_sale([("ELC-104",1)], "Demo POS: cash");                             pay_cash(s); done("cash", s)
s = new_sale([("HOM-102",10),("HOM-103",5)], "Demo POS: large cash order");  pay_cash(s); done("large cash order", s)
s = new_sale([("HOM-101",2)], "Demo POS: waiting for payment (pay it in the app)"); done("UNPAID, pay it in the app", s)
s = new_sale([("SPT-105",1)], "Demo POS: will be cancelled")
call("POST", f"/api/v1/sales/{s['id']}/cancel", {"reason": "Customer changed their mind (demo)"}); done("cancelled", s)
s = new_sale([("SPT-105",2)], "Demo POS: cash, then 1 returned"); pay_cash(s); s = wait_completed(s)
try:
    call("POST", f"/api/v1/sales/{s['id']}/returns",
         {"items": [{"productId": pid["SPT-105"], "quantity": 1}], "reason": "Zipper broken (demo)"}); done("cash, 1 returned", s)
except ApiError as e:
    done(f"cash (return skipped: {e})", s)
s = new_sale([("HOM-105",1)], "Demo POS: out of stock", expect_ok=False)
done(f"out-of-stock attempt, status {s['status']}", s)

print(f"\nDone: {len(made)} sales. Open Sales, Dashboard, Inventory (stock went down) and Reports in the app.")
