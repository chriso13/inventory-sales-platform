# One-time step when adding the Branch service (Phase 13) to a LOCAL stack that already has data.
# Creates branch_db and the Kafka topics branch.events / branch.events.DLT. Safe to run again.
# Run from the project folder:   powershell -ExecutionPolicy Bypass -File scripts\upgrade-branch-local.ps1
$ErrorActionPreference = "Stop"
$user = if ($env:POSTGRES_USER) { $env:POSTGRES_USER } else { "isp" }
$exists = docker compose exec -T postgres psql -U $user -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='branch_db'"
if ("$exists".Trim() -eq "1") {
  Write-Host "branch_db already exists"
} else {
  docker compose exec -T postgres psql -U $user -d postgres -c "CREATE DATABASE branch_db"
  Write-Host "branch_db created"
}
docker compose run --rm kafka-init
Write-Host "Done. Now rebuild and start the changed services (see README, Phase 13)."
