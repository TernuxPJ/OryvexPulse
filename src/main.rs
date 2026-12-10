#![cfg_attr(target_os = "windows", windows_subsystem = "windows")]

mod args;
mod cf_relay;
mod config;
mod process;
mod psiphon;
mod sysproxy;
mod updater;

use std::collections::{BTreeSet, VecDeque};
use std::sync::mpsc::{self, Receiver};
use std::sync::Arc;
use std::thread;
use std::time::Duration;

use eframe::egui;

use crate::args::build_core_args;
use crate::cf_relay::{deploy_cloudflare_relay, test_relay_health};
use crate::config::{country_label, PulseConfig, ALL_CDN_SETS, KNOWN_COUNTRIES};
use crate::process::{check_bundle_status, PulseProcess, CoreEvent, CorePaths};
use crate::psiphon::download_server_list;
use crate::sysproxy::{check_exit_ip, set_system_proxy};
use crate::updater::{check_latest_release, download_and_launch_installer, open_url, DownloadEvent, ReleaseUpdate, UpdateCheckOutcome};

const MAX_LOGS: usize = 400;
const ORYVEXPULSE_ICON_RGBA: &[u8] = include_bytes!("../branding/oryvexpulse-icon-64.rgba");

fn load_window_icon() -> Arc<egui::IconData> {
    Arc::new(egui::IconData {
        rgba: ORYVEXPULSE_ICON_RGBA.to_vec(),
        width: 64,
        height: 64,
    })
}

fn main() -> eframe::Result<()> {
    let initial_cfg = PulseConfig::load();
    let initial_light = initial_cfg.light_mode;

    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default()
            .with_inner_size([1040.0, 860.0])
            .with_min_inner_size([560.0, 520.0])
            .with_icon(load_window_icon())
            .with_title(format!("OryvexPulse v{}", env!("CARGO_PKG_VERSION"))),
        renderer: eframe::Renderer::Glow,
        ..Default::default()
    };

    eframe::run_native(
        "OryvexPulse",
        options,
        Box::new(move |cc| {
            apply_oryvex_theme(&cc.egui_ctx, initial_light);
            Ok(Box::new(OryvexPulseApp::new(initial_cfg).with_startup_update_check()))
        }),
    )
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum SettingsTab {
    Protocols,
    Psiphon,
    Proxy,
    Relay,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum ConnState {
    Disconnected,
    Connecting,
    Connected,
}

#[derive(Clone, Copy)]
struct Palette {
    panel_fill: egui::Color32,
    top_fill: egui::Color32,
    card_fill: egui::Color32,
    border: egui::Color32,
    text: egui::Color32,
    muted: egui::Color32,
    primary: egui::Color32,
    success: egui::Color32,
    warning: egui::Color32,
    danger: egui::Color32,
    stopped: egui::Color32,
    neutral_fill: egui::Color32,
    neutral_text: egui::Color32,
}

fn palette(light_mode: bool) -> Palette {
    if light_mode {
        Palette {
            panel_fill: egui::Color32::from_rgb(245, 247, 252),
            top_fill: egui::Color32::from_rgb(255, 255, 255),
            card_fill: egui::Color32::from_rgb(255, 255, 255),
            border: egui::Color32::from_rgb(218, 226, 239),
            text: egui::Color32::from_rgb(15, 23, 42),
            muted: egui::Color32::from_rgb(71, 85, 105),
            primary: egui::Color32::from_rgb(47, 107, 255),
            success: egui::Color32::from_rgb(22, 163, 74),
            warning: egui::Color32::from_rgb(217, 119, 6),
            danger: egui::Color32::from_rgb(220, 38, 38),
            stopped: egui::Color32::from_rgb(100, 116, 139),
            neutral_fill: egui::Color32::from_rgb(232, 238, 249),
            neutral_text: egui::Color32::from_rgb(30, 41, 59),
        }
    } else {
        // OryvexVPN Ink Obsidian & Royal Blue Design System
        Palette {
            panel_fill: egui::Color32::from_rgb(8, 8, 10),
            top_fill: egui::Color32::from_rgb(11, 13, 18),
            card_fill: egui::Color32::from_rgb(13, 13, 16),
            border: egui::Color32::from_rgb(31, 36, 48),
            text: egui::Color32::from_rgb(244, 246, 250),
            muted: egui::Color32::from_rgb(148, 163, 184),
            primary: egui::Color32::from_rgb(37, 99, 235),
            success: egui::Color32::from_rgb(16, 185, 129),
            warning: egui::Color32::from_rgb(245, 158, 11),
            danger: egui::Color32::from_rgb(239, 68, 68),
            stopped: egui::Color32::from_rgb(51, 65, 85),
            neutral_fill: egui::Color32::from_rgb(20, 24, 34),
            neutral_text: egui::Color32::from_rgb(226, 232, 240),
        }
    }
}

fn apply_oryvex_theme(ctx: &egui::Context, light_mode: bool) {
    let mut visuals = if light_mode {
        egui::Visuals::light()
    } else {
        egui::Visuals::dark()
    };

    visuals.window_rounding = egui::Rounding::same(10.0);
    visuals.menu_rounding = egui::Rounding::same(8.0);
    visuals.widgets.noninteractive.rounding = egui::Rounding::same(6.0);
    visuals.widgets.inactive.rounding = egui::Rounding::same(6.0);
    visuals.widgets.hovered.rounding = egui::Rounding::same(6.0);
    visuals.widgets.active.rounding = egui::Rounding::same(6.0);

    if light_mode {
        visuals.panel_fill = egui::Color32::from_rgb(245, 247, 252);
        visuals.window_fill = egui::Color32::from_rgb(255, 255, 255);
        visuals.extreme_bg_color = egui::Color32::from_rgb(235, 240, 249);
        visuals.faint_bg_color = egui::Color32::from_rgb(241, 245, 252);
        visuals.widgets.inactive.bg_fill = egui::Color32::from_rgb(238, 243, 251);
        visuals.widgets.hovered.bg_fill = egui::Color32::from_rgb(223, 234, 255);
        visuals.widgets.hovered.bg_stroke =
            egui::Stroke::new(1.0, egui::Color32::from_rgb(47, 107, 255));
        visuals.selection.bg_fill = egui::Color32::from_rgb(47, 107, 255);
        visuals.hyperlink_color = egui::Color32::from_rgb(37, 99, 235);
    } else {
        visuals.panel_fill = egui::Color32::from_rgb(8, 10, 16);
        visuals.window_fill = egui::Color32::from_rgb(11, 16, 28);
        visuals.extreme_bg_color = egui::Color32::from_rgb(5, 7, 12);
        visuals.faint_bg_color = egui::Color32::from_rgb(15, 22, 36);
        visuals.widgets.noninteractive.bg_fill = egui::Color32::from_rgb(14, 19, 32);
        visuals.widgets.noninteractive.bg_stroke =
            egui::Stroke::new(1.0, egui::Color32::from_rgb(30, 41, 59));
        visuals.widgets.noninteractive.fg_stroke.color = egui::Color32::from_rgb(241, 245, 249);
        visuals.widgets.inactive.bg_fill = egui::Color32::from_rgb(20, 28, 46);
        visuals.widgets.inactive.bg_stroke =
            egui::Stroke::new(1.0, egui::Color32::from_rgb(36, 49, 73));
        visuals.widgets.inactive.fg_stroke.color = egui::Color32::from_rgb(226, 232, 240);
        visuals.widgets.hovered.bg_fill = egui::Color32::from_rgb(27, 41, 70);
        visuals.widgets.hovered.bg_stroke =
            egui::Stroke::new(1.0, egui::Color32::from_rgb(47, 107, 255));
        visuals.widgets.hovered.fg_stroke.color = egui::Color32::WHITE;
        visuals.widgets.active.bg_fill = egui::Color32::from_rgb(37, 99, 235);
        visuals.widgets.active.fg_stroke.color = egui::Color32::WHITE;
        visuals.selection.bg_fill = egui::Color32::from_rgb(47, 107, 255);
        visuals.hyperlink_color = egui::Color32::from_rgb(96, 165, 250);
    }

    let mut style = (*ctx.style()).clone();
    style.visuals = visuals;
    style.spacing.item_spacing = egui::vec2(10.0, 8.0);
    style.spacing.button_padding = egui::vec2(13.0, 7.0);
    ctx.set_style(style);
}

fn card_frame(p: Palette) -> egui::Frame {
    egui::Frame::default()
        .fill(p.card_fill)
        .stroke(egui::Stroke::new(1.0, p.border))
        .rounding(egui::Rounding::same(10.0))
        .inner_margin(egui::Margin::same(14.0))
}

fn pill(ui: &mut egui::Ui, label: &str, fill: egui::Color32) {
    egui::Frame::default()
        .fill(fill)
        .rounding(egui::Rounding::same(999.0))
        .inner_margin(egui::Margin::symmetric(10.0, 4.0))
        .show(ui, |ui| {
            ui.label(
                egui::RichText::new(label)
                    .color(egui::Color32::WHITE)
                    .strong()
                    .size(12.0),
            );
        });
}

#[allow(dead_code)]
fn primary_button(text: &str, fill: egui::Color32) -> egui::Button<'_> {
    egui::Button::new(egui::RichText::new(text).color(egui::Color32::WHITE).strong()).fill(fill)
}

