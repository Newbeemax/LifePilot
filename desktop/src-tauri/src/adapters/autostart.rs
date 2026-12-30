//! A user-selected Windows sign-in preference. Never accept a path from IPC or arguments.
use std::{io, path::Path};

pub(crate) const BACKGROUND: &str = "--background";

#[cfg(any(windows, test))]
fn command(exe: &Path) -> io::Result<String> {
    let path = exe.to_str().ok_or(io::ErrorKind::InvalidInput)?;
    if path.contains('"') || !exe.is_absolute() {
        return Err(io::ErrorKind::InvalidInput.into());
    }
    Ok(format!(r#""{path}" {BACKGROUND}"#))
}

pub(crate) fn background(requested: bool, installed: bool, root: &Path) -> bool {
    requested
        && installed
        && root.join("store.id").is_file()
        && root.join("secrets/lifepilot.local-login").is_file()
        && root.join("desktop-token.dpapi").is_file()
}

#[cfg(windows)]
mod windows {
    use super::*;
    use winreg::{
        enums::{HKEY_CURRENT_USER, KEY_READ, KEY_SET_VALUE, KEY_WOW64_64KEY},
        RegKey,
    };
    const RUN: &str = r"Software\Microsoft\Windows\CurrentVersion\Run";
    const NAME: &str = "LifePilot";

    // Refuse to replace an unrelated command using the same value name.
    pub(super) fn read(key: &RegKey, expected: &str) -> io::Result<bool> {
        match key.get_value::<String, _>(NAME) {
            Ok(value) if value == expected => Ok(true),
            Ok(_) => Err(io::ErrorKind::AlreadyExists.into()),
            Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(false),
            Err(e) => Err(e),
        }
    }

    pub(super) fn update(key: &RegKey, expected: &str, enabled: bool) -> io::Result<bool> {
        if read(key, expected)? != enabled {
            if enabled {
                key.set_value(NAME, &expected)?;
            } else {
                key.delete_value(NAME)?;
            }
        }
        read(key, expected)
    }

    pub(crate) fn preference(change: Option<bool>) -> io::Result<bool> {
        if cfg!(debug_assertions) {
            return Err(io::ErrorKind::Unsupported.into());
        }
        let cmd = command(&std::env::current_exe()?)?;
        let user = RegKey::predef(HKEY_CURRENT_USER);
        if let Some(enabled) = change {
            let (key, _) =
                user.create_subkey_with_flags(RUN, KEY_READ | KEY_SET_VALUE | KEY_WOW64_64KEY)?;
            update(&key, &cmd, enabled)
        } else {
            match user.open_subkey_with_flags(RUN, KEY_READ | KEY_WOW64_64KEY) {
                Ok(key) => read(&key, &cmd),
                Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(false),
                Err(e) => Err(e),
            }
        }
    }
}
#[cfg(windows)]
pub(crate) use windows::preference;
#[cfg(not(windows))]
pub(crate) fn preference(_: Option<bool>) -> io::Result<bool> {
    Err(io::ErrorKind::Unsupported.into())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_existing_installs_can_hide_on_launch() -> io::Result<()> {
        let dir = std::env::temp_dir().join(format!("lp-tray-{}", std::process::id()));
        let exe = dir.join("My LifePilot.exe");
        assert_eq!(
            command(&exe)?,
            format!("\"{}\" --background", exe.display())
        );
        assert!(command(Path::new("relative.exe")).is_err());
        assert!(!background(true, true, &dir));
        std::fs::create_dir_all(dir.join("secrets"))?;
        let files = [
            "store.id",
            "secrets/lifepilot.local-login",
            "desktop-token.dpapi",
        ];
        for file in files {
            std::fs::write(dir.join(file), b"fixture")?;
        }
        assert!(background(true, true, &dir));
        assert!(!background(false, true, &dir));
        assert!(!background(true, false, &dir));
        for file in files {
            std::fs::remove_file(dir.join(file))?;
        }
        std::fs::remove_dir(dir.join("secrets"))?;
        std::fs::remove_dir(dir)
    }

    #[cfg(windows)]
    #[test]
    fn toggle_only_our_value_in_disposable_key() -> io::Result<()> {
        use winreg::{enums::HKEY_CURRENT_USER, RegKey};
        let root = RegKey::predef(HKEY_CURRENT_USER);
        let name = format!(r"Software\LifePilotTrayTest-{}", std::process::id());
        let (key, _) = root.create_subkey(&name)?;
        let cmd = command(&std::env::current_exe()?)?;
        assert!(!windows::read(&key, &cmd)?);
        assert!(windows::update(&key, &cmd, true)?);
        assert!(windows::update(&key, "unrelated", false).is_err());
        assert!(windows::read(&key, &cmd)?);
        assert!(!windows::update(&key, &cmd, false)?);
        drop(key);
        root.delete_subkey(&name)
    }
}
