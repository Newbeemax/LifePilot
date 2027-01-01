//! The inherited pipe is the only companion transport. No second WebView, URL or credentials.
//! A ticket grants one response to one live reminder, never access to a task or account.
use crate::{adapters::backend, tray};
use serde_json::Value;
use std::{
    io::Write,
    process::ChildStdin,
    sync::Mutex,
    time::{Duration, Instant},
};
use tauri::{AppHandle, Manager, Runtime};

struct Offer {
    number: u64,
    prompt: String,
    suggested: bool,
    check_in: bool,
    issued: Instant,
}

impl Offer {
    fn permits(&self, number: u64, action: &str) -> bool {
        self.number == number
            && self.issued.elapsed() < Duration::from_secs(300)
            && if self.check_in {
                matches!(action, "task" | "correct" | "dismiss")
            } else {
                match action {
                    "plan" | "smaller" => true,
                    "later" => !self.suggested,
                    "reject" => self.suggested,
                    _ => false,
                }
            }
    }
}

struct Link<W = ChildStdin> {
    generation: u64,
    output: Option<W>,
    active: bool,
    serial: u64,
    last_check: Option<u64>,
    offer: Option<Offer>,
}

static LINK: Mutex<Link> = Mutex::new(Link {
    generation: 0,
    output: None,
    active: false,
    serial: 0,
    last_check: None,
    offer: None,
});

impl<W: Write> Link<W> {
    fn write(&mut self, line: &str) -> bool {
        let Some(pipe) = self.output.as_mut() else {
            return false;
        };
        if writeln!(pipe, "{line}").is_err() {
            self.output = None;
            self.offer = None;
            crate::diagnostics::host("companion.pipe", "WRITE_FAILED");
            return false;
        }
        true
    }

    fn claim(&mut self, number: u64, action: &str) -> Option<String> {
        if self.active && self.offer.as_ref()?.permits(number, action) {
            return self.offer.take().map(|o| o.prompt);
        }
        None
    }
}

pub(crate) fn attach(output: ChildStdin) {
    if let Ok(mut link) = LINK.lock() {
        link.output = Some(output);
    }
}

pub(crate) fn disconnect() {
    if let Ok(mut link) = LINK.lock() {
        link.write("");
        link.output = None;
        link.active = false;
        link.offer = None;
    }
}

pub(crate) fn send(line: &'static str) -> bool {
    let Ok(mut link) = LINK.lock() else {
        return false;
    };
    match line {
        "login" | "logout" => {
            link.active = line == "login";
            link.last_check = None;
            link.offer = None;
        }
        "en" | "zh" => {}
        _ if !link.active => return false,
        "withdraw" | "mute" => {
            link.offer = None;
            link.generation = link.generation.wrapping_add(1);
        }
        _ => {}
    }
    link.write(line)
}

pub(crate) fn available() -> bool {
    LINK.lock()
        .is_ok_and(|link| link.active && link.output.is_some())
}

// A focus change while a background request is in flight invalidates its delivery channel.
pub(crate) fn generation() -> u64 {
    LINK.lock().map_or(0, |link| link.generation)
}
pub(crate) fn check_in(hint: Option<&str>, background: bool, started: u64) {
    if let Ok(mut link) = LINK.lock() {
        let current = link.generation == started;
        link.check_in(hint, background && current);
    }
}

pub(crate) fn route(data: &Value, delivery: Option<&str>, background: bool, started: u64) {
    if let Ok(mut link) = LINK.lock() {
        let current = link.generation == started;
        link.route(data, delivery, background && current);
    }
}

