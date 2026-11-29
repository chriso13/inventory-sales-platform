# One-time step when adding the Customer Credit module to a LOCAL stack that already has data.
# Creates credit_db and the Kafka topics credit.events / credit.events.DLT. Safe to run again.
# Run from the project folder:   powershell -ExecutionPolicy Bypass -File scripts\upgrade-credit-local.ps1
$ErrorActionPreference = "Stop"
$user = if ($env:POSTGRES_USER) { $env:POSTGRES_USER } else { "isp" }
$exists = docker compose exec -T postgres psql -U $user -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='credit_db'"
if ("$exists".Trim() -eq "1") {
  Write-Host "credit_db already exists"
} else {
  docker compose exec -T postgres psql -U $user -d postgres -c "CREATE DATABASE credit_db"
  Write-Host "credit_db created"
}
docker compose run --rm kafka-init
Write-Host "Done. Now rebuild and start the changed services (see README, Phase 12)."
