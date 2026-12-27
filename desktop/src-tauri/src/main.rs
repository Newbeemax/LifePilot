#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod adapters;
mod commands;
mod policy;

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
        .invoke_handler(commands::reject)
        .build(context)
        .map_err(|_| "HOST_STARTUP_FAILED")
}

fn run() -> Result<(), &'static str> {
    let app = build_host(Builder::default(), tauri::generate_context!())?;
    let [window] = app.config().app.windows.as_slice() else {
        return Err("HOST_CONFIGURATION_REJECTED");
    };
    WebviewWindowBuilder::from_config(&app, window)
        .map_err(|_| "HOST_WINDOW_FAILED")?
        .on_navigation(|url| policy::allows_navigation(url, tauri::is_dev()))
        .on_new_window(|_, _| NewWindowResponse::Deny)
        .build()
        .map_err(|_| "HOST_WINDOW_FAILED")?;

    app.run(|_, _| {});
    Ok(())
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(code) => {
            eprintln!("{code}");
            ExitCode::FAILURE
        }
    }
}
