<p align="center">
  <img src="branding/oryvexpulse-icon-256.png" width="108" height="108" alt="OryvexPulse" />
</p>

<h1 align="center">OryvexPulse</h1>

<p align="center">
  <strong>Native Rust Desktop VPN Client Combining MASQUE + Psiphon Multi-Hop Tunneling</strong><br/>
  Ink Obsidian &amp; Royal Blue UI · Hero Connect Orb · MASQUE / WireGuard / Gool / MIM · Full Psiphon Country Routing · Windows &amp; Linux
</p>

<p align="center">
  <a href="https://github.com/TernuxPJ/OryvexPulse/releases/latest"><img src="https://img.shields.io/badge/Download-Latest%20Release-2F6BFF?style=for-the-badge" alt="Latest Release" /></a>
  <img src="https://img.shields.io/badge/Core-Rust%20%2B%20egui-0A101D?style=for-the-badge" alt="Rust + egui" />
  <img src="https://img.shields.io/badge/Tunnel-MASQUE%20%2B%20Psiphon-16A34A?style=for-the-badge" alt="MASQUE + Psiphon" />
  <img src="https://img.shields.io/badge/Platforms-Windows%20%7C%20Linux-1F2937?style=for-the-badge" alt="Windows and Linux" />
</p>

<p align="center">
  <a href="#overview">Overview</a> ·
  <a href="#tunnel-modes--protocols">Tunnel Modes</a> ·
  <a href="#system-architecture">Architecture</a> ·
  <a href="#core-engineering-highlights">Engineering</a> ·
  <a href="#hero-connect-orb--ui">Desktop UI</a> ·
  <a href="#repository-structure">Structure</a> ·
  <a href="#usage--build-from-source">Build &amp; Usage</a> ·
  <a href="#automated-ci--releases">CI/CD</a>
</p>

---

<p align="center">
  <img src=".github/assets/oryvexpulse-banner.webp" width="100%" alt="OryvexPulse Adaptive Multi-Route Desktop VPN Banner" />
</p>

## Overview

**OryvexPulse** is a native, lightweight **Rust + egui** desktop VPN client engineered for resilient circumvention on heavily filtered and DPI-monitored networks. It combines **MASQUE / WireGuard / Gool / MIM** outer carrier transports with an integrated **Psiphon** multi-hop tunnel and full **ISO country exit selection**, wrapped in a responsive **Ink Obsidian & Royal Blue** interface featuring a one-click **Hero Connect Orb**, automated Windows system proxy management, live exit IP verification, and zero-telemetry local execution.

### Key Capabilities at a Glance
- **Dual-Stage MASQUE + Psiphon Chaining:** Route Psiphon directly (`only`), chain Psiphon over a MASQUE / WireGuard / Gool / MIM carrier (`over`), or run the outer carrier standalone (`off`) with instant profile switching.
- **Full Country Exit Routing:** Pick from **Best / Fastest Auto** or lock egress to specific ISO-3166 countries with on-demand Psiphon server list refreshes.
- **OryvexVPN-Style Hero Connect Orb:** Centered interactive 124px glowing **CONNECT / CANCEL / DISCONNECT** orb with live state rings (Royal Blue idle, Amber connecting, Emerald active), route summary, and instant dark/light theme toggle.
- **Automated Windows System Proxy & Live Exit Check:** Configures and cleanly restores Windows HTTP/SOCKS system proxy settings on connect/disconnect and probes your real exit IP & country directly through the tunnel.
- **Zero-Runtime Native Binary:** Compiled to a single stripped Rust release executable (`LTO`, `opt-level = 3`, `panic = "abort"`) with bundled Inno Setup 6 Windows installer and automated GitHub Releases.

---

## Tunnel Modes & Protocols

### Supported Carrier & Psiphon Combinations

