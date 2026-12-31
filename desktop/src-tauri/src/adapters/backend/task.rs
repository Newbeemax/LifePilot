//! The WebView can choose a task operation, never an origin, route or request headers.
use super::LocalApi;
use reqwest::{header, Client, RequestBuilder};
use serde_json::{json, Value};

pub(crate) enum WorkspaceRequest {
    Draft(Value),
    Preview(Value),
    Goal(Value),
    Focus(Value),
    Activity(Value),
    Reminder(Value),
    Transfer(String, String),
    Plan(super::plan::PlanRequest),
    List(Option<i64>),
    Create(Value),
    Update(i64, Value),
    Transition(i64, Value),
}

pub(super) fn id(value: &Value) -> Option<i64> {
    let text = value.as_str()?;
    if text.len() > 19 || text.starts_with('0') || !text.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    text.parse().ok()
}

fn state(value: &Value) -> bool {
    matches!(
        value.as_str(),
        Some("pending" | "active" | "paused" | "partial" | "completed" | "cancelled")
    )
}

fn priority(value: &Value) -> bool {
    matches!(value.as_u64(), Some(1..=3))
}

// Check the wire shape here. The service validates calendar dates and transition rules.
pub(super) fn utc(value: &Value) -> bool {
    let Some(s) = value.as_str() else {
        return false;
    };
    let bytes = s.as_bytes();
    matches!(bytes.len(), 20 | 22..=24)
        && bytes.last() == Some(&b'Z')
        && bytes[..bytes.len() - 1]
            .iter()
            .enumerate()
            .all(|(i, b)| match i {
                4 | 7 => *b == b'-',
                10 => *b == b'T',
                13 | 16 => *b == b':',
                19 => *b == b'.',
                _ => b.is_ascii_digit(),
            })
}

fn fields(value: &Value) -> bool {
    value["title"]
        .as_str()
        .is_some_and(|s| s.len() <= 1020 && !s.trim().is_empty() && s.encode_utf16().count() <= 255)
        && value
            .get("priority")
            .is_some_and(|v| v.is_null() || priority(v))
        && value.get("dueAt").is_some_and(|v| v.is_null() || utc(v))
}

fn task(value: &Value) -> bool {
    value.as_object().is_some_and(|o| o.len() == 7)
        && value.get("parentId").is_some_and(|parent| {
            parent.is_null() || (id(parent).is_some() && parent != &value["id"])
        })
        && id(&value["id"]).is_some()
        && state(&value["state"])
        && priority(&value["suggested"])
        && fields(value)
}

impl WorkspaceRequest {
    pub(crate) fn parse(command: &str, args: &Value) -> Option<Self> {
        let object = args.as_object()?;
        let count = object.len();
        match command {
            "goal_preview" => super::goals::parse(args).map(Self::Goal),
            "plan_preview" => super::preview::parse(args).map(Self::Preview),
            "draft" => super::draft::parse(args).map(Self::Draft),
            "focus" => super::focus::parse(args).map(Self::Focus),
            "activity" => super::activity::parse(args).map(Self::Activity),
            "reminder" => {
                match args["action"].as_str()? {
                    "poll" | "mute" | "unmute" | "disable" | "enable" if count == 1 => {}
                    "later" | "smaller" | "reject" | "edit" | "dismiss" if count == 2 => {
                        id(&args["id"])?;
                    }
                    _ => return None,
                }
                Some(Self::Reminder(args.clone()))
            }
            "transfer" if count == 2 => {
                let mode = args["mode"].as_str()?;
                let locale = args["locale"].as_str()?;
                (matches!(mode, "export" | "restore") && matches!(locale, "en-AU" | "zh-CN"))
                    .then(|| Self::Transfer(mode.to_owned(), locale.to_owned()))
            }
            "load_plan" | "confirm_plan" => {
                super::plan::PlanRequest::parse(command, args).map(Self::Plan)
            }
            "list_tasks" if count == 0 => Some(Self::List(None)),
            "list_tasks" if count == 1 => Some(Self::List(Some(id(&args["before"])?))),
            "create_task" if count == 4 && fields(args) => {
                let key = args["requestKey"].as_str()?;
                (key.len() == 36 && uuid::Uuid::try_parse(key).is_ok())
                    .then(|| Self::Create(args.clone()))
            }
            "update_task" if count == 5 && fields(args) && state(&args["expectedState"]) => {
                let task_id = id(&args["id"])?;
                let mut body = object.clone();
                body.remove("id");
                Some(Self::Update(task_id, Value::Object(body)))
            }
            "transition_task" if state(&args["state"]) && state(&args["expectedState"]) => {
                let task_id = id(&args["id"])?;
                let note = args.get("note");
                if count != 3 + usize::from(note.is_some())
                    || !note.is_none_or(|v| {
                        v.is_null()
                            || v.as_str().is_some_and(|n| {
                                n.len() <= 8000 && n.encode_utf16().count() <= 2000
                            })
                    })
                {
                    return None;
                }
                let mut body = object.clone();
                body.remove("id");
                Some(Self::Transition(task_id, Value::Object(body)))
            }
            _ => None,
        }
    }

