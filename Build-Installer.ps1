# Windows x64 packaging workstation only. Java and MySQL ship privately with the app.
param([switch]$UseBuiltArtifacts)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Push-Location $PSScriptRoot

function Get-PinnedArchive([string]$Uri, [string]$File, [string]$Digest, [string]$Target) {
    if (!(Test-Path -LiteralPath $File)) {
        curl.exe --fail --silent --show-error --location --retry 2 --proto '=https' --proto-redir '=https' $Uri -o "$File.part"
        if ($LASTEXITCODE) { throw 'Component download failed.' }
        Move-Item -LiteralPath "$File.part" -Destination $File
    }
    if ((Get-FileHash -LiteralPath $File -Algorithm SHA256).Hash -ne $Digest) {
        throw "Component verification failed for $File"
    }
    Expand-Archive -LiteralPath $File -DestinationPath $Target
}

try {
    if (!$IsWindows -or !$([Environment]::Is64BitProcess)) { throw 'Use Windows x64 PowerShell 7.' }
    $version = (Get-Content desktop/package.json -Raw | ConvertFrom-Json).version
    if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Invalid package version.' }
    $cache = Join-Path $PWD '.local/win-build'
    $out = Join-Path $PWD '.local/installers'
    $work = Join-Path $cache ([guid]::NewGuid().ToString('N'))
    $payload = Join-Path $work 'payload'
    $rt = Join-Path $payload 'runtime'
    $db = Join-Path $rt 'mysql'
    New-Item -ItemType Directory -Path $out,"$db/bin","$rt/db" -Force | Out-Null
    if (!$UseBuiltArtifacts) {
        # Build tools remain on the packaging workstation.
        docker run --rm -v lifepilot_maven:/root/.m2 -v "${PWD}/backend:/workspace/backend" -v "${PWD}/contracts:/workspace/contracts:ro" -v "${PWD}/db:/workspace/db:ro" -w /workspace/backend maven:3.9-eclipse-temurin-21 mvn -B -ntp clean package
        if ($LASTEXITCODE) { throw 'Java build failed.' }
        & ./Start-Desktop.ps1 release
    }
    Get-PinnedArchive 'https://github.com/tauri-apps/binary-releases/releases/download/nsis-3.11/nsis-3.11.zip' "$cache/nsis.zip" 'C7D27F780DDB6CFFB4730138CD1591E841F4B7EDB155856901CDF5F214394FA1' "$work/nsis"
    Get-PinnedArchive 'https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jre_x64_windows_hotspot_21.0.13.1_2.zip' "$cache/jre.zip" 'E15EE1E54A5A3B38027A09CEDFA87BC3348D7DD3CE50866DD3D9671D7FFFC6C1' "$work/jre"
    Get-PinnedArchive 'https://cdn.mysql.com/Downloads/MySQL-8.4/mysql-8.4.13-winx64.zip' "$PWD/.local/mysql-8.4.13-winx64.zip" 'E9CD98B1D23F122987B1AFCA26AD942EFEC5891481103D48AE3CDE237FA3EA54' "$work/mysql"
    $web = Join-Path $cache "webview2.exe"
    if (!(Test-Path -LiteralPath $web)) {
        curl.exe -fsSL --proto '=https' --proto-redir '=https' 'https://go.microsoft.com/fwlink/p/?LinkId=2124703' -o $web
        if ($LASTEXITCODE) { throw 'WebView2 bootstrapper unavailable.' }
    }
    $sig = Get-AuthenticodeSignature -LiteralPath $web
    if ($sig.Status -ne 'Valid' -or $sig.SignerCertificate.Subject -notmatch '^CN=Microsoft Corporation,') {
        throw 'Invalid WebView2 signature.'
    }
    $mysql = "$work/mysql/mysql-8.4.13-winx64"
    Copy-Item -LiteralPath "$work/jre/jdk-21.0.13.1+2-jre" -Destination "$rt/jre" -Recurse
    Copy-Item -LiteralPath "$mysql/share","$mysql/LICENSE","$mysql/README","$mysql/docs" -Destination $db -Recurse
    foreach ($file in 'mysqld.exe','abseil_dll.dll','libprotobuf-lite.dll','libssl-3-x64.dll','libcrypto-3-x64.dll') {
        Copy-Item -LiteralPath "$mysql/bin/$file" -Destination "$db/bin"
    }
    foreach ($file in 'msvcp140.dll','vcruntime140.dll','vcruntime140_1.dll') {
        Copy-Item -LiteralPath "$rt/jre/bin/$file" -Destination "$db/bin"
    }
    Copy-Item -LiteralPath 'backend/target/lifepilot.jar' -Destination $rt
    Copy-Item -Path 'db/V*__*.sql' -Destination "$rt/db"
    Copy-Item -LiteralPath 'desktop/src-tauri/target/release/lifepilot.exe' -Destination "$payload/LifePilot.exe"
    Copy-Item -LiteralPath 'desktop/src-tauri/target/release/WebView2Loader.dll' -Destination $payload
    # The end user needs neither source files nor a Python toolchain.
    $ai = Join-Path $payload 'ai'
    New-Item -ItemType Directory -Path $ai | Out-Null
    $image = "lifepilot-desktop-bridge:$version"
    docker build --platform linux/amd64 --target runtime -t $image ./ai-service
    if ($LASTEXITCODE) { throw 'AI bridge build failed.' }
    docker image save -o "$ai/bridge.tar" $image
    if ($LASTEXITCODE) { throw 'AI image export failed.' }
    $ollama = (Select-String -Path compose.yaml -Pattern '^\s*image: (ollama/ollama@sha256:[0-9a-f]{64})$').Matches.Groups[1].Value
    if (!$ollama) { throw 'Missing pinned Ollama image.' }
    (Get-Content packaging/windows/ai.yaml -Raw).Replace('@BRIDGE@',$image).Replace('@OLLAMA@',$ollama) |
        Set-Content "$ai/ai.yaml" -Encoding utf8NoBOM
    Copy-Item packaging/windows/LocalAI.ps1 -Destination $ai
    $pull = (Get-Content packaging/windows/pull-model.sh -Raw).Replace([string][char]13,'')
    Set-Content "$ai/pull-model.sh" $pull -NoNewline -Encoding utf8NoBOM
    # The embedded manifest is independent of the candidate directory.
    $hashes = Join-Path $work "files.sha256"
    Get-ChildItem -LiteralPath $payload -Recurse -File | ForEach-Object {
        (Get-FileHash -LiteralPath $_.FullName).Hash + '|' + [IO.Path]::GetRelativePath($payload, $_.FullName)
    } | Set-Content -LiteralPath $hashes -Encoding utf8NoBOM
    $previousEnv = $env:Path, $env:CARGO_HOME, $env:RUSTUP_HOME
    try {
        if (Test-Path .local/cargo/bin/cargo.exe) {
            $env:CARGO_HOME = Join-Path $PWD '.local/cargo'
            $env:RUSTUP_HOME = Join-Path $PWD '.local/rustup'
            $env:Path = "$env:CARGO_HOME/bin;$PWD/.local/mingw64/bin;$env:Path"
        }
        cargo build --locked --release --manifest-path packaging/windows/updater/Cargo.toml --target-dir "$PWD/.local/updater"
        if ($LASTEXITCODE) { throw 'Update helper build failed.' }
    } finally {
        $env:Path, $env:CARGO_HOME, $env:RUSTUP_HOME = $previousEnv
    }
    $updater = Join-Path $PWD '.local/updater/release/lifepilot-update.exe'
    $cleanup = Join-Path $work "remove.nsh"
    $manifest = Get-ChildItem -LiteralPath $payload -Recurse | Sort-Object FullName -Descending | ForEach-Object {
        $relative = [IO.Path]::GetRelativePath($payload, $_.FullName)
        if ($relative -match '[$"]') { throw 'Invalid installer resource name.' }
        $action = if ($_.PSIsContainer) {'RMDir'} else {'Delete'}
        $action + ' "$INSTDIR\' + $relative + '"'
    }
    $manifest | Set-Content -LiteralPath $cleanup -Encoding utf8BOM
    $setup = "$out/LifePilot-$version-win-x64-AI1-Setup.exe"
    & "$work/nsis/nsis-3.11/makensis.exe" /V2 /INPUTCHARSET UTF8 "/DVERSION=$version" "/DOUTPUT=$work\LifePilot-Windows.exe" "/DPAYLOAD=$payload" "/DUPDATER=$updater" "/DHASHES=$hashes" "/DCLEANUP=$cleanup" "/DWEBVIEW=$web" "/DICON=$PWD\desktop\src-tauri\icons\icon.ico" "$PWD/packaging/windows/installer.nsi"
    if ($LASTEXITCODE) { throw 'Installer compilation failed.' }
    Copy-Item -LiteralPath "$work/LifePilot-Windows.exe" -Destination $setup -Force
    $hash = Get-FileHash -LiteralPath $setup
    "$($hash.Hash)  $([IO.Path]::GetFileName($setup))" | Set-Content "$setup.sha256" -Encoding ascii
    $hash
    # Only discard the unique staging tree generated by this invocation.
    $staged = (Resolve-Path -LiteralPath $work).Path
    if ([IO.Path]::IsPathFullyQualified($staged) -and
        [IO.Path]::GetDirectoryName($staged) -eq (Resolve-Path -LiteralPath $cache).Path -and
        [IO.Path]::GetFileName($staged) -match '^[a-f0-9]{32}$' -and
        !(Get-Item -LiteralPath $staged).LinkType) {
        Remove-Item -LiteralPath $staged -Recurse -Force
    }
} finally {
    Pop-Location
}
