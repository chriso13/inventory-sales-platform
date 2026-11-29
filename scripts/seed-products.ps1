<#
  Adds products (with stock) through the API gateway, so every service stays in sync (events, stock rows, caches).
  Only categories, suppliers, products and opening stock are touched. No customers, no sales.
  Safe to run again:
    - a product that already exists is reused, and made available in the branch if it is not there yet
    - opening stock is added only for products created or added to the branch by this run

  Run from the project root, stack running (the NEW images: scripts\start-all.ps1 -Build once):
    powershell -ExecutionPolicy Bypass -File scripts\seed-products.ps1
    powershell -ExecutionPolicy Bypass -File scripts\seed-products.ps1 -Password "YourAdminPassword"
    powershell -ExecutionPolicy Bypass -File scripts\seed-products.ps1 -NoStock        products only, stock stays 0
  Edit the $products list below to add your own products.
#>
param(
  [string]$Api = "http://localhost:8080",
  [string]$User = "admin",
  [string]$Password = "ChangeMe#2026x",
  [string]$BranchId = "00000000-0000-0000-0000-0000000000b1",   # Main Branch
  [switch]$NoStock
)
$ErrorActionPreference = "Stop"

# sku, barcode, name, category, supplier, cost, price, opening stock, minimum level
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
$suppliers = @(
  @{ name = "Island Wholesale"; contactName = "Pierre Louis"; email = "orders@island-wholesale.example"; phone = "305-555-0101"; address = "12 Harbor Rd, Miami FL" },
  @{ name = "TechSource Inc"; contactName = "Dana Webb"; email = "sales@techsource.example"; phone = "212-555-0150"; address = "500 5th Ave, New York NY" }
)

function Call($method, $path, $body = $null) {
  $req = @{ Method = $method; Uri = "$Api$path"; Headers = @{ Authorization = "Bearer $script:token" }; ContentType = "application/json" }
  if ($null -ne $body) { $req.Body = ($body | ConvertTo-Json -Depth 8) }
  $r = Invoke-RestMethod @req
  # Some responses arrive as plain text: parse them ourselves
  if ($r -is [string] -and $r.Trim().Length -gt 0 -and ($r.TrimStart()[0] -eq '[' -or $r.TrimStart()[0] -eq '{')) { $r = $r | ConvertFrom-Json }
  return $r
}
function Items($page) {
  if ($null -eq $page) { return @() }
  if ($page -isnot [array] -and $page.PSObject.Properties['items']) { return @($page.items) }
  if ($page -isnot [array] -and $page.PSObject.Properties['content']) { return @($page.content) }
  return @($page)
}
function Status-Of($err) { try { [int]$err.Exception.Response.StatusCode } catch { 0 } }

Write-Host "Signing in as $User ..."
try {
  $login = Invoke-RestMethod -Method Post -Uri "$Api/api/v1/auth/login" -ContentType "application/json" `
    -Body (@{ username = $User; password = $Password } | ConvertTo-Json)
} catch { Write-Host "Sign-in failed. Check the stack is up and pass -Password." -ForegroundColor Red; exit 1 }
$script:token = $login.accessToken

Write-Host "Categories and suppliers ..."
$cat = @{}
$raw = Call Get "/api/v1/categories"
foreach ($c in (Items $raw)) {
  if ($c -isnot [psobject] -or -not $c.PSObject.Properties['name']) {
    Write-Host "Unexpected answer from /api/v1/categories: $(($raw | Out-String).Trim().Substring(0, [Math]::Min(300, ($raw | Out-String).Trim().Length)))" -ForegroundColor Red
    Write-Host "Is product-service running the new image? (docker compose ps product-service)" -ForegroundColor Yellow
    exit 1
  }
  $cat[$c.name] = $c.id
}
foreach ($name in ($products | ForEach-Object { $_[3] } | Select-Object -Unique)) {
  if (-not $cat.ContainsKey($name)) { $cat[$name] = (Call Post "/api/v1/categories" @{ name = $name; description = $name }).id }
}
$sup = @{}
foreach ($s in (Items (Call Get "/api/v1/suppliers?size=100"))) { $sup[$s.name] = $s.id }
foreach ($s in $suppliers) {
  if (-not $sup.ContainsKey($s.name)) { $sup[$s.name] = (Call Post "/api/v1/suppliers" $s).id }
}

Write-Host "Products ..."
$added = 0; $reused = 0; $failed = 0
$fresh = @()    # products that need opening stock
foreach ($p in $products) {
  $sku,$bc,$name,$cn,$sn,$cost,$price,$qty,$min = $p
  try {
    $found = Items (Call Get ("/api/v1/products/catalog?size=20&q=" + [uri]::EscapeDataString($sku))) | Where-Object { $_.sku -eq $sku } | Select-Object -First 1
    if (-not $found) {
      $created = Call Post "/api/v1/products" @{ sku = $sku; barcode = $bc; name = $name; categoryId = $cat[$cn]; supplierId = $sup[$sn];
                                                  purchasePrice = $cost; sellingPrice = $price; description = $name }
      Write-Host ("  + {0,-8} {1}" -f $sku, $name) -ForegroundColor Green
      $fresh += ,@($created.id, $p); $added++
    } elseif (-not $found.inBranch) {
      Call Put "/api/v1/products/$($found.id)/branches/$BranchId" @{ priceOverride = $null } | Out-Null
      Write-Host ("  ~ {0,-8} {1} (already in the catalogue, now added to the branch)" -f $sku, $name) -ForegroundColor Yellow
      $fresh += ,@($found.id, $p); $reused++
    } else {
      Write-Host ("  = {0,-8} {1} (already there)" -f $sku, $name)
      $reused++
    }
  } catch {
    $failed++
    Write-Host ("  ! {0,-8} failed (HTTP {1}): {2}" -f $sku, (Status-Of $_), $_.Exception.Message) -ForegroundColor Red
  }
}

if (-not $NoStock -and $fresh.Count -gt 0) {
  Write-Host "Opening stock ..."
  Start-Sleep -Seconds 2    # the inventory rows are created from the product events
  foreach ($f in $fresh) {
    $id = $f[0]; $sku,$bc,$name,$cn,$sn,$cost,$price,$qty,$min = $f[1]
    $ok = $false
    for ($try = 1; $try -le 6 -and -not $ok; $try++) {
      try {
        if ($qty -gt 0) { Call Post "/api/v1/inventory/stock-in" @{ productId = $id; quantity = $qty; unitCost = $cost; reference = "OPENING-STOCK" } | Out-Null }
        Call Put "/api/v1/inventory/items/$id/min-level" @{ minStockLevel = $min } | Out-Null
        $ok = $true
        Write-Host ("  {0,-8} {1} on hand, minimum {2}" -f $sku, $qty, $min)
      } catch { Start-Sleep -Seconds 2 }
    }
    if (-not $ok) { $failed++; Write-Host ("  ! {0,-8} stock not added (is inventory-service running the new image?)" -f $sku) -ForegroundColor Red }
  }
}

Write-Host ""
Write-Host ("Done: {0} created, {1} reused, {2} failed." -f $added, $reused, $failed) -ForegroundColor Cyan
Write-Host "Open Products and Inventory (Ctrl+F5) to see them."
if ($failed -gt 0) { exit 1 }
