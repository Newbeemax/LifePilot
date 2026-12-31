//! Resolve trusted locations in the native host. IPC never supplies an origin or a directory.
use std::path::{Path, PathBuf};

#[derive(Clone, Copy)]
pub(crate) enum LocalApi {
    Compose,
    Desktop,
}

impl LocalApi {
    fn base(self) -> &'static str {
        match self {
            Self::Compose => "http://127.0.0.1:18080/api/v1",
            Self::Desktop => "http://127.0.0.1:18081/api/v1",
        }
    }

    pub(crate) fn sessions(self) -> String {
        format!("{}/sessions", self.base())
    }

    pub(crate) fn tasks(self) -> String {
        format!("{}/tasks", self.base())
    }

    pub(crate) fn goal_previews(self) -> String {
        format!("{}/goal-previews", self.base())
    }
    pub(crate) fn plan_previews(self) -> String {
        format!("{}/plan-previews", self.base())
    }

    pub(crate) fn drafts(self) -> String {
        format!("{}/drafts", self.base())
    }

    pub(crate) fn focus(self) -> String {
        format!("{}/focus", self.base())
    }

    pub(crate) fn activity(self) -> String {
        format!("{}/activity", self.base())
    }

    pub(crate) fn reminders(self) -> String {
        format!("{}/reminders", self.base())
    }

    pub(crate) fn transfer(self) -> String {
        format!("{}/transfer", self.base())
    }

    pub(crate) fn plans(self) -> String {
        format!("{}/plans", self.base())
    }
}

/// Select the credential directory together with its matching API. A missing
/// credential must never cause a retry against the other environment.
pub(crate) struct HostRuntime {
    pub(crate) api: LocalApi,
    pub(crate) directory: PathBuf,
}

impl HostRuntime {
    pub(crate) fn current<R: tauri::Runtime>(
        app: &tauri::AppHandle<R>,
    ) -> Result<Self, &'static str> {
        use tauri::Manager;
        // Never compile a source-tree credential path into a release binary.
        #[cfg(debug_assertions)]
        const DEV_MANIFEST: Option<&str> = Some(env!("CARGO_MANIFEST_DIR"));
        #[cfg(not(debug_assertions))]
        const DEV_MANIFEST: Option<&str> = None;
        if let Some(manifest) = DEV_MANIFEST {
            let root = Path::new(manifest)
                .ancestors()
                .nth(2)
                .ok_or("DEVICE_UNAVAILABLE")?;
            return Ok(Self {
                api: LocalApi::Compose,
                directory: root.join(".local"),
            });
        }
        let local = app
            .path()
            .app_local_data_dir()
            .map_err(|_| "DEVICE_UNAVAILABLE")?;
        Self::installed(&local)
    }

    fn installed(local: &Path) -> Result<Self, &'static str> {
        if !local.is_absolute() {
            return Err("DEVICE_UNAVAILABLE");
        }
        Ok(Self {
            api: LocalApi::Desktop,
            directory: local.join("runtime"),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn build_mode_pairs_the_correct_credentials_and_api() -> Result<(), Box<dyn std::error::Error>>
    {
        use tauri::Manager;
        let app = crate::build_host(tauri::test::mock_builder(), tauri::generate_context!())?;
        let runtime = HostRuntime::current(app.handle())?;
        if cfg!(debug_assertions) {
            let root = Path::new(env!("CARGO_MANIFEST_DIR"))
                .ancestors()
                .nth(2)
                .ok_or("root")?;
            assert!(matches!(runtime.api, LocalApi::Compose));
            assert_eq!(runtime.directory, root.join(".local"));
        } else {
            assert!(matches!(runtime.api, LocalApi::Desktop));
            assert_eq!(
                runtime.directory,
                app.path().app_local_data_dir()?.join("runtime")
            );
        }
        Ok(())
    }

    #[test]
    fn installed_layout_is_per_user_and_never_relative() -> Result<(), &'static str> {
        let local = std::env::temp_dir()
            .join("测试 user")
            .join("app.lifepilot.desktop");
        let runtime = HostRuntime::installed(&local)?;
        assert_eq!(runtime.directory, local.join("runtime"));
        assert!(matches!(runtime.api, LocalApi::Desktop));
        assert!(HostRuntime::installed(Path::new(".local")).is_err());
        Ok(())
    }

    #[test]
    fn all_routes_stay_on_the_selected_loopback_origin() -> Result<(), Box<dyn std::error::Error>> {
        let wire: serde_json::Value =
            serde_json::from_str(include_str!("../../../../contracts/v1/transport.json"))?;
        for (api, key) in [
            (LocalApi::Compose, "origin"),
            (LocalApi::Desktop, "desktopOrigin"),
        ] {
            let origin = wire["java"][key].as_str().ok_or("origin")?;
            let prefix = wire["java"]["prefix"].as_str().ok_or("prefix")?;
            for (route, url) in [
                ("sessions", api.sessions()),
                ("tasks", api.tasks()),
                ("plans", api.plans()),
            ] {
                assert_eq!(url, format!("{origin}{prefix}{route}"));
                assert_eq!(tauri::Url::parse(&url)?.host_str(), Some("127.0.0.1"));
            }
        }
        Ok(())
    }
}
