# Run all four contract consumers using the same v1 files as CI.
# The Java integration suite uses the Docker socket. Use a trusted checkout.
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot
try {
    ./Start-Desktop.ps1 verify
    ./Start-Desktop.ps1 host
    ./Test-AI.ps1
    ./Test-Backend.ps1
    Write-Output 'LifePilot v1 contract checks passed.'
} finally {
    Pop-Location
}