struct OryvexPulseApp {
    cfg: PulseConfig,
    tab: SettingsTab,
    conn_state: ConnState,
    process: Option<PulseProcess>,
    core_rx: Option<Receiver<CoreEvent>>,
    ip_rx: Option<Receiver<Result<String, String>>>,
    update_rx: Option<Receiver<Result<(usize, Vec<String>), String>>>,
    exit_ip_label: String,
    status_line: String,
    logs: VecDeque<String>,
    available_regions: Vec<String>,
    app_update_rx: Option<Receiver<UpdateCheckOutcome>>,
    app_dl_rx: Option<Receiver<DownloadEvent>>,
    app_dl_progress: Option<(u64, Option<u64>)>,
    available_update: Option<ReleaseUpdate>,
    app_update_status: String,
    cf_api_token: String,
    cf_deploy_rx: Option<Receiver<Result<String, String>>>,
    cf_test_rx: Option<Receiver<Result<u128, String>>>,
    cf_status: String,
    ech_fallback_used: bool,
}

impl OryvexPulseApp {
    fn new(cfg: PulseConfig) -> Self {
        let mut regions = BTreeSet::new();
        for r in &cfg.remembered_regions {
            if r.len() == 2 {
                regions.insert(r.to_uppercase());
            }
        }
        let mut logs = VecDeque::new();
        let (has_core, has_psiphon, has_dat, _) = check_bundle_status();
        logs.push_back(format!(
            "[oryvexpulse] Ready · core={} · psiphon={} · server_list={}",
            if has_core { "OK" } else { "MISSING" },
            if has_psiphon { "OK" } else { "MISSING" },
            if has_dat { "OK" } else { "NOT FOUND" }
        ));

        Self {
            cfg,
            tab: SettingsTab::Protocols,
            conn_state: ConnState::Disconnected,
            process: None,
            core_rx: None,
            ip_rx: None,
            update_rx: None,
            exit_ip_label: "Not checked".to_string(),
            status_line: "Ready to connect".to_string(),
            logs,
            available_regions: regions.into_iter().collect(),
            app_update_rx: None,
            app_dl_rx: None,
            app_dl_progress: None,
            available_update: None,
            app_update_status: String::new(),
            cf_api_token: String::new(),
            cf_deploy_rx: None,
            cf_test_rx: None,
            cf_status: String::new(),
            ech_fallback_used: false,
        }
    }

    fn with_startup_update_check(mut self) -> Self {
        self.start_app_update_check(false);
        self
    }

    fn start_app_update_check(&mut self, manual: bool) {
        if self.app_update_rx.is_some() {
            return;
        }
        if manual {
            self.app_update_status = "Checking for updates...".to_string();
            self.push_log("[updater] Checking GitHub releases for OryvexPulse...");
        }
        let (tx, rx) = mpsc::channel();
        self.app_update_rx = Some(rx);
        let cur = env!("CARGO_PKG_VERSION").to_string();
        std::thread::spawn(move || {
            let _ = tx.send(check_latest_release(&cur));
        });
    }

    fn trigger_install_update(&mut self, upd: ReleaseUpdate) {
        if let (Some(url), Some(name)) = (upd.installer_url.clone(), upd.installer_name.clone()) {
            if self.app_dl_rx.is_some() {
                return;
            }
            self.app_update_status = format!("Downloading {name}...");
            self.app_dl_progress = Some((0, None));
            self.push_log(format!("[updater] Downloading {name}..."));
            let (tx, rx) = mpsc::channel();
            self.app_dl_rx = Some(rx);
            std::thread::spawn(move || {
                download_and_launch_installer(&url, &name, &tx);
            });
        } else {
            open_url(&upd.page_url);
        }
    }

    fn push_log(&mut self, msg: impl Into<String>) {
        self.logs.push_back(msg.into());
        while self.logs.len() > MAX_LOGS {
            self.logs.pop_front();
        }
    }

    fn start_vpn(&mut self) {
        self.ech_fallback_used = false;
        self.start_vpn_internal(false);
    }