impl<W: Write> Link<W> {
    // Every sample can revoke a card. The same prompt never reappears after a focus change.
    fn check_in(&mut self, hint: Option<&str>, background: bool) {
        if !self.active || self.output.is_none() {
            return;
        }
        let id = hint
            .and_then(|value| value.strip_prefix("focus:"))
            .and_then(|s| s.parse::<u64>().ok())
            .filter(|id| *id > 0);
        if self
            .offer
            .as_ref()
            .is_some_and(|o| o.check_in && (!background || id != self.last_check))
        {
            self.offer = None;
            self.write("withdraw");
        }
        let Some(prompt) = id else { return };
        if self.last_check == Some(prompt) {
            return;
        }
        self.last_check = Some(prompt);
        if !background
            || self
                .offer
                .as_ref()
                .is_some_and(|o| !o.check_in && o.issued.elapsed() < Duration::from_secs(300))
        {
            return;
        }
        self.serial = self.serial.saturating_add(1);
        let number = self.serial;
        if self.write(&format!("offer check {number}")) {
            self.offer = Some(Offer {
                number,
                prompt: prompt.to_string(),
                check_in: true,
                suggested: false,
                issued: Instant::now(),
            });
        }
    }

    /// Called with the login and its rotating cookie still locked. Only a fresh delivery
    /// header from the private service can originate an alert. Ordinary polls never replay it.
    fn route(&mut self, data: &Value, delivery: Option<&str>, background: bool) {
        if !self.active || self.output.is_none() {
            return;
        }
        if data["muted"] == true {
            self.offer = None;
            self.write("mute");
            return;
        }
        self.write("live");
        let id = data["card"]["id"].as_str();
        if background && id.is_none() && self.offer.as_ref().is_some_and(|o| o.check_in) {
            return;
        }
        if !background
            || self
                .offer
                .as_ref()
                .is_some_and(|o| Some(o.prompt.as_str()) != id)
        {
            self.offer = None;
            self.write("withdraw");
        }
        if !background {
            return;
        }
        let (Some(prompt), Some(kind @ ("plan" | "later" | "suggestion"))) = (id, delivery) else {
            return;
        };
        if self.offer.as_ref().is_some_and(|o| o.prompt == prompt)
            || (kind == "suggestion") != (data["card"]["suggested"] == true)
        {
            return;
        }
        self.serial = self.serial.saturating_add(1);
        let number = self.serial;
        if self.write(&format!("offer {kind} {number}")) {
            self.offer = Some(Offer {
                number,
                prompt: prompt.into(),
                suggested: kind == "suggestion",
                check_in: false,
                issued: Instant::now(),
            });
        }
    }
}

pub(crate) fn claim(number: u64, action: &str) -> Option<String> {
    LINK.lock().ok()?.claim(number, action)
}

pub(crate) enum Refresh {
    Poll,
    Changed,
    Plan,
    Tasks,
    Activity,
}

/// Static signals only. No model, user or pipe text is evaluated in the workspace.
pub(crate) fn refresh<R: Runtime>(app: &AppHandle<R>, what: Refresh) {
    if let Some(window) = app.get_webview_window("main") {
        let script = match what {
            Refresh::Poll => "window.dispatchEvent(new Event('lp-reminder-poll'))",
            Refresh::Changed => "window.dispatchEvent(new Event('lp-companion-change'))",
            Refresh::Tasks => "window.dispatchEvent(new Event('lp-companion-tasks'))",
            Refresh::Plan => "window.dispatchEvent(new Event('lp-companion-plan'))",
            Refresh::Activity => "window.dispatchEvent(new Event('lp-activity-paused'))",
        };
        if window.eval(script).is_err() {
            crate::diagnostics::host("companion.sync", "UNAVAILABLE");
        }
    }
}

fn response(line: &str) -> Option<(&'static str, u64)> {
    let (verb, key) = line.split_once(' ')?;
    let action = [
        "later", "reject", "smaller", "plan", "task", "correct", "dismiss",
    ]
    .into_iter()
    .find(|a| *a == verb)?;
    if key.starts_with('0') || !key.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    Some((action, key.parse().ok()?))
}

