<#
  Creates demo data through the API gateway so you can test the whole flow:
  categories, suppliers, 12 products with stock (some low, one out of stock), 5 customers, a demo cashier,
  and 7 sales (cash, check, split cash + debit card, unpaid, cancelled, returned).
  Safe to run again: existing categories/products/customers are reused (sales are always added).

  Usage (stack running, from the project root):
    powershell -ExecutionPolicy Bypass -File scripts\seed-demo-data.ps1
    powershell -ExecutionPolicy Bypass -File scripts\seed-demo-data.ps1 -Password "YourAdminPassword"
  Needs CARD_GATEWAY=mock (default) for the card payment, and an admin (SUPER_ADMIN has every permission).
#>
param(
  [string]$Api = "http://localhost:8080",
  [string]$User = "admin",
  [string]$Password = "ChangeMe#2026x"
)
$ErrorActionPreference = "Stop"

function Call($method, $path, $body = $null, $headers = @{}) {
  $h = @{ Authorization = "Bearer $script:token" } + $headers
  $req = @{ Method = $method; Uri = "$Api$path"; Headers = $h; ContentType = "application/json" }
  if ($null -ne $body) { $req.Body = ($body | ConvertTo-Json -Depth 8) }
  Invoke-RestMethod @req
}
function Try-Call($method, $path, $body = $null) {
  try { Call $method $path $body } catch {
    $code = $_.Exception.Response.StatusCode.value__
    if ($code -eq 409) { return $null }   # already exists
    throw
  }
}