    fn start_vpn_internal(&mut self, force_no_ech: bool) {
        self.cfg.save();
        let mut launch_cfg = self.cfg.clone();
        if force_no_ech {
            launch_cfg.ech_enabled = false;
        }
        let (tx, rx) = mpsc::channel();
        match PulseProcess::start(&launch_cfg, tx) {
            Ok(proc) => {
                self.process = Some(proc);
                self.core_rx = Some(rx);
                self.conn_state = ConnState::Connecting;
                self.status_line = if force_no_ech {
                    format!("Connecting (ECH fallback): {}", self.cfg.active_route_summary())
                } else {
                    format!("Connecting: {}", self.cfg.active_route_summary())
                };
            }
            Err(e) => {
                self.conn_state = ConnState::Disconnected;
                self.status_line = "Failed to start core".to_string();
                self.push_log(format!("[error] {e}"));
            }
        }
    }

    fn trigger_cf_deploy(&mut self) {
        if self.cf_deploy_rx.is_some() {
            return;
        }
        let token = self.cf_api_token.trim().to_string();
        if token.is_empty() {
            self.cf_status = "Paste a Cloudflare API Token first.".to_string();
            return;
        }
        let name = self.cfg.cf_worker_name.clone();
        self.cfg.save();
        self.cf_status = "Deploying worker to Cloudflare...".to_string();
        self.push_log(format!("[cf-relay] Deploying worker '{name}' via Cloudflare API..."));
        let (tx, rx) = mpsc::channel();
        self.cf_deploy_rx = Some(rx);
        thread::spawn(move || {
            let _ = tx.send(deploy_cloudflare_relay(&token, &name));
        });
    }

    fn trigger_cf_test(&mut self) {
        if self.cf_test_rx.is_some() {
            return;
        }
        let url = self.cfg.cf_relay_url.trim().to_string();
        if url.is_empty() {
            self.cf_status = "Enter or deploy a Relay URL first.".to_string();
            return;
        }
        self.cf_status = "Testing relay health...".to_string();
        let (tx, rx) = mpsc::channel();
        self.cf_test_rx = Some(rx);
        thread::spawn(move || {
            let _ = tx.send(test_relay_health(&url));
        });
    }

    fn stop_vpn(&mut self) {
        if let Some(mut p) = self.process.take() {
            p.stop();
        }
        self.core_rx = None;
        self.conn_state = ConnState::Disconnected;
        self.status_line = "Disconnected".to_string();
        self.exit_ip_label = "Not checked".to_string();
        match set_system_proxy(false, self.cfg.http_port) {
            Ok(msg) => self.push_log(format!("[sysproxy] {msg}")),
            Err(e) => self.push_log(format!("[sysproxy] Error: {e}")),
        }
        self.push_log("[oryvexpulse] Tunnel stopped.");
    }

    fn trigger_ip_check(&mut self) {
        if self.ip_rx.is_some() {
            return;
        }
        let port = self.cfg.active_socks_port();
        self.exit_ip_label = "Checking...".to_string();
        let (tx, rx) = mpsc::channel();
        self.ip_rx = Some(rx);
        thread::spawn(move || {
            let _ = tx.send(check_exit_ip(port));
        });
    }

    fn trigger_psiphon_update(&mut self) {
        if self.update_rx.is_some() {
            return;
        }
        let dest = PulseConfig::writable_data_dir().join("psiphon_servers.dat");
        let socks = if self.conn_state == ConnState::Connected {
            Some(self.cfg.active_socks_port())
        } else {
            None
        };
        self.push_log(format!(
            "[psiphon-update] Downloading official signed server list{}...",
            if socks.is_some() { " (via active tunnel)" } else { " (direct)" }
        ));
        let (tx, rx) = mpsc::channel();
        self.update_rx = Some(rx);
        thread::spawn(move || {
            let _ = tx.send(download_server_list(&dest, socks));
        });
    }

