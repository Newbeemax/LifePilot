//! Own the private Windows runtime for the lifetime of the desktop window.
//! Developer builds still use the separately managed Compose environment.
use super::runtime::{HostRuntime, LocalApi};
use std::{
    io::{BufRead, BufReader, Read, Write},
    process::{Child, Command, Stdio},
};

pub(crate) struct BackendProcess(Child);

impl BackendProcess {
    pub(crate) fn start<R: tauri::Runtime>(
        runtime: &HostRuntime,
        background: bool,
        app: tauri::AppHandle<R>,
    ) -> Result<Option<Self>, &'static str> {
        if matches!(runtime.api, LocalApi::Compose) {
            return Ok(None);
        }
        let exe = std::env::current_exe().map_err(|_| "INSTALLATION_INCOMPLETE")?;
        let bundle = exe
            .parent()
            .ok_or("INSTALLATION_INCOMPLETE")?
            .join("runtime");
        let java = bundle.join("jre/bin/java.exe");
        let jar = bundle.join("lifepilot.jar");
        let mysql = bundle.join("mysql");
        let db = bundle.join("db");
        if !java.is_file()
            || !jar.is_file()
            || !mysql.join("bin/mysqld.exe").is_file()
            || !db.join("V001__initial.sql").is_file()
        {
            return Err("INSTALLATION_INCOMPLETE");
        }
        std::fs::create_dir_all(&runtime.directory).map_err(|_| "WORKSPACE_UNAVAILABLE")?;
        let mut launch = Command::new(java);
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            launch.creation_flags(0x08000000);
        }
        for (key, _) in std::env::vars_os() {
            let upper = key.to_string_lossy().to_ascii_uppercase();
            if upper.starts_with("SPRING_")
                || upper.starts_with("LIFEPILOT_")
                || matches!(
                    upper.as_str(),
                    "JAVA_TOOL_OPTIONS"
                        | "JDK_JAVA_OPTIONS"
                        | "_JAVA_OPTIONS"
                        | "CLASSPATH"
                        | "JAVA_HOME"
                )
            {
                launch.env_remove(key);
            }
        }
        let child = launch
            .current_dir(&bundle)
            .args([
                "-Djava.awt.headless=false",
                "-Xms16m",
                "-Xmx256m",
                "-XX:+UseSerialGC",
                "-XX:TieredStopAtLevel=1",
                "-XX:MinHeapFreeRatio=10",
                "-XX:MaxHeapFreeRatio=25",
                "-jar",
            ])
            .arg(jar)
            // Only an existing account can start silently. First-run provisioning is interactive.
            .arg(if background {
                "--managed-desktop"
            } else {
                "--installed-desktop"
            })
            .env("LIFEPILOT_RUNTIME_DIR", &runtime.directory)
            .env("LIFEPILOT_MYSQL_HOME", mysql)
            .env("LIFEPILOT_MIGRATIONS_DIR", db)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .spawn()
            .map_err(|_| "INSTALLATION_INCOMPLETE")?;
        let mut backend = Self(child);
        let output = backend.0.stdout.take().ok_or("BACKEND_FAILED")?;
        let mut reader = BufReader::new(output);
        // Setup can wait for user input. Do not expose service output to the WebView.
        for line in reader.by_ref().split(b'\n') {
            let line = line.map_err(|_| "BACKEND_FAILED")?;
            match line.strip_suffix(b"\r").unwrap_or(&line) {
                b"LIFEPILOT_CANCELLED" => return Err("CANCELLED"),
                b"LIFEPILOT_MYSQL_START_FAILED" => return Err("DATABASE_START_FAILED"),
                b"LIFEPILOT_DESKTOP_READY" => {
                    crate::companion::attach(backend.0.stdin.take().ok_or("BACKEND_FAILED")?);
                    std::thread::spawn(move || {
                        for line in reader.split(b'\n').map_while(Result::ok) {
                            let message = line.strip_suffix(b"\r").unwrap_or(&line);
                            if let Some(reply) = message.strip_prefix(b"LIFEPILOT_COMPANION ") {
                                crate::companion::receive(&app, reply);
                            } else {
                                crate::diagnostics::backend(&line);
                            }
                        }
                    });
                    return Ok(Some(backend));
                }
                other => crate::diagnostics::backend(other),
            }
        }
        Err("BACKEND_FAILED")
    }
}

impl Drop for BackendProcess {
    fn drop(&mut self) {
        // Signal explicitly before closing the pipe. Windows may retain duplicate handles.
        if let Some(mut input) = self.0.stdin.take() {
            let _ = input.write_all(b"\n");
        }
        crate::companion::disconnect();
        let _ = self.0.wait();
    }
}

#[cfg(windows)]
pub(crate) fn alert() {
    use std::os::windows::process::CommandExt;
    let _ = Command::new(r"C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe")
        .args(["-NoProfile", "-NonInteractive", "-Command",
            "Add-Type -AssemblyName PresentationFramework; [void][Windows.MessageBox]::Show('LifePilot could not start. Close any other LifePilot window and retry. If the problem persists, check ports 13307 and 18081 or reinstall. Your workspace is kept separately.', 'LifePilot')"])
        .creation_flags(0x08000000).status();
}
