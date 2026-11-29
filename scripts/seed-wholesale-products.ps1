<#
  Adds the WHOLESALE products (cases and boxes) with wholesale price, quantity breaks, opening stock and minimum level,
  through the API gateway so every service stays in sync (events, stock rows, caches).
  Safe to run again: a product that already exists is reused (never changed), and made available in the branch if needed.
  Opening stock is added only for products created or added to the branch by this run, at the cost price (so stock value is right).

  Run from the project root, stack running (new images):
    powershell -ExecutionPolicy Bypass -File scripts\seed-wholesale-products.ps1 -Password "YourAdminPassword"
    powershell -ExecutionPolicy Bypass -File scripts\seed-wholesale-products.ps1 -Password "..." -NoStock
  Edit the $products list below to add your own. Breaks are quantity = unit price, from that quantity up (min 2, price must go down).
#>
param(
  [string]$Api = "http://localhost:8080",
  [string]$User = "admin",
  [string]$Password = "ChangeMe#2026x",
  [string]$BranchId = "00000000-0000-0000-0000-0000000000b1",   # Main Branch
  [switch]$NoStock
)
$ErrorActionPreference = "Stop"

# sku, name, category, supplier, cost, list price, wholesale price, breaks (quantity, price), opening stock, minimum level
$products = @(
  @("WBEV-002","Orange Juice 1L (case of 12)","Beverages","Island Wholesale",14.00,26.00,22.00,@(@(10,20.50),@(40,19.00)),300,60),
  @("WSNK-001","Potato Chips 150g (case of 20)","Snacks","Island Wholesale",14.00,30.00,25.00,@(@(10,23.50),@(30,22.00)),200,40),
  @("WELC-001","USB-C Cable 1m (box of 50)","Electronics","TechSource Inc",90.00,210.00,175.00,@(@(5,165.00),@(20,155.00)),80,15),
  @("WHSE-001","Paper Towels 6pk (case of 8)","Household","Island Wholesale",28.00,56.00,46.00,@(@(6,43.00),@(24,40.00)),150,30),
  @("WHSE-002","Dish Soap 750ml (case of 12)","Household","Island Wholesale",11.00,30.00,24.00,@(,@(10,22.00)),120,25)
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
foreach ($name in ($products | ForEach-Object { $_[2] } | Select-Object -Unique)) {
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
  $sku,$name,$cn,$sn,$cost,$price,$whole,$breaks,$qty,$min = $p
  $tiers = @($breaks | ForEach-Object { @{ minQuantity = [int]$_[0]; unitPrice = [decimal]$_[1] } })
  try {
    $found = Items (Call Get ("/api/v1/products/catalog?size=20&q=" + [uri]::EscapeDataString($sku))) | Where-Object { $_.sku -eq $sku } | Select-Object -First 1
    if (-not $found) {
      $created = Call Post "/api/v1/products" @{ sku = $sku; name = $name; categoryId = $cat[$cn]; supplierId = $sup[$sn];
                                                  purchasePrice = $cost; sellingPrice = $price; description = $name;
                                                  wholesalePrice = $whole; priceTiers = $tiers }
      Write-Host ("  + {0,-8} {1}  (list {2}, wholesale {3}, {4} breaks)" -f $sku, $name, $price, $whole, $tiers.Count) -ForegroundColor Green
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
    $id = $f[0]; $sku,$name,$cn,$sn,$cost,$price,$whole,$breaks,$qty,$min = $f[1]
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
