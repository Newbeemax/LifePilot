//! Strict desktop-only preview operations. Saves have no editable payload.
use super::{
    draft::{key, note, title},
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
            .is_some_and(|s| s.len() <= 14 && s.iter().all(step))
        && v["hours"].as_array().is_some_and(|s| {
            s.len() <= 28
                && s.iter()
                    .all(|h| hour(h) && h.as_object().is_some_and(|o| o.len() == 3))
        })
}
// Existing task references are accepted only for a read-only, server-validated preview.
fn arrangement(value: &Value) -> bool {
    value.as_object().is_some_and(|o| o.len() == 2)
        && value["picks"].as_array().is_some_and(|a| {
            (1..=14).contains(&a.len())
                && a.iter().all(|p| {
                    p.as_object().is_some_and(|o| o.len() == 3)
                        && id(&p["id"]).is_some()
                        && p["minutes"]
                            .as_u64()
                            .is_some_and(|m| (1..1440).contains(&m))
                        && p["repeat"].as_u64().is_some_and(|n| (1..=14).contains(&n))
                })
        })
        && value["hours"].as_array().is_some_and(|a| {
            (1..=28).contains(&a.len())
                && a.iter()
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
        "start" | "manual" if n == 4 && optional_id(&body["goalId"]) && note(&body["text"]) => {}
        "start"
            if n == 5
                && optional_id(&body["goalId"])
                && note(&body["text"])
                && body["model"].as_str().is_some_and(model) => {}
        "gptPreference" if n == 2 || (n == 3 && body["model"].as_str().is_some_and(preference)) => {
        }
        "gptLogin" | "gptStatus" | "gptRefresh" | "gptDisconnect" | "gptAbort" if n == 2 => {}
        "poll" | "cancel" if n == 2 => {}
        "choose" if n == 4 && token && body["index"].as_u64()? < 2 => {}
        "review" if n == 4 && token && draft(&body["draft"]) => {}
        "arrange" if n == 3 && arrangement(&body["arrangement"]) => {}
        "save" | "schedule" if n == 3 && token => {}
        "day" if n == 4 && token && shape(&body["day"], b"####-##-##") => {}
        _ => return None,
    }
    Some(body.clone())
}
fn preference(s: &str) -> bool {
    model(s)
        || matches!(
            s,
            "local" | "Auto" | "Fast" | "Standard" | "Deep" | "Expert"
        )
}
fn model(name: &str) -> bool {
    name.starts_with("gpt-")
        && (5..=94).contains(&name.len())
        && name
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b"._-".contains(&b))
}
pub(super) fn response(v: Value) -> Option<Value> {
    let status = v["status"].as_str()?;
    if status == "preference" {
        return (v.as_object()?.len() == 2 && preference(v["value"].as_str()?)).then_some(v);
    }
    if matches!(status, "connecting" | "connection") {
        return (v.as_object()?.len() == 5
            && v["connected"].is_boolean()
            && v["tokens"].is_u64()
            && v["issue"].is_string()
            && v["models"].as_array().is_some_and(|a| {
                a.len() <= 64
                    && a.iter().all(|m| {
                        m.as_object().is_some_and(|o| o.len() == 2)
                            && m["slug"].as_str().is_some_and(model)
                            && title(&m["label"])
                    })
            }))
        .then_some(v);
    }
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
        || steps.len() > 14
        || slots.len() > 14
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
        "gptError" | "manual" | "choices" | "route" | "reviewed" | "saved" if key(&v["token"]) => {
            Some(v)
        }
        "catalog" | "cancelled" | "expired" | "pending" if v["token"] == "" => Some(v),
        _ => None,
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;
    #[test]
    fn membership_commands_never_accept_or_return_credentials() {
        let id = "250ac651-904d-438b-b783-7dbc00720b52";
        assert!(parse(&json!({"id":id,"action":"gptLogin"})).is_some());
        assert!(
            parse(&json!({"id":id,"action":"gptLogin","redirect_uri":"https://example.org"}))
                .is_none()
        );
        assert!(parse(
            &json!({"id":id,"action":"start","text":"Learn Java","goalId":"","model":"gpt-6-luna"})
        )
        .is_some());
        assert!(parse(
            &json!({"id":id,"action":"start","text":"Learn Java","goalId":"","model":"other"})
        )
        .is_none());
        let mut state = json!({"status":"connection","issue":"","models":[{"slug":"gpt-6-luna","label":"Luna"}],"connected":true,"tokens":0});
        assert!(response(state.clone()).is_some());
        state["access_token"] = json!("never");
        assert!(response(state).is_none());
    }
    #[test]
    fn schedule_accepts_only_an_offer_token() {
        let key = "250ac651-904d-438b-b783-7dbc00720b52";
        assert!(parse(&json!({"id":key,"token":key,"action":"schedule"})).is_some());
        assert!(parse(&json!({"id":key,"token":key,"action":"schedule","taskId":"1"})).is_none());
        let mut preview = json!({"id":key,"action":"arrange","arrangement":{"picks":[{"id":"3","repeat":7,"minutes":30}],"hours":[{"day":"2027-01-04","start":"18:00","end":"19:00"}]}});
        assert!(parse(&preview).is_some());
        preview["arrangement"]["picks"][0]["repeat"] = json!(15);
        assert!(parse(&preview).is_none());
        let mut cmd = json!({"id":key,"token":key,"action":"day","day":"2027-01-01"});
        assert!(parse(&cmd).is_some());
        cmd["taskId"] = json!("99");
        assert!(parse(&cmd).is_none());
        assert!(parse(&json!({"id":key,"token":key,"action":"save","draft":{}})).is_none());
        assert!(parse(&json!({"id":key,"action":"manual","text":"x","goalId":"-1"})).is_none());
    }
}
