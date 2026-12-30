//! Only the server-issued offer token crosses the confirmation boundary.
use super::{
    draft::{key, title},
    plan::shape,
};
use serde_json::Value;

fn time(v: &Value) -> bool {
    shape(v, b"##:##")
}
fn hours(v: &Value) -> bool {
    v.as_array().is_some_and(|rows| {
        rows.len() <= 4
            && rows.iter().all(|h| {
                h.as_object().is_some_and(|o| o.len() == 2) && time(&h["start"]) && time(&h["end"])
            })
    })
}
fn edit(v: &Value) -> bool {
    v.as_object().is_some_and(|o| o.len() == 6)
        && v["id"]
            .as_str()
            .is_some_and(|s| matches!(s.as_bytes(), [b'p', b'1'..=b'8']))
        && title(&v["title"])
        && matches!(v["mode"].as_str(), Some("auto" | "manual" | "skip"))
        && v["minutes"].as_u64().is_some_and(|m| m < 1440)
        && ["start", "due"].iter().all(|k| v[*k] == "" || time(&v[*k]))
}
pub(super) fn parse(body: &Value) -> Option<Value> {
    let n = body.as_object()?.len();
    if !key(&body["id"]) {
        return None;
    }
    match body["action"].as_str()? {
        "generate" | "manual"
            if n == 6
                && hours(&body["hours"])
                && shape(&body["day"], b"####-##-##")
                && body["revision"].as_u64()? <= u32::MAX as u64 =>
        {
            let s = body["text"].as_str()?;
            if s.trim().is_empty() || s.encode_utf16().count() > 1000 {
                return None;
            }
        }
        "poll" | "cancel" if n == 2 => {}
        "confirm" if n == 3 && key(&body["token"]) => {}
        "replan"
            if n == 6
                && key(&body["token"])
                && hours(&body["hours"])
                && (body["goal"] == "" || title(&body["goal"])) =>
        {
            let rows = body["edits"].as_array()?;
            if !(1..=8).contains(&rows.len()) || !rows.iter().all(edit) {
                return None;
            }
        }
        _ => return None,
    }
    Some(body.clone())
}
fn row(v: &Value) -> bool {
    v.as_object().is_some_and(|o| o.len() == 15)
        && title(&v["title"])
        && shape(&v["day"], b"####-##-##")
        && v["optional"].is_boolean()
        && v["minutes"].as_u64().is_some_and(|m| m <= 1439)
        && v["order"].as_u64().is_some_and(|n| n <= 8)
        && [
            "id", "evidence", "status", "reason", "mode", "source", "due", "conflict",
        ]
        .iter()
        .all(|k| v[*k].is_string())
        && ["start", "end"].iter().all(|k| v[*k] == "" || time(&v[*k]))
}
pub(super) fn response(data: Value) -> Option<Value> {
    if data.as_object()?.len() != 9
        || !data["goal"].is_string()
        || !data["unassigned"].is_boolean()
        || !data["canSave"].is_boolean()
        || !data["shortfall"].is_i64()
        || !data["remaining"].is_i64()
    {
        return None;
    }
    let rows = data["rows"].as_array()?;
    let suggestions = data["suggestions"].as_array()?;
    if suggestions.len() > 8
        || !suggestions.iter().all(|s| {
            s.as_object().is_some_and(|o| o.len() == 3)
                && s["id"].is_string()
                && s["waiting"].is_string()
                && s["minutes"].is_u64()
        })
    {
        return None;
    }
    match data["status"].as_str()? {
        "ready" if key(&data["token"]) && (1..=8).contains(&rows.len()) && rows.iter().all(row) => {
            Some(data)
        }
        "pending" | "busy" | "unavailable" | "expired" | "cancelled" | "saved"
            if rows.is_empty() && data["token"] == "" =>
        {
            Some(data)
        }
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;
    #[test]
    fn confirm_cannot_supply_rows_or_time_slots() {
        let id = "c305d3de-2909-4636-97fb-8e13160a0193";
        let mut body = json!({"id":id,"action":"confirm","token":id});
        assert!(parse(&body).is_some());
        body["items"] = json!([]);
        assert!(parse(&body).is_none());
        let mut adjust = json!({"id":id,"action":"replan","token":id,"goal":"","hours":[],"edits":[
            {"id":"p1","title":"Check","mode":"manual","start":"10:00","due":"","minutes":15}]});
        assert!(parse(&adjust).is_some());
        adjust["edits"][0]["taskId"] = json!("55");
        assert!(parse(&adjust).is_none());
    }
}