    pub(super) fn request(&self, client: &Client, api: LocalApi) -> RequestBuilder {
        let tasks = api.tasks();
        let (builder, body) = match self {
            Self::Goal(body) => (client.post(api.goal_previews()), body),
            Self::Preview(body) => (client.post(api.plan_previews()), body),
            Self::Draft(body) => (client.post(api.drafts()), body),
            Self::Focus(body) => (client.post(api.focus()), body),
            Self::Activity(body) => (client.post(api.activity()), body),
            Self::Reminder(body) => (client.post(api.reminders()), body),
            // A local file picker and explicit restore confirmation take longer than ordinary requests.
            Self::Transfer(mode, locale) => {
                return client
                    .post(format!("{}/{mode}/{locale}", api.transfer()))
                    .timeout(std::time::Duration::from_secs(720));
            }
            Self::Plan(plan) => return plan.request(client, api),
            Self::List(None) => return client.get(tasks),
            Self::List(Some(before)) => return client.get(format!("{tasks}?before={before}")),
            Self::Create(body) => (client.post(tasks), body),
            Self::Update(id, body) => (client.put(format!("{tasks}/{id}")), body),
            Self::Transition(id, body) => (client.patch(format!("{tasks}/{id}/state")), body),
        };
        builder
            .header(header::CONTENT_TYPE, "application/json")
            .body(body.to_string())
    }

