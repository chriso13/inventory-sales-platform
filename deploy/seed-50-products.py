#!/usr/bin/env python3
"""
Adds 50 products through the real API: 30 retail products (sold per unit) and 20 wholesale products (sold per case,
with units per case), each with opening stock. Going through the API is what the Products screen does, so the
inventory and sales services, the main branch assignment and the stock movements all stay consistent.

Safe to run twice: a SKU that already exists is skipped (and gets no second opening stock).

Run on the server from the project folder (needs only python3). It asks for the admin password, so the password
is never typed on the command line:
  python3 deploy/seed-50-products.py
Options:  --api https://35-243-130-77.sslip.io   --user admin   --dry-run (print the list, change nothing)
          --fill-images  give a placeholder picture to every existing product that has no Image URL, then stop

Every product gets an Image URL (a labelled placeholder picture). Replace it with a real photo link in Products > Edit.
"""
import argparse, getpass, json, os, sys, time, urllib.parse, urllib.request, urllib.error

# ----------------------------------------------------------------------------------------------------------------
# RETAIL: sku | name | category | cost per unit | price per unit | opening units
RETAIL = [
 ("RT-001", "Potato Chips Classic 150g", "Snacks", "1.10", "2.49", 120),
 ("RT-002", "Tortilla Chips Nacho 200g", "Snacks", "1.25", "2.79", 90),
 ("RT-003", "Salted Peanuts 200g", "Snacks", "0.90", "1.99", 80),
 ("RT-004", "Milk Chocolate Bar 100g", "Snacks", "0.70", "1.49", 150),
 ("RT-005", "Gummy Bears 175g", "Snacks", "0.85", "1.89", 100),
 ("RT-006", "Granola Bar Honey Oat", "Snacks", "0.60", "1.39", 140),
 ("RT-007", "Orange Juice 1L", "Beverages", "1.40", "3.29", 60),
 ("RT-008", "Apple Juice 1L", "Beverages", "1.35", "3.19", 60),
 ("RT-009", "Iced Tea Lemon 500ml", "Beverages", "0.75", "1.79", 96),
 ("RT-010", "Energy Drink 250ml", "Beverages", "1.05", "2.49", 72),
 ("RT-011", "Sparkling Water 1L", "Beverages", "0.60", "1.49", 84),
 ("RT-012", "Cola 1.5L", "Beverages", "1.10", "2.59", 66),
 ("RT-013", "Spaghetti 500g", "Grocery", "0.80", "1.89", 110),
 ("RT-014", "Basmati Rice 1kg", "Grocery", "1.70", "3.69", 70),
 ("RT-015", "Olive Oil 500ml", "Grocery", "4.20", "7.99", 40),
 ("RT-016", "Canned Tomatoes 400g", "Grocery", "0.65", "1.59", 130),
 ("RT-017", "Peanut Butter 340g", "Grocery", "1.90", "3.99", 55),
 ("RT-018", "Corn Flakes 500g", "Grocery", "2.00", "4.29", 48),
 ("RT-019", "Dish Soap 500ml", "Household", "1.30", "2.99", 75),
 ("RT-020", "Paper Towels 2 Rolls", "Household", "1.80", "3.79", 60),
 ("RT-021", "Trash Bags 30 Count", "Household", "2.10", "4.49", 50),
 ("RT-022", "Laundry Detergent 1L", "Household", "3.60", "6.99", 45),
 ("RT-023", "Kitchen Sponges 3 Pack", "Household", "0.90", "2.29", 85),
 ("RT-024", "Batteries AA 4 Pack", "Household", "2.40", "5.49", 64),
 ("RT-025", "Shampoo 400ml", "Personal Care", "2.50", "5.49", 50),
 ("RT-026", "Toothpaste 100ml", "Personal Care", "1.20", "2.99", 90),
 ("RT-027", "Hand Soap 250ml", "Personal Care", "1.00", "2.49", 80),
 ("RT-028", "Deodorant Stick 50g", "Personal Care", "1.80", "3.99", 70),
 ("RT-029", "Body Lotion 250ml", "Personal Care", "2.30", "4.99", 44),
 ("RT-030", "Toothbrush Medium", "Personal Care", "0.50", "1.49", 120),
]
# WHOLESALE: sku | name | category | units per case | cost per case | price per case | opening cases | price per single unit
# (price per single unit None = case price divided by units per case; a number = the price you choose)
WHOLESALE = [
 ("WH-001", "Bottled Water 500ml (case of 24)", "Beverages", 24, "5.40", "9.60", 20, "0.65"),
 ("WH-002", "Cola Can 330ml (case of 24)", "Beverages", 24, "11.50", "17.28", 15, "1.00"),
 ("WH-003", "Orange Juice 1L (case of 12)", "Beverages", 12, "13.20", "22.80", 12, None),
 ("WH-004", "Sparkling Water 1L (case of 12)", "Beverages", 12, "6.00", "10.80", 14, None),
 ("WH-005", "Energy Drink 250ml (case of 24)", "Beverages", 24, "20.40", "34.80", 10, "1.80"),
 ("WH-006", "Iced Tea 500ml (case of 12)", "Beverages", 12, "6.60", "11.40", 12, None),
 ("WH-007", "Potato Chips 150g (box of 20)", "Snacks", 20, "18.00", "29.00", 10, "2.20"),
 ("WH-008", "Chocolate Bar 100g (box of 36)", "Snacks", 36, "20.50", "34.00", 8, "1.20"),
 ("WH-009", "Granola Bars (box of 48)", "Snacks", 48, "25.00", "40.80", 6, "1.10"),
 ("WH-010", "Salted Peanuts 200g (case of 24)", "Snacks", 24, "19.20", "32.00", 8, None),
 ("WH-011", "Instant Noodles 70g (box of 40)", "Grocery", 40, "12.00", "16.00", 10, "0.55"),
 ("WH-012", "Spaghetti 500g (case of 20)", "Grocery", 20, "14.50", "26.00", 9, None),
 ("WH-013", "Basmati Rice 1kg (bag of 10)", "Grocery", 10, "15.00", "28.00", 12, "3.20"),
 ("WH-014", "Canned Tomatoes 400g (case of 24)", "Grocery", 24, "13.20", "24.00", 10, None),
 ("WH-015", "Olive Oil 500ml (case of 12)", "Grocery", 12, "46.00", "78.00", 6, "7.50"),
 ("WH-016", "Dish Soap 500ml (case of 12)", "Household", 12, "13.20", "24.00", 10, "2.60"),
 ("WH-017", "Paper Towels (pack of 24 rolls)", "Household", 24, "20.00", "34.00", 8, None),
 ("WH-018", "Trash Bags 30ct (case of 20)", "Household", 20, "36.00", "62.00", 6, None),
 ("WH-019", "Laundry Detergent 1L (case of 8)", "Household", 8, "24.00", "42.00", 7, "6.50"),
 ("WH-020", "Toothpaste 100ml (box of 36)", "Personal Care", 36, "34.00", "58.00", 6, "2.50"),
]
# ----------------------------------------------------------------------------------------------------------------

