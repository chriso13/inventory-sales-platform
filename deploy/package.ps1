# Windows: packs the project (without build output, node_modules, keys, git) into isp-deploy.tar.gz next to the project folder.
# Run from the project folder:  powershell -ExecutionPolicy Bypass -File deploy\package.ps1
$proj   = Split-Path -Parent $PSScriptRoot
$parent = Split-Path -Parent $proj
$name   = Split-Path -Leaf $proj
$out    = Join-Path $parent "isp-deploy.tar.gz"
if (Test-Path $out) { Remove-Item $out }
tar -czf $out `
  --exclude=node_modules --exclude=target --exclude=.idea --exclude=.git --exclude=dist --exclude=.angular `
  --exclude=keys --exclude=.env --exclude=*.iml `
  -C $parent $name
if ($LASTEXITCODE -ne 0) { throw "tar failed" }
Write-Host ("Created {0} ({1:N1} MB)" -f $out, ((Get-Item $out).Length / 1MB)) -ForegroundColor Green
