//! Only workspace dates and typed entries may cross this bridge. The native
//! session owns the origin and account for both reads and confirmations.
use super::LocalApi;
use reqwest::{header, Client, RequestBuilder};
use serde_json::Value;

pub(crate) enum PlanRequest {
    Load(String),
    Confirm(Value),
}

pub(super) fn shape(value: &Value, pattern: &[u8]) -> bool {
    value.as_str().is_some_and(|s| {
        s.len() == pattern.len()
            && s.bytes().zip(pattern).all(|(b, p)| {
                if *p == b'#' {
                    b.is_ascii_digit()
                } else {
                    b == *p
                }
            })
    })
}
fn batch(body: &Value) -> bool {
    if !body.as_object().is_some_and(|o| o.len() == 1) {
        return false;
    }
    body["days"].as_array().is_some_and(|days| {
        (1..=2).contains(&days.len())
            && days.iter().all(|d| {
                d.as_object().is_some_and(|o| o.len() == 3)
                    && shape(&d["day"], b"####-##-##")
                    && d["revision"].as_u64().is_some_and(|r| r <= u32::MAX as u64)
                    && d["items"].as_array().is_some_and(|items| {
                        items.len() <= 100
                            && items.iter().all(|i| {
                                i.as_object().is_some_and(|o| o.len() == 4)
                                    && super::task::id(&i["taskId"]).is_some()
                                    && i["estimated"].is_boolean()
                                    && ["start", "end"].iter().all(|key| {
                                        i.get(key)
                                            .is_some_and(|v| v.is_null() || shape(v, b"##:##"))
                                    })
                            })
                    })
            })
    })
}
impl PlanRequest {
    pub(super) fn parse(cmd: &str, args: &Value) -> Option<Self> {
        match cmd {
            "load_plan" if args.as_object()?.len() == 1 && shape(&args["day"], b"####-##-##") => {
                Some(Self::Load(args["day"].as_str()?.to_owned()))
            }
            "confirm_plan" if batch(args) => Some(Self::Confirm(args.clone())),
            _ => None,
        }
    }
    pub(super) fn request(&self, client: &Client, api: LocalApi) -> RequestBuilder {
        let plans = api.plans();
        match self {
            Self::Load(day) => client.get(format!("{plans}/{day}")),
            Self::Confirm(body) => client
                .put(plans)
                .header(header::CONTENT_TYPE, "application/json")
                .body(body.to_string()),
        }
    }
    pub(super) fn response(&self, data: Value) -> Option<Value> {
        if !batch(&data) {
            return None;
        }
        let days = data["days"].as_array()?;
        let matches = match self {
            Self::Load(day) => days.len() == 1 && days[0]["day"] == *day,
            Self::Confirm(body) => {
                days.len() == body["days"].as_array()?.len()
                    && days
                        .iter()
                        .enumerate()
                        .all(|(idx, d)| d["day"] == body["days"][idx]["day"])
            }
        };
        matches.then_some(data)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;
    #[test]
    fn restricts_plan_routes_and_replies() {
        let body = json!({"days":[{"day":"2027-01-10","revision":0,"items":[{"taskId":"1","start":null,"end":null,"estimated":false}]}]});
        assert!(PlanRequest::parse("confirm_plan", &body).is_some());
        assert!(!batch(&json!({"days":[],"subject":"other"})));
        assert!(PlanRequest::parse("load_plan", &json!({"day":"../sessions"})).is_none());
        assert!(PlanRequest::Load("2027-01-11".into())
            .response(body.clone())
            .is_none());
        let mut invalid = body;
        invalid["days"][0]["items"][0]["token"] = json!("extra");
        assert!(!batch(&invalid));
    }
}