    pub(super) fn response(&self, data: Value) -> Option<Value> {
        match self {
            Self::Goal(_) => super::goals::response(data),
            Self::Preview(_) => super::preview::response(data),
            Self::Draft(_) => super::draft::response(data),
            Self::Focus(_) => super::focus::response(data),
            Self::Activity(_) => super::activity::response(data),
            Self::Reminder(_) => {
                let muted = data["muted"].as_bool()?;
                let suggestions = data["suggestions"].as_bool()?;
                let item = &data["card"];
                let card = if item.is_null() {
                    Value::Null
                } else {
                    let title = item["title"].as_str()?;
                    let day = item["day"].as_str()?;
                    id(&item["taskId"])?;
                    id(&item["id"])?;
                    if day.len() != 10 || title.encode_utf16().count() > 255 {
                        return None;
                    }
                    json!({"id":item["id"],"taskId":item["taskId"],"title":title,"day":day,"suggested":item["suggested"].as_bool()?})
                };
                Some(json!({"muted":muted,"suggestions":suggestions,"card":card}))
            }
            Self::Transfer(mode, _) => {
                let status = data["status"].as_str()?;
                (matches!(status, "cancelled" | "conflict" | "unavailable")
                    || (mode == "export" && matches!(status, "saved" | "write_failed" | "exists"))
                    || (mode == "restore" && matches!(status, "restored" | "restore_failed")))
                .then(|| json!({"status": status}))
            }
            Self::Plan(plan) => plan.response(data),
            Self::List(_) => {
                let items = data["items"].as_array()?;
                let more = data["hasMore"].as_bool()?;
                let next = data.get("nextCursor")?;
                if items.len() > 50 || !items.iter().all(task) {
                    return None;
                }
                if more {
                    if id(next)? != id(&items.last()?["id"])? {
                        return None;
                    }
                } else if !next.is_null() {
                    return None;
                }
                Some(json!({"items":items,"nextCursor":next,"hasMore":more}))
            }
            Self::Create(_) => task(&data).then_some(data),
            Self::Update(target, _) | Self::Transition(target, _) => {
                (task(&data) && id(&data["id"])? == *target).then_some(data)
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn transfer_never_takes_paths_or_credentials() -> Result<(), Box<dyn std::error::Error>> {
        let args = json!({"mode":"restore","locale":"zh-CN"});
        let req = WorkspaceRequest::parse("transfer", &args).ok_or("transfer")?;
        assert_eq!(
            req.request(&Client::new(), LocalApi::Desktop)
                .build()?
                .url()
                .as_str(),
            "http://127.0.0.1:18081/api/v1/transfer/restore/zh-CN"
        );
        assert!(req.response(json!({"status":"saved"})).is_none());
        for key in ["path", "password", "subject"] {
            let mut extra = args.clone();
            extra[key] = json!("unexpected");
            assert!(WorkspaceRequest::parse("transfer", &extra).is_none());
        }
        Ok(())
    }

    #[test]
    fn only_the_host_can_request_a_background_notice() {
        for args in [
            json!({"action":"tray_en"}),
            json!({"action":"later"}),
            json!({"action":"edit","id":"0"}),
            json!({"action":"poll","id":"1"}),
        ] {
            assert!(WorkspaceRequest::parse("reminder", &args).is_none());
        }
        assert!(
            WorkspaceRequest::parse("reminder", &json!({"action":"later","id":"42"})).is_some()
        );
    }
    const KEY: &str = "c305d3de-2909-4636-97fb-8e13160a0193";
    const LAST: &str = "9223372036854775807";

    #[test]
    fn request_targets_are_fixed_and_ids_stay_out_of_the_body(
    ) -> Result<(), Box<dyn std::error::Error>> {
        let wire: Value =
            serde_json::from_str(include_str!("../../../../../contracts/v1/transport.json"))?;
        assert_eq!(
            LocalApi::Compose.tasks(),
            format!(
                "{}{}tasks",
                wire["java"]["origin"].as_str().ok_or("origin")?,
                wire["java"]["prefix"].as_str().ok_or("prefix")?
            )
        );
        let client = Client::new();
        for (command, args, verb, suffix) in [
            ("list_tasks", json!({}), "GET", String::new()),
            (
                "list_tasks",
                json!({"before":LAST}),
                "GET",
                format!("?before={LAST}"),
            ),
            (
                "create_task",
                json!({"requestKey":KEY,"title":"demo","priority":null,"dueAt":null}),
                "POST",
                String::new(),
            ),
            (
                "update_task",
                json!({"id":LAST,"expectedState":"pending","title":"demo","priority":3,"dueAt":"2026-01-02T00:03:04.567Z"}),
                "PUT",
                format!("/{LAST}"),
            ),
            (
                "transition_task",
                json!({"id":LAST,"expectedState":"active","state":"completed","note":null}),
                "PATCH",
                format!("/{LAST}/state"),
            ),
        ] {
            let req = WorkspaceRequest::parse(command, &args)
                .ok_or("invalid request")?
                .request(&client, LocalApi::Compose)
                .build()?;
            assert_eq!(req.method().as_str(), verb);
            assert_eq!(
                req.url().as_str(),
                format!("{}{suffix}", LocalApi::Compose.tasks())
            );
            if let Some(body) = req.body() {
                let actual: Value = serde_json::from_slice(body.as_bytes().ok_or("body")?)?;
                let mut expected = args;
                expected.as_object_mut().ok_or("fields")?.remove("id");
                assert_eq!(actual, expected);
            }
        }
        Ok(())
    }

    #[test]
    fn invalid_parameters_cannot_override_identity_or_route() {
        for before in [
            "0",
            "-1",
            "+1",
            "01",
            "9223372036854775808",
            "1?subject=2",
            "1/../sessions",
        ] {
            assert!(WorkspaceRequest::parse("list_tasks", &json!({"before":before})).is_none());
        }
        for args in [
            json!({"id":"1","expectedState":"active","state":"paused","token":"test"}),
            json!({"id":"1","expectedState":"active","state":"paused","note":"x".repeat(2001)}),
            json!({"id":"1","state":"paused","expectedState":"wat"}),
            json!({"id":1,"state":"paused","expectedState":"active"}),
        ] {
            assert!(WorkspaceRequest::parse("transition_task", &args).is_none());
        }
        let sample = json!({"title":"demo","priority":2,"dueAt":null,"requestKey":KEY});
        for (name, value) in [
            ("title", json!(" ")),
            ("title", json!("x".repeat(256))),
            ("dueAt", json!("local")),
            ("priority", json!(0)),
            ("requestKey", json!("bad")),
            ("subject", json!("other")),
        ] {
            let mut args = sample.clone();
            args[name] = value;
            assert!(WorkspaceRequest::parse("create_task", &args).is_none());
        }
    }

    #[test]
    fn parent_is_read_only_and_cannot_reference_self() {
        let mut item = json!({"id":LAST,"parentId":"1","title":"demo","state":"pending","dueAt":null,"priority":null,"suggested":2});
        assert!(task(&item));
        for bad in [json!(LAST), json!(1), json!("0"), json!("abc")] {
            item["parentId"] = bad;
            assert!(!task(&item));
        }
        let body =
            json!({"requestKey":KEY,"title":"demo","priority":null,"dueAt":null,"parentId":"1"});
        assert!(WorkspaceRequest::parse("create_task", &body).is_none());
    }

    #[test]
    fn pages_reject_unexpected_task_fields_and_project_only_cursor_data() {
        let call = WorkspaceRequest::List(None);
        let item = json!({"id":LAST,"parentId":null,"title":"demo","state":"paused","dueAt":null,"priority":null,"suggested":2});
        let mut page = json!({"items":[item],"hasMore":false,"nextCursor":null});
        let mut extra = page.clone();
        extra["secret"] = json!("private");
        assert_eq!(call.response(extra), Some(page.clone()));
        page["hasMore"] = json!(true);
        assert!(call.response(page.clone()).is_none());
        page["nextCursor"] = json!(LAST);
        assert_eq!(call.response(page.clone()), Some(page.clone()));
        page["items"][0]["cookie"] = json!("private");
        assert!(call.response(page).is_none());
    }
}
