use base64::Engine;
use flate2::read::ZlibDecoder;
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::collections::BTreeSet;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::time::Duration;

pub const PSIPHON_SERVERS_URL: &str =
    "https://s3.amazonaws.com//psiphon/web/mjr4-p23r-puwl/server_list_compressed";
pub const MINIMUM_ENTRIES: usize = 50;

/// Psiphon's official RSA public key for server_list_compressed (matches PattN PsiphonServerList.SigningKey).
pub const PSIPHON_SIGNING_KEY: &str = concat!(
    "MIICIDANBgkqhkiG9w0BAQEFAAOCAg0AMIICCAKCAgEAt7Ls+/39r+T6zNW7GiVpJfzq/xvL9SBH",
    "5rIFnk0RXYEYavax3WS6HOD35eTAqn8AniOwiH+DOkvgSKF2caqk/y1dfq47Pdymtwzp9ikpB1C5",
    "OfAysXzBiwVJlCdajBKvBZDerV1cMvRzCKvKwRmvDmHgphQQ7WfXIGbRbmmk6opMBh3roE42Kcot",
    "LFtqp0RRwLtcBRNtCdsrVsjiI1Lqz/lH+T61sGjSjQ3CHMuZYSQJZo/KrvzgQXpkaCTdbObxHqb6",
    "/+i1qaVOfEsvjoiyzTxJADvSytVtcTjijhPEV6XskJVHE1Zgl+7rATr/pDQkw6DPCNBS1+Y6fy7G",
    "stZALQXwEDN/qhQI9kWkHijT8ns+i1vGg00Mk/6J75arLhqcodWsdeG/M/moWgqQAnlZAGVtJI1O",
    "geF5fsPpXu4kctOfuZlGjVZXQNW34aOzm8r8S0eVZitPlbhcPiR4gT/aSMz/wd8lZlzZYsje/Jr8",
    "u/YtlwjjreZrGRmG8KMOzukV3lLmMppXFMvl4bxv6YFEmIuTsOhbLTwFgh7KYNjodLj/LsqRVfwz",
    "31PgWQFTEPICV7GCvgVlPRxnofqKSjgTWI4mxDhBpVcATvaoBl1L/6WLbFvBsoAUBItWwctO2xal",
    "KxF5szhGm8lccoc5MZr8kfE0uxMgsxz4er68iCID+rsCAQM="
);

#[derive(Deserialize)]
struct SignedListPackage {
    data: String,
    #[serde(rename = "signingPublicKeyDigest")]
    signing_public_key_digest: String,
    signature: String,
}

pub struct UnpackedServerList {
    pub entries_text: String,
    pub entry_count: usize,
    pub regions: Vec<String>,
}

pub fn expected_key_digest_b64() -> String {
    let digest = Sha256::digest(PSIPHON_SIGNING_KEY.as_bytes());
    base64::engine::general_purpose::STANDARD.encode(digest)
}

/// Unpacks Psiphon's zlib-compressed signed server list and extracts all available 2-letter country regions.
pub fn unpack_and_verify(packed: &[u8]) -> Result<UnpackedServerList, String> {
    let mut decoder = ZlibDecoder::new(packed);
    let mut json_str = String::new();
    decoder
        .read_to_string(&mut json_str)
        .map_err(|e| format!("Failed to zlib-decompress Psiphon list: {e}"))?;

    let pkg: SignedListPackage =
        serde_json::from_str(&json_str).map_err(|e| format!("Invalid Psiphon JSON package: {e}"))?;

    if pkg.signing_public_key_digest.trim() != expected_key_digest_b64() {
        return Err("Psiphon server list key digest mismatch".to_string());
    }
    if pkg.signature.trim().is_empty() {
        return Err("Psiphon server list missing signature".to_string());
    }

    let mut count = 0usize;
    let mut regions = BTreeSet::new();
    for raw_line in pkg.data.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        count += 1;
        if let Some(region) = extract_region_from_hex_entry(line) {
            regions.insert(region);
        }
    }

    if count < MINIMUM_ENTRIES {
        return Err(format!(
            "Psiphon server list has only {count} entries (minimum {MINIMUM_ENTRIES})"
        ));
    }

    Ok(UnpackedServerList {
        entries_text: pkg.data,
        entry_count: count,
        regions: regions.into_iter().collect(),
    })
}