def default_api():
    env = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".env")
    if os.path.exists(env):
        for line in open(env, encoding="utf-8"):
            if line.startswith("DOMAIN="):
                return "https://" + line.strip().split("=", 1)[1].strip().strip('"')
    return "http://localhost:8080"

ap = argparse.ArgumentParser()
ap.add_argument("--api", default=default_api())
ap.add_argument("--user", default="admin")
ap.add_argument("--password", default=os.environ.get("ADMIN_PASSWORD"))
ap.add_argument("--dry-run", action="store_true")
ap.add_argument("--fill-images", action="store_true")
a = ap.parse_args()
API, TOKEN = a.api.rstrip("/"), None

if a.dry_run:
    print(f"{len(RETAIL)} retail + {len(WHOLESALE)} wholesale products would be created on {API}:")
    for r in RETAIL: print(f"  retail     {r[0]}  {r[1]:<38} {r[2]:<14} ${r[4]}/unit  {r[5]} units")
    for w in WHOLESALE: print(f"  wholesale  {w[0]}  {w[1]:<38} {w[2]:<14} ${w[5]}/case of {w[3]}  {w[6]} cases")
    sys.exit(0)

class ApiError(Exception):
    def __init__(self, code, msg):
        super().__init__(msg); self.code = code

def call(method, path, body=None):
    h = {"Content-Type": "application/json"}
    if TOKEN: h["Authorization"] = "Bearer " + TOKEN
    req = urllib.request.Request(API + path, method=method, headers=h,
                                 data=json.dumps(body).encode() if body is not None else None)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            raw = r.read().decode()
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as e:
        raise ApiError(e.code, f"HTTP {e.code} on {method} {path}: {e.read().decode()[:300]}")
    except urllib.error.URLError as e:
        sys.exit(f"Cannot reach {API}: {e.reason}")

