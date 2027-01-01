//! Same-volume, recoverable application swap. Never open or migrate a user's database.
#![cfg_attr(not(test), windows_subsystem = "windows")]

use sha2::{Digest, Sha256};
use std::{
    collections::BTreeMap,
    fs::{self, File},
    io::{Error, Read, Result},
    path::{Component, Path, PathBuf},
    process::{Command, ExitCode, Stdio},
};

const OWNER: &str = "app.lifepilot.desktop/update-v1";
const EXE: &str = "LifePilot.exe";

fn require(ok: bool) -> Result<()> {
    if ok {
        Ok(())
    } else {
        Err(Error::other("invalid installer state"))
    }
}

fn regular(path: &Path) -> Result<fs::Metadata> {
    let meta = fs::symlink_metadata(path)?;
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        require(meta.file_attributes() & 0x400 == 0)?;
    }
    require(!meta.is_symlink())?;
    Ok(meta)
}

struct Update {
    live: PathBuf,
    work: PathBuf,
    next: PathBuf,
    old: PathBuf,
    files: BTreeMap<PathBuf, String>,
}

impl Update {
    fn new(live: PathBuf, manifest: &str) -> Result<Self> {
        let parent = live.parent().ok_or_else(|| Error::other("no parent"))?;
        require(live.is_absolute() && regular(parent)?.is_dir())?;
        let mut name = live
            .file_name()
            .ok_or_else(|| Error::other("no target"))?
            .to_owned();
        name.push(".lp-update");
        let work = parent.join(name);
        let mut files = BTreeMap::new();
        for line in manifest.lines() {
            let (hash, file) = line
                .split_once('|')
                .ok_or_else(|| Error::other("manifest"))?;
            require(hash.len() == 64 && hash.bytes().all(|b| b.is_ascii_hexdigit()))?;
            let file = PathBuf::from(file);
            require(file.components().all(|c| matches!(c, Component::Normal(_))))?;
            require(files.insert(file, hash.to_ascii_lowercase()).is_none())?;
        }
        require(files.contains_key(Path::new(EXE)))?;
        Ok(Self {
            live,
            next: work.join("candidate"),
            old: work.join("previous"),
            work,
            files,
        })
    }

    // Unknown files, junctions and symlinks must never become cleanup targets.
    fn inspect(&self, root: &Path, dir: &Path) -> Result<()> {
        require(regular(dir)?.is_dir())?;
        for entry in fs::read_dir(dir)? {
            let path = entry?.path();
            let relative = path.strip_prefix(root).map_err(Error::other)?;
            if regular(&path)?.is_dir() {
                require(self.files.keys().any(|file| file.starts_with(relative)))?;
                self.inspect(root, &path)?;
            } else {
                require(
                    self.files.contains_key(relative) || relative == Path::new("Uninstall.exe"),
                )?;
            }
        }
        Ok(())
    }

    fn verify(&self, root: &Path) -> Result<()> {
        self.inspect(root, root)?;
        for (relative, expected) in &self.files {
            let mut hash = Sha256::new();
            let mut input = File::open(root.join(relative))?;
            let mut buffer = [0u8; 65536];
            loop {
                let count = input.read(&mut buffer)?;
                if count == 0 {
                    break;
                }
                hash.update(&buffer[..count]);
            }
            let mut actual = String::with_capacity(64);
            for byte in hash.finalize() {
                use std::fmt::Write;
                write!(&mut actual, "{byte:02x}").map_err(Error::other)?;
            }
            require(actual == *expected)?;
        }
        Ok(())
    }

    fn discard(&self, dir: &Path) -> Result<()> {
        require(dir == self.next || dir == self.old)?;
        if dir.try_exists()? {
            self.inspect(dir, dir)?;
            fs::remove_dir_all(dir)?;
        }
        Ok(())
    }

