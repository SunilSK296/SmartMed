<#
 Verifies that an extracted SmartMed folder is complete: every file listed in MANIFEST.sha256 must exist and have the same SHA-256.
 Run from the extracted SmartMed folder:   powershell -ExecutionPolicy Bypass -File .\verify-package.ps1
#>
$ErrorActionPreference = "Stop"
$bad = 0; $n = 0
foreach ($line in Get-Content "$PSScriptRoot\MANIFEST.sha256") {
  if ($line -notmatch '^([0-9a-f]{64})  (.+)$') { continue }
  $hash = $Matches[1]; $rel = $Matches[2]; $n++
  $path = Join-Path $PSScriptRoot $rel
  if (-not (Test-Path -LiteralPath $path)) { Write-Host "MISSING  $rel" -ForegroundColor Red; $bad++; continue }
  if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLower() -ne $hash) { Write-Host "CHANGED  $rel" -ForegroundColor Yellow; $bad++ }
}
foreach ($d in "smartmed-backend","smartmed-frontend","database","documentation","postman","load-tests") {
  $c = (Get-ChildItem (Join-Path $PSScriptRoot $d) -Recurse -File -ErrorAction SilentlyContinue | Measure-Object).Count
  Write-Host ("{0,-20} {1} files" -f $d, $c)
}
if ($bad -eq 0) { Write-Host "OK - all $n files present and unchanged" -ForegroundColor Green } else { Write-Host "$bad of $n files missing or changed" -ForegroundColor Red; exit 1 }
