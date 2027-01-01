# Windows PowerShell 5.1. Run under the same account as the desktop application.
[CmdletBinding()]
param([switch]$Interactive,[switch]$Stop)
$ErrorActionPreference = 'Stop'
$folder = Join-Path $env:LOCALAPPDATA 'LifePilot'
$key = Join-Path $folder 'task-ai.token'
$marker = Join-Path $folder 'desktop-ai.enabled'
$pipe = 'npipe:////./pipe/dockerDesktopLinuxEngine'
$config = Join-Path $PSScriptRoot 'ai.yaml'
$compose = @('compose','-p','lifepilot-desktop-ai','-f',$config)
$env:LIFEPILOT_AI_TOKEN_FILE = $key
# Only target Docker Desktop's local Linux engine, even with a remote context selected.
foreach ($name in 'DOCKER_CONTEXT','DOCKER_HOST','DOCKER_TLS_VERIFY','COMPOSE_FILE','COMPOSE_ENV_FILES') {
    [Environment]::SetEnvironmentVariable($name,$null,'Process')
}
$env:COMPOSE_DISABLE_ENV_FILE = '1'
function Message($en,$cn) { if ([Globalization.CultureInfo]::CurrentUICulture.Name -like 'zh*') { $cn } else { $en } }

function Find-Desktop {
    foreach ($dir in "$env:LOCALAPPDATA\Programs\DockerDesktop","$env:ProgramFiles\Docker\Docker") {
        if (Test-Path -LiteralPath "$dir\Docker Desktop.exe") { return $dir }
    }
}

function Install-Desktop {
    if (!$Interactive) { throw 'Docker Desktop missing. Run LifePilot - Local AI from Start.' }
    $wsl = "$env:SystemRoot\System32\wsl.exe"
    if (!(Test-Path $wsl)) { throw 'WSL 2 requires a supported Windows version and virtualisation.' }
    & $wsl --version | Out-Null
    if ($LASTEXITCODE) {
        $prompt = Message 'Enable WSL 2 now? Windows may require a restart. [y/N]' '是否启用 WSL 2？可能需要重启 Windows。[y/N]'
        if ((Read-Host $prompt) -ne 'y') { throw 'WSL setup cancelled.' }
        $p = Start-Process $wsl -Verb RunAs -ArgumentList '--install','--no-distribution' -Wait -PassThru
        if ($p.ExitCode -notin 0,3010) { throw 'WSL setup failed. Check virtualisation and Windows updates.' }
        throw (Message 'Restart Windows, then run LifePilot - Local AI.' '请重启 Windows 后从开始菜单再次打开 LifePilot - Local AI。')
    }
    Write-Host (Message 'Downloading Docker Desktop. Review the agreement on first launch.' '正在下载 Docker Desktop，首次启动时请查看许可。')
    $file = Join-Path ([IO.Path]::GetTempPath()) ("LifePilot-Docker-" + [guid]::NewGuid() + '.exe')
    try {
        & "$env:SystemRoot\System32\curl.exe" -fSL --retry 2 --proto '=https' --proto-redir '=https' 'https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe' -o $file
        if ($LASTEXITCODE) { throw 'Docker download failed.' }
        $sig = Get-AuthenticodeSignature -LiteralPath $file
        if ($sig.Status -ne 'Valid' -or $sig.SignerCertificate.Subject -notmatch '^CN=(Docker Inc\.?|"Docker, Inc\.?"),') {
            throw 'Docker installer signature rejected.'
        }
        $p = Start-Process -FilePath $file -ArgumentList 'install','--user','--backend=wsl-2' -Wait -PassThru
        if ($p.ExitCode) { throw 'Docker installation incomplete. Restart if requested, then retry.' }
    } finally {
        if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
    }
}

function Test-Engine {
    $ErrorActionPreference = 'Continue'
    $os = & $cli --host $pipe version --format '{{.Server.Os}}' 2>$null
    return ($LASTEXITCODE -eq 0 -and $os -eq 'linux')
}

function Invoke-Engine {
    & $cli --host $pipe @args
    if ($LASTEXITCODE) { throw "Docker failed during $stage ($LASTEXITCODE)." }
}

function Initialize-Key {
    [void][IO.Directory]::CreateDirectory($folder)
    if (!(Test-Path -LiteralPath $key)) {
        $bytes = [byte[]]::new(32)
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
        $token = [BitConverter]::ToString($bytes).Replace('-', '')
        $stream = [IO.File]::Open($key,'CreateNew','Write','None')
        try { $stream.Write([Text.Encoding]::ASCII.GetBytes($token),0,64) } finally { $stream.Dispose() }
    }
    if ([IO.File]::ReadAllText($key).Trim() -notmatch '^[0-9a-f]{64}$') { throw 'Invalid AI key. Existing file preserved.' }
}

