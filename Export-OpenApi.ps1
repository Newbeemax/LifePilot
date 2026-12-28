# PowerShell 7, same Windows user as Initialize-Database.ps1. Requires -Dev.
$ErrorActionPreference = 'Stop'
$path = Join-Path $PSScriptRoot '.local/desktop-token.dpapi'
$bytes = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($path),$null,'CurrentUser')
try {
    $headers = @{ Authorization = "Bearer " + [Text.Encoding]::UTF8.GetString($bytes) }
    $result = Invoke-RestMethod 'http://127.0.0.1:18080/v3/api-docs' -Headers $headers -NoProxy -MaximumRedirection 0 -TimeoutSec 15
    if (!$result.openapi -or !$result.components.securitySchemes.desktop) {throw 'Unexpected OpenAPI payload.'}
    $output = Join-Path $PSScriptRoot 'backend/openapi.json'
    [IO.File]::WriteAllText($output,($result | ConvertTo-Json -Depth 100).Replace("`r`n","`n")+"`n")
    Write-Host 'Contract snapshot exported.'
} finally {
    [Array]::Clear($bytes,0,$bytes.Length)
    $headers = $null
}
