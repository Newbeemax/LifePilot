# Start from the project directory with .\Start-MySQL.ps1
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot
try {
    $volumes = docker volume ls --format '{{.Name}}'
    if ($LASTEXITCODE) { throw 'Start Docker Desktop first.' }
    New-Item -ItemType Directory -Force .local | Out-Null
    foreach ($path in '.local/mysql-app.txt', '.local/mysql-root.txt') {
        if (Test-Path -LiteralPath $path) {
            if (!(Get-Item -LiteralPath $path).Length) { throw "Empty secret: $path" }
            continue
        }
        if ($volumes -contains 'lifepilot_mysql_data') {
            throw "Restore $path for the existing volume before starting."
        }
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        try {
            $bytes = New-Object byte[] 32
            $rng.GetBytes($bytes)
            [IO.File]::WriteAllText((Join-Path $PSScriptRoot $path), [Convert]::ToBase64String($bytes))
        } finally { $rng.Dispose() }
    }
    docker compose up -d --wait --wait-timeout 120 mysql
    if ($LASTEXITCODE) { throw 'Check docker compose logs mysql.' }
} finally { Pop-Location }
