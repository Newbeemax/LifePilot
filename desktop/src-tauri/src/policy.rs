//! Local window policy. No I/O, service discovery or user data.
use std::path::Path;
use tauri::{
    utils::config::{CapabilityEntry, Config, WebviewUrl},
    Url,
};

/// An empty capability list can include capabilities discovered on disk.
/// Require one explicit local grant with no permissions instead.
pub(super) fn valid_shell(config: &Config) -> bool {
    let app = &config.app;
    let [window] = app.windows.as_slice() else {
        return false;
    };
    let [CapabilityEntry::Inlined(grant)] = app.security.capabilities.as_slice() else {
        return false;
    };
    let dev_entry = config
        .build
        .dev_url
        .as_ref()
        .is_some_and(|url| allows_navigation(url, true));
    (!tauri::is_dev() || dev_entry)
        && !app.with_global_tauri
        && !app.security.asset_protocol.enable
        && app.security.csp.is_some()
        && !window.create
        && !window.use_https_scheme
        && window.label == "main"
        && !window.drag_drop_enabled
        && matches!(&window.url, WebviewUrl::App(path) if path == Path::new("index.html"))
        && grant.identifier == "main-shell"
        && grant.local
        && grant.remote.is_none()
        && grant.windows == ["main"]
        && grant.webviews.is_empty()
        && grant.permissions.is_empty()
}

pub(super) fn allows_navigation(url: &Url, dev: bool) -> bool {
    if !url.username().is_empty()
        || url.password().is_some()
        || url.query().is_some()
        || !matches!(url.path(), "/" | "/index.html")
    {
        return false;
    }

    let origin = (url.scheme(), url.host_str(), url.port());
    if dev {
        origin == ("http", Some("127.0.0.1"), Some(1420))
    } else if cfg!(target_os = "windows") {
        origin == ("http", Some("tauri.localhost"), None)
    } else {
        origin == ("tauri", Some("localhost"), None)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::{json, Value};

    type TestResult = Result<(), Box<dyn std::error::Error>>;

    fn settings() -> serde_json::Result<Value> {
        serde_json::from_str(include_str!("../tauri.conf.json"))
    }

    #[test]
    fn compiled_shell_and_dev_entry_match_policy() -> TestResult {
        let context: tauri::Context<tauri::test::MockRuntime> = tauri::generate_context!();
        assert!(valid_shell(context.config()));
        let mut config: Config = serde_json::from_value(settings()?)?;
        assert!(valid_shell(&config));
        if tauri::is_dev() {
            let original = config.build.dev_url.take();
            assert!(!valid_shell(&config));
            config.build.dev_url = original;
        }
        let url = config.build.dev_url.ok_or("missing dev URL")?;
        assert!(allows_navigation(&url, true));
        assert!(!allows_navigation(&url, false));
        Ok(())
    }

    #[test]
    fn changes_to_window_scope_or_grants_require_review() -> TestResult {
        for (pointer, change) in [
            ("/app/windows/0/label", json!("other")),
            ("/app/windows/0/create", json!(true)),
            ("/app/windows/0/url", json!("https://example.org/")),
            ("/app/windows/0/dragDropEnabled", json!(true)),
            ("/app/withGlobalTauri", json!(true)),
            ("/app/security/csp", Value::Null),
            ("/app/security/capabilities", json!([])),
            ("/app/security/capabilities/0/local", json!(false)),
            ("/app/security/capabilities/0/windows", json!(["*"])),
            (
                "/app/security/capabilities/0/permissions",
                json!(["core:default"]),
            ),
        ] {
            let mut input = settings()?;
            *input.pointer_mut(pointer).ok_or("missing test field")? = change;
            let config: Config = serde_json::from_value(input)?;
            assert!(!valid_shell(&config), "accepted {pointer}");
        }
        Ok(())
    }

    #[test]
    fn no_extra_windows_or_remote_grants() -> TestResult {
        let mut window = settings()?["app"]["windows"][0].clone();
        window["label"] = json!("secondary");
        let mut config: Config = serde_json::from_value(settings()?)?;
        config.app.windows.push(serde_json::from_value(window)?);
        assert!(!valid_shell(&config));

        let mut remote = settings()?;
        remote["app"]["security"]["capabilities"][0]["remote"] =
            json!({"urls":["https://example.org"]});
        assert!(!valid_shell(&serde_json::from_value(remote)?));
        Ok(())
    }

    #[test]
    fn packaged_page_is_independent_of_the_dev_server() -> TestResult {
        let local = if cfg!(target_os = "windows") {
            "http://tauri.localhost/index.html#root"
        } else {
            "tauri://localhost/index.html#root"
        };
        let url = Url::parse(local)?;
        assert!(allows_navigation(&url, false));
        assert!(!allows_navigation(&url, true));
        Ok(())
    }

    #[test]
    fn disallowed_locations_never_open_in_the_shell() -> TestResult {
        for address in [
            "http://127.0.0.1:18080/",
            "http://127.0.0.1:1421/",
            "https://example.org/",
            "file:///index.html",
            "http://tauri.localhost:1420/",
            "http://127.0.0.1:1420/other",
            "http://name@127.0.0.1:1420/",
            "http://127.0.0.1:1420/?source=other",
        ] {
            let url = Url::parse(address)?;
            for dev in [true, false] {
                assert!(!allows_navigation(&url, dev), "accepted {address}");
            }
        }
        Ok(())
    }

    #[test]
    fn production_csp_omits_dev_transport_and_inline_scripts() -> TestResult {
        let input = settings()?;
        let security = &input["app"]["security"];
        let csp = security["csp"].as_str().ok_or("missing CSP")?;
        let dev_csp = security["devCsp"].as_str().ok_or("missing dev CSP")?;
        let directives: Vec<_> = csp.split(';').map(str::trim).collect();
        for rule in [
            "default-src 'self'",
            "connect-src 'self' ipc: http://ipc.localhost",
            "frame-src 'none'",
            "object-src 'none'",
            "base-uri 'none'",
            "form-action 'none'",
        ] {
            assert!(directives.contains(&rule), "missing {rule}");
        }
        for token in [
            "unsafe-inline",
            "unsafe-eval",
            "ws:",
            "http:",
            "https:",
            "*",
        ] {
            assert!(
                !csp.replace("http://ipc.localhost", "").contains(token),
                "unexpected CSP source {token}"
            );
        }
        assert!(
            dev_csp.contains("connect-src 'self' ipc: http://ipc.localhost ws://127.0.0.1:1420;")
        );
        Ok(())
    }
}
