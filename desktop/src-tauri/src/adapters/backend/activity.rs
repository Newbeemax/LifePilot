//! Only the native timer can request a live observation. The WebView controls privacy.
use serde_json::{json, Value};

pub(super) fn executable(value: &Value) -> bool {
    value.as_str().is_some_and(|s| {
        s.len() > 4
            && s.len() <= 255
            && s.to_ascii_lowercase().ends_with(".exe")
            && !s.contains(['/', '\\', ':', '*', '?', '"', '<', '>', '|'])
            && !s.chars().any(char::is_control)
    })
}

fn date(value: &Value) -> bool {
    value.as_str().is_some_and(|s| {
        s.len() == 10
            && s.bytes().enumerate().all(|(i, b)| {
                if i == 4 || i == 7 {
                    b == b'-'
                } else {
                    b.is_ascii_digit()
                }
            })
    })
}

pub(super) fn parse(args: &Value) -> Option<Value> {
    let size = args.as_object()?.len();
    match args["action"].as_str()? {
        "view" | "pause" | "revoke" | "clear" if size == 1 => {}
        "view" if size == 2 && date(&args["day"]) => {}
        "start"
            if size == 4
                && args["foreground"] == true
                && args["active"] == true
                && args["idle"].is_boolean() => {}
        "exclude" | "include" if size == 2 && executable(&args["app"]) => {}
        _ => return None,
    }
    Some(args.clone())
}

pub(super) fn response(data: Value) -> Option<Value> {
    let excluded = data["excluded"].as_array()?;
    let totals = data["totals"].as_array()?;
    if !date(&data["day"])
        || !excluded.iter().all(executable)
        || !totals.iter().all(|item| {
            item.as_object().is_some_and(|o| o.len() == 2)
                && executable(&item["app"])
                && item["ms"].is_u64()
        })
    {
        return None;
    }
    Some(
        json!({"running":data["running"].as_bool()?,"idle":data["idle"].as_bool()?,"day":data["day"],"excluded":excluded,"totals":totals}),
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn renderer_cannot_supply_observations_or_skip_consent() {
        for bad in [
            json!({"action":"tick"}),
            json!({"action":"start","idle":false}),
            json!({"action":"exclude","app":"C:\\app.exe"}),
            json!({"action":"view","ms":1}),
        ] {
            assert!(parse(&bad).is_none());
        }
        assert!(
            parse(&json!({"action":"start","foreground":true,"active":true,"idle":false}))
                .is_some()
        );
        assert!(parse(&json!({"action":"exclude","app":"Notes.EXE"})).is_some());
        assert!(response(json!({"running":false,"idle":false,"day":"2026-01-01","totals":[{"app":"a.exe","ms":123,"title":"private"}],"excluded":[]})).is_none());
    }
}