    fn poll_background(&mut self) {
        if let Some(rx) = &self.core_rx {
            let mut events = Vec::new();
            while let Ok(ev) = rx.try_recv() {
                events.push(ev);
            }
            for ev in events {
                match ev {
                    CoreEvent::Log(line) => self.push_log(line),
                    CoreEvent::Ready => {
                        if self.conn_state != ConnState::Connected {
                            self.conn_state = ConnState::Connected;
                            self.status_line =
                                format!("Connected · {}", self.cfg.active_route_summary());
                            if self.cfg.enable_system_proxy {
                                if self.cfg.psiphon_mode_role == "off" {
                                    self.push_log("[sysproxy] Note: System Proxy requires Psiphon HTTP proxy (enable Psiphon mode); protocol-only mode exposes SOCKS5.");
                                } else if self.cfg.enable_http_proxy {
                                    match set_system_proxy(true, self.cfg.http_port) {
                                        Ok(msg) => self.push_log(format!("[sysproxy] {msg}")),
                                        Err(e) => self.push_log(format!("[sysproxy] Error: {e}")),
                                    }
                                }
                            }
                            self.trigger_ip_check();
                        }
                    }
                    CoreEvent::Regions(regs) => {
                        let mut merged: BTreeSet<String> =
                            self.available_regions.iter().cloned().collect();
                        for r in regs {
                            merged.insert(r);
                        }
                        self.available_regions = merged.into_iter().collect();
                        self.cfg.remembered_regions = self.available_regions.clone();
                        self.cfg.save();
                    }
                    CoreEvent::EchFallback => {
                        if !self.ech_fallback_used && self.cfg.ech_enabled {
                            self.ech_fallback_used = true;
                            self.push_log("[oryvexpulse] ECH DNS blocked on this network — retrying cleanly without ECH...");
                            if let Some(mut p) = self.process.take() {
                                p.stop();
                            }
                            self.core_rx = None;
                            self.start_vpn_internal(true);
                            return;
                        }
                    }
                    CoreEvent::Exited(msg) => {
                        self.push_log(msg);
                    }
                }
            }
        }

        if let Some(proc) = &mut self.process {
            if let Some(reason) = proc.try_wait() {
                self.push_log(format!("[oryvexpulse] {reason}"));
                self.process = None;
                self.core_rx = None;
                self.conn_state = ConnState::Disconnected;
                self.status_line = "Core exited".to_string();
                if self.cfg.enable_system_proxy {
                    let _ = set_system_proxy(false, self.cfg.http_port);
                }
            }
        }

        if let Some(rx) = &self.ip_rx {
            if let Ok(res) = rx.try_recv() {
                self.ip_rx = None;
                match res {
                    Ok(info) => {
                        self.exit_ip_label = info.clone();
                        self.push_log(format!("[geoip] Active exit: {info}"));
                    }
                    Err(e) => {
                        self.exit_ip_label = "Probe failed".to_string();
                        self.push_log(format!("[geoip] {e}"));
                    }
                }
            }
        }

        if let Some(rx) = &self.app_update_rx {
            if let Ok(outcome) = rx.try_recv() {
                self.app_update_rx = None;
                match outcome {
                    UpdateCheckOutcome::Available(upd) => {
                        self.app_update_status = format!("Update v{} available", upd.version);
                        self.push_log(format!("[updater] New release available: v{}", upd.version));
                        self.available_update = Some(upd);
                    }
                    UpdateCheckOutcome::UpToDate(v) => {
                        if !self.app_update_status.is_empty() {
                            self.app_update_status = format!("Up to date (v{v})");
                        }
                        self.available_update = None;
                    }
                    UpdateCheckOutcome::Error(err) => {
                        if !self.app_update_status.is_empty() {
                            self.app_update_status = "Update check failed".to_string();
                        }
                        self.push_log(format!("[updater] {err}"));
                    }
                }
            }
        }

        let mut dl_done = false;
        let mut dl_events = Vec::new();
        if let Some(rx) = &self.app_dl_rx {
            while let Ok(ev) = rx.try_recv() {
                dl_events.push(ev);
            }
        }
        for ev in dl_events {
            match ev {
                DownloadEvent::Progress { downloaded, total } => {
                    self.app_dl_progress = Some((downloaded, total));
                }
                DownloadEvent::Finished(path) => {
                    dl_done = true;
                    self.app_dl_progress = None;
                    self.app_update_status = "Installer launched".to_string();
                    self.push_log(format!("[updater] Launched installer: {path}"));
                }
                DownloadEvent::Failed(e) => {
                    dl_done = true;
                    self.app_dl_progress = None;
                    self.app_update_status = "Download failed".to_string();
                    self.push_log(format!("[updater] {e}"));
                }
            }
        }
        if dl_done {
            self.app_dl_rx = None;
        }

        if let Some(rx) = &self.update_rx {
            if let Ok(res) = rx.try_recv() {
                self.update_rx = None;
                match res {
                    Ok((count, regs)) => {
                        self.push_log(format!(
                            "[psiphon-update] Updated psiphon_servers.dat: {count} verified servers across {} countries.",
                            regs.len()
                        ));
                        self.available_regions = regs.clone();
                        self.cfg.remembered_regions = regs;
                        self.cfg.save();
                    }
                    Err(e) => {
                        self.push_log(format!("[psiphon-update] Failed: {e}"));
                    }
                }
            }
        }

        if let Some(rx) = &self.cf_deploy_rx {
            if let Ok(res) = rx.try_recv() {
                self.cf_deploy_rx = None;
                match res {
                    Ok(url) => {
                        self.cfg.cf_relay_url = url.clone();
                        self.cfg.cf_relay_enabled = true;
                        self.cfg.save();
                        self.cf_api_token.clear();
                        self.cf_status = format!("Deployed & enabled: {url}");
                        self.push_log(format!("[cf-relay] Deployed successfully: {url}"));
                    }
                    Err(e) => {
                        self.cf_status = format!("Deploy failed: {e}");
                        self.push_log(format!("[cf-relay] Deploy failed: {e}"));
                    }
                }
            }
        }

        if let Some(rx) = &self.cf_test_rx {
            if let Ok(res) = rx.try_recv() {
                self.cf_test_rx = None;
                match res {
                    Ok(ms) => {
                        self.cf_status = format!("Relay online ({ms} ms)");
                        self.push_log(format!("[cf-relay] Health check OK ({ms} ms)"));
                    }
                    Err(e) => {
                        self.cf_status = format!("Test failed: {e}");
                        self.push_log(format!("[cf-relay] Health check failed: {e}"));
                    }
                }
            }
        }
    }

    fn country_options(&self) -> Vec<String> {
        let mut codes = Vec::new();
        codes.push(String::new()); // Auto
        let mut seen = BTreeSet::new();
        for r in &self.available_regions {
            if seen.insert(r.clone()) {
                codes.push(r.clone());
            }
        }
        for (code, _) in KNOWN_COUNTRIES {
            if !code.is_empty() && seen.insert((*code).to_string()) {
                codes.push((*code).to_string());
            }
        }
        codes
    }
}

impl Drop for OryvexPulseApp {
    fn drop(&mut self) {
        self.stop_vpn();
    }
}

impl eframe::App for OryvexPulseApp {
    fn on_exit(&mut self, _gl: Option<&eframe::glow::Context>) {
        self.stop_vpn();
    }

