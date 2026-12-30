//! Narrow preview and confirmation commands. Generated text never selects an operation.
use serde_json::Value;

pub(super) fn key(v: &Value) -> bool {
    v.as_str()
        .is_some_and(|id| id.len() == 36 && uuid::Uuid::try_parse(id).is_ok())
}
pub(super) fn title(v: &Value) -> bool {
    v.as_str().is_some_and(|s| {
        !s.trim().is_empty() && s.encode_utf16().count() <= 255 && !s.chars().any(char::is_control)
    })
}
pub(super) fn parse(body: &Value) -> Option<Value> {
    let n = body.as_object()?.len();
    let mode = matches!(body["mode"].as_str(), Some("extract" | "split"));
    match body["action"].as_str()? {
        "generate" if n == 4 && mode && key(&body["id"]) => {
            let s = body["text"].as_str()?;
            if s.trim().is_empty() || s.encode_utf16().count() > 1000 {
                return None;
            }
        }
        "poll" if n == 2 && key(&body["id"]) => {}
        "confirm" if n == 3 && mode => {
            let items = body["items"].as_array()?;
            if !(1..=8).contains(&items.len()) || (body["mode"] == "split" && items.len() < 2) {
                return None;
            }
            for row in items {
                let due = row.get("dueAt")?;
                if row.as_object()?.len() != 3
                    || !key(&row["requestKey"])
                    || !title(&row["title"])
                    || !(due.is_null() || super::task::utc(due))
                {
                    return None;
                }
            }
        }
        _ => return None,
    }
    Some(body.clone())
}

pub(super) fn response(data: Value) -> Option<Value> {
    if data.as_object()?.len() != 2 {
        return None;
    }
    let titles = data["titles"].as_array()?;
    match data["status"].as_str()? {
        "ready" if (1..=8).contains(&titles.len()) && titles.iter().all(title) => Some(data),
        "pending" | "busy" | "saved" | "unavailable" if titles.is_empty() => Some(data),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;
    #[test]
    fn draft_commands_cannot_supply_task_state_or_target() {
        let id = "c305d3de-2909-4636-97fb-8e13160a0193";
        let mut cmd = json!({"action":"generate","text":"Buy milk","mode":"extract","id":id});
        assert!(parse(&cmd).is_some());
        cmd["url"] = json!("other");
        assert!(parse(&cmd).is_none());
        let mut save = json!({"action":"confirm","mode":"extract","items":[{"title":"Milk","requestKey":id,"dueAt":null}]});
        assert!(parse(&save).is_some());
        save["items"][0]["state"] = json!("completed");
        assert!(parse(&save).is_none());
        assert!(response(json!({"status":"ready","titles":["Milk"],"command":"delete"})).is_none());
    }
}