    // A process interruption may leave either rename completed. Never discard the
    // earlier application until the commit marker exists and the new app is in place.
    fn recover(&self) -> Result<()> {
        if !self.work.try_exists()? {
            return Ok(());
        }
        let owner = self.work.join("owner");
        let done = self.work.join("committed");
        require(regular(&self.work)?.is_dir() && fs::read_to_string(&owner)? == OWNER)?;
        if done.try_exists()? {
            require(self.live.join(EXE).is_file())?;
            self.discard(&self.old)?;
            if self.work.join("fresh").try_exists()? {
                fs::remove_file(self.work.join("fresh"))?;
            }
            fs::remove_file(done)?;
        } else if self.old.try_exists()? {
            // Rollback also restores an empty folder selected by the user.
            require(
                regular(&self.old)?.is_dir()
                    && (self.old.join(EXE).is_file() || fs::read_dir(&self.old)?.next().is_none()),
            )?;
            if self.live.try_exists()? {
                require(!self.next.try_exists()?)?;
                self.inspect(&self.live, &self.live)?;
                fs::rename(&self.live, &self.next)?;
            }
            fs::rename(&self.old, &self.live)?;
        } else if self.work.join("fresh").try_exists()?
            && self.live.try_exists()?
            && !self.next.try_exists()?
        {
            self.inspect(&self.live, &self.live)?;
            fs::rename(&self.live, &self.next)?;
        }
        self.discard(&self.next)?;
        if self.work.join("fresh").try_exists()? {
            fs::remove_file(self.work.join("fresh"))?;
        }
        fs::remove_file(owner)?;
        fs::remove_dir(&self.work)
    }

    fn prepare(&self) -> Result<()> {
        self.recover()?;
        let existing = self.live.try_exists()?;
        if existing {
            self.inspect(&self.live, &self.live)?;
            require(
                fs::read_dir(&self.live)?.next().is_none()
                    || (self.live.join(EXE).is_file()
                        && self.live.join("runtime/lifepilot.jar").is_file()),
            )?;
        }
        fs::create_dir(&self.work)?;
        fs::write(self.work.join("owner"), OWNER)?;
        fs::create_dir(&self.next)?;
        if !existing {
            File::create_new(self.work.join("fresh"))?;
        }
        Ok(())
    }

    fn activate(&self, check: impl FnOnce(&Path) -> Result<()>) -> Result<()> {
        require(
            regular(&self.work)?.is_dir() && fs::read_to_string(self.work.join("owner"))? == OWNER,
        )?;
        require(!self.old.try_exists()? && !self.work.join("committed").try_exists()?)?;
        let result = (|| {
            self.verify(&self.next)?;
            if self.live.try_exists()? {
                require(!self.work.join("fresh").try_exists()?)?;
                self.inspect(&self.live, &self.live)?;
                fs::rename(&self.live, &self.old)?;
            } else {
                require(self.work.join("fresh").try_exists()?)?;
            }
            fs::rename(&self.next, &self.live)?;
            check(&self.live)?;
            File::create_new(self.work.join("committed"))?.sync_all()
        })();
        self.recover()?;
        result
    }
}

// Use only the verified package. These version probes never start a server.
fn probe(root: &Path) -> Result<()> {
    for (file, args) in [
        ("runtime/jre/bin/java.exe", &["-version"][..]),
        (
            "runtime/mysql/bin/mysqld.exe",
            &["--no-defaults", "--version"][..],
        ),
    ] {
        let mut cmd = Command::new(root.join(file));
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            cmd.creation_flags(0x08000000);
        }
        let status = cmd
            .current_dir(root)
            .args(args)
            .env_remove("JAVA_TOOL_OPTIONS")
            .env_remove("JDK_JAVA_OPTIONS")
            .env_remove("_JAVA_OPTIONS")
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .status()?;
        require(status.success())?;
    }
    Ok(())
}

fn run() -> Result<()> {
    let args: Vec<_> = std::env::args_os().collect();
    require(args.len() == 4)?;
    let update = Update::new(PathBuf::from(&args[2]), &fs::read_to_string(&args[3])?)?;
    match args[1].to_str() {
        Some("prepare") => update.prepare(),
        Some("activate") => update.activate(probe),
        Some("recover") => update.recover(),
        _ => Err(Error::other("operation")),
    }
}