    fn update(&mut self, ctx: &egui::Context, _frame: &mut eframe::Frame) {
        self.poll_background();
        apply_oryvex_theme(ctx, self.cfg.light_mode);
        let p = palette(self.cfg.light_mode);

        if self.process.is_some() || self.ip_rx.is_some() || self.update_rx.is_some() || self.app_update_rx.is_some() || self.app_dl_rx.is_some() || self.cf_deploy_rx.is_some() || self.cf_test_rx.is_some() {
            ctx.request_repaint_after(Duration::from_millis(120));
        }

        // Top Oryvex Header Bar
        egui::TopBottomPanel::top("oryvex_header")
            .frame(
                egui::Frame::default()
                    .fill(p.top_fill)
                    .stroke(egui::Stroke::new(1.0, p.border))
                    .inner_margin(egui::Margin::symmetric(16.0, 12.0)),
            )
            .show(ctx, |ui| {
                ui.vertical(|ui| {
                    let compact = ui.available_width() < 640.0;
                    ui.horizontal_wrapped(|ui| {
                        egui::Frame::default()
                            .fill(p.primary)
                            .rounding(egui::Rounding::same(6.0))
                            .inner_margin(egui::Margin::symmetric(8.0, 3.0))
                            .show(ui, |ui| {
                                ui.label(
                                    egui::RichText::new("ORYVEX")
                                        .color(egui::Color32::WHITE)
                                        .strong()
                                        .size(12.0),
                                );
                            });

                        ui.heading(
                            egui::RichText::new(format!("OryvexPulse v{}", env!("CARGO_PKG_VERSION")))
                                .color(p.text)
                                .strong(),
                        );

                        if !compact {
                            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                                if ui.checkbox(&mut self.cfg.light_mode, "Light").changed() {
                                    self.cfg.save();
                                }
                                let checking = self.app_update_rx.is_some();
                                if ui
                                    .add_enabled(
                                        !checking,
                                        egui::Button::new(if checking { "Checking..." } else { "Check Updates" }),
                                    )
                                    .clicked()
                                {
                                    self.start_app_update_check(true);
                                }
                                if !self.app_update_status.is_empty() && self.available_update.is_none() {
                                    ui.label(
                                        egui::RichText::new(&self.app_update_status)
                                            .color(p.muted)
                                            .size(12.0),
                                    );
                                }
                            });
                        }
                    });
                    if compact {
                        ui.add_space(4.0);
                        ui.horizontal_wrapped(|ui| {
                            let checking = self.app_update_rx.is_some();
                            if ui
                                .add_enabled(
                                    !checking,
                                    egui::Button::new(if checking { "Checking..." } else { "Check Updates" }),
                                )
                                .clicked()
                            {
                                self.start_app_update_check(true);
                            }
                            if ui.checkbox(&mut self.cfg.light_mode, "Light").changed() {
                                self.cfg.save();
                            }
                            if !self.app_update_status.is_empty() && self.available_update.is_none() {
                                ui.label(
                                    egui::RichText::new(&self.app_update_status)
                                        .color(p.muted)
                                        .size(12.0),
                                );
                            }
                        });
                    }
                    ui.add_space(6.0);
                    ui.horizontal_wrapped(|ui| {
                        let (st_label, st_color) = match self.conn_state {
                            ConnState::Connected => ("Connected", p.success),
                            ConnState::Connecting => ("Connecting...", p.warning),
                            ConnState::Disconnected => ("Disconnected", p.stopped),
                        };
                        pill(ui, st_label, st_color);
                        pill(ui, &self.cfg.active_route_summary(), p.primary);
                    });
                    if let Some(upd) = self.available_update.clone() {
                        ui.add_space(8.0);
                        egui::Frame::default()
                            .fill(egui::Color32::from_rgb(23, 37, 84))
                            .stroke(egui::Stroke::new(1.0, p.primary))
                            .rounding(egui::Rounding::same(8.0))
                            .inner_margin(egui::Margin::symmetric(12.0, 6.0))
                            .show(ui, |ui| {
                                ui.horizontal_wrapped(|ui| {
                                    ui.label(
                                        egui::RichText::new(format!(
                                            "New version v{} is available",
                                            upd.version
                                        ))
                                        .color(egui::Color32::WHITE)
                                        .strong(),
                                    );
                                    let btn_label = if self.app_dl_rx.is_some() {
                                        "Downloading..."
                                    } else if upd.installer_url.is_some() {
                                        "Download & Install"
                                    } else {
                                        "Open Release"
                                    };
                                    if ui
                                        .add_enabled(
                                            self.app_dl_rx.is_none(),
                                            primary_button(btn_label, p.primary),
                                        )
                                        .clicked()
                                    {
                                        self.trigger_install_update(upd.clone());
                                    }
                                    if ui.button("Release Notes").clicked() {
                                        open_url(&upd.page_url);
                                    }
                                });
                                if let Some((downloaded, total)) = self.app_dl_progress {
                                    ui.add_space(6.0);
                                    let mb_done = downloaded as f64 / (1024.0 * 1024.0);
                                    let (frac, label) = if let Some(tot) = total {
                                        let frac = (downloaded as f32 / tot.max(1) as f32).clamp(0.0, 1.0);
                                        let pct = (frac * 100.0).round() as u32;
                                        let mb_tot = tot as f64 / (1024.0 * 1024.0);
                                        (frac, format!("Downloading v{}... {pct}% ({mb_done:.1} / {mb_tot:.1} MB)", upd.version))
                                    } else {
                                        (0.35_f32, format!("Downloading v{}... {mb_done:.1} MB", upd.version))
                                    };
                                    ui.add(
                                        egui::ProgressBar::new(frac)
                                            .fill(p.primary)
                                            .text(label)
                                            .animate(total.is_none()),
                                    );
                                }
                            });
                    }
                });
            });

        // Bottom Resizable Live Logs Panel
        egui::TopBottomPanel::bottom("logs_panel")
            .resizable(true)
            .min_height(150.0)
            .default_height(210.0)
            .frame(
                egui::Frame::default()
                    .fill(p.panel_fill)
                    .stroke(egui::Stroke::new(1.0, p.border))
                    .inner_margin(egui::Margin::symmetric(16.0, 10.0)),
            )
            .show(ctx, |ui| {
                ui.horizontal(|ui| {
                    ui.label(egui::RichText::new("Live Core Logs").color(p.text).strong());
                    ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                        if ui.button("Clear").clicked() {
                            self.logs.clear();
                        }
                        if ui.button("Copy Logs").clicked() {
                            let all: String =
                                self.logs.iter().cloned().collect::<Vec<_>>().join("\n");
                            ui.output_mut(|o| o.copied_text = all);
                        }
                    });
                });
                ui.add_space(4.0);
                egui::ScrollArea::vertical()
                    .stick_to_bottom(true)
                    .show(ui, |ui| {
                        for line in &self.logs {
                            ui.label(
                                egui::RichText::new(line)
                                    .monospace()
                                    .size(11.5)
                                    .color(p.muted),
                            );
                        }
                    });
            });

        // Central Panel
        egui::CentralPanel::default()
            .frame(
                egui::Frame::default()
                    .fill(p.panel_fill)
                    .inner_margin(egui::Margin::same(16.0)),
            )
            .show(ctx, |ui| {
                egui::ScrollArea::vertical().show(ui, |ui| {
                    let content_width = ui.available_width().min(780.0);
                    ui.vertical_centered(|ui| {
                        ui.set_max_width(content_width);
                    // 1. OryvexVPN-Style Hero Connect Orb & Country Selector Card
                    card_frame(p).show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        let is_running = self.process.is_some();
                        ui.vertical_centered(|ui| {
                            ui.add_space(4.0);
                            let (orb_color, orb_label) = match self.conn_state {
                                ConnState::Connected => (p.success, "DISCONNECT"),
                                ConnState::Connecting => (p.warning, "CANCEL"),
                                ConnState::Disconnected => (p.primary, "CONNECT"),
                            };
                            let orb_size = egui::vec2(124.0, 124.0);
                            let (rect, response) =
                                ui.allocate_exact_size(orb_size, egui::Sense::click());
                            if ui.is_rect_visible(rect) {
                                let painter = ui.painter();
                                let center = rect.center();
                                let outer_r = rect.width() * 0.48;
                                let inner_r = rect.width() * 0.39;
                                let glow_alpha = if response.hovered() { 70 } else { 42 };
                                painter.circle_filled(
                                    center,
                                    outer_r,
                                    egui::Color32::from_rgba_unmultiplied(
                                        orb_color.r(),
                                        orb_color.g(),
                                        orb_color.b(),
                                        glow_alpha,
                                    ),
                                );
                                painter.circle_stroke(
                                    center,
                                    outer_r,
                                    egui::Stroke::new(2.0, orb_color),
                                );
                                painter.circle_filled(center, inner_r, orb_color);
                                painter.text(
                                    center,
                                    egui::Align2::CENTER_CENTER,
                                    orb_label,
                                    egui::FontId::proportional(15.0),
                                    egui::Color32::WHITE,
                                );
                            }
                            if response.clicked() {
                                if is_running {
                                    self.stop_vpn();
                                } else {
                                    self.start_vpn();
                                }
                            }
                            ui.add_space(6.0);
                            ui.label(
                                egui::RichText::new(self.cfg.active_route_summary())
                                    .size(12.0)
                                    .color(p.muted),
                            );
                            ui.add_space(8.0);
                        });
                        ui.separator();
                        ui.horizontal_wrapped(|ui| {

                            // Quick Country Selector
                            ui.label(egui::RichText::new("Exit Country:").color(p.muted));
                            let countries = self.country_options();
                            let selected_label = country_label(&self.cfg.psiphon_region);
                            egui::ComboBox::from_id_source("hero_country_combo")
                                .width(210.0)
                                .selected_text(selected_label)
                                .show_ui(ui, |ui| {
                                    for code in &countries {
                                        let lbl = country_label(code);
                                        if ui
                                            .selectable_value(
                                                &mut self.cfg.psiphon_region,
                                                code.clone(),
                                                lbl,
                                            )
                                            .changed()
                                        {
                                            self.cfg.save();
                                        }
                                    }
                                });

                            ui.separator();

                            if ui
                                .checkbox(&mut self.cfg.enable_system_proxy, "System Proxy")
                                .changed()
                            {
                                self.cfg.save();
                                if self.conn_state == ConnState::Connected {
                                    if self.cfg.enable_system_proxy && self.cfg.psiphon_mode_role == "off" {
                                        self.push_log("[sysproxy] Note: System Proxy requires Psiphon HTTP proxy (enable Psiphon mode).");
                                    } else if self.cfg.enable_http_proxy {
                                        match set_system_proxy(
                                            self.cfg.enable_system_proxy,
                                            self.cfg.http_port,
                                        ) {
                                            Ok(msg) => self.push_log(format!("[sysproxy] {msg}")),
                                            Err(e) => self.push_log(format!("[sysproxy] Error: {e}")),
                                        }
                                    }
                                }
                            }

                            if ui.button("Check Exit IP").clicked() {
                                self.trigger_ip_check();
                            }

                            if ui.button("Update Psiphon Servers").clicked() {
                                self.trigger_psiphon_update();
                            }
                        });

                        ui.add_space(8.0);
                        ui.horizontal_wrapped(|ui| {
                            ui.label(
                                egui::RichText::new(format!(
                                    "SOCKS5: 127.0.0.1:{}",
                                    self.cfg.active_socks_port()
                                ))
                                .monospace()
                                .color(p.text),
                            );
                            if self.cfg.enable_http_proxy {
                                ui.separator();
                                ui.label(
                                    egui::RichText::new(format!(
                                        "HTTP: 127.0.0.1:{}",
                                        self.cfg.http_port
                                    ))
                                    .monospace()
                                    .color(p.text),
                                );
                                ui.separator();
                                let sp_active = self.conn_state == ConnState::Connected
                                    && self.cfg.enable_system_proxy
                                    && self.cfg.psiphon_mode_role != "off";
                                ui.label(
                                    egui::RichText::new(if sp_active {
                                        format!("System Proxy: ON (127.0.0.1:{})", self.cfg.http_port)
                                    } else {
                                        "System Proxy: OFF".to_string()
                                    })
                                    .monospace()
                                    .color(if sp_active { p.success } else { p.muted }),
                                );
                            }
                            ui.separator();
                            ui.label(
                                egui::RichText::new(format!("Exit IP: {}", self.exit_ip_label))
                                    .color(p.muted),
                            );
                            ui.separator();
                            ui.label(egui::RichText::new(&self.status_line).color(p.muted));
                        });
                    });

                    ui.add_space(12.0);

                    // 2. Centered Settings Tabs Bar
                    ui.columns(4, |cols| {
                        let tabs = [
                            (SettingsTab::Protocols, "Protocols"),
                            (SettingsTab::Psiphon, "Psiphon & Country"),
                            (SettingsTab::Proxy, "Proxy & CLI Preview"),
                            (SettingsTab::Relay, "CF Relay (Optional)"),
                        ];
                        for (i, (tab, label)) in tabs.into_iter().enumerate() {
                            let active = self.tab == tab;
                            let btn = egui::Button::new(
                                egui::RichText::new(label)
                                    .color(if active { egui::Color32::WHITE } else { p.neutral_text })
                                    .strong(),
                            )
                            .min_size(egui::vec2(cols[i].available_width(), 34.0))
                            .fill(if active { p.primary } else { p.neutral_fill });
                            if cols[i].add(btn).clicked() {
                                self.tab = tab;
                            }
                        }
                    });

                    ui.add_space(10.0);

                    // 3. Full-Width Centered Active Settings Tab Card
                    card_frame(p).show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        ui.with_layout(egui::Layout::top_down(egui::Align::LEFT), |ui| match self.tab {
                            SettingsTab::Protocols => self.render_protocols_tab(ui, p),
                            SettingsTab::Psiphon => self.render_psiphon_tab(ui, p),
                            SettingsTab::Proxy => self.render_proxy_tab(ui, p),
                            SettingsTab::Relay => self.render_relay_tab(ui, p),
                        });
                    });
                    });
                });
            });
    }
}

