//! Keep the desktop bearer in the native host. The WebView supplies neither paths nor commands.
#[cfg(windows)]
pub(crate) fn desktop_token() -> Result<String, &'static str> {
    use std::{
        os::windows::process::CommandExt,
        path::Path,
        process::{Command, Stdio},
    };

    // Both dev and debug builds use the credentials provisioned by Initialize-Database.ps1.
    let directory = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../.local");
    let script = r#"
        $ErrorActionPreference = 'Stop'
        Add-Type -AssemblyName System.Security
        $protected = [IO.File]::ReadAllBytes((Join-Path $PWD 'desktop-token.dpapi'))
        $bytes = [Security.Cryptography.ProtectedData]::Unprotect($protected, $null, 'CurrentUser')
        [Console]::Out.Write([Text.Encoding]::UTF8.GetString($bytes))
    "#;
    let result = Command::new(r"C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe")
        .args([
            "-NoLogo",
            "-NoProfile",
            "-NonInteractive",
            "-Command",
            script,
        ])
        .current_dir(directory)
        .creation_flags(0x08000000)
        .stdin(Stdio::null())
        .stderr(Stdio::null())
        .output()
        .map_err(|_| "DEVICE_UNAVAILABLE")?;
    if !result.status.success()
        || result.stdout.len() != 64
        || !result.stdout.iter().all(u8::is_ascii_hexdigit)
    {
        return Err("DEVICE_UNAVAILABLE");
    }
    String::from_utf8(result.stdout).map_err(|_| "DEVICE_UNAVAILABLE")
}

#[cfg(not(windows))]
pub(crate) fn desktop_token() -> Result<String, &'static str> {
    Err("DEVICE_UNAVAILABLE")
}
