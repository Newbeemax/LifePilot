use super::runtime::{HostRuntime, LocalApi};
use crate::companion;
mod activity;
mod draft;
mod focus;
mod goals;
mod plan;
mod preview;
mod session;
use session::SessionCookie;
mod task;
pub(crate) use task::WorkspaceRequest;

use reqwest::{header, redirect::Policy, Client, Response, StatusCode};
use serde_json::{json, Value};
use std::{sync::Arc, time::Duration};
use tauri::async_runtime::{Mutex, RwLock};

// Neither credential leaves the native host or survives process exit.
struct Session {
    api: LocalApi,
    client: Client,
    cookie: Mutex<SessionCookie>,
    sampling: std::sync::atomic::AtomicBool,
}

type Result<T> = std::result::Result<T, &'static str>;
static SESSION: RwLock<Option<Arc<Session>>> = RwLock::const_new(None);
static SIGNING_IN: Mutex<()> = Mutex::const_new(());

fn status(code: StatusCode) -> Result<()> {
    match code {
        StatusCode::OK | StatusCode::CREATED => Ok(()),
        StatusCode::UNAUTHORIZED => Err("UNAUTHENTICATED"),
        StatusCode::FORBIDDEN => Err("FORBIDDEN"),
        StatusCode::NOT_FOUND => Err("NOT_FOUND"),
        StatusCode::CONFLICT => Err("CONFLICT"),
        StatusCode::UNPROCESSABLE_ENTITY | StatusCode::BAD_REQUEST => Err("INVALID_INPUT"),
        _ => Err("UNAVAILABLE"),
    }
}

async fn read_json(mut response: Response, limit: usize) -> Result<Value> {
    let mut body = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(|_| "UNAVAILABLE")? {
        if body.len() + chunk.len() > limit {
            return Err("UNAVAILABLE");
        }
        body.extend_from_slice(&chunk);
    }
    serde_json::from_slice(&body).map_err(|_| "UNAVAILABLE")
}

pub(crate) async fn login(credentials: Value, runtime: HostRuntime) -> Result<Value> {
    let _login = SIGNING_IN.try_lock().map_err(|_| "CONFLICT")?;
    let previous = SESSION.write().await.take();
    companion::send("logout");
    // Unprotect the device credential once per login. The workspace cookie can rotate.
    let bearer = tauri::async_runtime::spawn_blocking(move || {
        super::platform::desktop_token(&runtime.directory)
    })
    .await
    .map_err(|_| "DEVICE_UNAVAILABLE")??;
    let mut auth = header::HeaderValue::from_str(&format!("Bearer {bearer}"))
        .map_err(|_| "DEVICE_UNAVAILABLE")?;
    auth.set_sensitive(true);
    let mut headers = header::HeaderMap::new();
    headers.insert(header::AUTHORIZATION, auth);
    let client = Client::builder()
        .default_headers(headers)
        .no_proxy()
        .redirect(Policy::none())
        .retry(reqwest::retry::never())
        .timeout(Duration::from_secs(10))
        .build()
        .map_err(|_| "UNAVAILABLE")?;
    let mut request = client
        .post(runtime.api.sessions())
        .header(header::CONTENT_TYPE, "application/json")
        .body(credentials.to_string());
    if let Some(previous) = previous {
        request = previous.cookie.lock().await.attach(request);
    }
    let response = request.send().await.map_err(|_| "UNAVAILABLE")?;
    if response.status() == StatusCode::UNAUTHORIZED
        && response.headers().contains_key(header::WWW_AUTHENTICATE)
    {
        return Err("DEVICE_UNAVAILABLE");
    }
    status(response.status())?;
    let cookie = Mutex::new(SessionCookie::login(response.headers())?);
    let data = read_json(response, 2048).await?;
    let name = data["username"].as_str().ok_or("UNAVAILABLE")?;
    let zone = data["zone"].as_str().ok_or("UNAVAILABLE")?;
    if data["username"] != credentials["username"] || zone.is_empty() {
        return Err("UNAVAILABLE");
    }
    let mut active = SESSION.write().await;
    *active = Some(Arc::new(Session {
        api: runtime.api,
        sampling: false.into(),
        client,
        cookie,
    }));
    companion::send("login");
    Ok(json!({"username":name,"zone":zone}))
}

// WebView timers may be suspended in the tray. A session owns its own polling switch.
pub(crate) async fn sample_if_enabled(chinese: bool, background: bool) {
    let Some(session) = SESSION.read().await.clone() else {
        return;
    };
    if !session.sampling.load(std::sync::atomic::Ordering::Acquire) {
        return;
    }
    let action = if chinese { "tick_zh" } else { "tick" };
    if let Err("UNAVAILABLE") = exchange(
        session,
        WorkspaceRequest::Activity(json!({"action":action})),
        background,
    )
    .await
    {
        companion::check_in(None, false, 0);
        crate::diagnostics::host("activity.sample", "UNAVAILABLE");
    }
}