impl OryvexPulseApp {
    fn render_protocols_tab(&mut self, ui: &mut egui::Ui, p: Palette) {
        ui.label(
            egui::RichText::new("Protocols & Tunnel Settings")
                .color(p.text)
                .strong()
                .size(15.0),
        );
        ui.add_space(8.0);

        let mut changed = false;
        egui::Grid::new("protocols_grid")
            .num_columns(2)
            .spacing([18.0, 10.0])
            .show(ui, |ui| {
                ui.label("Protocol:");
                egui::ComboBox::from_id_source("proto_combo")
                    .selected_text(&self.cfg.protocol)
                    .show_ui(ui, |ui| {
                        for val in ["masque", "wg", "gool", "mim", "wg-over-masque"] {
                            changed |= ui
                                .selectable_value(&mut self.cfg.protocol, val.to_string(), val)
                                .changed();
                        }
                    });
                ui.end_row();

                ui.label("Tunnel Transport:");
                egui::ComboBox::from_id_source("transport_combo")
                    .selected_text(&self.cfg.masque_transport)
                    .show_ui(ui, |ui| {
                        for (val, lbl) in [("h3", "HTTP/3 (QUIC)"), ("h2", "HTTP/2 (TCP)")] {
                            changed |= ui
                                .selectable_value(&mut self.cfg.masque_transport, val.to_string(), lbl)
                                .changed();
                        }
                    });
                ui.end_row();

                ui.label("TLS SNI:");
                changed |= ui
                    .add(egui::TextEdit::singleline(&mut self.cfg.masque_sni).desired_width(260.0))
                    .changed();
                ui.end_row();

                ui.label("TLS ClientHello Fragment:");
                ui.horizontal(|ui| {
                    changed |= ui
                        .checkbox(&mut self.cfg.fragment_enabled, "Enable --fragment")
                        .changed();
                    ui.label("Size:");
                    changed |= ui
                        .add(
                            egui::TextEdit::singleline(&mut self.cfg.fragment_size)
                                .desired_width(70.0),
                        )
                        .changed();
                    ui.label("Delay (ms):");
                    changed |= ui
                        .add(
                            egui::TextEdit::singleline(&mut self.cfg.fragment_delay)
                                .desired_width(70.0),
                        )
                        .changed();
                });
                ui.end_row();

                ui.label("Encrypted Client Hello (ECH):");
                ui.horizontal(|ui| {
                    changed |= ui
                        .checkbox(&mut self.cfg.ech_enabled, "Enable --ech auto")
                        .changed();
                });
                ui.end_row();

                if self.cfg.ech_enabled {
                    ui.label("ECH DoH DNS / Domain:");
                    ui.horizontal(|ui| {
                        changed |= ui
                            .add(
                                egui::TextEdit::singleline(&mut self.cfg.ech_dns)
                                    .desired_width(210.0),
                            )
                            .changed();
                        changed |= ui
                            .add(
                                egui::TextEdit::singleline(&mut self.cfg.ech_domain)
                                    .desired_width(170.0),
                            )
                            .changed();
                    });
                    ui.end_row();
                }

                ui.label("Endpoint Scan Mode:");
                egui::ComboBox::from_id_source("scan_combo")
                    .selected_text(&self.cfg.scan_mode)
                    .show_ui(ui, |ui| {
                        for val in ["turbo", "balanced", "thorough", "verified", "ironclad"] {
                            changed |= ui
                                .selectable_value(&mut self.cfg.scan_mode, val.to_string(), val)
                                .changed();
                        }
                    });
                ui.end_row();

                ui.label("Obfuscation (--noize):");
                egui::ComboBox::from_id_source("noize_combo")
                    .selected_text(&self.cfg.obfuscation)
                    .show_ui(ui, |ui| {
                        for val in [
                            "auto",
                            "off",
                            "light",
                            "firewall",
                            "balanced",
                            "gfw",
                            "aggressive",
                        ] {
                            changed |= ui
                                .selectable_value(&mut self.cfg.obfuscation, val.to_string(), val)
                                .changed();
                        }
                    });
                ui.end_row();

                ui.label("IP Version (--ip):");
                egui::ComboBox::from_id_source("ip_combo")
                    .selected_text(&self.cfg.ip_version)
                    .show_ui(ui, |ui| {
                        for val in ["v4", "v6", "both"] {
                            changed |= ui
                                .selectable_value(&mut self.cfg.ip_version, val.to_string(), val)
                                .changed();
                        }
                    });
                ui.end_row();

                ui.label("Custom Peer / DNS / Exit Loc:");
                ui.horizontal(|ui| {
                    changed |= ui
                        .add(
                            egui::TextEdit::singleline(&mut self.cfg.peer)
                                .hint_text("Peer ip:port (optional)")
                                .desired_width(150.0),
                        )
                        .changed();
                    changed |= ui
                        .add(
                            egui::TextEdit::singleline(&mut self.cfg.dns)
                                .hint_text("DNS (optional)")
                                .desired_width(120.0),
                        )
                        .changed();
                    changed |= ui
                        .add(
                            egui::TextEdit::singleline(&mut self.cfg.exit_loc)
                                .hint_text("Exit loc")
                                .desired_width(80.0),
                        )
                        .changed();
                });
                ui.end_row();

                ui.label("Quick Reconnect:");
                changed |= ui
                    .checkbox(&mut self.cfg.quick_reconnect, "Enable --quick-reconnect")
                    .changed();
                ui.end_row();
            });

        if changed {
            self.cfg.save();
        }
    }

