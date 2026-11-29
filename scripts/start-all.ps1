<#
Starts the whole backend step by step with docker compose, waiting for each step to be healthy before the next.

Run from the project folder (PowerShell 5 is fine):
  powershell -ExecutionPolicy Bypass -File scripts\start-all.ps1            start (images must already be built)
  powershell -ExecutionPolicy Bypass -File scripts\start-all.ps1 -Build     build the images first, two at a time
  powershell -ExecutionPolicy Bypass -File scripts\start-all.ps1 -Status    show what is up, change nothing
  powershell -ExecutionPolicy Bypass -File scripts\start-all.ps1 -Stop      stop everything (data is kept)
  -TimeoutSec 240                                                          wait per service (default 240)
Before the first run: mvn clean package "-Dmaven.test.skip=true"  and keys\public.pem + keys\private.pem must exist.
#>
param(
  [switch]$Build,
  [switch]$Status,
  [switch]$Stop,
  [int]$TimeoutSec = 240
)
$ErrorActionPreference = "Continue"

# step name -> services started together, then the host ports waited on (0 = no port: wait for the "Started" log line)
$steps = @(
  @{ Name = "1/7 Infrastructure (Postgres, Kafka, Redis, Zipkin, Mail, Kafka UI)"; Services = @("postgres", "kafka", "redis", "zipkin", "mailpit", "kafka-ui"); Checks = @() },
  @{ Name = "2/7 Kafka topics"; Services = @(); Checks = @(); Init = $true },
  @{ Name = "3/7 Discovery and config"; Services = @("discovery-server", "config-server"); Checks = @(@("discovery-server", 8761), @("config-server", 8888)) },
  @{ Name = "4/7 Identity (auth, user)"; Services = @("auth-service", "user-service"); Checks = @(@("auth-service", 8081), @("user-service", 8082)) },
  @{ Name = "5/7 Core (branch, product, customer, inventory)"; Services = @("branch-service", "product-service", "customer-service", "inventory-service"); Checks = @(@("branch-service", 8092), @("product-service", 8083), @("customer-service", 8085), @("inventory-service", 8084)) },
  @{ Name = "6/7 Business (sales, payment, credit, purchasing)"; Services = @("sales-service", "payment-service", "credit-service", "purchasing-service"); Checks = @(@("sales-service", 8086), @("payment-service", 8087), @("credit-service", 8091), @("purchasing-service", 8093)) },
  @{ Name = "7/7 Reports, notifications and gateway"; Services = @("reporting-service", "notification-service", "api-gateway"); Checks = @(@("reporting-service", 8088), @("notification-service", 8089), @("api-gateway", 8080)) }
)

function Say($text, $color = "White") { Write-Host $text -ForegroundColor $color }

function Test-Up($service, $port) {
  if ($port -gt 0) {
    try {
      $r = Invoke-WebRequest -Uri "http://localhost:$port/actuator/health" -UseBasicParsing -TimeoutSec 4
      return ($r.StatusCode -eq 200)
    } catch { return $false }
  }
  $log = docker compose logs --tail 200 $service 2>$null | Out-String
  return ($log -match "Started .*Application")
}

function Wait-For($service, $port) {
  $deadline = (Get-Date).AddSeconds($TimeoutSec)
  while ((Get-Date) -lt $deadline) {
    $state = (docker compose ps --format "{{.State}}" $service 2>$null | Out-String).Trim()
    if ($state -match "exited|dead") {
      Say "  $service stopped. Last log lines:" Red
      docker compose logs --tail 25 $service
      return $false
    }
    if (Test-Up $service $port) { Say "  $service is up" Green; return $true }
    Start-Sleep -Seconds 4
  }
  Say "  $service did not become healthy within $TimeoutSec s. Last log lines:" Red
  docker compose logs --tail 25 $service
  return $false
}

if ($Stop) {
  docker compose down
  Say "Stopped. Data volumes are kept (docker compose down -v would erase them)." Yellow
  exit 0
}

if ($Status) {
  foreach ($s in $steps) {
    foreach ($c in $s.Checks) {
      if (Test-Up $c[0] $c[1]) { Say ("  UP    " + $c[0]) Green } else { Say ("  DOWN  " + $c[0]) Red }
    }
  }
  docker compose ps
  exit 0
}

foreach ($f in @("keys\public.pem", "keys\private.pem")) {
  if (-not (Test-Path $f)) { Say "Missing $f - generate the keys first (see README, security keys)." Red; exit 1 }
}
$probe = (docker version --format "{{.Server.Version}}" 2>&1 | Out-String).Trim()
if ($probe -notmatch "^\d+\.\d+") {
  Say "Docker engine does not answer. Start Docker Desktop, wait until it says Engine running, and run this again." Red
  Say "Docker said: $probe" Yellow
  exit 1
}

if ($Build) {
  Say "Building images, two at a time..." Cyan
  $env:COMPOSE_PARALLEL_LIMIT = "2"
  docker compose build
  if ($LASTEXITCODE -ne 0) { Say "Build failed - see the first real error above." Red; exit 1 }
}

foreach ($s in $steps) {
  Say ""
  Say $s.Name Cyan
  if ($s.Init) {
    docker compose run --rm kafka-init 2>&1 | Where-Object { "$_" -notmatch "WARNING: Due to limitations" }
    if ($LASTEXITCODE -ne 0) { Say "Topic creation failed." Red; exit 1 }
    continue
  }
  docker compose up -d $s.Services
  if ($LASTEXITCODE -ne 0) { Say "docker compose could not start this step." Red; exit 1 }
  foreach ($c in $s.Checks) {
    if (-not (Wait-For $c[0] $c[1])) { Say "Stopped at: $($c[0]). Fix it, then run this script again (finished steps are skipped quickly)." Red; exit 1 }
  }
}

Say ""
Say "Everything is up." Green
Say "  App / API gateway : http://localhost:8080"
Say "  Eureka            : http://localhost:8761"
Say "  Kafka UI          : http://localhost:8090"
Say "  Mail inbox        : http://localhost:8025"
Say "  Zipkin            : http://localhost:9411"
