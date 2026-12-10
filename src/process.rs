use crate::args::build_core_args;
use crate::config::PulseConfig;
use crate::psiphon::prepare_entries_file;
use std::io::{BufRead, BufReader};
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::mpsc::Sender;
use std::thread;
use std::time::Duration;

#[derive(Debug, Clone)]
pub enum CoreEvent {
    Log(String),
    Ready,
    Regions(Vec<String>),
    Exited(String),
}

pub struct CorePaths {
    pub core_bin: PathBuf,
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
        let core_name = format!("oryvex-core{ext}");
        let psiphon_name = format!("psiphon-tunnel-core{ext}");

        let bin_core = exe_dir.join("bin").join("core");
        let core_bin = if bin_core.join(&core_name).exists() {
            bin_core.join(&core_name)
        } else {
            exe_dir.join(&core_name)
        };

        let psiphon_bin = if bin_core.join(&psiphon_name).exists() {
            bin_core.join(&psiphon_name)
        } else {
            exe_dir.join(&psiphon_name)
        };

        let data_dir = PulseConfig::writable_data_dir();
        let user_dat = data_dir.join("psiphon_servers.dat");
        let psiphon_dat = if user_dat.exists() {
            user_dat
        } else if exe_dir.join("bin").join("psiphon_servers.dat").exists() {
            exe_dir.join("bin").join("psiphon_servers.dat")
        } else {
            exe_dir.join("psiphon_servers.dat")
        };

        let work_dir = data_dir.join("pulse-data");

        Self {
            core_bin,
            psiphon_bin,
            psiphon_dat,
            work_dir,
        }
    }
}

pub struct PulseProcess {
    child: Child,
    psiphon_dir: PathBuf,
}

impl PulseProcess {
    pub fn start(cfg: &PulseConfig, tx: Sender<CoreEvent>) -> Result<Self, String> {
        let paths = CorePaths::discover();
        if !paths.core_bin.exists() {
            return Err(format!(
                "OryvexPulse core binary not found at {}. Run scripts/fetch-core-bundle.sh or download a release bundle.",
                paths.core_bin.display()
            ));
        }

        std::fs::create_dir_all(&paths.work_dir).map_err(|e| {
            format!(
                "Failed to create writable data directory {}: {e}",
                paths.work_dir.display()
            )
        })?;
        let psiphon_dir = paths.work_dir.join("psiphon-store");
        std::fs::create_dir_all(&psiphon_dir).map_err(|e| {
            format!(
                "Failed to create Psiphon store directory {}: {e}",
                psiphon_dir.display()
            )
        })?;

        // Clean any orphaned psiphon/lyrebird helper processes & stale boltdb lock before starting
        cleanup_helper_processes(None, &psiphon_dir);
        thread::sleep(Duration::from_millis(120));

        let mut entries_path: Option<PathBuf> = None;
        if cfg.psiphon_mode_role != "off" && cfg.psiphon_bundled_list && paths.psiphon_dat.exists() {
            match prepare_entries_file(&paths.psiphon_dat, &paths.work_dir) {
                Ok((p, count, regions)) => {
                    let _ = tx.send(CoreEvent::Log(format!(
                        "[oryvexpulse] Verified psiphon_servers.dat: {count} servers across {} countries",
                        regions.len()
                    )));
                    if !regions.is_empty() {
                        let _ = tx.send(CoreEvent::Regions(regions));
                    }
                    entries_path = Some(p);
                }
                Err(e) => {
                    let _ = tx.send(CoreEvent::Log(format!(
                        "[oryvexpulse] Warning: bundled psiphon_servers.dat skipped ({e}); Psiphon will fetch live list."
                    )));
                }
            }
        }

        let args = build_core_args(cfg, entries_path.as_deref());
        let _ = tx.send(CoreEvent::Log(format!(
            "[oryvexpulse] Launching: {} {}",
            paths.core_bin.display(),
            args.join(" ")
        )));

        let mut cmd = Command::new(&paths.core_bin);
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
            .map_err(|e| format!("Failed to spawn OryvexPulse core: {e}"))?;

        let wait_for_psiphon = cfg.psiphon_mode_role != "off";
        if let Some(stdout) = child.stdout.take() {
            spawn_log_reader(stdout, tx.clone(), wait_for_psiphon);
        }
        if let Some(stderr) = child.stderr.take() {
            spawn_log_reader(stderr, tx, wait_for_psiphon);
        }

        Ok(Self { child, psiphon_dir })
    }

