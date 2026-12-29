//! App preferences accept executable names only. Feedback never changes a task.
use super::{activity::executable, task::id};
use serde_json::{json, Value};

pub(super) fn parse(args: &Value) -> Option<Value> {
    let n = args.as_object()?.len();
    match args["action"].as_str()? {
        "poll" if n == 1 => {}
        "get" | "off" | "correct" | "dismiss" if n == 2 => {
            id(&args["id"])?;
        }
        "link" | "unlink" | "watch" if n == 3 && executable(&args["app"]) => {
            id(&args["id"])?;
        }
        _ => return None,
    }
    Some(args.clone())
}
pub(super) fn response(data: Value) -> Option<Value> {
    let apps = data["apps"].as_array()?;
    if apps.len() > 20
        || !apps.iter().all(executable)
        || !(data["trigger"].is_null() || executable(&data["trigger"]))
    {
        return None;
    }
    let item = &data["card"];
    let card = if item.is_null() {
        Value::Null
    } else {
        id(&item["id"])?;
        let title = item["title"].as_str()?;
        if title.encode_utf16().count() > 255 {
            return None;
        }
        json!({"id":item["id"],"title":title})
    };
    Some(
        json!({"apps":apps,"trigger":data["trigger"],"ready":data["ready"].as_bool()?,"linkedMs":data["linkedMs"].as_u64()?,"card":card}),
    )
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn accepts_only_task_preferences_and_feedback() {
        assert!(parse(&json!({"action":"link","app":"Notes.exe","id":"2"})).is_some());
        for bad in [
            json!({"action":"watch","app":"C:\\a.exe","id":"1"}),
            json!({"action":"link","app":"a.exe"}),
            json!({"action":"correct","id":"2","state":"completed"}),
            json!({"action":"poll","app":"a.exe"}),
        ] {
            assert!(parse(&bad).is_none());
        }
        assert!(response(
            json!({"apps":["c:/private/app.exe"],"trigger":null,"ready":false,"linkedMs":0})
        )
        .is_none());
    }
}
