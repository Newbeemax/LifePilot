#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod adapters;
mod commands;
mod companion;
mod diagnostics;
mod policy;
mod tray;

use std::process::ExitCode;
use tauri::{webview::NewWindowResponse, App, Builder, Context, Runtime, WebviewWindowBuilder};

// Never forward framework errors, paths or launch arguments to the WebView or stderr.
fn build_host<R: Runtime>(
    builder: Builder<R>,
    context: Context<R>,
) -> Result<App<R>, &'static str> {
    if !policy::valid_shell(context.config()) {
        return Err("HOST_CONFIGURATION_REJECTED");
    }
    builder
        .invoke_handler(commands::handle)
        .build(context)
        .map_err(|_| "HOST_STARTUP_FAILED")
}

fn run() -> Result<(), &'static str> {
    // Acquire the single-instance lock before starting Java or touching MySQL.
    let single = tauri_plugin_single_instance::init(|app, args, _| {
        if !args
            .iter()
            .any(|arg| arg == adapters::autostart::BACKGROUND)
        {
            tray::reveal(app);
        }
    });
    let app = build_host(
        Builder::default().plugin(single),
        tauri::generate_context!(),
    )?;
    let runtime = adapters::runtime::HostRuntime::current(app.handle())?;
    diagnostics::init(&runtime.directory);
    let background = adapters::autostart::background(
        std::env::args_os()
            .nth(1)
            .is_some_and(|arg| arg == adapters::autostart::BACKGROUND),
        matches!(runtime.api, adapters::runtime::LocalApi::Desktop),
        &runtime.directory,
    );
    let mut backend =
        adapters::launcher::BackendProcess::start(&runtime, background, app.handle().clone())?;
    let tray_ready = app.default_window_icon().is_some() && tray::install(app.handle()).is_ok();
    if !tray_ready {
        diagnostics::host("tray.install", "TRAY_UNAVAILABLE");
    }
    let [window] = app.config().app.windows.as_slice() else {
        return Err("HOST_CONFIGURATION_REJECTED");
    };
    WebviewWindowBuilder::from_config(&app, window)
        .map_err(|_| "HOST_WINDOW_FAILED")?
        .visible(!background || !tray_ready)
        .on_navigation(|url| policy::allows_navigation(url, tauri::is_dev()))
        .on_new_window(|_, _| NewWindowResponse::Deny)
        .build()
        .map_err(|_| "HOST_WINDOW_FAILED")?;

    app.run(move |handle, event| match event {
        tauri::RunEvent::Ready => tray::monitor(handle.clone()),
        tauri::RunEvent::WindowEvent {
            label,
            event: tauri::WindowEvent::Focused(true),
            ..
        } if label == "main" => {
            companion::send("withdraw");
        }
        tauri::RunEvent::WindowEvent {
            label,
            event: tauri::WindowEvent::CloseRequested { api, .. },
            ..
        } if label == "main" && tray_ready && tray::hide(handle) => api.prevent_close(),
        tauri::RunEvent::WindowEvent {
            label,
            event: tauri::WindowEvent::Destroyed,
            ..
        } if label == "main" => drop(backend.take()),
        tauri::RunEvent::Exit => drop(backend.take()),
        _ => {}
    });
    Ok(())
}

fn main() -> ExitCode {
    match run() {
        Ok(()) | Err("CANCELLED") => ExitCode::SUCCESS,
        Err(code) => {
            #[cfg(windows)]
            if !cfg!(debug_assertions) {
                adapters::launcher::alert();
            }
            diagnostics::host("desktop.start", code);
            ExitCode::FAILURE
        }
    }
}
