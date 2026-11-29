<#
Deletes ALL business data from every database and keeps only:
  - users, roles, permissions and sign-in credentials   (user_db and auth_db, untouched)
  - categories                                          (product_db.categories)
  - the business settings, the branches and the exchange rates (branch_db), because every user is
    assigned to a branch and cannot sign in or work without one.
  - the settings rows the services need to work: credit settings, cash registers and register rules,
    purchase order policy (without them the screens fail with "unexpected error").
Everything else is emptied: products, stock, sales, payments, credit, suppliers, purchase orders, customers,
reports, notifications, outbox/inbox events. Table structures and Flyway history are not touched.

Run from the project folder (PowerShell 5 is fine). The Postgres container must be running:
  powershell -ExecutionPolicy Bypass -File scripts\reset-data.ps1 -DryRun     only list what would be emptied
  powershell -ExecutionPolicy Bypass -File scripts\reset-data.ps1             asks you to type DELETE, then empties
  powershell -ExecutionPolicy Bypass -File scripts\reset-data.ps1 -Force      no question (for repeated test resets)
  -KeepRedis                                                                  do not clear the Redis cache
Local / test use only. There is no undo: take a backup first if the data matters.
#>
param(
  [switch]$DryRun,
  [switch]$Force,
  [switch]$KeepRedis
)
$ErrorActionPreference = "Stop"
$pgUser = if ($env:POSTGRES_USER) { $env:POSTGRES_USER } else { "isp" }

# database -> tables that are KEPT. "*" = the whole database is kept.
$keep = [ordered]@{
  "user_db"         = @("*")
  "auth_db"         = @("*")
  "product_db"      = @("categories")
  "branch_db"       = @("business", "branches", "exchange_rates")
  "inventory_db"    = @()
  "customer_db"     = @()
  "sales_db"        = @()
  "payment_db"      = @("registers", "register_settings")
  "credit_db"       = @("credit_settings")
  "purchasing_db"   = @("po_policy")
  "reporting_db"    = @()
  "notification_db" = @()
  "audit_db"        = @()
}

function Say($text, $color = "White") { Write-Host $text -ForegroundColor $color }

function Invoke-Sql($db, $sql) {
  $out = $sql | docker compose exec -T postgres psql -U $pgUser -d $db -v ON_ERROR_STOP=1 -At 2>&1
  if ($LASTEXITCODE -ne 0) { throw ("psql failed on " + $db + ": " + ($out -join " ")) }
  return $out
}

# Postgres reachable?
docker compose exec -T postgres pg_isready -U $pgUser *> $null
if ($LASTEXITCODE -ne 0) { Say "The postgres container is not running. Start it first (scripts\start-all.ps1)." "Red"; exit 1 }

# Build the plan: which tables will be emptied in which database
$plan = [ordered]@{}
foreach ($db in $keep.Keys) {
  $exists = Invoke-Sql "postgres" "SELECT 1 FROM pg_database WHERE datname = '$db';"
  if (-not $exists) { continue }
  if ($keep[$db] -contains "*") { continue }
  $all = @(Invoke-Sql $db "SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history' ORDER BY 1;" | Where-Object { $_ -and ($_ -notmatch "^\s*$") })
  $wipe = @($all | Where-Object { $keep[$db] -notcontains $_ })
  if ($wipe.Count -gt 0) { $plan[$db] = $wipe }
}

Say ""
Say "KEPT" "Green"
Say "  user_db, auth_db         users, roles, permissions, credentials"
Say "  product_db               categories"
Say "  branch_db                business, branches, exchange_rates"
Say "  credit/payment/purchasing   credit settings, cash registers and rules, purchase order policy"
Say ""
Say "TO BE EMPTIED" "Yellow"
foreach ($db in $plan.Keys) { Say ("  {0,-16} {1} tables: {2}" -f $db, $plan[$db].Count, ($plan[$db] -join ", ")) }
Say ""

if ($DryRun) { Say "Dry run: nothing was changed." "Cyan"; exit 0 }
if ($plan.Count -eq 0) { Say "Nothing to empty." "Cyan"; exit 0 }

if (-not $Force) {
  $answer = Read-Host "This permanently deletes the data listed above. Type DELETE to continue"
  if ($answer -cne "DELETE") { Say "Cancelled. Nothing was changed." "Cyan"; exit 0 }
}

foreach ($db in $plan.Keys) {
  $list = ($plan[$db] | ForEach-Object { '"' + $_ + '"' }) -join ", "
  # One statement, no CASCADE: a kept table that depends on an emptied one makes it fail instead of being wiped silently.
  Invoke-Sql $db "TRUNCATE TABLE $list RESTART IDENTITY;" | Out-Null
  Say ("  emptied {0} ({1} tables)" -f $db, $plan[$db].Count) "Green"
}

if (-not $KeepRedis) {
  docker compose exec -T redis redis-cli FLUSHALL *> $null
  if ($LASTEXITCODE -eq 0) { Say "  Redis cache cleared" "Green" } else { Say "  Redis not reachable, cache not cleared" "Yellow" }
}

Say ""
Say "Done. Users, categories and branches are intact." "Green"
Say "Restart the services that cache data (or just run scripts\start-all.ps1 -Stop then start-all.ps1) and sign in again."
Say "Stock, prices and suppliers are now empty: add them again from the screens."
