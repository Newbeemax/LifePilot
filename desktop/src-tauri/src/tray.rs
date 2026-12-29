//! Native menu ownership is independent of the WebView and its login state.
use crate::adapters::{autostart, language::Language};
use tauri::{
    menu::{CheckMenuItem, Menu, MenuItem, PredefinedMenuItem},
    tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent},
    AppHandle, Manager, Runtime,
};

const ID: &str = "lifepilot";
const OPEN: &str = "workspace.open";
const START: &str = "workspace.start";
const QUIT: &str = "workspace.quit";

struct Controls<R: Runtime> {
    open: MenuItem<R>,
    start: CheckMenuItem<R>,
    quit: MenuItem<R>,
}

fn labels(chinese: bool) -> [&'static str; 3] {
    if chinese {
        [
            "打开 LifePilot",
            "登录 Windows 时启动",
            "完全退出 LifePilot",
        ]
    } else {
        [
            "Open LifePilot",
            "Start at Windows sign-in",
            "Quit LifePilot",
        ]
    }
}

pub(crate) fn localize<R: Runtime>(app: &AppHandle<R>, chinese: bool) {
    if let Some(menu) = app.try_state::<Controls<R>>() {
        let [open, start, quit] = labels(chinese);
        let _ = menu.open.set_text(open);
        let _ = menu.start.set_text(start);
        let _ = menu.quit.set_text(quit);
    }
}

pub(crate) fn reveal<R: Runtime>(app: &AppHandle<R>) {
    if let Some(window) = app.get_webview_window("main") {
        let _ = window.show();
        if window.is_minimized().unwrap_or(false) {
            let _ = window.unminimize();
        }
        let _ = window.set_focus();
    }
}

pub(crate) fn hide<R: Runtime>(app: &AppHandle<R>) -> bool {
    // Fall back to normal window close when there is no working tray.
    app.tray_by_id(ID).is_some()
        && app
            .get_webview_window("main")
            .is_some_and(|w| w.hide().is_ok())
}

fn toggle<R: Runtime>(app: &AppHandle<R>) {
    let Some(menu) = app.try_state::<Controls<R>>() else {
        return;
    };
    let checked = menu.start.is_checked().unwrap_or(false);
    if !autostart::preference(Some(checked)).is_ok_and(|value| value == checked) {
        let actual = autostart::preference(None).unwrap_or(false);
        let _ = menu.start.set_checked(actual);
        let _ = menu.start.set_text("Startup unavailable / 无法设置启动项");
    }
}

pub(crate) fn install<R: Runtime>(app: &AppHandle<R>) -> tauri::Result<()> {
    let chinese = Language::preference(&app.path().app_config_dir()?, None)
        .is_ok_and(|v| v["value"] == "zh-CN");
    let [open, start, quit] = labels(chinese);
    let enabled = autostart::preference(None);
    let controls = Controls {
        open: MenuItem::with_id(app, OPEN, open, true, None::<&str>)?,
        start: CheckMenuItem::with_id(
            app,
            START,
            start,
            enabled.is_ok(),
            enabled.unwrap_or(false),
            None::<&str>,
        )?,
        quit: MenuItem::with_id(app, QUIT, quit, true, None::<&str>)?,
    };
    let separator = PredefinedMenuItem::separator(app)?;
    let menu = Menu::with_items(
        app,
        &[&controls.open, &controls.start, &separator, &controls.quit],
    )?;
    let mut builder = TrayIconBuilder::with_id(ID)
        .tooltip("LifePilot")
        .menu(&menu)
        .show_menu_on_left_click(false);
    if let Some(icon) = app.default_window_icon() {
        builder = builder.icon(icon.clone());
    }
    builder
        .on_tray_icon_event(|icon, event| {
            if matches!(
                event,
                TrayIconEvent::Click {
                    button: MouseButton::Left,
                    button_state: MouseButtonState::Up,
                    ..
                }
            ) {
                reveal(icon.app_handle());
            }
        })
        .on_menu_event(|app, event| match event.id().as_ref() {
            OPEN => reveal(app),
            START => toggle(app),
            QUIT => app.exit(0),
            _ => {}
        })
        .build(app)?;
    app.manage(controls);
    Ok(())
}

#[cfg(test)]
mod tests {
    #[test]
    fn labels_keep_the_same_action_order() {
        assert_eq!(super::labels(false)[2], "Quit LifePilot");
        assert_eq!(super::labels(true)[1], "登录 Windows 时启动");
    }
}
