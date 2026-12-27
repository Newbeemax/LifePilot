use reqwest::{header, redirect::Policy, Client, StatusCode};
use serde_json::{json, Value};
use std::{sync::Mutex, time::Duration};

// Never put the session cookie into the IPC response, browser storage or logs.
static SESSION: Mutex<Option<header::HeaderValue>> = Mutex::new(None);

pub(crate) async fn login(credentials: Value) -> Result<Value, &'static str> {
    let bearer = tauri::async_runtime::spawn_blocking(super::platform::desktop_token)
        .await
        .map_err(|_| "DEVICE_UNAVAILABLE")??;
    let client = Client::builder()
        .no_proxy()
        .redirect(Policy::none())
        .timeout(Duration::from_secs(10))
        .build()
        .map_err(|_| "UNAVAILABLE")?;
    let mut request = client
        .post("http://127.0.0.1:18080/api/v1/sessions")
        .bearer_auth(bearer)
        .header(header::CONTENT_TYPE, "application/json")
        .body(credentials.to_string());
    if let Some(cookie) = SESSION.lock().map_err(|_| "UNAVAILABLE")?.take() {
        request = request.header(header::COOKIE, cookie);
    }
    let mut response = request.send().await.map_err(|_| "UNAVAILABLE")?;
    match response.status() {
        StatusCode::OK => (),
        StatusCode::UNAUTHORIZED if response.headers().contains_key(header::WWW_AUTHENTICATE) => {
            return Err("DEVICE_UNAVAILABLE")
        }
        StatusCode::UNAUTHORIZED => return Err("UNAUTHENTICATED"),
        StatusCode::FORBIDDEN => return Err("FORBIDDEN"),
        StatusCode::UNPROCESSABLE_ENTITY | StatusCode::BAD_REQUEST => return Err("INVALID_INPUT"),
        _ => return Err("UNAVAILABLE"),
    }
    let cookie = response
        .headers()
        .get(header::SET_COOKIE)
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.split(';').next())
        .filter(|v| v.starts_with("JSESSIONID=") && v.len() > 11)
        .ok_or("UNAVAILABLE")?;
    let mut cookie = header::HeaderValue::from_str(cookie).map_err(|_| "UNAVAILABLE")?;
    cookie.set_sensitive(true);
    let mut body = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(|_| "UNAVAILABLE")? {
        if body.len() + chunk.len() > 2048 {
            return Err("UNAVAILABLE");
        }
        body.extend_from_slice(&chunk);
    }
    let data: Value = serde_json::from_slice(&body).map_err(|_| "UNAVAILABLE")?;
    let name = data["username"].as_str().ok_or("UNAVAILABLE")?;
    let zone = data["zone"].as_str().ok_or("UNAVAILABLE")?;
    if data["username"] != credentials["username"] || zone.is_empty() {
        return Err("UNAVAILABLE");
    }
    *SESSION.lock().map_err(|_| "UNAVAILABLE")? = Some(cookie);
    Ok(json!({"username":name,"zone":zone}))
}

#[cfg(test)]
mod tests {
    use serde_json::{json, Value};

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
