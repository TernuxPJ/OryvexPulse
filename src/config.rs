use serde::{Deserialize, Serialize};
use std::path::PathBuf;

pub const DEFAULT_MASQUE_SNI: &str = "chatgpt.com";
pub const DEFAULT_ECH_DNS: &str = "https://dns.google/dns-query";
pub const DEFAULT_ECH_DOMAIN: &str = "cloudflare-ech.com";

pub const ALL_CDN_SETS: &[(&str, &str)] = &[
    ("cloudflare", "Cloudflare"),
    ("fastly", "Fastly"),
    ("cloudfront", "CloudFront"),
    ("psiphon-akamai", "Akamai"),
    ("psiphon-bunny", "Bunny"),
    ("vercel", "Vercel"),
    ("github", "GitHub"),
    ("curated-fronting", "Curated Fronting"),
];

pub const KNOWN_COUNTRIES: &[(&str, &str)] = &[
    ("", "Auto (Best Available)"),
    ("DE", "Germany (DE)"),
    ("NL", "Netherlands (NL)"),
    ("US", "United States (US)"),
    ("GB", "United Kingdom (GB)"),
    ("FR", "France (FR)"),
    ("CA", "Canada (CA)"),
    ("CH", "Switzerland (CH)"),
    ("SE", "Sweden (SE)"),
    ("FI", "Finland (FI)"),
    ("NO", "Norway (NO)"),
    ("DK", "Denmark (DK)"),
    ("AT", "Austria (AT)"),
    ("BE", "Belgium (BE)"),
    ("ES", "Spain (ES)"),
    ("IT", "Italy (IT)"),
    ("PL", "Poland (PL)"),
    ("CZ", "Czechia (CZ)"),
    ("RO", "Romania (RO)"),
    ("BG", "Bulgaria (BG)"),
    ("HU", "Hungary (HU)"),
    ("IE", "Ireland (IE)"),
    ("PT", "Portugal (PT)"),
    ("EE", "Estonia (EE)"),
    ("LV", "Latvia (LV)"),
    ("SK", "Slovakia (SK)"),
    ("RS", "Serbia (RS)"),
    ("JP", "Japan (JP)"),
    ("SG", "Singapore (SG)"),
    ("AU", "Australia (AU)"),
    ("IN", "India (IN)"),
    ("BR", "Brazil (BR)"),
];

