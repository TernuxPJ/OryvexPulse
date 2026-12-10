use crate::args::build_aether_args;
use crate::config::AetherConfig;
use crate::psiphon::prepare_entries_file;
use std::io::{BufRead, BufReader};
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::mpsc::Sender;
use std::thread;

#[derive(Debug, Clone)]
pub enum CoreEvent {
    Log(String),
    Ready,
    Regions(Vec<String>),
    Exited(String),
}

pub struct CorePaths {
    pub aether_bin: PathBuf,
    pub psiphon_bin: PathBuf,
    pub psiphon_dat: PathBuf,
    pub work_dir: PathBuf,
}

impl CorePaths {
    pub fn discover() -> Self {
        let exe_dir = std::env::current_exe()
            .ok()
            .and_then(|p| p.parent().map(|d| d.to_path_buf()))
            .unwrap_or_else(|| PathBuf::from("."));

        let ext = if cfg!(windows) { ".exe" } else { "" };
        let aether_name = format!("aether{ext}");
        let psiphon_name = format!("psiphon-tunnel-core{ext}");

        let bin_aether = exe_dir.join("bin").join("aether");
        let aether_bin = if bin_aether.join(&aether_name).exists() {
            bin_aether.join(&aether_name)
        } else {
            exe_dir.join(&aether_name)
        };

        let psiphon_bin = if bin_aether.join(&psiphon_name).exists() {
            bin_aether.join(&psiphon_name)
        } else {
            exe_dir.join(&psiphon_name)
        };

        let psiphon_dat = if exe_dir.join("bin").join("psiphon_servers.dat").exists() {
            exe_dir.join("bin").join("psiphon_servers.dat")
        } else {
            exe_dir.join("psiphon_servers.dat")
        };

        let work_dir = exe_dir.join("aether-data");

        Self {
            aether_bin,
            psiphon_bin,
            psiphon_dat,
            work_dir,
        }
    }
}

pub struct AetherProcess {
    child: Child,
}

impl AetherProcess {
    pub fn start(cfg: &AetherConfig, tx: Sender<CoreEvent>) -> Result<Self, String> {
        let paths = CorePaths::discover();
        if !paths.aether_bin.exists() {
            return Err(format!(
                "Aether core binary not found at {}. Run scripts/fetch-aether-bundle.sh or download a release bundle.",
                paths.aether_bin.display()
            ));
        }

        let _ = std::fs::create_dir_all(&paths.work_dir);
        let psiphon_dir = paths.work_dir.join("psiphon-store");
        let _ = std::fs::create_dir_all(&psiphon_dir);

        let mut entries_path: Option<PathBuf> = None;
        if cfg.psiphon_mode_role != "off" && cfg.psiphon_bundled_list && paths.psiphon_dat.exists() {
            match prepare_entries_file(&paths.psiphon_dat, &paths.work_dir) {
                Ok((p, count, regions)) => {
                    let _ = tx.send(CoreEvent::Log(format!(
                        "[oryvex-aether] Verified psiphon_servers.dat: {count} servers across {} countries",
                        regions.len()
                    )));
                    if !regions.is_empty() {
                        let _ = tx.send(CoreEvent::Regions(regions));
                    }
                    entries_path = Some(p);
                }
                Err(e) => {
                    let _ = tx.send(CoreEvent::Log(format!(
                        "[oryvex-aether] Warning: bundled psiphon_servers.dat skipped ({e}); Psiphon will fetch live list."
                    )));
                }
            }
        }

        let args = build_aether_args(cfg, entries_path.as_deref());
        let _ = tx.send(CoreEvent::Log(format!(
            "[oryvex-aether] Launching: {} {}",
            paths.aether_bin.display(),
            args.join(" ")
        )));

        let mut cmd = Command::new(&paths.aether_bin);
        cmd.args(&args)
            .current_dir(&paths.work_dir)
            .env("AETHER_PSIPHON_DIR", &psiphon_dir)
            .stdout(Stdio::piped())
            .stderr(Stdio::piped());

        if paths.psiphon_bin.exists() {
            cmd.env("AETHER_PSIPHON_BIN", &paths.psiphon_bin);
        }

        #[cfg(target_os = "windows")]
        {
            use std::os::windows::process::CommandExt;
            const CREATE_NO_WINDOW: u32 = 0x08000000;
            cmd.creation_flags(CREATE_NO_WINDOW);
        }

        let mut child = cmd
            .spawn()
            .map_err(|e| format!("Failed to spawn Aether core: {e}"))?;

        if let Some(stdout) = child.stdout.take() {
            spawn_log_reader(stdout, tx.clone());
        }
        if let Some(stderr) = child.stderr.take() {
            spawn_log_reader(stderr, tx);
        }

        Ok(Self { child })
    }

    pub fn try_wait(&mut self) -> Option<String> {
        match self.child.try_wait() {
            Ok(Some(status)) => Some(format!("Core exited with status: {status}")),
            Ok(None) => None,
            Err(e) => Some(format!("Core wait error: {e}")),
        }
    }

    pub fn stop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}

impl Drop for AetherProcess {
    fn drop(&mut self) {
        self.stop();
    }
}

fn spawn_log_reader<R: std::io::Read + Send + 'static>(reader: R, tx: Sender<CoreEvent>) {
    thread::spawn(move || {
        let buf = BufReader::new(reader);
        for line in buf.lines().map_while(Result::ok) {
            let trimmed = line.trim();
            if trimmed.is_empty() {
                continue;
            }
            if let Some(regions) = parse_available_regions(trimmed) {
                let _ = tx.send(CoreEvent::Regions(regions));
            }
            let lower = trimmed.to_lowercase();
            if lower.contains("socks5") && (lower.contains("listening") || lower.contains("ready"))
                || lower.contains("psiphon") && lower.contains("connected")
                || lower.contains("tunnel established")
            {
                let _ = tx.send(CoreEvent::Ready);
            }
            let _ = tx.send(CoreEvent::Log(trimmed.to_string()));
        }
    });
}

fn parse_available_regions(line: &str) -> Option<Vec<String>> {
    if !line.contains("AvailableEgressRegions") {
        return None;
    }
    let mut regions = Vec::new();
    for token in line.split(|c: char| !c.is_ascii_alphanumeric()) {
        if token.len() == 2 && token.chars().all(|c| c.is_ascii_uppercase()) {
            if !regions.contains(&token.to_string()) {
                regions.push(token.to_string());
            }
        }
    }
    if regions.is_empty() {
        None
    } else {
        regions.sort();
        Some(regions)
    }
}

pub fn check_bundle_status() -> (bool, bool, bool, PathBuf) {
    let p = CorePaths::discover();
    (
        p.aether_bin.exists(),
        p.psiphon_bin.exists(),
        p.psiphon_dat.exists(),
        p.psiphon_dat,
    )
}
