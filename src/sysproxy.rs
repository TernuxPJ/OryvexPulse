use serde::Deserialize;
use std::time::Duration;

#[derive(Debug, Clone, Deserialize)]
pub struct MyIpInfo {
    pub ip: Option<String>,
    pub country: Option<String>,
    pub city: Option<String>,
    pub asn: Option<String>,
    pub org: Option<String>,
}

/// Checks current exit IP and country through the local SOCKS5 proxy using myip.oryvex.top/api.
pub fn check_exit_ip(socks_port: u16) -> Result<String, String> {
    let proxy = ureq::Proxy::new(format!("socks5://127.0.0.1:{socks_port}"))
        .map_err(|e| format!("SOCKS5 proxy error: {e}"))?;
    let agent = ureq::AgentBuilder::new()
        .proxy(proxy)
        .timeout_connect(Duration::from_secs(12))
        .timeout_read(Duration::from_secs(15))
        .build();

    let resp = agent
        .get("https://myip.oryvex.top/api")
        .set("Accept", "application/json")
        .call()
        .map_err(|e| format!("IP probe failed: {e}"))?;

    let info: MyIpInfo = resp
        .into_json()
        .map_err(|e| format!("Invalid GeoIP JSON: {e}"))?;

    let ip = info.ip.unwrap_or_else(|| "unknown".to_string());
    let country = info.country.unwrap_or_else(|| "??".to_string());
    let city = info.city.unwrap_or_default();
    if city.is_empty() {
        Ok(format!("{ip} ({country})"))
    } else {
        Ok(format!("{ip} ({country} · {city})"))
    }
}

#[cfg(target_os = "windows")]
pub fn set_system_proxy(enable: bool, http_port: u16) -> Result<String, String> {
    use std::process::Command;
    let script = if enable {
        format!(
            r#"
$path = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings'
Set-ItemProperty -Path $path -Name ProxyEnable -Value 1
Set-ItemProperty -Path $path -Name ProxyServer -Value '127.0.0.1:{http_port}'
Set-ItemProperty -Path $path -Name ProxyOverride -Value 'localhost;127.*;10.*;192.168.*;<local>'
"#
        )
    } else {
        r#"
$path = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings'
Set-ItemProperty -Path $path -Name ProxyEnable -Value 0
"#
        .to_string()
    };

    let status = Command::new("powershell")
        .args(["-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", &script])
        .status()
        .map_err(|e| format!("Failed to update Windows system proxy: {e}"))?;

    if status.success() {
        Ok(if enable {
            format!("System proxy enabled (127.0.0.1:{http_port})")
        } else {
            "System proxy disabled".to_string()
        })
    } else {
        Err("Windows proxy update returned non-zero status".to_string())
    }
}

#[cfg(target_os = "macos")]
pub fn set_system_proxy(enable: bool, http_port: u16) -> Result<String, String> {
    use std::process::Command;
    let out = Command::new("networksetup")
        .arg("-listallnetworkservices")
        .output()
        .map_err(|e| format!("networksetup failed: {e}"))?;
    let services = String::from_utf8_lossy(&out.stdout);
    for svc in services.lines().skip(1) {
        let svc = svc.trim();
        if svc.is_empty() || svc.starts_with('*') {
            continue;
        }
        if enable {
            let _ = Command::new("networksetup")
                .args(["-setwebproxy", svc, "127.0.0.1", &http_port.to_string()])
                .status();
            let _ = Command::new("networksetup")
                .args(["-setsecurewebproxy", svc, "127.0.0.1", &http_port.to_string()])
                .status();
        } else {
            let _ = Command::new("networksetup")
                .args(["-setwebproxystate", svc, "off"])
                .status();
            let _ = Command::new("networksetup")
                .args(["-setsecurewebproxystate", svc, "off"])
                .status();
        }
    }
    Ok(if enable {
        format!("macOS system proxy enabled (127.0.0.1:{http_port})")
    } else {
        "macOS system proxy disabled".to_string()
    })
}

#[cfg(target_os = "linux")]
pub fn set_system_proxy(enable: bool, http_port: u16) -> Result<String, String> {
    use std::process::Command;
    if enable {
        let _ = Command::new("gsettings")
            .args(["set", "org.gnome.system.proxy", "mode", "manual"])
            .status();
        let _ = Command::new("gsettings")
            .args(["set", "org.gnome.system.proxy.http", "host", "127.0.0.1"])
            .status();
        let _ = Command::new("gsettings")
            .args(["set", "org.gnome.system.proxy.http", "port", &http_port.to_string()])
            .status();
        let _ = Command::new("gsettings")
            .args(["set", "org.gnome.system.proxy.https", "host", "127.0.0.1"])
            .status();
        let _ = Command::new("gsettings")
            .args(["set", "org.gnome.system.proxy.https", "port", &http_port.to_string()])
            .status();
        Ok(format!("Linux system proxy enabled (127.0.0.1:{http_port})"))
    } else {
        let _ = Command::new("gsettings")
            .args(["set", "org.gnome.system.proxy", "mode", "none"])
            .status();
        Ok("Linux system proxy disabled".to_string())
    }
}
