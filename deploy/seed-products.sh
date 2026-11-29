#!/usr/bin/env bash
# Adds 15 demo products straight into the databases (3 categories, prices, stock levels).
# Run on the server from the project folder:  bash deploy/seed-products.sh
# Why three databases: products are normally created through the API, which also sends events so that the inventory
# and sales services learn about them. Direct inserts send no events, so this script writes the same product into
# product_db (catalog), inventory_db (stock + a STOCK_IN movement) and sales_db (POS list). Safe to run twice.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f .env ] && { set -a; source .env; set +a; }
PGU="${POSTGRES_USER:-isp}"
run_sql() {  # $1 = database, SQL on stdin
  if [ -n "${PSQL_DIRECT:-}" ]; then psql -v ON_ERROR_STOP=1 -q -U "$PGU" -d "$1"
  else docker compose -f docker-compose.prod.yml exec -T postgres psql -v ON_ERROR_STOP=1 -q -U "$PGU" -d "$1"; fi
}

# sku | barcode | name | description | category | purchase price | selling price | quantity | minimum
ROWS='ELC-101|2026110000011|Wireless Mouse|2.4 GHz ergonomic wireless mouse|Electronics|6.50|14.99|40|10
ELC-102|2026110000028|Mechanical Keyboard|Full size keyboard with blue switches|Electronics|28.00|59.90|18|5
ELC-103|2026110000035|USB-C Hub 7-in-1|HDMI, USB 3.0 and card reader hub|Electronics|17.00|39.99|25|8
ELC-104|2026110000042|Bluetooth Speaker|Portable waterproof speaker|Electronics|14.00|34.50|30|10
ELC-105|2026110000059|Webcam 1080p|Full HD webcam with microphone|Electronics|12.50|29.99|3|5
HOM-101|2026110000066|LED Desk Lamp|Dimmable lamp with USB charging port|Home|9.00|22.00|22|6
HOM-102|2026110000073|Ceramic Coffee Mug|350 ml white mug|Home|1.80|6.99|120|30
HOM-103|2026110000080|Stainless Water Bottle 750ml|Insulated bottle, keeps drinks cold 24 h|Home|5.20|16.50|60|15
HOM-104|2026110000097|Scented Candle Vanilla|Soy wax candle, 40 h burn time|Home|3.40|11.99|45|10
HOM-105|2026110000103|Storage Basket Large|Woven basket with handles|Home|6.00|18.75|0|5
SPT-101|2026110000110|Yoga Mat 6mm|Non slip exercise mat|Sports|8.50|24.99|35|8
SPT-102|2026110000127|Resistance Bands Set|Set of 5 bands with different strengths|Sports|4.20|14.50|50|12
SPT-103|2026110000134|Speed Jump Rope|Adjustable rope with ball bearings|Sports|2.60|9.99|70|15
SPT-104|2026110000141|Foam Roller 33cm|High density roller for recovery|Sports|7.80|21.99|28|6
SPT-105|2026110000158|Sports Gym Bag|40 litre bag with shoe compartment|Sports|11.00|32.00|16|5'

VALUES_SQL=""
while IFS='|' read -r sku bar name desc cat cost price qty min; do
  [ -z "$sku" ] && continue
  VALUES_SQL+="${VALUES_SQL:+,}('$sku','$bar','$name','$desc','$cat',$cost,$price,$qty,$min)"
done <<< "$ROWS"

# The same product id in every database (derived from the SKU), so a second run changes nothing.
CTE="WITH v(sku,barcode,name,descr,cat,cost,price,qty,minq) AS (VALUES $VALUES_SQL),
 d AS (SELECT md5('isp-seed-' || sku)::uuid AS id, * FROM v)"

echo "1/3 product_db ..."
run_sql product_db <<SQL
INSERT INTO categories (id, name, description)
SELECT md5('isp-seed-cat-' || c)::uuid, c, 'Demo category'
FROM (SELECT DISTINCT cat AS c FROM (VALUES $(echo "$ROWS" | awk -F'|' '{printf "%s('"'"'%s'"'"')", (NR>1?",":""), $5}')) AS t(cat)) x
WHERE NOT EXISTS (SELECT 1 FROM categories k WHERE lower(k.name) = lower(x.c) AND k.parent_id IS NULL);

$CTE
INSERT INTO products (id, sku, barcode, name, description, category_id, purchase_price, selling_price, status)
SELECT d.id, d.sku, d.barcode, d.name, d.descr,
       (SELECT k.id FROM categories k WHERE lower(k.name) = lower(d.cat) AND k.parent_id IS NULL LIMIT 1),
       d.cost, d.price, 'ACTIVE'
FROM d
ON CONFLICT DO NOTHING;
SELECT count(*) AS demo_products_in_catalog FROM products WHERE sku ~ '^(ELC|HOM|SPT)-10[1-5]$';
SQL

echo "2/3 inventory_db ..."
run_sql inventory_db <<SQL
$CTE,
ins AS (
  INSERT INTO stock_items (product_id, sku, product_name, active, quantity_on_hand, min_stock_level, average_cost)
  SELECT id, sku, name, TRUE, qty, minq, cost FROM d
  ON CONFLICT (product_id) DO NOTHING
  RETURNING product_id, sku, quantity_on_hand, average_cost
)
INSERT INTO stock_movements (id, product_id, sku, type, quantity_delta, unit_cost, balance_after, reference, reason, performed_by)
SELECT md5('isp-seed-mv-' || sku)::uuid, product_id, sku, 'STOCK_IN', quantity_on_hand, average_cost, quantity_on_hand,
       'SEED', 'Opening stock (demo data)', 'seed-script'
FROM ins WHERE quantity_on_hand > 0;
SELECT count(*) AS demo_items_in_stock FROM stock_items WHERE sku ~ '^(ELC|HOM|SPT)-10[1-5]$';
SQL

echo "3/3 sales_db ..."
run_sql sales_db <<SQL
$CTE
INSERT INTO product_info (product_id, sku, barcode, name, selling_price, active)
SELECT id, sku, barcode, name, price, TRUE FROM d
ON CONFLICT (product_id) DO NOTHING;
SELECT count(*) AS demo_products_in_pos FROM product_info WHERE sku ~ '^(ELC|HOM|SPT)-10[1-5]$';
SQL
echo "Done. Each count above should be 15. Reload the app: Products, Inventory and POS now show the new items."