    fn render_psiphon_tab(&mut self, ui: &mut egui::Ui, p: Palette) {
        ui.label(
            egui::RichText::new("Psiphon Country Routing & CDN Fronting")
                .color(p.text)
                .strong()
                .size(15.0),
        );
        ui.add_space(8.0);

        let mut changed = false;
        egui::Grid::new("psiphon_grid")
            .num_columns(2)
            .spacing([18.0, 10.0])
            .show(ui, |ui| {
                ui.label("Psiphon Mode Role:");
                egui::ComboBox::from_id_source("psiphon_role_combo")
                    .width(280.0)
                    .selected_text(match self.cfg.psiphon_mode_role.as_str() {
                        "chain" => "Chain: Protocol -> Psiphon (Country Exit)",
                        "reverse" => "Reverse: Psiphon -> Protocol (H2)",
                        "only" => "Psiphon Only (Direct)",
                        _ => "Off (Protocol Only)",
                    })
                    .show_ui(ui, |ui| {
                        for (val, lbl) in [
                            ("chain", "Chain: Protocol -> Psiphon (Country Exit)"),
                            ("reverse", "Reverse: Psiphon -> Protocol (H2)"),
                            ("only", "Psiphon Only (Direct)"),
                            ("off", "Off (Protocol Only)"),
                        ] {
                            changed |= ui
                                .selectable_value(
                                    &mut self.cfg.psiphon_mode_role,
                                    val.to_string(),
                                    lbl,
                                )
                                .changed();
                        }
                    });
                ui.end_row();

                ui.label("Target Country (--psiphon-region):");
                let countries = self.country_options();
                egui::ComboBox::from_id_source("psiphon_country_combo")
                    .width(240.0)
                    .selected_text(country_label(&self.cfg.psiphon_region))
                    .show_ui(ui, |ui| {
                        for code in &countries {
                            changed |= ui
                                .selectable_value(
                                    &mut self.cfg.psiphon_region,
                                    code.clone(),
                                    country_label(code),
                                )
                                .changed();
                        }
                    });
                ui.end_row();

                ui.label("Psiphon Transport (--psiphon-mode):");
                egui::ComboBox::from_id_source("psiphon_transport_combo")
                    .selected_text(&self.cfg.psiphon_transport)
                    .show_ui(ui, |ui| {
                        for (val, lbl) in [
                            ("auto", "Auto"),
                            ("cdn", "CDN Fronting Only"),
                            ("direct", "Direct Only"),
                        ] {
                            changed |= ui
                                .selectable_value(
                                    &mut self.cfg.psiphon_transport,
                                    val.to_string(),
                                    lbl,
                                )
                                .changed();
                        }
                    });
                ui.end_row();

                ui.label("CDN Fronting Sets:");
                ui.horizontal_wrapped(|ui| {
                    for (key, label) in ALL_CDN_SETS {
                        let mut enabled = self.cfg.psiphon_cdn_sets.iter().any(|s| s == key);
                        if ui.checkbox(&mut enabled, *label).changed() {
                            if enabled {
                                if !self.cfg.psiphon_cdn_sets.iter().any(|s| s == key) {
                                    self.cfg.psiphon_cdn_sets.push((*key).to_string());
                                }
                            } else {
                                self.cfg.psiphon_cdn_sets.retain(|s| s != key);
                            }
                            changed = true;
                        }
                    }
                });
                ui.end_row();

                ui.label("Custom CDN IPs (--psiphon-cdn-ips):");
                changed |= ui
                    .add(
                        egui::TextEdit::singleline(&mut self.cfg.psiphon_cdn_ips)
                            .hint_text("Comma-separated CDN edge IPs (optional)")
                            .desired_width(300.0),
                    )
                    .changed();
                ui.end_row();

                ui.label("Custom CDN SNI (--psiphon-cdn-sni):");
                changed |= ui
                    .add(
                        egui::TextEdit::singleline(&mut self.cfg.psiphon_cdn_sni)
                            .hint_text("Optional fronting SNI")
                            .desired_width(300.0),
                    )
                    .changed();
                ui.end_row();

                ui.label("Signed Server List:");
                ui.horizontal(|ui| {
                    changed |= ui
                        .checkbox(
                            &mut self.cfg.psiphon_bundled_list,
                            "Use verified psiphon_servers.dat",
                        )
                        .changed();
                    if ui.button("Download Latest Signed List").clicked() {
                        self.trigger_psiphon_update();
                    }
                });
                ui.end_row();
            });

        if changed {
            self.cfg.save();
        }
    }

