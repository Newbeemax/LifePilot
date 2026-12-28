param([switch]$Format)
$ErrorActionPreference='Stop'
Push-Location -LiteralPath $PSScriptRoot
try {
    $goals = @('verify')
    if ($Format) { $goals = @('spotless:apply','verify') }
    docker run --rm -v lifepilot_maven:/root/.m2 -v "${PWD}/backend:/workspace/backend" -v "${PWD}/db:/workspace/db:ro" -v "${PWD}/contracts:/workspace/contracts:ro" `
        -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal `
        -w /workspace/backend maven:3.9-eclipse-temurin-21 mvn -B -ntp @goals
    if ($LASTEXITCODE) {throw 'Backend verification failed.'}
} finally {Pop-Location}
