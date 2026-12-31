//! Bounded, local diagnostics. Never copy arbitrary JVM output or request payloads.
use serde_json::{json, Value};
use std::{
    fs::{self, OpenOptions},
    io::{self, Write},
    path::{Path, PathBuf},
    sync::{Mutex, OnceLock},
    time::{SystemTime, UNIX_EPOCH},
};

static DIRECTORY: OnceLock<PathBuf> = OnceLock::new();
static WRITE: Mutex<()> = Mutex::new(());
const LIMIT: u64 = 512 * 1024;

pub(crate) fn init(root: &Path) {
    let _ = DIRECTORY.set(root.join("logs"));
}

fn append(dir: &Path, line: &str) -> io::Result<()> {
    let _guard = WRITE.lock().map_err(|_| io::Error::other("logging"))?;
    fs::create_dir_all(dir)?;
    let file = dir.join("errors.jsonl");
    if fs::metadata(&file).is_ok_and(|m| m.len() + line.len() as u64 + 2 > LIMIT) {
        fs::rename(&file, dir.join("errors.previous.jsonl"))?;
    }
    writeln!(
        OpenOptions::new().append(true).create(true).open(file)?,
        "{line}"
    )
}

fn emit(mut event: Value) {
    event["timeMs"] = json!(SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis());
    let line = event.to_string();
    if !DIRECTORY
        .get()
        .is_some_and(|dir| append(dir, &line).is_ok())
    {
        let _ = writeln!(io::stderr(), "{line}");
    }
}

// Only compile-time labels or registered commands, never a caller-provided action.
pub(crate) fn host(operation: &'static str, code: &'static str) {
    let level = if matches!(code, "INVALID_INPUT" | "TRAY_UNAVAILABLE") {
        "WARN"
    } else {
        "ERROR"
    };
    emit(json!({"source":"host","level":level,"operation":operation,"code":code}));
}

fn label(value: &Value) -> Option<&str> {
    value.as_str().filter(|s| {
        !s.is_empty()
            && s.len() <= 96
            && s.bytes()
                .all(|c| c.is_ascii_alphanumeric() || matches!(c, b'_' | b'.'))
    })
}

fn event(line: &[u8]) -> Option<Value> {
    if line.len() > 8192 || !line.starts_with(b"{") {
        return None;
    }
    let row = serde_json::from_slice::<Value>(line).ok()?;
    if !matches!(
        row["logger_name"].as_str(),
        Some("lifepilot.access" | "lifepilot.fault")
    ) || !matches!(row["level"].as_str(), Some("WARN" | "ERROR"))
    {
        return None;
    }
    let mut safe = json!({"source":"backend","level":row["level"],
        "operation":label(&row["operation"])?,"code":label(&row["code"])?});
    if let Some(trace) = row["traceId"]
        .as_str()
        .and_then(|id| uuid::Uuid::parse_str(id).ok())
    {
        safe["traceId"] = json!(trace.to_string());
    }
    if let Some(status) = row["status"].as_u64() {
        safe["status"] = json!(status);
    }
    for field in ["action", "failure"] {
        if let Some(value) = label(&row[field]) {
            safe[field] = json!(value);
        }
    }
    Some(safe)
}

pub(crate) fn backend(line: &[u8]) {
    if let Some(entry) = event(line) {
        emit(entry);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn filters_private_fields_and_ignores_other_loggers() {
        let mut row = json!({"level":"ERROR","logger_name":"lifepilot.access","code":"INTERNAL",
            "operation":"GoalController.preview","action":"save","status":500,"traceId":"250ac651-904d-438b-b783-7dbc00720b52",
            "message":"PRIVATE","stack_trace":"PRIVATE","route":"PRIVATE","token":"PRIVATE"});
        let parse = |v: &Value| event(v.to_string().as_bytes());
        let safe = parse(&row);
        assert!(safe.is_some_and(|v| v["traceId"] == row["traceId"]
            && v["action"] == "save"
            && v["status"] == 500
            && !v.to_string().contains("PRIVATE")));
        row["level"] = json!("INFO");
        assert!(parse(&row).is_none());
        row["level"] = json!("WARN");
        row["logger_name"] = json!("framework");
        assert!(parse(&row).is_none());
        assert!(event(b"private unstructured error").is_none());
    }

    #[test]
    fn rotates_only_the_diagnostic_files() -> io::Result<()> {
        let dir = std::env::temp_dir().join(format!("lifepilot-log-{}", std::process::id()));
        fs::create_dir(&dir)?;
        let current = dir.join("errors.jsonl");
        let previous = dir.join("errors.previous.jsonl");
        for _ in 0..2 {
            fs::write(&current, vec![b'x'; LIMIT as usize])?;
            append(&dir, "new")?;
            assert_eq!(fs::metadata(&previous)?.len(), LIMIT);
            assert_eq!(fs::read_to_string(&current)?.trim(), "new");
        }
        fs::remove_file(current)?;
        fs::remove_file(previous)?;
        fs::remove_dir(dir)
    }
}
