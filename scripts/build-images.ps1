<#
 Builds the Docker images ONE AT A TIME (avoids Docker Desktop
 "grpc: the client connection is closing" when 15 builds run in parallel).
 Usage (from project root, after mvn clean package):
   powershell -ExecutionPolicy Bypass -File scripts\build-images.ps1
   ... -Only reporting-service,api-gateway     # just some services
   ... -Retries 3
 Then start with:  docker compose up -d --no-deps <svc>   (or scripts\start-all.ps1)
#>
param(
  [string[]]$Only = @(),
  [int]$Retries = 2
)
$ErrorActionPreference = 'Continue'
$all = 'config-server','discovery-server','api-gateway','auth-service','user-service','branch-service',
       'product-service','inventory-service','customer-service','sales-service','payment-service',
       'credit-service','purchasing-service','notification-service','reporting-service'
$list = if ($Only.Count) { $Only } else { $all }
$failed = @()
foreach ($s in $list) {
  $dir = if ($s -in 'config-server','discovery-server','api-gateway') { "infrastructure\$s" } else { "services\$s" }
  if (-not (Test-Path $dir)) { Write-Host "SKIP $s (no folder $dir)" -ForegroundColor Yellow; continue }
  $ok = $false
  for ($i = 1; $i -le ($Retries + 1) -and -not $ok; $i++) {
    Write-Host "== Building isp-$s (attempt $i) ==" -ForegroundColor Cyan
    docker build -t "isp-$s" $dir
    if ($LASTEXITCODE -eq 0) { $ok = $true } else { Start-Sleep -Seconds 5 }
  }
  if (-not $ok) { $failed += $s; Write-Host "FAILED $s" -ForegroundColor Red }
}
if ($failed.Count) {
  Write-Host "`nFailed: $($failed -join ', ')" -ForegroundColor Red
  Write-Host "Fix: wsl --shutdown, restart Docker Desktop, rerun with -Only $($failed -join ',')"
  exit 1
}
Write-Host "`nAll images built. Now run: docker compose up -d" -ForegroundColor Green
