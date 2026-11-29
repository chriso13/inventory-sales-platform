# One-time step when adding the Purchasing service (Phase 14) to a LOCAL stack that already has data.
# Creates purchasing_db and the Kafka topics purchasing.events / purchasing.events.DLT. Safe to run again.
# Run from the project folder:   powershell -ExecutionPolicy Bypass -File scripts\upgrade-branch-local.ps1
$ErrorActionPreference = "Stop"
$user = if ($env:POSTGRES_USER) { $env:POSTGRES_USER } else { "isp" }
$exists = docker compose exec -T postgres psql -U $user -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='purchasing_db'"
if ("$exists".Trim() -eq "1") {
  Write-Host "purchasing_db already exists"
} else {
  docker compose exec -T postgres psql -U $user -d postgres -c "CREATE DATABASE purchasing_db"
  Write-Host "purchasing_db created"
}
docker compose run --rm kafka-init
Write-Host "Done. Now rebuild and start the changed services (see README, Phase 14)."