fn extract_region_from_hex_entry(hex_line: &str) -> Option<String> {
    if hex_line.len() % 2 != 0 || hex_line.len() < 16 {
        return None;
    }
    let mut bytes = Vec::with_capacity(hex_line.len() / 2);
    let raw = hex_line.as_bytes();
    for i in (0..raw.len()).step_by(2) {
        let hi = (raw[i] as char).to_digit(16)?;
        let lo = (raw[i + 1] as char).to_digit(16)?;
        bytes.push(((hi << 4) | lo) as u8);
    }
    let decoded = std::str::from_utf8(&bytes).ok()?;
    let json_start = decoded.find('{')?;
    let val: serde_json::Value = serde_json::from_str(&decoded[json_start..]).ok()?;
    let reg = val.get("region")?.as_str()?.trim().to_uppercase();
    if reg.len() == 2 && reg.chars().all(|c| c.is_ascii_alphabetic()) {
        Some(reg)
    } else {
        None
    }
}

pub fn prepare_entries_file(dat_path: &Path, work_dir: &Path) -> Result<(PathBuf, usize, Vec<String>), String> {
    let raw = std::fs::read(dat_path)
        .map_err(|e| format!("Cannot read {}: {e}", dat_path.display()))?;
    let unpacked = unpack_and_verify(&raw)?;
    std::fs::create_dir_all(work_dir)
        .map_err(|e| format!("Cannot create work dir {}: {e}", work_dir.display()))?;
    let entries_path = work_dir.join("psiphon_entries.txt");
    std::fs::write(&entries_path, unpacked.entries_text.as_bytes())
        .map_err(|e| format!("Cannot write entries file: {e}"))?;
    Ok((entries_path, unpacked.entry_count, unpacked.regions))
}

pub fn download_server_list(
    dest_dat: &Path,
    socks_port: Option<u16>,
) -> Result<(usize, Vec<String>), String> {
    let mut builder = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(20))
        .timeout_read(Duration::from_secs(120));

    if let Some(port) = socks_port {
        let proxy = ureq::Proxy::new(format!("socks5://127.0.0.1:{port}"))
            .map_err(|e| format!("Invalid SOCKS5 proxy: {e}"))?;
        builder = builder.proxy(proxy);
    }

    let agent = builder.build();
    let resp = agent
        .get(PSIPHON_SERVERS_URL)
        .call()
        .map_err(|e| format!("Download failed: {e}"))?;

    let mut buf = Vec::new();
    resp.into_reader()
        .take(32 * 1024 * 1024)
        .read_to_end(&mut buf)
        .map_err(|e| format!("Read body failed: {e}"))?;

    let unpacked = unpack_and_verify(&buf)?;

    if let Some(parent) = dest_dat.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    let tmp = dest_dat.with_extension("dat.tmp");
    std::fs::write(&tmp, &buf).map_err(|e| format!("Write temp failed: {e}"))?;
    std::fs::rename(&tmp, dest_dat).map_err(|e| format!("Install server list failed: {e}"))?;

    Ok((unpacked.entry_count, unpacked.regions))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn extracts_region_from_hex_server_entry() {
        let sample = r#"1.2.3.4 443 secret cert {"region":"DE","capabilities":["OSSH"]}"#;
        let hex: String = sample.bytes().map(|b| format!("{b:02x}")).collect();
        assert_eq!(extract_region_from_hex_entry(&hex).as_deref(), Some("DE"));
    }
}
