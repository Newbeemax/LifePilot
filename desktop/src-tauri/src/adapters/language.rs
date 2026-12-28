//! A single non-sensitive, device-local preference. WebView callers can supply
//! only a supported locale, never a file name or a directory.
use serde_json::{json, Value};
use std::{fs, io::ErrorKind, path::Path};

pub(crate) enum Language {
    Chinese,
    English,
}

impl Language {
    pub(crate) fn parse(value: &str) -> Option<Self> {
        match value {
            "zh-CN" => Some(Self::Chinese),
            "en-AU" => Some(Self::English),
            _ => None,
        }
    }
    fn code(&self) -> &'static str {
        match self {
            Self::Chinese => "zh-CN",
            Self::English => "en-AU",
        }
    }

    pub(crate) fn preference(dir: &Path, change: Option<Self>) -> Result<Value, &'static str> {
        let path = dir.join("language.txt");
        let language = if let Some(next) = change {
            fs::create_dir_all(dir).map_err(|_| "UNAVAILABLE")?;
            fs::write(path, next.code()).map_err(|_| "UNAVAILABLE")?;
            next
        } else {
            match fs::read_to_string(path) {
                Ok(value) => Self::parse(value.trim()).unwrap_or(Self::English),
                Err(err) if err.kind() == ErrorKind::NotFound => Self::English,
                Err(_) => return Err("UNAVAILABLE"),
            }
        };
        Ok(json!({"value":language.code()}))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn keeps_the_locale_across_sessions() -> Result<(), Box<dyn std::error::Error>> {
        let dir = std::env::temp_dir().join(format!("lp-lang-{}", std::process::id()));
        assert!(Language::parse("other").is_none());
        assert_eq!(Language::preference(&dir, None)?["value"], "en-AU");
        Language::preference(&dir, Some(Language::Chinese))?;
        assert_eq!(Language::preference(&dir, None)?["value"], "zh-CN");
        fs::write(dir.join("language.txt"), "unknown")?;
        assert_eq!(Language::preference(&dir, None)?["value"], "en-AU");
        fs::remove_file(dir.join("language.txt"))?;
        fs::remove_dir(dir)?;
        Ok(())
    }
}
