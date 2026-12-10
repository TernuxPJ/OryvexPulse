use serde_json::Value;
use std::io::Read;
use std::process::Command;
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
        let _ = Command::new("cmd").args(["/C", "start", "", url]).spawn();
    }
    #[cfg(target_os = "macos")]
    {
        let _ = Command::new("open").arg(url).spawn();
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let _ = Command::new("xdg-open").arg(url).spawn();
    }
}

pub fn download_and_launch_installer(url: &str, filename: &str) -> Result<String, String> {
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(120))
        .build();
    let resp = agent
        .get(url)
        .set("User-Agent", "OryvexPulse-Updater")
        .call()
        .map_err(|e| format!("Download failed: {e}"))?;

    let mut bytes = Vec::new();
    resp.into_reader()
        .take(250 * 1024 * 1024)
        .read_to_end(&mut bytes)
        .map_err(|e| format!("Read failed: {e}"))?;

    let target_path = std::env::temp_dir().join(filename);
    std::fs::write(&target_path, &bytes).map_err(|e| format!("Write failed: {e}"))?;

    Command::new(&target_path)
        .spawn()
        .map_err(|e| format!("Failed to launch installer: {e}"))?;

    Ok(target_path.display().to_string())
}