pub fn country_label(code: &str) -> String {
    if code.is_empty() {
        return "Auto (Best Available)".to_string();
    }
    for (c, name) in KNOWN_COUNTRIES {
        if c.eq_ignore_ascii_case(code) {
            return (*name).to_string();
        }
    }
    format!("Country ({})", code.to_uppercase())
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct PulseConfig {
    // Core Protocol & MASQUE Settings (PattN-compatible)
    pub protocol: String,          // masque | wg | gool | mim | wg-over-masque
    pub masque_transport: String,  // h3 | h2
    pub masque_sni: String,        // default: chatgpt.com
    pub fragment_enabled: bool,
    pub fragment_size: String,     // e.g. "10-30"
    pub fragment_delay: String,    // e.g. "10-20"
    pub ech_enabled: bool,
    pub ech_dns: String,
    pub ech_domain: String,
    pub scan_mode: String,         // turbo | balanced | thorough | verified | ironclad
    pub obfuscation: String,       // auto | off | light | firewall | balanced | gfw | aggressive
    pub ip_version: String,        // v4 | v6 | both
    pub dns: String,               // optional custom DNS
    pub peer: String,              // optional custom peer ip:port
    pub exit_loc: String,          // optional WARP exit loc
    pub quick_reconnect: bool,

    // Psiphon Integration (MASQUE + Psiphon Country Routing)
    pub psiphon_mode_role: String, // chain (default!) | reverse | only | off
    pub psiphon_region: String,    // "" = Auto, or 2-letter ISO code (DE, NL, US, ...)
    pub psiphon_transport: String, // auto | cdn | direct
    pub psiphon_cdn_sets: Vec<String>,
    pub psiphon_cdn_ips: String,
    pub psiphon_cdn_sni: String,
    pub psiphon_bundled_list: bool,

    // Local Listeners & System Proxy
    pub bind_port: u16,            // default 1819
    pub psiphon_port: u16,         // default 1821
    pub enable_http_proxy: bool,
    pub http_port: u16,            // default 1822
    pub enable_system_proxy: bool,
    pub log_level: String,         // info | debug | warn | error

    // UI Preferences
    pub light_mode: bool,
    pub remembered_regions: Vec<String>,
}

impl Default for PulseConfig {
    fn default() -> Self {
        Self {
            protocol: "masque".to_string(),
            masque_transport: "h3".to_string(),
            masque_sni: DEFAULT_MASQUE_SNI.to_string(),
            fragment_enabled: true,
            fragment_size: "10-30".to_string(),
            fragment_delay: "10-20".to_string(),
            ech_enabled: false,
            ech_dns: DEFAULT_ECH_DNS.to_string(),
            ech_domain: DEFAULT_ECH_DOMAIN.to_string(),
            scan_mode: "balanced".to_string(),
            obfuscation: "auto".to_string(),
            ip_version: "v4".to_string(),
            dns: String::new(),
            peer: String::new(),
            exit_loc: String::new(),
            quick_reconnect: true,

            psiphon_mode_role: "chain".to_string(),
            psiphon_region: String::new(),
            psiphon_transport: "auto".to_string(),
            psiphon_cdn_sets: vec![
                "cloudflare".to_string(),
                "fastly".to_string(),
                "cloudfront".to_string(),
            ],
            psiphon_cdn_ips: String::new(),
            psiphon_cdn_sni: String::new(),
            psiphon_bundled_list: true,

            bind_port: 1819,
            psiphon_port: 1821,
            enable_http_proxy: true,
            http_port: 1822,
            enable_system_proxy: false,
            log_level: "info".to_string(),

            light_mode: false,
            remembered_regions: Vec::new(),
        }
    }
}

impl PulseConfig {
    pub fn over_masque(&self) -> bool {
        matches!(self.protocol.as_str(), "masque" | "mim" | "wg-over-masque")
    }

    pub fn active_socks_port(&self) -> u16 {
        if self.psiphon_mode_role == "chain" {
            self.psiphon_port
        } else {
            self.bind_port
        }
    }

    pub fn active_route_summary(&self) -> String {
        let proto = match self.protocol.as_str() {
            "masque" => format!("MASQUE ({})", self.masque_transport.to_uppercase()),
            "wg" => "WireGuard".to_string(),
            "gool" => "WARP-in-WARP".to_string(),
            "mim" => "MASQUE-in-MASQUE".to_string(),
            "wg-over-masque" => "WG-over-MASQUE".to_string(),
            other => other.to_uppercase(),
        };
        let region = if self.psiphon_region.trim().is_empty() {
            "Auto".to_string()
        } else {
            self.psiphon_region.trim().to_uppercase()
        };
        match self.psiphon_mode_role.as_str() {
            "chain" => format!("{proto} -> Psiphon ({region})"),
            "reverse" => format!("Psiphon ({region}) -> {proto}"),
            "only" => format!("Psiphon Only ({region})"),
            _ => proto,
        }
    }

    pub fn writable_data_dir() -> PathBuf {
        // Prefer per-user writable data directory when installed in read-only locations (e.g. Program Files)
        if let Ok(exe) = std::env::current_exe() {
            if let Some(exe_dir) = exe.parent() {
                let probe = exe_dir.join(".oryvexpulse_write_test");
                if std::fs::write(&probe, b"ok").is_ok() {
                    let _ = std::fs::remove_file(&probe);
                    return exe_dir.to_path_buf();
                }
            }
        }

        #[cfg(target_os = "windows")]
        let base = std::env::var_os("LOCALAPPDATA")
            .or_else(|| std::env::var_os("APPDATA"))
            .map(PathBuf::from)
            .unwrap_or_else(std::env::temp_dir);

        #[cfg(target_os = "macos")]
        let base = std::env::var_os("HOME")
            .map(|h| PathBuf::from(h).join("Library").join("Application Support"))
            .unwrap_or_else(std::env::temp_dir);

        #[cfg(not(any(target_os = "windows", target_os = "macos")))]
        let base = std::env::var_os("XDG_DATA_HOME")
            .map(PathBuf::from)
            .or_else(|| std::env::var_os("HOME").map(|h| PathBuf::from(h).join(".local").join("share")))
            .unwrap_or_else(std::env::temp_dir);

        let dir = base.join("OryvexPulse");
        let _ = std::fs::create_dir_all(&dir);
        dir
    }

    pub fn config_path() -> PathBuf {
        Self::writable_data_dir().join("oryvexpulse-config.json")
    }

    pub fn load() -> Self {
        let path = Self::config_path();
        std::fs::read_to_string(path)
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default()
    }

    pub fn save(&self) {
        let path = Self::config_path();
        if let Ok(body) = serde_json::to_string_pretty(self) {
            let _ = std::fs::write(path, body);
        }
    }
}
