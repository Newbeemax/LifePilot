use serde_json::{json, Value};
use tauri::{
    ipc::{Invoke, InvokeBody},
    Runtime,
};

fn validated(body: &Value) -> Option<(&str, Value)> {
    if body.as_object()?.len() != 3 || body["version"] != 1 {
        return None;
    }
    let id = body["requestId"].as_str()?;
    uuid::Uuid::parse_str(id).ok()?;
    let args = &body["args"];
    let user = args["username"].as_str()?;
    let password = args["password"].as_str()?;
    if args.as_object()?.len() != 2
        || user.trim().is_empty()
        || user.encode_utf16().count() > 64
        || password.trim().is_empty()
        || password.encode_utf16().count() > 128
    {
        return None;
    }
    Some((id, args.clone()))
}

pub(super) fn handle<R: Runtime>(invoke: Invoke<R>) -> bool {
    let view = invoke.message.webview_ref();
    if invoke.message.command() != "login"
        || view.label() != "main"
        || !view
            .url()
            .is_ok_and(|url| crate::policy::allows_navigation(&url, tauri::is_dev()))
    {
        invoke.resolver.reject("HOST_COMMAND_UNAVAILABLE");
        return true;
    }
    let InvokeBody::Json(body) = invoke.message.payload() else {
        invoke.resolver.reject("INVALID_INPUT");
        return true;
    };
    let Some((id, credentials)) = validated(body) else {
        invoke.resolver.reject("INVALID_INPUT");
        return true;
    };
    let request_id = id.to_owned();
    invoke.resolver.respond_async(async move {
        Ok(match crate::adapters::backend::login(credentials).await {
            Ok(data) => json!({"version":1,"requestId":request_id,"ok":true,"data":data}),
            Err(code) => {
                json!({"version":1,"requestId":request_id,"ok":false,"error":{"code":code}})
            }
        })
    });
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
    fn login_accepts_only_credentials() {
        let mut body = serde_json::json!({"version":1,"requestId":"b5fc8037-1d59-43b9-801e-e9d9fbae2c87","args":{"username":"fixture","password":"test-only"}});
        assert!(super::validated(&body).is_some());
        body["args"]["subject"] = serde_json::json!("override");
        assert!(super::validated(&body).is_none());
        body["args"] = serde_json::json!({"username":"fixture","password":""});
        assert!(super::validated(&body).is_none());
    }

    #[test]
    fn shell_rejects_application_and_plugin_calls() -> Result<(), Box<dyn std::error::Error>> {
        let wire: serde_json::Value =
            serde_json::from_str(include_str!("../../../contracts/v1/transport.json"))?;
        let ipc = &wire["ipc"];
        assert_eq!(ipc["commands"], serde_json::json!(["login"]));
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