pub(crate) async fn tasks(call: WorkspaceRequest) -> Result<Value> {
    let session = SESSION.read().await.clone().ok_or("UNAUTHENTICATED")?;
    exchange(session, call, false).await
}

// Claim and select the original session together. A new login cannot inherit a pending click.
pub(crate) async fn answer(number: u64, action: &'static str) -> Result<()> {
    let (session, id) = {
        let guard = SESSION.read().await;
        let session = guard.as_ref().ok_or("STALE")?.clone();
        (session, companion::claim(number, action).ok_or("STALE")?)
    };
    let request = json!({"action":action,"id":id});
    let call = if matches!(action, "correct" | "dismiss") {
        WorkspaceRequest::Focus(request)
    } else {
        WorkspaceRequest::Reminder(request)
    };
    exchange(session, call, false).await.map(|_| ())
}

async fn exchange(
    session: Arc<Session>,
    call: WorkspaceRequest,
    background: bool,
) -> Result<Value> {
    // The first list request can invalidate the login cookie. Serialize each
    // exchange, including cookie rotation, without blocking a different login.
    let generation = companion::generation();
    let mut cookie = session.cookie.lock().await;
    if !SESSION
        .read()
        .await
        .as_ref()
        .is_some_and(|active| Arc::ptr_eq(active, &session))
    {
        return Err("UNAUTHENTICATED");
    }
    if let WorkspaceRequest::Focus(ref args) = call {
        if args["action"] == "poll" && !session.sampling.load(std::sync::atomic::Ordering::Acquire)
        {
            return Ok(json!({"apps":[],"trigger":null,"ready":false,"linkedMs":0,"card":null}));
        }
        if !matches!(session.api, LocalApi::Desktop) {
            return Err("UNAVAILABLE");
        }
    }
    if let WorkspaceRequest::Activity(ref args) = call {
        if !matches!(session.api, LocalApi::Desktop) {
            return Err("UNAVAILABLE");
        }
        if matches!(args["action"].as_str(), Some("pause" | "clear" | "revoke")) {
            session
                .sampling
                .store(false, std::sync::atomic::Ordering::Release);
        }
    }
    let activity = matches!(call, WorkspaceRequest::Activity(_));
    let (result, delivery) = match session.send(&mut cookie, &call).await {
        Ok((data, hint)) => (Ok(data), hint),
        Err(code) => (Err(code), None),
    };
    if activity {
        if let Ok(view) = &result {
            session.sampling.store(
                view["running"] == true,
                std::sync::atomic::Ordering::Release,
            );
        }
    }
    let mut current = SESSION.write().await;
    let data = session.finish(&mut current, result)?;
    match &call {
        WorkspaceRequest::Activity(args)
            if matches!(args["action"].as_str(), Some("tick" | "tick_zh")) =>
        {
            companion::check_in(delivery.as_deref(), background, generation);
        }
        WorkspaceRequest::Activity(args) if args["action"] != "view" => {
            companion::check_in(None, false, generation)
        }
        WorkspaceRequest::Focus(args) if args["action"] != "get" => {
            companion::check_in(None, false, generation)
        }
        WorkspaceRequest::Reminder(args) => {
            let action = args["action"].as_str().unwrap_or_default();
            companion::route(
                &data,
                delivery.as_deref(),
                matches!(action, "tray_en" | "tray_zh"),
                generation,
            );
            if action == "smaller" {
                companion::send("focus");
            }
        }
        WorkspaceRequest::Transition(_, _) => {
            companion::send("withdraw");
            companion::send(if data["state"] == "active" {
                "focus"
            } else {
                "idle"
            });
        }
        WorkspaceRequest::Plan(plan::PlanRequest::Confirm(_)) => {
            companion::send("withdraw");
        }
        WorkspaceRequest::List(None) => {
            let active = data["items"]
                .as_array()
                .is_some_and(|items| items.iter().any(|item| item["state"] == "active"));
            companion::send(if active { "focus" } else { "idle" });
        }
        _ => {}
    }
    Ok(data)
}

