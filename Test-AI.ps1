# Requires PowerShell 7 and Docker Compose with Linux containers.
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot
try {
    $project = 'lifepilot-check-' + [guid]::NewGuid().ToString('N').Substring(0, 12)
    $compose = @('compose', '-f', 'compose.yaml', '-p', $project, '--profile', 'ai')
    $config = docker @compose config --format json | ConvertFrom-Json
    if ($LASTEXITCODE) { throw 'Invalid Compose configuration.' }
    $ai = $config.services.ai
    if (($ai.profiles -join ',') -ne 'ai' -or $ai.ports -or $ai.secrets -or $ai.volumes -or
        $ai.environment -or $ai.depends_on -or $ai.privileged -or !$ai.read_only -or
        ($ai.cap_drop -join ',') -ne 'ALL' -or $ai.cap_add -or
        $ai.security_opt -notcontains 'no-new-privileges:true' -or
        ($ai.networks.PSObject.Properties.Name -join ',') -ne 'inference' -or
        !$config.networks.inference.internal) {
        throw 'AI service must stay optional, isolated and free of host mounts or credentials.'
    }

    $image = docker build --quiet --target verify --tag lifepilot-ai-verify:local ./ai-service
    if ($LASTEXITCODE -or !$image) { throw 'AI verification image build failed.' }
    docker run --rm --network none --read-only --tmpfs /tmp:rw,nosuid,nodev,size=128m `
        --mount "type=bind,source=$PSScriptRoot/contracts/v1,target=/contracts/v1,readonly" `
        --cap-drop ALL --security-opt no-new-privileges:true $image
    if ($LASTEXITCODE) { throw 'AI quality checks failed.' }

    # A separate Compose project keeps the developer's services and volumes untouched.
    try {
        docker @compose up --build --detach --no-deps --wait --wait-timeout 90 ai
        if ($LASTEXITCODE) { throw 'Isolated AI service did not become healthy.' }
        Get-Content -Raw ai-service/tests/runtime_probe.py | docker @compose exec -T ai python -
        if ($LASTEXITCODE) { throw 'Runtime probe failed.' }
        $logs = docker @compose logs --no-color ai
        if ($LASTEXITCODE -or ($logs -match 'synthetic-private-value')) {
            throw 'AI log privacy check failed.'
        }
    } finally {
        docker @compose down --rmi local
        if ($LASTEXITCODE) { throw "Unable to clean up temporary project $project." }
    }
    Write-Output 'AI checks passed.'
} finally {
    Pop-Location
}