| Mode | Outer Carrier | Inner Tunnel | Best Use Case |
| --- | --- | --- | --- |
| **MASQUE + Psiphon** | HTTP/2 or HTTP/3 MASQUE (TCP/UDP) | Psiphon Multi-Hop | Maximum censorship resistance when UDP/QUIC or direct Psiphon is throttled |
| **WireGuard + Psiphon** | WireGuard / AmneziaWG | Psiphon Multi-Hop | High-throughput encrypted carrier with country-locked Psiphon exit |
| **Gool / MIM + Psiphon** | Double-hop WARP / MASQUE² | Psiphon Multi-Hop | Layered obfuscation across restrictive ISP edges |
| **Psiphon Only** | Direct | Psiphon Multi-Hop | Fast direct Psiphon exit with country selection and local HTTP/SOCKS5 proxy |
| **Carrier Only** | MASQUE / WireGuard / Gool / MIM | Disabled (`off`) | Low-latency direct edge tunnel without inner hop overhead |

### Local Proxy Endpoints

| Listener | Default Bind | Protocol | Usage |
| --- | --- | --- | --- |
| **SOCKS5 Proxy** | `127.0.0.1:8086` | SOCKS5 (TCP/UDP) | Browsers, Telegram, CLI tools, custom routing rules |
| **HTTP Proxy** | `127.0.0.1:8087` | HTTP / HTTPS CONNECT | Automatic Windows System Proxy & desktop apps |

---

## System Architecture

```mermaid
flowchart LR
    UI["OryvexPulse Native GUI
(Rust · eframe/egui · Hero Orb)"]
    CFG["Persistent Local Config
(PulseConfig JSON · Region · Carrier)"]
    PROC["Process Supervisor
(src/process.rs · Stdout/Stderr Pipe)"]
    CARRIER["Outer Carrier Engine
(MASQUE · WireGuard · Gool · MIM)"]
    PSIPHON["Psiphon Tunnel & Country Router
(src/psiphon.rs · Server List Sync)"]
    SYS["System Proxy & Exit Probe
(src/sysproxy.rs · WinINet / IP Check)"]
    NET["Filtered ISP / Censored Network
(Fragmented TLS · CDN Edge)"]

    UI --> CFG
    UI --> PROC
    PROC --> CARRIER
    CARRIER --> PSIPHON
    PSIPHON --> SYS
    CARRIER --> NET
```

---

## Core Engineering Highlights

### 1. Native Rust Process Supervision (`src/process.rs`)
- Spawns and monitors the bundled core engine asynchronously on dedicated background threads, streaming live log lines over bounded `mpsc` channels (`MAX_LOGS = 400`) without blocking the 60 FPS egui render loop.
- Automatically detects readiness signals, updates connection state transitions (`Disconnected → Connecting → Connected`), and cleanly terminates child processes on disconnect or window close.

### 2. Modular Argument & Profile Builder (`src/args.rs` & `src/config.rs`)
- Translates structured `PulseConfig` settings—carrier protocol, CDN endpoint set, scan mode, IPv4/IPv6 preference, TLS fragmentation, Psiphon role (`over` / `only` / `off`), and target country—into deterministic CLI arguments.
- Persists user preferences automatically to local JSON storage so your preferred country, carrier, and theme survive restarts.

### 3. Live Psiphon Server List Sync (`src/psiphon.rs`)
- Fetches and refreshes compressed Psiphon server lists over HTTPS/SOCKS using `ureq`, `flate2`, `base64`, and `sha2` integrity checks directly from the GUI without manual file editing.

### 4. Safe Windows System Proxy & Exit IP Verification (`src/sysproxy.rs`)
- Toggles Windows system proxy settings cleanly when connected and restores previous proxy state on disconnect or exit.
- Runs live exit-IP verification directly through the active local SOCKS5/HTTP tunnel so you can confirm your new public IP and country in one click.

---

## Hero Connect Orb & UI

