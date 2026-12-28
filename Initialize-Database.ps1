# PowerShell 7 on Windows. Use a local Docker Desktop Linux context.
[CmdletBinding()]
param([switch]$RotateToken)
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot

function Invoke-LocalSql([string]$Sql) {
    $output = $Sql | docker compose exec -T mysql sh -ec 'MYSQL_PWD=$(cat /run/secrets/root_password) mysql --default-character-set=utf8mb4 -uroot -BN'
    if ($LASTEXITCODE) { throw 'Local MySQL provisioning failed.' }
    return $output
}

function Invoke-LpFlyway([string]$Command) {
    docker compose --profile tools run --rm --no-deps migration $Command
    if ($LASTEXITCODE) { throw "Flyway $Command failed. Preserve the original schema and inspect the error." }
}

function Get-TableDefinitions([string]$Schema) {
    $names = @(Invoke-LocalSql "SELECT table_name FROM information_schema.tables WHERE table_schema='$Schema' ORDER BY table_name")
    if ($names.Count -ne 18 -or ($names -match '[^a-z0-9_]')) { throw 'Unexpected V001 table inventory.' }
    $sql = ($names | ForEach-Object { "SHOW CREATE TABLE $Schema.$_;" }) -join ' '
    return ((Invoke-LocalSql $sql) -join "`n") -replace ' AUTO_INCREMENT=[0-9]+',''
}

function Test-InitialSchema {
    $ref = 'lp_verify_' + [guid]::NewGuid().ToString('N')
    Invoke-LocalSql "CREATE DATABASE $ref;"
    try {
        $sql = Get-Content -LiteralPath db/V001__initial.sql -Raw -Encoding utf8
        Invoke-LocalSql "USE $ref; $sql"
        if ((Get-TableDefinitions $ref) -cne (Get-TableDefinitions 'lifepilot')) { throw 'Schema drift: baseline refused.' }
        if ((Invoke-LocalSql 'SELECT GROUP_CONCAT(version_no) FROM lifepilot.schema_migration') -ne '1') { throw 'Unexpected legacy version.' }
        if ((Invoke-LocalSql "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema='lifepilot'") -ne '0') {throw 'Unexpected triggers.'}
    } finally {
        Invoke-LocalSql "DROP DATABASE $ref;"
    }
}

function Save-LocalSnapshot {
    $path = Join-Path $PSScriptRoot ('.local/pre-flyway-' + [guid]::NewGuid().ToString('N') + '.sql.dpapi')
    $encoded = docker compose exec -T mysql bash -ec 'set -o pipefail; MYSQL_PWD=$(cat /run/secrets/root_password) mysqldump -uroot --single-transaction --hex-blob --no-tablespaces --set-gtid-purged=OFF lifepilot | base64'
    if ($LASTEXITCODE -or !$encoded) {throw 'Backup failed.'}
    $bytes = [Convert]::FromBase64String(($encoded -join ''))
    $cipher = [Security.Cryptography.ProtectedData]::Protect($bytes,$null,'CurrentUser')
    [IO.File]::WriteAllBytes($path,$cipher)
    $check = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($path),$null,'CurrentUser')
    if ([Convert]::ToBase64String($check) -cne [Convert]::ToBase64String($bytes)) {throw 'Backup verification failed.'}
    Write-Host "Current-user DPAPI snapshot: $path"
}

function New-LocalKey {
    $bytes = New-Object byte[] 32
    [Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
    return [Convert]::ToHexString($bytes)
}

function Set-DatabaseIdentity([string]$Name,[string]$File) {
    $path = Join-Path $PSScriptRoot ".local/$File"
    $exists = Invoke-LocalSql "SELECT COUNT(*) FROM mysql.user WHERE User='$Name' AND Host='%'"
    if (!(Test-Path -LiteralPath $path)) {
        if ($exists -ne '0') {throw "Missing secret for existing $Name. Restore $File."}
        [IO.File]::WriteAllText($path,(New-LocalKey))
    }
    $password = [IO.File]::ReadAllText($path)
    if ($password -cnotmatch '^[0-9A-F]{64}$') {throw "Invalid secret format: $Name"}
    if ($exists -eq '0') {Invoke-LocalSql "CREATE USER '$Name'@'%' IDENTIFIED BY '$password';"}
}

try {
    if (!$IsWindows -or $PSVersionTable.PSVersion.Major -lt 7) {throw 'PowerShell 7 on Windows is required.'}
    & ./Start-MySQL.ps1
    & ./Initialize-Login.ps1
    $tokenFile = Join-Path $PSScriptRoot '.local/desktop-token.dpapi'
    $verifier = Join-Path $PSScriptRoot '.local/desktop-verifier.txt'
    if ($RotateToken -or !(Test-Path $tokenFile)) {
        $value = [Text.Encoding]::UTF8.GetBytes((New-LocalKey))
        [IO.File]::WriteAllBytes($tokenFile,[Security.Cryptography.ProtectedData]::Protect($value,$null,'CurrentUser'))
    }
    $token = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($tokenFile),$null,'CurrentUser')
    $hash = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($token))
    if (!(Test-Path $verifier) -or [IO.File]::ReadAllText($verifier) -cne $hash) { [IO.File]::WriteAllText($verifier,$hash) }

    $count = [int](Invoke-LocalSql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='lifepilot'")
    $managed = (Invoke-LocalSql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='lifepilot' AND table_name='flyway_schema_history'") -eq '1'
    if (!$managed -and $count) {
        Test-InitialSchema
        Save-LocalSnapshot
    }
    Set-DatabaseIdentity 'lp_migrator' 'mysql-migration.txt'
    Invoke-LocalSql "GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,ALTER,INDEX,REFERENCES,DROP ON lifepilot.* TO 'lp_migrator'@'%';"
    docker compose --profile tools build migration
    if ($LASTEXITCODE) {throw 'Migration image unavailable.'}
    if (!$managed -and $count) { Invoke-LpFlyway baseline }
    Invoke-LpFlyway migrate
    Invoke-LpFlyway validate
    Set-DatabaseIdentity 'lp_runtime' 'mysql-runtime.txt'
    # Only explicitly listed application tables. No DDL or access to migration metadata.
    $tables = @('local_profile','consent','excluded_app','goal','recurrence_rule','skipped_day','task','task_dependency','daily_plan','plan_item','task_session','outcome','intervention','feedback','task_app','activity_event','daily_activity')
    $grants = ($tables | ForEach-Object { "GRANT SELECT,INSERT,UPDATE,DELETE ON lifepilot.$_ TO 'lp_runtime'@'%';" }) -join "`n"
    Invoke-LocalSql $grants
    Write-Output 'LifePilot database and runtime credentials ready.'
} finally { Pop-Location }