function Initialize-Model {
    $image = (Select-String -LiteralPath $config -Pattern 'image: "(ollama/ollama@sha256:[0-9a-f]{64})"').Matches.Groups[1].Value
    if (!$image) { throw 'Missing Ollama image pin.' }
    Invoke-Engine volume create lifepilot_ollama_models | Out-Null
    $mount = 'lifepilot_ollama_models:/root/.ollama'
    $manifest = '/root/.ollama/models/manifests/registry.ollama.ai/library/qwen3.5/4b'
    & $cli --host $pipe run --rm --network none -v ($mount+':ro') --entrypoint /usr/bin/test $image -s $manifest
    if ($LASTEXITCODE -eq 0) { return }
    if ($LASTEXITCODE -ne 1) { throw 'Cannot check the local Ollama cache.' }
    Write-Host (Message 'Downloading qwen3.5:4b (several GB)...' '正在下载 qwen3.5:4b（数 GB）…')
    $helper = Join-Path $PSScriptRoot 'pull-model.sh'
    Invoke-Engine run --rm --network bridge -v $mount -v ($helper+':/pull-model.sh:ro') -e OLLAMA_NO_CLOUD=1 --entrypoint /bin/sh $image /pull-model.sh
}

function Confirm-Inference {
    Invoke-Engine @compose exec -T ollama ollama show qwen3.5:4b | Out-Null
    Invoke-Engine @compose exec -T drafts python -m app.suggest_tool --warmup
    $binding = Invoke-Engine @compose port drafts 8000
    if ($binding -ne '127.0.0.1:18082') { throw 'Unexpected local AI binding.' }
    # Use the same authenticated endpoint as Java. Never send real tasks.
    $client = [Net.WebClient]::new()
    try {
        $client.Proxy = $null
        $client.Headers['Authorization'] = 'Bearer ' + [IO.File]::ReadAllText($key).Trim()
        $client.Headers['Content-Type'] = 'application/json'
        $reply = $client.UploadString('http://127.0.0.1:18082/internal/v1/drafts','{"mode":"extract","text":"Read a book"}') | ConvertFrom-Json
        if (!$reply.titles -or !$reply.titles[0].Trim()) { throw 'No draft generated.' }
    } finally { $client.Dispose() }
}

function Start-Deployment {
    $stage = 'Docker Desktop'
    $root = Find-Desktop
    if (!$root -and !$Stop) { Install-Desktop; $root = Find-Desktop }
    if (!$root) { throw 'Docker Desktop not found.' }
    $cli = Join-Path $root 'resources\bin\docker.exe'
    $env:Path = "$(Split-Path $cli);$env:Path"
    if (!(Test-Engine)) {
        if ($Stop) { throw 'Docker is offline. Retry Stop AI after Docker starts.' }
        Write-Host (Message 'Starting Docker Desktop. Complete any first-run prompts.' '正在启动 Docker Desktop，请完成首次启动提示。')
        if (!(Get-Process 'Docker Desktop' -ErrorAction SilentlyContinue)) {
            Start-Process -FilePath "$root\Docker Desktop.exe" -WindowStyle Hidden
        }
        $deadline = [DateTime]::UtcNow.AddMinutes(4)
        while (!(Test-Engine)) {
            if ([DateTime]::UtcNow -gt $deadline) { throw 'Docker Linux engine not ready. Check WSL 2, virtualisation and Docker Desktop.' }
            Start-Sleep 3
        }
    }
    if ($Stop) {
        Invoke-Engine @compose down --timeout 15
        if (Test-Path -LiteralPath $marker) { Remove-Item -LiteralPath $marker }
        Write-Host (Message 'Local AI stopped. Model retained.' '本地 AI 已停止，模型已保留。')
        return
    }
    $stage = 'AI bridge'
    Write-Host (Message 'Loading the bundled AI service...' '正在导入安装包内的 AI 服务…')
    Initialize-Key
    Invoke-Engine image load -i "$PSScriptRoot\bridge.tar"
    $stage = 'Qwen3.5 4B'
    Initialize-Model
    Write-Host (Message 'Starting local services and testing inference...' '正在启动本地服务并验证推理…')
    $existing = Invoke-Engine @compose ps -q
    try {
        Invoke-Engine @compose up -d --wait --wait-timeout 120 --pull never
        Confirm-Inference
        [IO.File]::WriteAllText($marker,'1')
    } catch {
        if (!$existing) { Invoke-Engine @compose down --timeout 15 }
        throw
    }
    Write-Host (Message 'Ready. Open LifePilot and try AI Plan Preview.' '验证成功。打开 LifePilot 即可使用 AI 计划预览。') -ForegroundColor Green
}

$lock = [Threading.Mutex]::new($false,'Local\LifePilotDesktopAISetup')
$held = $false
$code = 0
try {
    try { $held = $lock.WaitOne(0) } catch [Threading.AbandonedMutexException] { $held = $true }
    if (!$held) { throw 'Another local AI setup is running.' }
    Start-Deployment
} catch {
    $code = 1
    Write-Host $_.Exception.Message -ForegroundColor Red
    Write-Host (Message 'Manual tasks remain available. Retry from Start > LifePilot - Local AI.' '手动任务仍可使用。请在开始菜单打开 LifePilot - Local AI 重试。')
} finally {
    if ($held) { $lock.ReleaseMutex() }
    $lock.Dispose()
}
if ($Interactive) { [void](Read-Host (Message 'Press Enter to close' '按回车关闭')) }
exit $code
