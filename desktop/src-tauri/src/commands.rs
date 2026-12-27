//! No application commands are registered in the static shell.
use tauri::{ipc::Invoke, Runtime};

/// Reject unregistered calls without reflecting caller-controlled names or arguments.
pub(super) fn reject<R: Runtime>(invoke: Invoke<R>) -> bool {
    invoke.resolver.reject("HOST_COMMAND_UNAVAILABLE");
    true
}

#[cfg(test)]
mod tests {
    use tauri::{
        ipc::{CallbackFn, InvokeBody},
        test::{get_ipc_response, mock_builder, INVOKE_KEY},
        webview::InvokeRequest,
        WebviewWindowBuilder,
    };

    #[test]
    fn shell_rejects_application_and_plugin_calls() -> Result<(), Box<dyn std::error::Error>> {
        let wire: serde_json::Value =
            serde_json::from_str(include_str!("../../../contracts/v1/transport.json"))?;
        let ipc = &wire["ipc"];
        assert_eq!(ipc["commands"], serde_json::json!([]));
        let label = ipc["window"].as_str().ok_or("missing IPC window")?;
        let app = crate::build_host(mock_builder(), tauri::generate_context!())?;
        let view = WebviewWindowBuilder::new(&app, label, Default::default()).build()?;
        let origin = tauri::Url::parse("http://127.0.0.1:1420/")?;
        let call = |cmd: &str| {
            get_ipc_response(
                &view,
                InvokeRequest {
                    cmd: cmd.into(),
                    callback: CallbackFn(0),
                    error: CallbackFn(1),
                    url: origin.clone(),
                    body: InvokeBody::default(),
                    headers: Default::default(),
                    invoke_key: INVOKE_KEY.to_string(),
                },
            )
        };
        assert!(matches!(call("unregistered"), Err(value) if value == ipc["rejection"]));
        assert!(call("plugin:window|title").is_err());
        Ok(())
    }
}