    pub fn try_wait(&mut self) -> Option<String> {
        match self.child.try_wait() {
            Ok(Some(status)) => {
                cleanup_helper_processes(None, &self.psiphon_dir);
                Some(format!("Core exited with status: {status}"))
            }
            Ok(None) => None,
            Err(e) => Some(format!("Core wait error: {e}")),
        }
    }

    pub fn stop(&mut self) {
        let pid = self.child.id();
        cleanup_helper_processes(Some(pid), &self.psiphon_dir);
        let _ = self.child.kill();
        let _ = self.child.wait();
        // Give OS a brief moment to release boltdb file handles on Windows
        thread::sleep(Duration::from_millis(120));
        let _ = std::fs::remove_file(self.psiphon_dir.join("psiphon.boltdb.lock"));
    }
}

impl Drop for PulseProcess {
    fn drop(&mut self) {
        self.stop();
    }
}

fn cleanup_helper_processes(core_pid: Option<u32>, psiphon_dir: &Path) {
    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x08000000;

        if let Some(pid) = core_pid {
            let _ = Command::new("taskkill")
                .args(["/F", "/T", "/PID", &pid.to_string()])
                .creation_flags(CREATE_NO_WINDOW)
                .stdout(Stdio::null())
                .stderr(Stdio::null())
                .status();
        }
        let _ = Command::new("taskkill")
            .args(["/F", "/T", "/IM", "oryvex-core.exe", "/IM", "psiphon-tunnel-core.exe", "/IM", "lyrebird.exe"])
            .creation_flags(CREATE_NO_WINDOW)
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .status();
    }

    #[cfg(not(target_os = "windows"))]
    {
        let _ = core_pid;
        let _ = Command::new("pkill")
            .args(["-f", "oryvex-core"])
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .status();
        let _ = Command::new("pkill")
            .args(["-f", "psiphon-tunnel-core"])
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .status();
        let _ = Command::new("pkill")
            .args(["-f", "lyrebird"])
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .status();
    }

    let _ = std::fs::remove_file(psiphon_dir.join("psiphon.boltdb.lock"));
}

fn sanitize_log_line(line: &str) -> String {
    line.replace("Aether v", "OryvexPulse Core v")
        .replace("aether::", "pulse::")
        .replace(" aether]", " pulse]")
        .replace("aether-masque.toml", "pulse-masque.toml")
}

fn spawn_log_reader<R: std::io::Read + Send + 'static>(
    reader: R,
    tx: Sender<CoreEvent>,
    wait_for_psiphon: bool,
) {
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
            let is_ready = if wait_for_psiphon {
                lower.contains("psiphon is ready")
                    || (lower.contains("psiphon") && lower.contains("connected"))
            } else {
                (lower.contains("socks5") && (lower.contains("listening") || lower.contains("ready")))
                    || lower.contains("tunnel established")
            };
            if is_ready {
                let _ = tx.send(CoreEvent::Ready);
            }
            let _ = tx.send(CoreEvent::Log(sanitize_log_line(trimmed)));
        }
    });
}

fn parse_available_regions(line: &str) -> Option<Vec<String>> {
    let payload = if let Some(idx) = line.find("psiphon can leave from:") {
        &line[idx + "psiphon can leave from:".len()..]
    } else if line.contains("AvailableEgressRegions") {
        line
    } else {
        return None;
    };

    let mut regions = Vec::new();
    for token in payload.split(|c: char| !c.is_ascii_alphanumeric()) {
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
        p.core_bin.exists(),
        p.psiphon_bin.exists(),
        p.psiphon_dat.exists(),
        p.psiphon_dat,
    )
}
