use crate::adapters::backend::{self, WorkspaceRequest};
use crate::adapters::language::Language;
use crate::adapters::runtime::HostRuntime;
use serde_json::{json, Value};
use tauri::Manager;
use tauri::{
    ipc::{Invoke, InvokeBody},
    Runtime,
};

const COMMANDS: [&str; 16] = [
    "login",
    "list_tasks",
    "create_task",
    "update_task",
    "transition_task",
    "load_plan",
    "confirm_plan",
    "language",
    "transfer",
    "reminder",
    "activity",
    "focus",
    "draft",
    "plan_preview",
    "goal_preview",
    "show_companion",
];

/// Only validated, typed operations can cross the desktop boundary.
enum Action {
    ShowCompanion,
    Login(Value),
    Language(Option<Language>),
    Task(WorkspaceRequest),
}

fn validated<'a>(command: &str, body: &'a Value) -> Option<(&'a str, Action)> {
    if body.as_object()?.len() != 3 || body["version"] != 1 {
        return None;
    }
    let id = body["requestId"].as_str()?;
    if id.len() != 36 {
        return None;
    }
    uuid::Uuid::parse_str(id).ok()?;
    let args = &body["args"];
    if command == "show_companion" {
        return args
            .as_object()?
            .is_empty()
            .then_some((id, Action::ShowCompanion));
    }
    if command == "language" {
        let value = match args.as_object()?.len() {
            0 => None,
            1 => Some(Language::parse(args["value"].as_str()?)?),
            _ => return None,
        };
        return Some((id, Action::Language(value)));
    }
    if command != "login" {
        return Some((id, Action::Task(WorkspaceRequest::parse(command, args)?)));
    }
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
    Some((id, Action::Login(args.clone())))
}

pub(super) fn handle<R: Runtime>(invoke: Invoke<R>) -> bool {
    let view = invoke.message.webview_ref();
    let Some(&command) = COMMANDS
        .iter()
        .find(|&&name| name == invoke.message.command())
    else {
        invoke.resolver.reject("HOST_COMMAND_UNAVAILABLE");
        return true;
    };
    if view.label() != "main"
        || !view
            .url()
            .is_ok_and(|url| crate::policy::allows_navigation(&url, tauri::is_dev()))
    {
        invoke.resolver.reject("HOST_COMMAND_UNAVAILABLE");
        return true;
    }
    let InvokeBody::Json(body) = invoke.message.payload() else {
        crate::diagnostics::host(command, "INVALID_INPUT");
        invoke.resolver.reject("INVALID_INPUT");
        return true;
    };
    let Some((id, action)) = validated(command, body) else {
        crate::diagnostics::host(command, "INVALID_INPUT");
        invoke.resolver.reject("INVALID_INPUT");
        return true;
    };
    let handle = view.app_handle().clone();
    let request_id = id.to_owned();
    invoke.resolver.respond_async(async move {
        let result = match action {
            Action::ShowCompanion => {
                if crate::companion::send("show") {
                    Ok(json!({"shown":true}))
                } else {
                    Err("UNAVAILABLE")
                }
            }
            Action::Language(change) => tauri::async_runtime::spawn_blocking(move || {
                let dir = handle.path().app_config_dir().map_err(|_| "UNAVAILABLE")?;
                let result = Language::preference(&dir, change)?;
                crate::tray::localize(&handle, result["value"] == "zh-CN");
                Ok(result)
            })
            .await
            .unwrap_or(Err("UNAVAILABLE")),
            Action::Login(credentials) => match HostRuntime::current(&handle) {
                Ok(runtime) => backend::login(credentials, runtime).await,
                Err(code) => Err(code),
            },
            Action::Task(WorkspaceRequest::Reminder(request)) => {
                crate::tray::reminder(&handle, request).await
            }
            Action::Task(request) => backend::tasks(request).await,
        };
        Ok(match result {
            Ok(data) => json!({"version":1,"requestId":request_id,"ok":true,"data":data}),
            Err(code) => {
                // Business rejections are already traced by Java. Keep local transport failures.
                if command != "reminder"
                    && !matches!(
                        code,
                        "CONFLICT"
                            | "UNAUTHENTICATED"
                            | "FORBIDDEN"
                            | "NOT_FOUND"
                            | "INVALID_INPUT"
                    )
                {
                    crate::diagnostics::host(command, code);
                }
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
    fn companion_command_cannot_address_a_task_or_send_arbitrary_input() {
        let mut body = serde_json::json!({"version":1,"requestId":"b5fc8037-1d59-43b9-801e-e9d9fbae2c87","args":{}});
        assert!(super::validated("show_companion", &body).is_some());
        body["args"] = serde_json::json!({"action":"later","id":"1"});
        assert!(super::validated("show_companion", &body).is_none());
    }
    #[test]
    fn login_accepts_only_credentials() {
        let mut body = serde_json::json!({"version":1,"requestId":"b5fc8037-1d59-43b9-801e-e9d9fbae2c87","args":{"username":"fixture","password":"test-only"}});
        assert!(super::validated("login", &body).is_some());
        body["args"]["subject"] = serde_json::json!("override");
        assert!(super::validated("login", &body).is_none());
        body["args"] = serde_json::json!({"username":"fixture","password":""});
        assert!(super::validated("login", &body).is_none());
    }

    #[test]
    fn shell_rejects_application_and_plugin_calls() -> Result<(), Box<dyn std::error::Error>> {
        let wire: serde_json::Value =
            serde_json::from_str(include_str!("../../../contracts/v1/transport.json"))?;
        let ipc = &wire["ipc"];
        assert_eq!(ipc["commands"], serde_json::json!(super::COMMANDS));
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
        let other = WebviewWindowBuilder::new(&app, "companion", Default::default()).build()?;
        for name in super::COMMANDS {
            let result = get_ipc_response(
                &other,
                InvokeRequest {
                    cmd: name.into(),
                    callback: CallbackFn(0),
                    error: CallbackFn(1),
                    url: origin.clone(),
                    body: InvokeBody::default(),
                    headers: Default::default(),
                    invoke_key: INVOKE_KEY.to_string(),
                },
            );
            assert!(matches!(result,Err(value) if value==ipc["rejection"]));
        }
        Ok(())
    }
}
