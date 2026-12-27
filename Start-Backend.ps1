param([switch]$WithAI,[switch]$Dev)
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot
try {
    $previousProfile = $env:LIFEPILOT_PROFILE
    $env:LIFEPILOT_PROFILE = if ($Dev) { 'dev' } else { 'default' }
    & ./Initialize-Database.ps1
    if ($WithAI) {
        docker compose --profile ai up -d --build --wait --wait-timeout 120
    } else {
        docker compose up -d --build --wait --wait-timeout 120 mysql backend
    }
    if ($LASTEXITCODE) { throw 'Backend startup failed. Check docker compose --profile ai logs.' }
    $check = Invoke-RestMethod 'http://127.0.0.1:18080/actuator/health' -TimeoutSec 10
    if ($check.status -ne 'UP') { throw 'Backend readiness check failed.' }
    Write-Output 'LifePilot backend UP'
} finally { $env:LIFEPILOT_PROFILE = $previousProfile; Pop-Location }
