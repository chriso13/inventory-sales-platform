<#
 Deploys Chrisoflow to ONE Google Compute Engine VM (Docker Compose, HTTPS by Caddy + Let's Encrypt).
 Run from the project root, signed in with gcloud (gcloud auth login) and with a project selected
 (gcloud config set project <id>). Nothing secret leaves your PC: the VM generates its own passwords and JWT keys.

   powershell -ExecutionPolicy Bypass -File scripts\deploy-gcp.ps1                 # first deploy, or update to a new version
   powershell -ExecutionPolicy Bypass -File scripts\deploy-gcp.ps1 -Domain app.example.com   # your own domain (A record -> VM IP)
   powershell -ExecutionPolicy Bypass -File scripts\deploy-gcp.ps1 -Destroy        # delete VM + IP (stops billing; data is lost)

 Without -Domain the address is <ip-with-dashes>.sslip.io (free, valid HTTPS certificate).
#>
param(
  [string]$Project     = '',
  [string]$Region      = 'us-east1',          # South Carolina, closest region to Florida
  [string]$Zone        = 'us-east1-b',
  [string]$MachineType = 'e2-standard-4',     # 4 vCPU / 16 GB (about 100 USD/month). e2-standard-2 (8 GB) also works but builds slower
  [int]$DiskGb         = 60,
  [string]$Domain      = '',
  [string]$Vm          = 'chrisoflow',
  [switch]$Destroy
)
$ErrorActionPreference = 'Continue'   # gcloud writes progress to stderr; we check $LASTEXITCODE instead
$ip = 'chrisoflow-ip'; $fw = 'chrisoflow-web'

function Fail($m) { Write-Host $m -ForegroundColor Red; exit 1 }
function Run($label) { if ($LASTEXITCODE -ne 0) { Fail "FAILED: $label" } }

if (-not (Get-Command gcloud -ErrorAction SilentlyContinue)) { Fail 'gcloud CLI not found. Install it from https://cloud.google.com/sdk/docs/install and run: gcloud auth login' }
if (-not (Test-Path 'docker-compose.prod.yml')) { Fail 'Run this from the project root (docker-compose.prod.yml not found).' }

if (-not $Project) { $Project = (gcloud config get-value project 2>$null).Trim() }
if (-not $Project -or $Project -eq '(unset)') { Fail 'No project. Run: gcloud config set project <your-project-id>   (or pass -Project)' }
gcloud config set project $Project 2>$null | Out-Null
Write-Host "Project: $Project   Zone: $Zone   Machine: $MachineType" -ForegroundColor Cyan

if ($Destroy) {
  Write-Host 'This deletes the VM, its disk (ALL DATA) and the static IP.' -ForegroundColor Yellow
  if ((Read-Host 'Type DELETE to continue') -ne 'DELETE') { Fail 'Cancelled.' }
  gcloud compute instances delete $Vm --zone $Zone --quiet
  gcloud compute addresses delete $ip --region $Region --quiet
  gcloud compute firewall-rules delete $fw --quiet
  Write-Host 'Deleted.' -ForegroundColor Green; exit 0
}

# 1. API + network ----------------------------------------------------------------------------------------
Write-Host '[1/6] Enabling the Compute Engine API (the first time can take a minute)...'
gcloud services enable compute.googleapis.com; Run 'enable compute API (is billing linked to the project?)'

gcloud compute addresses describe $ip --region $Region --format="value(address)" 2>$null | Out-Null
if ($LASTEXITCODE -ne 0) { gcloud compute addresses create $ip --region $Region; Run 'reserve static IP' }
$addr = (gcloud compute addresses describe $ip --region $Region --format="value(address)").Trim()
if (-not $Domain) { $Domain = ($addr -replace '\.', '-') + '.sslip.io' }
Write-Host "      IP: $addr   Address: https://$Domain"

gcloud compute firewall-rules describe $fw 2>$null | Out-Null
if ($LASTEXITCODE -ne 0) {
  gcloud compute firewall-rules create $fw --allow "tcp:80,tcp:443,udp:443" --target-tags chrisoflow --source-ranges 0.0.0.0/0
  Run 'create firewall rule'
}

# 2. VM ---------------------------------------------------------------------------------------------------
Write-Host '[2/6] Creating the VM (skipped when it already exists)...'
gcloud compute instances describe $Vm --zone $Zone 2>$null | Out-Null
if ($LASTEXITCODE -ne 0) {
  gcloud compute instances create $Vm --zone $Zone --machine-type $MachineType `
    --image-family ubuntu-2404-lts-amd64 --image-project ubuntu-os-cloud `
    --boot-disk-size "$($DiskGb)GB" --boot-disk-type pd-balanced --address $ip --tags chrisoflow
  Run 'create VM'
}

# 3. Package ------------------------------------------------------------------------------------------------
Write-Host '[3/6] Packing the project (no node_modules, target, keys or .env)...'
$proj = (Get-Location).Path
$parent = Split-Path -Parent $proj; $name = Split-Path -Leaf $proj
$tar = Join-Path $env:TEMP 'isp-deploy.tar.gz'
if (Test-Path $tar) { Remove-Item $tar }
tar -czf $tar --exclude=node_modules --exclude=target --exclude=.idea --exclude=.git --exclude=dist --exclude=.angular `
  --exclude=keys --exclude=.env --exclude=*.iml --exclude=*.zip --exclude=*.whl -C $parent $name
if ($LASTEXITCODE -ne 0) { Fail 'tar failed' }
Write-Host ("      {0:N1} MB" -f ((Get-Item $tar).Length / 1MB))

# 4. Wait for SSH, upload ----------------------------------------------------------------------------------
Write-Host '[4/6] Waiting for SSH (the first connection creates an SSH key; press Enter if asked for a passphrase)...'
$ready = $false
for ($i = 1; $i -le 12 -and -not $ready; $i++) {
  gcloud compute ssh $Vm --zone $Zone --quiet --command "echo ok" 2>$null | Out-Null
  if ($LASTEXITCODE -eq 0) { $ready = $true } else { Start-Sleep -Seconds 10 }
}
if (-not $ready) { Fail 'Cannot reach the VM over SSH.' }

Write-Host '[5/6] Uploading...'
gcloud compute scp $tar "${Vm}:/tmp/isp-deploy.tar.gz" --zone $Zone --quiet; Run 'upload package'
gcloud compute scp (Join-Path $proj 'deploy\remote-install.sh') "${Vm}:/tmp/remote-install.sh" --zone $Zone --quiet; Run 'upload installer'

# 6. Install, build, start ----------------------------------------------------------------------------------
Write-Host '[6/6] Installing, building and starting on the VM. FIRST RUN TAKES 20-30 MINUTES. Keep this window open.' -ForegroundColor Cyan
Write-Host '      (If the connection drops, just run this script again: it continues safely.)'
gcloud compute ssh $Vm --zone $Zone --quiet --ssh-flag="-o ServerAliveInterval=30" `
  --command "sudo sed -i 's/\r$//' /tmp/remote-install.sh && sudo bash /tmp/remote-install.sh $Domain"
Run 'remote install (see the messages above)'

Write-Host ''
Write-Host "Chrisoflow is online:  https://$Domain" -ForegroundColor Green
Write-Host 'First login: user  admin  and the ADMIN password printed above (you must change it at once).'
Write-Host 'Forgot to copy it?  gcloud compute ssh' $Vm '--zone' $Zone '--command "sudo grep ADMIN_INITIAL_PASSWORD /opt/isp/.env"'
Write-Host 'Stop billing later:  scripts\deploy-gcp.ps1 -Destroy'