Write-Host "Signing in as $User ..."
$login = Invoke-RestMethod -Method Post -Uri "$Api/api/v1/auth/login" -ContentType "application/json" `
  -Body (@{ username = $User; password = $Password } | ConvertTo-Json)
$script:token = $login.accessToken

# ---- categories and suppliers
Write-Host "Categories and suppliers ..."
foreach ($c in "Beverages","Snacks","Electronics","Household") { Try-Call Post "/api/v1/categories" @{ name = $c; description = "$c (demo)" } | Out-Null }
$cat = @{}; foreach ($c in (Call Get "/api/v1/categories")) { $cat[$c.name] = $c.id }
$sup = @{}
$existingSup = Call Get "/api/v1/suppliers?size=100"
$supList = if ($existingSup.content) { $existingSup.content } else { $existingSup }
foreach ($s in $supList) { $sup[$s.name] = $s.id }
foreach ($s in @(
  @{ name = "Island Wholesale"; contactName = "Pierre Louis"; email = "orders@island-wholesale.example"; phone = "305-555-0101"; address = "12 Harbor Rd, Miami FL" },
  @{ name = "TechSource Inc"; contactName = "Dana Webb"; email = "sales@techsource.example"; phone = "212-555-0150"; address = "500 5th Ave, New York NY" })) {
  if (-not $sup.ContainsKey($s.name)) { $sup[$s.name] = (Call Post "/api/v1/suppliers" $s).id }
}

# ---- products: sku, barcode, name, category, supplier, cost, price, stock (0 = none), min level
$products = @(
  @("BEV-001","100000000001","Spring Water 500ml","Beverages","Island Wholesale",0.30,0.99,200,40),
  @("BEV-002","100000000002","Orange Juice 1L","Beverages","Island Wholesale",1.40,3.49,80,20),
  @("BEV-003","100000000003","Cola Can 330ml","Beverages","Island Wholesale",0.45,1.29,150,30),
  @("SNK-001","100000000004","Potato Chips 150g","Snacks","Island Wholesale",1.00,2.49,60,15),
  @("SNK-002","100000000005","Chocolate Bar","Snacks","Island Wholesale",0.60,1.79,8,15),
  @("SNK-003","100000000006","Salted Peanuts 200g","Snacks","Island Wholesale",1.20,2.99,0,10),
  @("ELC-001","100000000007","USB-C Cable 1m","Electronics","TechSource Inc",2.50,9.99,40,10),
  @("ELC-002","100000000008","Wireless Mouse","Electronics","TechSource Inc",8.00,19.99,25,5),
  @("ELC-003","100000000009","Phone Charger 20W","Electronics","TechSource Inc",5.50,15.99,4,8),
  @("HSE-001","100000000010","Dish Soap 750ml","Household","Island Wholesale",1.10,3.29,50,10),
  @("HSE-002","100000000011","Paper Towels 6pk","Household","Island Wholesale",4.00,8.99,35,10),
  @("HSE-003","100000000012","LED Bulb 9W","Household","TechSource Inc",1.50,4.49,70,15)
)
Write-Host "Products and stock ..."
$pids = @{}
foreach ($p in $products) {
  $sku,$bc,$name,$cn,$sn,$cost,$price,$qty,$min = $p
  $created = Try-Call Post "/api/v1/products" @{ sku = $sku; barcode = $bc; name = $name; categoryId = $cat[$cn]; supplierId = $sup[$sn];
                                                  purchasePrice = $cost; sellingPrice = $price; description = "$name (demo)" }
  if ($created) {
    $pids[$sku] = $created.id
    if ($qty -gt 0) { Call Post "/api/v1/inventory/stock-in" @{ productId = $created.id; quantity = $qty; unitCost = $cost; reference = "DEMO-RECEIPT" } | Out-Null }
    Start-Sleep -Milliseconds 300
  } else {
    $pids[$sku] = (Call Get "/api/v1/products/by-code/$sku").id
  }
}
Start-Sleep -Seconds 2   # inventory rows are created from product events
foreach ($p in $products) {
  try { Call Put "/api/v1/inventory/items/$($pids[$p[0]])/min-level" @{ minStockLevel = $p[8] } | Out-Null } catch { Write-Host "  (min level skipped for $($p[0]))" }
}

# ---- customers
Write-Host "Customers ..."
$cust = @{}
$customers = @(
  @{ type="INDIVIDUAL"; firstName="Marie"; lastName="Joseph"; email="marie.joseph@example.com"; phone="305-555-0201"; city="Miami"; state="FL"; country="USA" },
  @{ type="INDIVIDUAL"; firstName="James"; lastName="Carter"; email="james.carter@example.com"; phone="212-555-0202"; city="New York"; state="NY"; country="USA" },
  @{ type="INDIVIDUAL"; firstName="Sophie"; lastName="Laurent"; email="sophie.laurent@example.com"; phone="617-555-0203"; city="Boston"; state="MA"; country="USA" },
  @{ type="BUSINESS"; companyName="Sunrise Cafe LLC"; email="buy@sunrisecafe.example"; phone="305-555-0204"; city="Miami"; state="FL"; country="USA" },
  @{ type="BUSINESS"; companyName="Northside Office Supply"; email="orders@northside.example"; phone="718-555-0205"; city="Brooklyn"; state="NY"; country="USA" })
foreach ($c in $customers) {
  $key = if ($c.companyName) { $c.companyName } else { "$($c.firstName) $($c.lastName)" }
  $found = Call Get ("/api/v1/customers?q=" + [uri]::EscapeDataString($key))
  $list = if ($found.content) { $found.content } else { @() }
  $match = $list | Where-Object { $_.email -eq $c.email } | Select-Object -First 1
  $cust[$key] = if ($match) { $match.id } else { (Call Post "/api/v1/customers" $c).id }
}

# ---- demo cashier
Write-Host "Demo cashier (cashier1 / Cashier-Demo-2026!) ..."
Try-Call Post "/api/v1/users" @{ username = "cashier1"; email = "cashier1@example.com"; fullName = "Demo Cashier"; language = "en";
                                  password = "Cashier-Demo-2026!"; roles = @("CASHIER") } | Out-Null

# ---- sales
function New-Sale($items, $customerName, $note) {
  $lines = @($items | ForEach-Object { @{ productId = $pids[$_[0]]; quantity = $_[1] } })
  $body = @{ items = $lines; notes = $note }
  if ($customerName) { $body.customerId = $cust[$customerName] }
  $sale = Call Post "/api/v1/sales" $body @{ "Idempotency-Key" = [guid]::NewGuid().ToString() }
  for ($i = 0; $i -lt 30; $i++) {          # the saga reserves stock asynchronously
    $sale = Call Get "/api/v1/sales/$($sale.id)"
    if ($sale.status -ne "PENDING_STOCK") { break }
    Start-Sleep -Milliseconds 500
  }
  if ($sale.status -ne "AWAITING_PAYMENT") { throw "Sale $($sale.saleNumber) is $($sale.status) $($sale.failureReason)" }
  $sale
}
function Pay($sale, $method, $amount, $extra = @{}) {
  Call Post "/api/v1/payments" (@{ saleId = $sale.id; method = $method; amount = $amount } + $extra)
}

Write-Host "Sales ..."
$s1 = New-Sale @(,@("BEV-001",6)) "Marie Joseph" "Demo: cash"
Pay $s1 "CASH" $s1.total @{ cashTendered = [math]::Ceiling([double]$s1.total) + 5 } | Out-Null

$s2 = New-Sale @(@("ELC-001",2),@("ELC-002",1)) "James Carter" "Demo: check, cleared"
$chk = Pay $s2 "CHECK" $s2.total @{ checkNumber = "DEMO-" + (Get-Random -Maximum 99999); checkBank = "First Bank"; checkPayer = "James Carter" }
Call Post "/api/v1/payments/$($chk.id)/clear" | Out-Null

$s3 = New-Sale @(@("HSE-001",3),@("HSE-002",2)) "Sunrise Cafe LLC" "Demo: split cash + debit card"
$cash = [math]::Round([double]$s3.total / 2, 2); $card = [math]::Round([double]$s3.total - $cash, 2)
Pay $s3 "CASH" $cash @{ cashTendered = $cash } | Out-Null
$dc = Pay $s3 "DEBIT_CARD" $card
Call Post "/api/v1/payments/$($dc.id)/dev/card-result" @{ outcome = "SUCCEEDED"; funding = "debit" } | Out-Null

$s4 = New-Sale @(@("SNK-001",4),@("BEV-003",10)) $null "Demo: walk-in, cash"
Pay $s4 "CASH" $s4.total @{ cashTendered = [math]::Ceiling([double]$s4.total) } | Out-Null

$s5 = New-Sale @(,@("HSE-003",5)) "Sophie Laurent" "Demo: waiting for payment (try paying it in the app)"

$s6 = New-Sale @(,@("BEV-002",2)) "Marie Joseph" "Demo: will be cancelled"
Call Post "/api/v1/sales/$($s6.id)/cancel" @{ reason = "Customer changed their mind (demo)" } | Out-Null

$s7 = New-Sale @(@("ELC-003",1),@("SNK-002",2)) "Northside Office Supply" "Demo: paid, then 1 charger returned"
Pay $s7 "CASH" $s7.total @{ cashTendered = [math]::Ceiling([double]$s7.total) } | Out-Null
for ($i = 0; $i -lt 20; $i++) { $s7 = Call Get "/api/v1/sales/$($s7.id)"; if ($s7.status -eq "COMPLETED") { break }; Start-Sleep -Milliseconds 500 }
try { Call Post "/api/v1/sales/$($s7.id)/returns" @{ items = @(@{ productId = $pids["ELC-003"]; quantity = 1 }); reason = "Defective (demo)" } | Out-Null }
catch { Write-Host "  (return skipped: $($_.Exception.Message))" }

Write-Host ""
Write-Host "Done. Open http://localhost:4200 and look at:" -ForegroundColor Green
Write-Host "  Dashboard / Inventory : low stock (SNK-002, ELC-003), out of stock (SNK-003)"
Write-Host "  Sales                 : 7 demo sales; '$($s5.saleNumber)' is waiting for payment"
Write-Host "  Sign in as cashier1 / Cashier-Demo-2026! to test the cashier view (you must change the password)"