impl Session {
    /// Only the originating login can consume a reply or expire its own credentials.
    fn finish(
        self: &Arc<Self>,
        current: &mut Option<Arc<Self>>,
        result: Result<Value>,
    ) -> Result<Value> {
        if !current.as_ref().is_some_and(|s| Arc::ptr_eq(s, self)) {
            return Err("UNAUTHENTICATED");
        }
        // Restores require a new login. The hidden tray must not poll with the old session.
        if matches!(result, Err("UNAUTHENTICATED") | Err("FORBIDDEN"))
            || result
                .as_ref()
                .is_ok_and(|data| data["status"] == "restored")
        {
            *current = None;
            companion::send("logout");
        }
        result
    }

    async fn send(
        &self,
        cookie: &mut SessionCookie,
        call: &WorkspaceRequest,
    ) -> Result<(Value, Option<String>)> {
        let response = cookie.send(call.request(&self.client, self.api)).await?;
        status(response.status())?;
        let limit = if matches!(
            call,
            WorkspaceRequest::Focus(_)
                | WorkspaceRequest::Draft(_)
                | WorkspaceRequest::Preview(_)
                | WorkspaceRequest::Goal(_)
                | WorkspaceRequest::List(_)
                | WorkspaceRequest::Plan(_)
                | WorkspaceRequest::Activity(_)
        ) {
            128 * 1024
        } else {
            4096
        };
        let hint = response
            .headers()
            .get("x-lifepilot-notice")
            .and_then(|v| v.to_str().ok())
            .map(str::to_owned);
        call.response(read_json(response, limit).await?)
            .map(|data| (data, hint))
            .ok_or("UNAVAILABLE")
    }
}

#[cfg(test)]
mod tests {
    use serde_json::{json, Value};

    #[test]
    fn late_replies_cannot_replace_or_clear_a_new_login() -> super::Result<()> {
        use super::{Arc, Client, Session};
        let session = || -> super::Result<Arc<Session>> {
            let mut headers = reqwest::header::HeaderMap::new();
            headers.insert(
                reqwest::header::SET_COOKIE,
                reqwest::header::HeaderValue::from_static("JSESSIONID=fixture"),
            );
            Ok(Arc::new(Session {
                api: super::LocalApi::Compose,
                sampling: false.into(),
                client: Client::new(),
                cookie: super::Mutex::new(super::SessionCookie::login(&headers)?),
            }))
        };
        let old = session()?;
        let fresh = session()?;
        let mut active = Some(fresh.clone());
        assert_eq!(
            old.finish(&mut active, Ok(json!({"items":[]}))),
            Err("UNAUTHENTICATED")
        );
        assert_eq!(
            old.finish(&mut active, Err("FORBIDDEN")),
            Err("UNAUTHENTICATED")
        );
        assert!(active
            .as_ref()
            .is_some_and(|current| Arc::ptr_eq(current, &fresh)));
        assert_eq!(
            fresh.finish(&mut active, Err("UNAUTHENTICATED")),
            Err("UNAUTHENTICATED")
        );
        assert!(active.is_none());
        Ok(())
    }

    #[test]
    fn tasks_require_login_and_map_session_expiry_to_a_safe_code() {
        assert_eq!(
            tauri::async_runtime::block_on(super::tasks(super::WorkspaceRequest::List(None))),
            Err("UNAUTHENTICATED")
        );
        for (code, error) in [
            (reqwest::StatusCode::UNAUTHORIZED, "UNAUTHENTICATED"),
            (reqwest::StatusCode::FORBIDDEN, "FORBIDDEN"),
            (reqwest::StatusCode::NOT_FOUND, "NOT_FOUND"),
            (reqwest::StatusCode::CONFLICT, "CONFLICT"),
            (reqwest::StatusCode::FOUND, "UNAVAILABLE"),
        ] {
            assert_eq!(super::status(code), Err(error));
        }
    }
    #[test]
    fn java_problem_projects_only_code_and_trace() -> Result<(), Box<dyn std::error::Error>> {
        let wire: Value =
            serde_json::from_str(include_str!("../../../../contracts/v1/transport.json"))?;
        let samples: Value =
            serde_json::from_str(include_str!("../../../../contracts/v1/examples.json"))?;
        let problem = &samples["javaProblem"];
        let status = problem["status"]
            .as_u64()
            .ok_or("missing status")?
            .to_string();
        assert_eq!(problem["code"], wire["java"]["errors"][status]);
        let projected = json!({
            "version": wire["version"],
            "requestId": samples["request"]["requestId"],
            "ok": false,
            "error": {"code": problem["code"], "traceId": problem["traceId"]},
        });
        assert_eq!(projected, samples["failure"]);
        assert_eq!(
            samples["scalars"]["id"]
                .as_str()
                .ok_or("missing id")?
                .parse::<i64>()?,
            i64::MAX
        );
        Ok(())
    }
}