fn main() -> ExitCode {
    if run().is_ok() {
        ExitCode::SUCCESS
    } else {
        ExitCode::FAILURE
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    const MANIFEST: &str = "11507a0e2f5e69d5dfa40a62a1bd7b6ee57e6bcd85c67c9b8431b36fff21c437|LifePilot.exe\n11507a0e2f5e69d5dfa40a62a1bd7b6ee57e6bcd85c67c9b8431b36fff21c437|runtime/lifepilot.jar";

    fn package(path: &Path, data: &[u8]) -> Result<()> {
        fs::create_dir_all(path.join("runtime"))?;
        fs::write(path.join(EXE), data)?;
        fs::write(path.join("runtime/lifepilot.jar"), data)
    }

    fn scenario(test: impl FnOnce(&Update) -> Result<()>) -> Result<()> {
        let base = std::env::temp_dir().join(format!(
            "lp-update-{}-{:?}",
            std::process::id(),
            std::thread::current().id()
        ));
        fs::create_dir(&base)?;
        let update = Update::new(base.join("app"), MANIFEST)?;
        package(&update.live, b"old")?;
        update.prepare()?;
        package(&update.next, b"new")?;
        let result = test(&update);
        fs::remove_dir_all(base)?;
        result
    }

    #[test]
    fn custom_empty_directory_and_unknown_files() -> Result<()> {
        scenario(|u| {
            let custom = u.live.with_file_name("自定义 Program Files");
            fs::create_dir(&custom)?;
            let install = Update::new(custom, MANIFEST)?;
            install.prepare()?;
            package(&install.next, b"new")?;
            assert!(install.activate(|_| Err(Error::other("probe"))).is_err());
            assert!(fs::read_dir(&install.live)?.next().is_none());
            install.prepare()?;
            package(&install.next, b"new")?;
            install.activate(|_| Ok(()))?;
            fs::write(install.live.join("notes.txt"), b"keep")?;
            assert!(install.prepare().is_err());
            assert_eq!(fs::read(install.live.join("notes.txt"))?, b"keep");
            Ok(())
        })
    }

    #[test]
    fn failed_runtime_probe_restores_both_binaries() -> Result<()> {
        scenario(|u| {
            let mut ran = false;
            assert!(u
                .activate(|root| {
                    ran = true;
                    assert_eq!(fs::read(root.join(EXE))?, b"new");
                    Err(Error::other("simulated startup error"))
                })
                .is_err());
            assert!(ran);
            assert_eq!(fs::read(u.live.join(EXE))?, b"old");
            assert_eq!(fs::read(u.live.join("runtime/lifepilot.jar"))?, b"old");
            assert!(!u.work.exists());
            Ok(())
        })
    }

    #[test]
    fn corrupt_candidate_does_not_run() -> Result<()> {
        scenario(|u| {
            fs::write(u.next.join(EXE), b"tampered")?;
            assert!(u.activate(|_| panic!("probe should not run")).is_err());
            assert_eq!(fs::read(u.live.join(EXE))?, b"old");
            Ok(())
        })
    }

    #[test]
    fn retry_recovers_either_rename_and_keeps_committed_install() -> Result<()> {
        for step in 1..=3 {
            scenario(|u| {
                fs::rename(&u.live, &u.old)?;
                if step > 1 {
                    fs::rename(&u.next, &u.live)?;
                }
                if step > 2 {
                    File::create_new(u.work.join("committed"))?;
                }
                u.recover()?;
                assert_eq!(
                    fs::read(u.live.join(EXE))?,
                    if step == 3 { b"new" } else { b"old" }
                );
                assert!(!u.work.exists());
                Ok(())
            })?;
        }
        Ok(())
    }

    #[test]
    fn refuses_unrelated_files_in_existing_install() -> Result<()> {
        scenario(|u| {
            fs::write(u.live.join("notes.txt"), b"private")?;
            assert!(u.activate(|_| Ok(())).is_err());
            assert_eq!(fs::read(u.live.join("notes.txt"))?, b"private");
            Ok(())
        })
    }

    #[test]
    fn clean_install_and_repair_use_the_same_verification() -> Result<()> {
        scenario(|u| {
            u.activate(|_| Ok(()))?;
            u.verify(&u.live)?;
            u.prepare()?;
            package(&u.next, b"new")?;
            u.activate(|_| Ok(()))?;
            u.verify(&u.live)
        })
    }
}
