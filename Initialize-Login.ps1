param(
    [ValidatePattern('^[a-zA-Z0-9_.-]{1,64}$')][string]$Username = 'admin',
    [SecureString]$Password
)
$ErrorActionPreference = 'Stop'
$file = Join-Path $PSScriptRoot '.local/local-login.txt'
if (Test-Path -LiteralPath $file) { return }
if (!$Password) { $Password = Read-Host "Choose the local LifePilot password for $Username" -AsSecureString }
if (!$Password -or $Password.Length -lt 6 -or $Password.Length -gt 128) {throw 'Use 6 to 128 characters.'}
$zone = [TimeZoneInfo]::Local.Id
if ($IsWindows -and ![TimeZoneInfo]::TryConvertWindowsIdToIanaId($zone,[ref]$zone)) { $zone='UTC' }
$salt=[Security.Cryptography.RandomNumberGenerator]::GetBytes(16)
# Spring Security Pbkdf2PasswordEncoder reads the random salt followed by the derived key.
$plain = [Net.NetworkCredential]::new('', $Password).Password
try {
    if ([string]::IsNullOrWhiteSpace($plain)) {throw 'The password cannot be blank.'}
    $key=[Security.Cryptography.Rfc2898DeriveBytes]::Pbkdf2($plain,$salt,600000,[Security.Cryptography.HashAlgorithmName]::SHA256,32)
} finally { $plain=$null }
$record=$Username+'|'+$zone+'|'+[Convert]::ToHexString([byte[]]($salt+$key))
$stream=[IO.File]::Open($file,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write)
try { $stream.Write([Text.Encoding]::UTF8.GetBytes($record)) } finally { $stream.Dispose() }
