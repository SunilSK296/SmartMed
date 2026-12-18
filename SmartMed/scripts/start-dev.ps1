<#
 One-shot developer start (Windows PowerShell): MongoDB replica set via Docker, backend with demo data, frontend.
 Run from the repository root:   .\scripts\start-dev.ps1          (add -Reset to regenerate the demo data)
 Backend and frontend open in their own windows so you can see the logs.
#>
param([switch]$Reset)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

if (Get-Command docker -ErrorAction SilentlyContinue) {
  Write-Host "Starting MongoDB (single-node replica set) ..."
  docker compose -f "$root\docker-compose.yml" up -d mongo
  Write-Host "Waiting for MongoDB to become healthy ..."
  for ($i = 0; $i -lt 40; $i++) {
    $h = docker inspect --format "{{.State.Health.Status}}" smartmed-mongo 2>$null
    if ($h -eq "healthy") { break }
    Start-Sleep -Seconds 3
  }
} else {
  Write-Warning "Docker not found - make sure MongoDB is running (see README, option B: database\scripts\start-mongo-replset.ps1)."
}

$seed = if ($Reset) { '$env:SEED_RESET="true"; ' } else { '' }
Start-Process powershell -ArgumentList "-NoExit", "-Command", "cd '$root\smartmed-backend'; `$env:SEED_ENABLED='true'; $seed .\mvnw.cmd spring-boot:run"
Start-Process powershell -ArgumentList "-NoExit", "-Command", "cd '$root\smartmed-frontend'; npm install; npm run dev"
Write-Host "Backend  : http://localhost:8081  (Swagger: /swagger-ui.html)"
Write-Host "Frontend : http://localhost:5173"