    fn render_proxy_tab(&mut self, ui: &mut egui::Ui, p: Palette) {
        ui.label(
            egui::RichText::new("Local Listeners, System Proxy & Generated Core Command")
                .color(p.text)
                .strong()
                .size(15.0),
        );
        ui.add_space(8.0);

        let mut changed = false;
        egui::Grid::new("proxy_grid")
            .num_columns(2)
            .spacing([18.0, 10.0])
            .show(ui, |ui| {
                ui.label("Core SOCKS5 Port (--bind):");
                changed |= ui
                    .add(egui::DragValue::new(&mut self.cfg.bind_port).range(1024..=65535))
                    .changed();
                ui.end_row();

                ui.label("Psiphon Chain SOCKS5 Port (--psiphon-bind):");
                changed |= ui
                    .add(egui::DragValue::new(&mut self.cfg.psiphon_port).range(1024..=65535))
                    .changed();
                ui.end_row();

                ui.label("HTTP Proxy Port:");
                ui.horizontal(|ui| {
                    changed |= ui
                        .checkbox(&mut self.cfg.enable_http_proxy, "Enable HTTP Proxy")
                        .changed();
                    changed |= ui
                        .add(egui::DragValue::new(&mut self.cfg.http_port).range(1024..=65535))
                        .changed();
                });
                ui.end_row();

                ui.label("Log Level:");
                egui::ComboBox::from_id_source("log_level_combo")
                    .selected_text(&self.cfg.log_level)
                    .show_ui(ui, |ui| {
                        for lvl in ["info", "debug", "warn", "error"] {
                            changed |= ui
                                .selectable_value(&mut self.cfg.log_level, lvl.to_string(), lvl)
                                .changed();
                        }
                    });
                ui.end_row();
            });

        if changed {
            self.cfg.save();
        }

        ui.add_space(10.0);
        ui.label(egui::RichText::new("Generated Core CLI Preview:").color(p.muted));
        let preview_args = build_core_args(&self.cfg, None).join(" ");
        let mut preview = format!("oryvex-core {preview_args}");
        ui.add(
            egui::TextEdit::multiline(&mut preview)
                .font(egui::TextStyle::Monospace)
                .desired_rows(3)
                .desired_width(f32::INFINITY),
        );

        ui.add_space(8.0);
        if ui.button("Reset All Settings to Defaults").clicked() {
            let light = self.cfg.light_mode;
            self.cfg = PulseConfig::default();
            self.cfg.light_mode = light;
            self.cfg.save();
            self.push_log("[oryvexpulse] Settings reset to defaults (Protocol + Psiphon Chain).");
        }
    }

    fn render_relay_tab(&mut self, ui: &mut egui::Ui, p: Palette) {
        ui.label(
            egui::RichText::new("Cloudflare Relay (Optional)")
                .color(p.text)
                .strong()
                .size(15.0),
        );
        ui.add_space(4.0);
        ui.label(
            egui::RichText::new(
                "Optional personal Cloudflare Worker relay. When enabled, ECH DNS-over-HTTPS (--ech-dns) routes through your worker so ECH works even when UDP/53 or 1.1.1.1 is blocked. Your API token is used once to deploy and is never saved to disk.",
            )
            .color(p.muted)
            .size(12.0),
        );
        ui.add_space(10.0);

        let mut changed = false;
        egui::Grid::new("cf_relay_grid")
            .num_columns(2)
            .spacing([18.0, 10.0])
            .show(ui, |ui| {
                ui.label("Status:");
                changed |= ui
                    .checkbox(
                        &mut self.cfg.cf_relay_enabled,
                        "Enable Optional Cloudflare Relay",
                    )
                    .changed();
                ui.end_row();

                ui.label("Relay Worker URL:");
                ui.horizontal(|ui| {
                    changed |= ui
                        .add(
                            egui::TextEdit::singleline(&mut self.cfg.cf_relay_url)
                                .hint_text("https://oryvexpulse-relay.<subdomain>.workers.dev")
                                .desired_width(320.0),
                        )
                        .changed();
                    let testing = self.cf_test_rx.is_some();
                    if ui
                        .add_enabled(!testing, egui::Button::new(if testing { "Testing..." } else { "Test" }))
                        .clicked()
                    {
                        self.trigger_cf_test();
                    }
                });
                ui.end_row();

                ui.label("Worker Name:");
                changed |= ui
                    .add(
                        egui::TextEdit::singleline(&mut self.cfg.cf_worker_name)
                            .hint_text("oryvexpulse-relay")
                            .desired_width(220.0),
                    )
                    .changed();
                ui.end_row();

                ui.label("Cloudflare API Token:");
                ui.horizontal(|ui| {
                    ui.add(
                        egui::TextEdit::singleline(&mut self.cf_api_token)
                            .password(true)
                            .hint_text("Edit Cloudflare Workers token (not saved)")
                            .desired_width(260.0),
                    );
                    let deploying = self.cf_deploy_rx.is_some();
                    if ui
                        .add_enabled(
                            !deploying,
                            primary_button(
                                if deploying { "Deploying..." } else { "Deploy with Token" },
                                p.primary,
                            ),
                        )
                        .clicked()
                    {
                        self.trigger_cf_deploy();
                    }
                    if ui.button("Get Token").clicked() {
                        open_url("https://dash.cloudflare.com/profile/api-tokens");
                    }
                });
                ui.end_row();
            });

        if changed {
            self.cfg.save();
        }

        if !self.cf_status.is_empty() {
            ui.add_space(8.0);
            let st_color = if self.cf_status.contains("failed") || self.cf_status.contains("first") {
                p.warning
            } else {
                p.success
            };
            ui.label(egui::RichText::new(&self.cf_status).color(st_color).strong());
        }
    }
}
