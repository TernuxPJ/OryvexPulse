use crate::config::{PulseConfig, DEFAULT_ECH_DNS, DEFAULT_ECH_DOMAIN, DEFAULT_MASQUE_SNI};
use std::path::Path;

fn push_opt(args: &mut Vec<String>, flag: &str, value: &str) {
    let trimmed = value.trim();
    if !trimmed.is_empty() {
        args.push(flag.to_string());
        args.push(trimmed.to_string());
    }
}

/// Builds the exact command-line arguments for the MASQUE + Psiphon core engine.
pub fn build_core_args(cfg: &PulseConfig, psiphon_entries_path: Option<&Path>) -> Vec<String> {
    let mut args = Vec::new();
    let psiphon = cfg.psiphon_mode_role.as_str();
    let masque_over_h2 =
        cfg.over_masque() && (cfg.masque_transport == "h2" || psiphon == "reverse");

    // Primary tunnel bind address
    args.push("--bind".to_string());
    args.push(format!("127.0.0.1:{}", cfg.bind_port));

    // WARP / MASQUE protocol options (omitted only in psiphon-only mode)
    if psiphon != "only" {
        let core_proto = match cfg.protocol.as_str() {
            "wg-over-masque" => "gool",
            other => other,
        };
        args.push("--protocol".to_string());
        args.push(core_proto.to_string());

        if cfg.protocol == "gool" {
            args.push("--gool-classic".to_string());
        }

        args.push("--scan".to_string());
        args.push(cfg.scan_mode.clone());

        if cfg.obfuscation != "auto" && !masque_over_h2 {
            args.push("--noize".to_string());
            args.push(cfg.obfuscation.clone());
        }

        args.push("--ip".to_string());
        args.push(cfg.ip_version.clone());

        push_opt(&mut args, "--dns", &cfg.dns);
        push_opt(&mut args, "--exit-loc", &cfg.exit_loc);
        push_opt(&mut args, "--peer", &cfg.peer);

        if cfg.over_masque() {
            let sni = if cfg.masque_sni.trim().is_empty() {
                DEFAULT_MASQUE_SNI
            } else {
                cfg.masque_sni.trim()
            };
            args.push("--masque-sni".to_string());
            args.push(sni.to_string());

            if masque_over_h2 {
                args.push("--h2".to_string());
            }

            if cfg.fragment_enabled {
                args.push("--fragment".to_string());
                push_opt(&mut args, "--fragment-size", &cfg.fragment_size);
                push_opt(&mut args, "--fragment-delay", &cfg.fragment_delay);
            }

            if cfg.ech_enabled {
                args.push("--ech".to_string());
                args.push("auto".to_string());
                let relay_doh = if cfg.cf_relay_enabled && !cfg.cf_relay_url.trim().is_empty() {
                    Some(format!("{}/dns-query", cfg.cf_relay_url.trim().trim_end_matches('/')))
                } else {
                    None
                };
                let ech_dns = if let Some(ref r) = relay_doh {
                    r.as_str()
                } else if cfg.ech_dns.trim().is_empty() {
                    DEFAULT_ECH_DNS
                } else {
                    cfg.ech_dns.trim()
                };
                let ech_dom = if cfg.ech_domain.trim().is_empty() {
                    DEFAULT_ECH_DOMAIN
                } else {
                    cfg.ech_domain.trim()
                };
                args.push("--ech-dns".to_string());
                args.push(ech_dns.to_string());
                args.push("--ech-domain".to_string());
                args.push(ech_dom.to_string());
            }
        }

        args.push(if cfg.quick_reconnect {
            "--quick-reconnect".to_string()
        } else {
            "--no-quick-reconnect".to_string()
        });
    }

    // Psiphon chained / reverse / only options
    match psiphon {
        "chain" => {
            args.push("--psiphon".to_string());
            args.push("--psiphon-bind".to_string());
            args.push(format!("127.0.0.1:{}", cfg.psiphon_port));
            if cfg.enable_http_proxy {
                args.push("--psiphon-http".to_string());
                args.push(format!("127.0.0.1:{}", cfg.http_port));
            }
        }
        "reverse" => {
            args.push("--psiphon-reverse".to_string());
            args.push("--psiphon-bind".to_string());
            args.push("127.0.0.1:0".to_string());
            if cfg.enable_http_proxy {
                args.push("--http-proxy".to_string());
                args.push(format!("127.0.0.1:{}", cfg.http_port));
            }
        }
        "only" => {
            args.push("--psiphon-only".to_string());
            if cfg.enable_http_proxy {
                args.push("--psiphon-http".to_string());
                args.push(format!("127.0.0.1:{}", cfg.http_port));
            }
        }
        _ => {
            if cfg.enable_http_proxy {
                args.push("--http-proxy".to_string());
                args.push(format!("127.0.0.1:{}", cfg.http_port));
            }
        }
    }

    if psiphon != "off" {
        args.push("--psiphon-mode".to_string());
        args.push(cfg.psiphon_transport.clone());

        if cfg.psiphon_transport != "direct" {
            push_opt(&mut args, "--psiphon-cdn-ips", &cfg.psiphon_cdn_ips);
            if !cfg.psiphon_cdn_sets.is_empty() {
                args.push("--psiphon-cdn-sets".to_string());
                args.push(cfg.psiphon_cdn_sets.join(","));
            }
        }
        push_opt(&mut args, "--psiphon-cdn-sni", &cfg.psiphon_cdn_sni);

        let region = cfg.psiphon_region.trim().to_uppercase();
        if region.len() == 2 && region.chars().all(|c| c.is_ascii_alphabetic()) {
            args.push("--psiphon-region".to_string());
            args.push(region);
        }

        if cfg.psiphon_bundled_list {
            if let Some(entries) = psiphon_entries_path {
                args.push("--psiphon-server-entries".to_string());
                args.push(entries.to_string_lossy().to_string());
            }
        }
    }

    args.push("--log-level".to_string());
    args.push(cfg.log_level.clone());
    args
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    #[test]
    fn default_masque_plus_psiphon_chain_flags() {
        let mut cfg = PulseConfig::default();
        cfg.psiphon_region = "de".to_string();
        let entries = PathBuf::from("/tmp/psiphon_entries.txt");
        let args = build_core_args(&cfg, Some(&entries));

        assert!(args.contains(&"--protocol".to_string()));
        assert!(args.contains(&"masque".to_string()));
        assert!(args.contains(&"--masque-sni".to_string()));
        assert!(args.contains(&"chatgpt.com".to_string()));
        assert!(args.contains(&"--psiphon".to_string()));
        assert!(args.contains(&"--psiphon-bind".to_string()));
        assert!(args.contains(&"127.0.0.1:1821".to_string()));
        assert!(args.contains(&"--psiphon-region".to_string()));
        assert!(args.contains(&"DE".to_string()));
        assert!(args.contains(&"--psiphon-server-entries".to_string()));
    }

    #[test]
    fn reverse_psiphon_forces_h2_on_masque() {
        let mut cfg = PulseConfig::default();
        cfg.psiphon_mode_role = "reverse".to_string();
        cfg.masque_transport = "h3".to_string();
        let args = build_core_args(&cfg, None);

        assert!(args.contains(&"--psiphon-reverse".to_string()));
        assert!(args.contains(&"--h2".to_string()));
    }

    #[test]
    fn psiphon_only_omits_warp_protocol() {
        let mut cfg = PulseConfig::default();
        cfg.psiphon_mode_role = "only".to_string();
        let args = build_core_args(&cfg, None);

        assert!(args.contains(&"--psiphon-only".to_string()));
        assert!(!args.contains(&"--protocol".to_string()));
    }
}