- **Ink Obsidian & Royal Blue Palette:** Matte dark `#080A10` canvas, `#0E1320` bordered cards, `#2F6BFF` Royal Blue primary accent, `#16A34A` Emerald connected state, `#D97706` Amber connecting indicator, and full Light Mode toggle.
- **Hero Connect Card:** Centered circular **CONNECT / CANCEL / DISCONNECT** orb with hover glow, active route summary, inline **Exit Country** dropdown, and one-click **System Proxy** checkbox.
- **Tabbed Controls:** Clean separation across **MASQUE**, **Psiphon**, and **Proxy** tabs plus a live scrollable log console with **Clear** and **Copy Logs** actions.

---

## Repository Structure

```text
OryvexPulse/
├── .github/
│   ├── assets/
│   │   └── oryvexpulse-banner.webp   # Official Ink Obsidian README hero banner
│   └── workflows/
│       ├── ci.yml                    # Rust check & unit test CI on Ubuntu
│       └── auto-release.yml          # SemVer auto-tag, Windows/Linux build & GitHub Release
├── branding/
│   ├── oryvexpulse-icon-256.png      # Official app icon (256x256)
│   ├── oryvexpulse-icon-512.png      # High-DPI app icon (512x512)
│   ├── oryvexpulse-icon-64.rgba      # Embedded 64x64 RGBA window icon
│   ├── oryvexpulse-icon.ico          # Multi-size Windows icon
│   └── oryvexpulse-banner.png        # High-resolution PNG banner
├── installer/
│   └── windows/
│       └── OryvexPulse.iss           # Inno Setup 6 Windows installer script
├── scripts/
│   └── fetch-core-bundle.sh          # Core bundle fetcher for CI packaging
├── src/
│   ├── main.rs                       # Native egui app, Ink Obsidian theme & Hero Connect Orb
│   ├── args.rs                       # Core CLI argument builder
│   ├── config.rs                     # Persistent config, CDN sets & ISO country list
│   ├── process.rs                    # Async child process supervisor & bundle verification
│   ├── psiphon.rs                    # Psiphon server list downloader & decoder
│   └── sysproxy.rs                   # System proxy manager & tunnel exit-IP verifier
├── Cargo.toml                        # Rust package & release optimization profile
└── README.md                         # Project documentation
```

---

## Usage & Build from Source

### Download Prebuilt Release
1. Download the latest Windows installer (`OryvexPulse-Setup-x64.exe`) or portable archive from [GitHub Releases](https://github.com/TernuxPJ/OryvexPulse/releases/latest).
2. Launch **OryvexPulse**, choose your **Exit Country** (or leave on **Auto**), and click the **CONNECT** orb.
3. Enable **System Proxy** if you want all Windows browsers and desktop apps routed automatically.

### Build from Source (Rust 1.78+)
```bash
# Run unit tests & type checks
cargo check --all-targets
cargo test

# Build optimized native desktop release binary
cargo build --release
```

### Linux System Dependencies (Ubuntu / Debian)
```bash
sudo apt-get update
sudo apt-get install -y libx11-dev libxi-dev libgl1-mesa-dev   libxcb-render0-dev libxcb-shape0-dev libxcb-xfixes0-dev libxkbcommon-dev
```

---

## Automated CI & Releases

| Workflow | Trigger | Purpose |
| --- | --- | --- |
| [`.github/workflows/ci.yml`](.github/workflows/ci.yml) | Push to `main`, PRs, Manual | Runs `cargo check --all-targets` and `cargo test` on Ubuntu with Linux GUI libraries |
| [`.github/workflows/auto-release.yml`](.github/workflows/auto-release.yml) | Push to `main`, Manual (`patch`/`minor`/`major`) | Auto-bumps SemVer in `Cargo.toml`, bundles core assets, compiles Windows + Linux binaries, builds Inno Setup 6 installer, and publishes a GitHub Release |

---

## License

Licensed under **AGPL-3.0-or-later**. See [`LICENSE`](LICENSE) for full terms.