pub(crate) fn receive<R: Runtime>(app: &AppHandle<R>, line: &[u8]) {
    let Ok(text) = std::str::from_utf8(line) else {
        return;
    };
    if text == "open" && available() {
        tray::reveal(app);
        return;
    }
    let Some((action, number)) = response(text) else {
        return;
    };
    let handle = app.clone();
    tauri::async_runtime::spawn(async move {
        if matches!(action, "plan" | "task") {
            if claim(number, action).is_some() {
                tray::reveal(&handle);
                refresh(
                    &handle,
                    if action == "plan" {
                        Refresh::Plan
                    } else {
                        Refresh::Tasks
                    },
                );
            }
            return;
        }
        match backend::answer(number, action).await {
            Ok(()) if action == "smaller" => refresh(&handle, Refresh::Changed),
            Ok(()) => refresh(&handle, Refresh::Poll),
            Err("STALE") => {}
            Err(code) => {
                crate::diagnostics::host("companion.answer", code);
                refresh(&handle, Refresh::Poll);
            }
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;
    fn link() -> Link<Vec<u8>> {
        Link {
            generation: 0,
            active: true,
            output: Some(Vec::new()),
            serial: 7,
            last_check: None,
            offer: Some(Offer {
                number: 7,
                prompt: "128".into(),
                suggested: false,
                check_in: false,
                issued: Instant::now(),
            }),
        }
    }

    #[test]
    fn private_one_shot_delivery_does_not_leak_card_fields() {
        let mut l = link();
        l.offer = None;
        let card = serde_json::json!({"muted":false,"card":{"id":"1729","taskId":"37","title":"private","suggested":true}});
        l.route(&card, Some("suggestion"), true);
        l.route(&card, None, true);
        l.route(&card, Some("suggestion"), true);
        assert_eq!(
            l.output.as_deref(),
            Some(&b"live\noffer suggestion 8\nlive\nlive\n"[..])
        );
        assert!(l.claim(8, "later").is_none());
        assert_eq!(l.claim(8, "reject"), Some("1729".into()));
        l.route(&card, Some("suggestion"), false);
        assert!(l.offer.is_none());
        l.route(&card, Some("suggestion"), true);
        l.route(&serde_json::json!({"muted":true}), None, true);
        assert!(l.claim(9, "smaller").is_none());
    }
    #[test]
    fn check_in_is_anonymous_scoped_and_cancelled_when_evidence_disappears() {
        let mut l = link();
        l.check_in(Some("focus:400"), true);
        assert_eq!(l.serial, 7);
        assert!(l.claim(7, "correct").is_none());
        l.offer = None;
        l.check_in(Some("focus:401"), false);
        l.check_in(Some("focus:401"), true);
        assert!(l.offer.is_none());
        l.check_in(Some("focus:402"), true);
        l.check_in(Some("focus:402"), true);
        assert_eq!(
            l.output.as_deref(),
            Some(
                &b"offer check 8
"[..]
            )
        );
        assert!(l.claim(8, "smaller").is_none());
        l.check_in(None, true);
        assert!(l.claim(8, "dismiss").is_none());
        l.check_in(Some("focus:403"), true);
        assert_eq!(l.claim(9, "correct"), Some("403".into()));
        assert!(l.claim(9, "correct").is_none());
    }
    #[test]
    fn only_current_ticket_can_act_once() {
        let mut l = link();
        assert_eq!(l.claim(128, "smaller"), None);
        assert_eq!(l.claim(7, "reject"), None);
        assert_eq!(l.claim(7, "later"), Some("128".into()));
        assert_eq!(l.claim(7, "smaller"), None);
        for bad in [
            "complete 7",
            "later +7",
            "reject 07",
            "plan 1 2",
            "later 7\nopen",
            "smaller 0",
            "later 18446744073709551616",
        ] {
            assert_eq!(response(bad), None);
        }
        assert_eq!(response("smaller 7"), Some(("smaller", 7)));
    }

    #[test]
    fn blocked_after_expiry_or_logout() {
        let mut l = link();
        l.active = false;
        assert!(l.claim(7, "plan").is_none());
        l.active = true;
        if let Some(o) = l.offer.as_mut() {
            o.issued -= Duration::from_secs(301);
        }
        assert!(l.claim(7, "smaller").is_none());
    }
}
