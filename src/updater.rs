use serde_json::Value;
use std::io::{Read, Write};
use std::process::Command;
use std::sync::mpsc::Sender;
use std::time::Duration;

const RELEASES_API: &str = "https://api.github.com/repos/TernuxPJ/OryvexPulse/releases/latest";

#[derive(Debug, Clone)]
pub struct ReleaseUpdate {
    pub version: String,
    pub page_url: String,
    pub installer_url: Option<String>,
    pub installer_name: Option<String>,
}

#[derive(Debug, Clone)]
pub enum UpdateCheckOutcome {
    UpToDate(String),
    Available(ReleaseUpdate),
    Error(String),
}

#[derive(Debug, Clone)]
pub enum DownloadEvent {
    Progress { downloaded: u64, total: Option<u64> },
    Finished(String),
    Failed(String),
}

fn parse_semver(raw: &str) -> Option<(u64, u64, u64)> {
    let cleaned = raw.trim().trim_start_matches(['v', 'V']);
    let core = cleaned.split('-').next().unwrap_or(cleaned);
    let mut parts = core.split('.');
    let major = parts.next()?.parse::<u64>().ok()?;
    let minor = parts.next().unwrap_or("0").parse::<u64>().ok()?;
    let patch = parts.next().unwrap_or("0").parse::<u64>().ok()?;
    Some((major, minor, patch))
}

pub fn check_latest_release(current_version: &str) -> UpdateCheckOutcome {
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(12))
        .build();
    let resp = match agent
        .get(RELEASES_API)
        .set("User-Agent", &format!("OryvexPulse/{current_version}"))
        .set("Accept", "application/vnd.github+json")
        .call()
    {
        Ok(r) => r,
        Err(e) => return UpdateCheckOutcome::Error(format!("Update check failed: {e}")),
    };

    let json: Value = match resp.into_json() {
        Ok(v) => v,
        Err(e) => return UpdateCheckOutcome::Error(format!("Invalid release payload: {e}")),
    };

    if json.get("draft").and_then(Value::as_bool).unwrap_or(false)
        || json
            .get("prerelease")
            .and_then(Value::as_bool)
            .unwrap_or(false)
    {
        return UpdateCheckOutcome::UpToDate(current_version.to_string());
    }

    let tag = match json.get("tag_name").and_then(Value::as_str) {
        Some(t) => t.trim(),
        None => return UpdateCheckOutcome::Error("Missing tag_name in release".to_string()),
    };
    let latest_ver = tag.trim_start_matches(['v', 'V']).to_string();
    let page_url = json
        .get("html_url")
        .and_then(Value::as_str)
        .unwrap_or("https://github.com/TernuxPJ/OryvexPulse/releases/latest")
        .to_string();

    let (mut installer_url, mut installer_name) = (None, None);
    if let Some(assets) = json.get("assets").and_then(Value::as_array) {
        for asset in assets {
            let name = asset.get("name").and_then(Value::as_str).unwrap_or("");
            let dl = asset
                .get("browser_download_url")
                .and_then(Value::as_str)
                .unwrap_or("");
            if cfg!(target_os = "windows")
                && name.contains("Setup")
                && name.ends_with(".exe")
                && dl.starts_with("https://github.com/TernuxPJ/OryvexPulse/releases/download/")
            {
                installer_url = Some(dl.to_string());
                installer_name = Some(name.to_string());
                break;
            }
        }
    }

    let is_newer = match (parse_semver(current_version), parse_semver(&latest_ver)) {
        (Some(cur), Some(lat)) => lat > cur,
        _ => latest_ver != current_version,
    };

    if is_newer {
        UpdateCheckOutcome::Available(ReleaseUpdate {
            version: latest_ver,
            page_url,
            installer_url,
            installer_name,
        })
    } else {
        UpdateCheckOutcome::UpToDate(latest_ver)
    }
}

pub fn open_url(url: &str) {
    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x08000000;
        let _ = Command::new("cmd")
            .args(["/C", "start", "", url])
            .creation_flags(CREATE_NO_WINDOW)
            .spawn();
    }
    #[cfg(unix)]
    {
        let _ = Command::new("xdg-open").arg(url).spawn();
    }
}

pub fn download_and_launch_installer(url: &str, filename: &str, tx: &Sender<DownloadEvent>) {
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(20))
        .timeout_read(Duration::from_secs(60))
        .build();
    let resp = match agent
        .get(url)
        .set("User-Agent", "OryvexPulse-Updater")
        .call()
    {
        Ok(r) => r,
        Err(e) => {
            let _ = tx.send(DownloadEvent::Failed(format!("Download failed: {e}")));
            return;
        }
    };

    let total = resp
        .header("Content-Length")
        .and_then(|v| v.trim().parse::<u64>().ok())
        .filter(|&n| n > 0);
    let _ = tx.send(DownloadEvent::Progress {
        downloaded: 0,
        total,
    });

    let target_path = std::env::temp_dir().join(filename);
    let mut file = match std::fs::File::create(&target_path) {
        Ok(f) => f,
        Err(e) => {
            let _ = tx.send(DownloadEvent::Failed(format!("Write failed: {e}")));
            return;
        }
    };

    let mut reader = resp.into_reader().take(250 * 1024 * 1024);
    let mut buf = [0u8; 64 * 1024];
    let mut downloaded: u64 = 0;
    loop {
        match reader.read(&mut buf) {
            Ok(0) => break,
            Ok(n) => {
                if let Err(e) = file.write_all(&buf[..n]) {
                    let _ = tx.send(DownloadEvent::Failed(format!("Write failed: {e}")));
                    return;
                }
                downloaded += n as u64;
                let _ = tx.send(DownloadEvent::Progress { downloaded, total });
            }
            Err(e) => {
                let _ = tx.send(DownloadEvent::Failed(format!("Read failed: {e}")));
                return;
            }
        }
    }
    if let Err(e) = file.flush() {
        let _ = tx.send(DownloadEvent::Failed(format!("Flush failed: {e}")));
        return;
    }
    drop(file);

    if let Err(e) = Command::new(&target_path).spawn() {
        let _ = tx.send(DownloadEvent::Failed(format!(
            "Failed to launch installer: {e}"
        )));
        return;
    }

    let _ = tx.send(DownloadEvent::Finished(target_path.display().to_string()));
}
