# Optional local AI for the Windows desktop. No database or cloud credentials.
[CmdletBinding()]
param([switch]$Gpu, [switch]$Stop)
$ErrorActionPreference = 'Stop'
$token = Join-Path $env:LOCALAPPDATA 'LifePilot\task-ai.token'
$env:LIFEPILOT_AI_TOKEN_FILE = $token
$compose = @('compose','--project-directory',$PSScriptRoot,'-f',"$PSScriptRoot/compose.yaml",'-f',"$PSScriptRoot/compose.drafts.yaml")
if ($Gpu) { $compose += @('-f',"$PSScriptRoot/compose.gpu.yaml") }
$compose += @('--profile','local-model')
function Invoke-DraftService {
    & docker @compose @args
    if ($LASTEXITCODE -ne 0) { throw 'Local AI service failed. Check Docker and the qwen3.5:4b model volume.' }
}
if ($Stop) {
    Invoke-DraftService stop drafts
    return
}
if (!(Test-Path -LiteralPath $token)) {
    [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($token))
    $bytes = [byte[]]::new(32)
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    [IO.File]::WriteAllText($token, [BitConverter]::ToString($bytes).Replace('-', ''), [Text.Encoding]::ASCII)
}
Invoke-DraftService up --build --wait -d --no-deps ollama drafts
Invoke-DraftService run --rm -T --no-deps drafts python -m app.suggest_tool --warmup
Write-Host 'Local draft service ready. Run with -Stop to stop the desktop bridge.'
