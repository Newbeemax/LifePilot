param([ValidateSet('dev','check','build','web','verify','host','release')][string]$Mode = 'dev')
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot
$originalPath = $env:Path
$originalCargo = $env:CARGO_HOME
$originalRustup = $env:RUSTUP_HOME
try {
    if (Test-Path .local/cargo/bin/cargo.exe) {
        $env:CARGO_HOME = Join-Path $PSScriptRoot '.local/cargo'
        $env:RUSTUP_HOME = Join-Path $PSScriptRoot '.local/rustup'
        $env:Path = "$env:CARGO_HOME/bin;$PSScriptRoot/.local/mingw64/bin;$env:Path"
    }
    if (Test-Path .local/node/npm.cmd) {
        $env:Path = "$PSScriptRoot/.local/node;$env:Path"
    }
    if ($Mode -eq 'host') {
        Set-Location desktop/src-tauri
        cargo fmt --all -- --check
        if ($LASTEXITCODE) { throw 'Host formatting failed.' }
        cargo clippy --locked --all-targets -- -D warnings
        if ($LASTEXITCODE) { throw 'Host lint failed.' }
        cargo test --locked --all-targets
        if ($LASTEXITCODE) { throw 'Host tests failed.' }
        return
    }
    Set-Location desktop
    if (!(Test-Path node_modules)) {
        npm.cmd ci
        if ($LASTEXITCODE) { throw 'npm ci failed.' }
    }
    switch ($Mode) {
        'dev'   { npm.cmd run tauri -- dev }
        'web'   { npm.cmd run dev }
        'check' { npm.cmd run check }
        'verify' { npm.cmd run verify }
        'release' { npm.cmd run tauri -- build --no-bundle --ci }
        'build' { npm.cmd run tauri -- build --debug --no-bundle }
    }
    if ($LASTEXITCODE) { throw "Desktop $Mode failed." }
} finally {
    $env:Path = $originalPath
    $env:CARGO_HOME = $originalCargo
    $env:RUSTUP_HOME = $originalRustup
    Pop-Location
}
