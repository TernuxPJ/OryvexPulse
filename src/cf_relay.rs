use serde_json::Value;
use std::time::{Duration, Instant};

const CF_API_ROOT: &str = "https://api.cloudflare.com/client/v4";
pub const RELAY_WORKER_JS: &str = include_str!("../cloudflare-relay/worker.js");

fn sanitize_worker_name(raw: &str) -> String {
    let cleaned: String = raw
        .trim()
        .to_lowercase()
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' {
                c
            } else {
                '-'
            }
        })
        .collect();
    let trimmed = cleaned.trim_matches('-').to_string();
    if trimmed.is_empty() {
        "oryvexpulse-relay".to_string()
    } else {
        trimmed
    }
}

fn cf_error(prefix: &str, err: ureq::Error) -> String {
    match err {
        ureq::Error::Status(code, resp) => {
            let body = resp.into_string().unwrap_or_default();
            if let Ok(v) = serde_json::from_str::<Value>(&body) {
                if let Some(msg) = v
                    .get("errors")
                    .and_then(Value::as_array)
                    .and_then(|a| a.first())
                    .and_then(|e| e.get("message"))
                    .and_then(Value::as_str)
                {
                    return format!("{prefix} (HTTP {code}): {msg}");
                }
            }
            format!("{prefix} (HTTP {code})")
        }
        ureq::Error::Transport(t) => format!("{prefix}: {t}"),
    }
}

/// Deploys `cloudflare-relay/worker.js` directly to the user's Cloudflare account using
/// a one-time API Token (never persisted to disk) and returns the live `workers.dev` URL.
pub fn deploy_cloudflare_relay(api_token: &str, worker_name: &str) -> Result<String, String> {
    let token = api_token.trim();
    if token.is_empty() {
        return Err("Cloudflare API token is required.".to_string());
    }
    let name = sanitize_worker_name(worker_name);
    let auth = format!("Bearer {token}");
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(25))
        .build();

    // 1. Discover Account ID
    let acct_json: Value = agent
        .get(&format!("{CF_API_ROOT}/accounts?per_page=20"))
        .set("Authorization", &auth)
        .call()
        .map_err(|e| cf_error("Cloudflare account lookup failed", e))?
        .into_json()
        .map_err(|e| format!("Invalid Cloudflare accounts JSON: {e}"))?;

    let account_id = acct_json
        .get("result")
        .and_then(Value::as_array)
        .and_then(|arr| arr.first())
        .and_then(|a| a.get("id"))
        .and_then(Value::as_str)
        .ok_or_else(|| {
            "No Cloudflare account found for this token (needs Account Settings: Read & Workers Scripts: Edit)."
                .to_string()
        })?
        .to_string();

    // 2. Discover or claim workers.dev subdomain
    let sub_url = format!("{CF_API_ROOT}/accounts/{account_id}/workers/subdomain");
    let subdomain = match agent.get(&sub_url).set("Authorization", &auth).call() {
        Ok(resp) => {
            let v: Value = resp
                .into_json()
                .map_err(|e| format!("Invalid subdomain JSON: {e}"))?;
            v.get("result")
                .and_then(|r| r.get("subdomain"))
                .and_then(Value::as_str)
                .map(|s| s.to_string())
        }
        Err(_) => None,
    };

    let subdomain = match subdomain {
        Some(s) if !s.trim().is_empty() => s,
        _ => {
            let candidate = format!(
                "oryvex-{}",
                &account_id
                    .chars()
                    .take(8)
                    .collect::<String>()
                    .to_lowercase()
            );
            let resp = agent
                .put(&sub_url)
                .set("Authorization", &auth)
                .send_json(serde_json::json!({ "subdomain": candidate }))
                .map_err(|e| cf_error("Could not claim workers.dev subdomain", e))?;
            let v: Value = resp
                .into_json()
                .map_err(|e| format!("Invalid subdomain claim JSON: {e}"))?;
            v.get("result")
                .and_then(|r| r.get("subdomain"))
                .and_then(Value::as_str)
                .unwrap_or(&candidate)
                .to_string()
        }
    };

    // 3. Upload ES Module worker script via multipart/form-data
    let boundary = "----OryvexPulseCFBoundary942671";
    let metadata = serde_json::json!({
        "main_module": "worker.js",
        "compatibility_date": "2025-01-01"
    })
    .to_string();

    let mut body = Vec::new();
    body.extend_from_slice(
        format!(
            "--{boundary}\r\nContent-Disposition: form-data; name=\"metadata\"\r\nContent-Type: application/json\r\n\r\n{metadata}\r\n"
        )
        .as_bytes(),
    );
    body.extend_from_slice(
        format!(
            "--{boundary}\r\nContent-Disposition: form-data; name=\"worker.js\"; filename=\"worker.js\"\r\nContent-Type: application/javascript+module\r\n\r\n"
        )
        .as_bytes(),
    );
    body.extend_from_slice(RELAY_WORKER_JS.as_bytes());
    body.extend_from_slice(format!("\r\n--{boundary}--\r\n").as_bytes());

    let upload_url = format!("{CF_API_ROOT}/accounts/{account_id}/workers/scripts/{name}");
    agent
        .put(&upload_url)
        .set("Authorization", &auth)
        .set(
            "Content-Type",
            &format!("multipart/form-data; boundary={boundary}"),
        )
        .send_bytes(&body)
        .map_err(|e| cf_error("Worker script upload failed", e))?;

    // 4. Enable workers.dev route
    let enable_url =
        format!("{CF_API_ROOT}/accounts/{account_id}/workers/scripts/{name}/subdomain");
    agent
        .post(&enable_url)
        .set("Authorization", &auth)
        .send_json(serde_json::json!({ "enabled": true }))
        .map_err(|e| cf_error("Enabling workers.dev route failed", e))?;

    Ok(format!("https://{name}.{subdomain}.workers.dev"))
}

pub fn test_relay_health(relay_url: &str) -> Result<u128, String> {
    let base = relay_url.trim().trim_end_matches('/');
    if !base.starts_with("https://") && !base.starts_with("http://") {
        return Err("Relay URL must start with https://".to_string());
    }
    let url = format!("{base}/?health=1");
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(10))
        .build();
    let t0 = Instant::now();
    let resp = agent
        .get(&url)
        .set("User-Agent", "OryvexPulse-HealthCheck")
        .call()
        .map_err(|e| format!("Relay unreachable: {e}"))?;
    let v: Value = resp
        .into_json()
        .map_err(|e| format!("Invalid health response: {e}"))?;
    if v.get("ok").and_then(Value::as_bool) == Some(true) {
        Ok(t0.elapsed().as_millis())
    } else {
        Err("Relay responded but health check returned ok=false".to_string())
    }
}
