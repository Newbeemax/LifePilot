//! Strict desktop-only preview operations. Saves have no editable payload.
use super::{
    draft::{key, title},
    plan::shape,
    task::id,
};
use serde_json::Value;

fn optional_id(v: &Value) -> bool {
    v == "" || id(v).is_some()
}
fn step(v: &Value) -> bool {
    v.as_object().is_some_and(|o| o.len() == 3)
        && title(&v["title"])
        && (v["evidence"] == "" || title(&v["evidence"]))
        && v["minutes"]
            .as_u64()
            .is_some_and(|m| (1..1440).contains(&m))
}
fn hour(v: &Value) -> bool {
    shape(&v["day"], b"####-##-##") && shape(&v["start"], b"##:##") && shape(&v["end"], b"##:##")
}
fn draft(v: &Value) -> bool {
    v.as_object().is_some_and(|o| o.len() == 5)
        && matches!(v["mode"].as_str(), Some("trial" | "goal" | "actions"))
        && (v["title"] == "" || title(&v["title"]))
        && (v["stage"] == "" || title(&v["stage"]))
        && v["steps"]
            .as_array()
            .is_some_and(|s| s.len() <= 8 && s.iter().all(step))
        && v["hours"].as_array().is_some_and(|s| {
            s.len() <= 14
                && s.iter()
                    .all(|h| hour(h) && h.as_object().is_some_and(|o| o.len() == 3))
        })
}
pub(super) fn parse(body: &Value) -> Option<Value> {
    let n = body.as_object()?.len();
    if !key(&body["id"]) {
        return None;
    }
    let token = key(&body["token"]);
    match body["action"].as_str()? {
        "catalog" if n == 3 && optional_id(&body["cursor"]) => {}
        "start" | "manual" if n == 4 && optional_id(&body["goalId"]) => {
            let s = body["text"].as_str()?;
            if s.trim().is_empty() || s.encode_utf16().count() > 1000 {
                return None;
            }
        }
        "poll" | "cancel" if n == 2 => {}
        "choose" if n == 4 && token && body["index"].as_u64()? < 2 => {}
        "review" if n == 4 && token && draft(&body["draft"]) => {}
        "save" if n == 3 && token => {}
        "day" if n == 4 && token && shape(&body["day"], b"####-##-##") => {}
        _ => return None,
    }
    Some(body.clone())
}
pub(super) fn response(v: Value) -> Option<Value> {
    let status = v["status"].as_str()?;
    let choices = v["choices"].as_array()?;
    let steps = v["steps"].as_array()?;
    let stages = v["stages"].as_array()?;
    let slots = v["slots"].as_array()?;
    let catalog = v["catalog"].as_array()?;
    if v.as_object()?.len() != 12
        || !optional_id(&v["cursor"])
        || !v["intent"].is_string()
        || !v["source"].is_string()
        || !v["gap"].is_u64()
        || choices.len() > 2
        || steps.len() > 8
        || slots.len() > 8
        || stages.len() > 4
        || catalog.len() > 20
        || !steps.iter().all(step)
        || !stages.iter().all(title)
        || !v["confirmed"]
            .as_array()?
            .iter()
            .all(|d| shape(d, b"####-##-##"))
        || !choices.iter().all(|c| {
            ["name", "why", "trial", "next", "evidence"]
                .iter()
                .all(|k| title(&c[*k]))
                && c["minutes"].as_u64().is_some_and(|m| (1..=30).contains(&m))
        })
        || !slots
            .iter()
            .all(|s| hour(s) && s["index"].as_u64().is_some_and(|i| i < steps.len() as u64))
        || !catalog.iter().all(|g| {
            id(&g["id"]).is_some()
                && title(&g["title"])
                && optional_id(&g["stageId"])
                && g["stage"].is_string()
                && g["actions"].is_u64()
        })
    {
        return None;
    }
    match status {
        "manual" | "choices" | "route" | "reviewed" | "saved" if key(&v["token"]) => Some(v),
        "catalog" | "cancelled" | "expired" | "pending" if v["token"] == "" => Some(v),
        _ => None,
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;
    #[test]
    fn only_the_server_can_choose_task_ids() {
        let key = "250ac651-904d-438b-b783-7dbc00720b52";
        let mut cmd = json!({"id":key,"token":key,"action":"day","day":"2027-01-01"});
        assert!(parse(&cmd).is_some());
        cmd["taskId"] = json!("99");
        assert!(parse(&cmd).is_none());
        assert!(parse(&json!({"id":key,"token":key,"action":"save","draft":{}})).is_none());
        assert!(parse(&json!({"id":key,"action":"manual","text":"x","goalId":"-1"})).is_none());
    }
}