password = a.password or getpass.getpass(f"Password for '{a.user}' (not shown): ")
print(f"Signing in to {API} as {a.user} ...")
try:
    TOKEN = call("POST", "/api/v1/auth/login", {"username": a.user, "password": password})["accessToken"]
except ApiError as e:
    sys.exit(f"Sign in failed ({e.code}). Check the user name and password.")

# ---- categories (created when missing)
raw = call("GET", "/api/v1/categories?size=200")
cats = {c["name"].lower(): c["id"] for c in (raw if isinstance(raw, list) else raw.get("content", []))}
def category(name):
    if name.lower() not in cats:
        cats[name.lower()] = call("POST", "/api/v1/categories", {"name": name, "description": name})["id"]
        print(f"  + category {name}")
    return cats[name.lower()]

def picture(name):                      # placeholder picture carrying the product name; swap for a real photo later
    label = name.split(" (")[0][:30]
    return "https://placehold.co/600x450/EAF0FF/1E3A8A.png?text=" + urllib.parse.quote_plus(label)

def fill_images():
    """Give every product that has no picture a placeholder Image URL (all other fields are sent back unchanged)."""
    done = page = 0
    while True:
        raw = call("GET", f"/api/v1/products?size=100&page={page}")
        items = raw.get("items") or raw.get("content") or []
        for p in items:
            if (p.get("imageUrl") or "").strip():
                continue
            body = {k: p.get(k) for k in ("barcode", "name", "description", "categoryId", "supplierId", "purchasePrice",
                                           "sellingPrice", "wholesalePrice", "priceTiers", "unitsPerCase", "casePrice", "caseCost")}
            body["imageUrl"] = picture(p["name"])
            try:
                call("PUT", "/api/v1/products/" + p["id"], body); done += 1; print(f"  + {p['sku']}  picture added")
            except ApiError as e:
                print(f"  ! {p['sku']} FAILED: {e}")
        if len(items) < 100:
            break
        page += 1
    print(f"\nDone: {done} products got a picture.")

if a.fill_images:
    fill_images(); sys.exit(0)

def barcode(sku):                       # a stable 13 digit code per SKU, so a second run never clashes
    digits = "".join(ch for ch in sku if ch.isdigit())
    return ("2026" + ("1" if sku.startswith("RT") else "2") + digits).ljust(13, "0")[:13]

def stock_in(path, body):
    """The stock row is created by an event a moment after the product, so retry while it is not there yet."""
    for attempt in range(40):
        try:
            return call("POST", path, body)
        except ApiError as e:
            if e.code == 404 and attempt < 39:
                time.sleep(1); continue
            raise

created = skipped = failed = 0
def exists(sku):
    try:
        call("GET", f"/api/v1/products/by-code/{sku}"); return True
    except ApiError as e:
        if e.code == 404: return False
        raise

def create(sku, body, stock_path, stock_body, label):
    global created, skipped, failed
    try:
        if exists(sku):
            skipped += 1; print(f"  = {sku} already exists, skipped"); return
        p = call("POST", "/api/v1/products", body)
        stock_in(stock_path, {"productId": p["id"], **stock_body})
        created += 1; print(f"  + {sku}  {label}")
    except ApiError as e:
        failed += 1; print(f"  ! {sku} FAILED: {e}")

print("Retail products ...")
for sku, name, cat, cost, price, qty in RETAIL:
    create(sku, {"sku": sku, "barcode": barcode(sku), "name": name, "description": name, "categoryId": category(cat),
                 "productType": "RETAIL", "purchasePrice": float(cost), "sellingPrice": float(price),
                 "imageUrl": picture(name)},
           "/api/v1/inventory/stock-in", {"quantity": qty, "unitCost": float(cost), "reference": "SEED"},
           f"{name}  ${price}/unit  {qty} units")

print("Wholesale products ...")
for sku, name, cat, upc, ccost, cprice, cases, unit_price in WHOLESALE:
    body = {"sku": sku, "barcode": barcode(sku), "name": name, "description": name, "categoryId": category(cat),
            "productType": "WHOLESALE", "unitsPerCase": upc, "caseCost": float(ccost), "casePrice": float(cprice),
            "imageUrl": picture(name)}
    if unit_price is not None:
        body["sellingPrice"] = float(unit_price)
    create(sku, body, "/api/v1/inventory/cases/stock-in", {"cases": cases, "caseCost": float(ccost), "reference": "SEED"},
           f"{name}  ${cprice}/case of {upc}  {cases} cases")

print(f"\nDone: {created} created, {skipped} already there, {failed} failed.")
sys.exit(1 if failed else 0)
