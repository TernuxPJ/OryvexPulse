<p align="center">
  <img src="branding/oryvexpulse-icon-256.png" width="108" height="108" alt="OryvexPulse" />
</p>

<h1 align="center">OryvexPulse</h1>

<p align="center">
  <strong>Cross-Platform Native Proxy &amp; Multi-Hop Tunnel Client Combining MASQUE + Psiphon Routing</strong><br/>
  Ink Obsidian &amp; Royal Blue UI · Hero Connect Orb · MASQUE / WireGuard / Gool / MIM · Full Psiphon Country Routing · Windows, Linux &amp; Android
</p>

<p align="center">
  <a href="https://github.com/TernuxPJ/OryvexPulse/releases/latest"><img src="https://img.shields.io/badge/Download-Latest%20Release-2F6BFF?style=for-the-badge" alt="Latest Release" /></a>
  <img src="https://img.shields.io/badge/Core-Rust%20%2B%20egui%20%2B%20Android-0A101D?style=for-the-badge" alt="Rust + egui + Android" />
  <img src="https://img.shields.io/badge/Tunnel-MASQUE%20%2B%20Psiphon-16A34A?style=for-the-badge" alt="MASQUE + Psiphon" />
  <img src="https://img.shields.io/badge/Platforms-Windows%20%7C%20Linux%20%7C%20Android-1F2937?style=for-the-badge" alt="Windows, Linux and Android" />
</p>

<p align="center">
  <a href="#overview">Overview</a> ·
  <a href="#tunnel-modes--protocols">Tunnel Modes</a> ·
  <a href="#system-architecture">Architecture</a> ·
  <a href="#core-engineering-highlights">Engineering</a> ·
  <a href="#hero-connect-orb--ui">Cross-Platform UI</a> ·
  <a href="#repository-structure">Structure</a> ·
  <a href="#usage--build-from-source">Build &amp; Usage</a> ·
  <a href="#automated-ci--releases">CI/CD</a>
</p>

---

<p align="center">
  <img src=".github/assets/oryvexpulse-banner.webp" width="100%" alt="OryvexPulse MASQUE and Psiphon Cross-Platform Proxy Banner" />
</p>

## Overview

**OryvexPulse** is a native, lightweight cross-platform (**Windows, Linux, and Android**) proxy and multi-hop tunnel client engineered for resilient circumvention on heavily filtered and DPI-monitored networks. It combines **MASQUE / WireGuard / Gool / MIM** outer carrier transports with an integrated **Psiphon** multi-hop tunnel and full **ISO country exit selection**, wrapped in a responsive **Ink Obsidian & Royal Blue** interface (native **Rust + egui** on Windows & Linux, and native **Kotlin + Aether Core + `hev-socks5-tunnel`** whole-device TUN routing on Android) featuring a one-click **Hero Connect Orb**, automated Windows system proxy management, live exit IP verification, in-app update checks, and zero-telemetry local execution.

### Key Capabilities at a Glance
- **Dual-Stage MASQUE + Psiphon Chaining:** Route Psiphon directly (`only`), chain Psiphon over a MASQUE / WireGuard / Gool / MIM carrier (`over`), or run the outer carrier standalone (`off`) with instant profile switching.
- **Full Country Exit Routing:** Pick from **Best / Fastest Auto** or lock egress to specific ISO-3166 countries with on-demand Psiphon server list refreshes.
- **OryvexVPN-Style Hero Connect Orb:** Centered interactive glowing **CONNECT / CANCEL / DISCONNECT** orb with live state rings (Royal Blue idle, Amber connecting, Emerald active), route summary, and instant dark/light theme toggle across desktop and Android.
- **Automated Windows System Proxy & Android Whole-Device TUN:** Configures and cleanly restores Windows HTTP/SOCKS system proxy settings on connect/disconnect, routes full device traffic on Android 7.0+/8.0+ via native `hev-socks5-tunnel` only after verified tunnel readiness, and probes your real exit IP & country directly through the tunnel.
- **Resilient ECH & Optional Cloudflare Relay:** Routes ECH DNS-over-HTTPS (`--ech-dns`) through HTTPS or your optional self-hosted Cloudflare Worker (`cloudflare-relay/`) with automatic clean no-ECH fallback on networks that block `udp://1.1.1.1:53`, plus one-click in-app Worker deployment via a one-time Cloudflare API Token (never saved to disk).
- **Zero-Runtime Native Binaries & Universal Android APKs:** Compiled to a single stripped Rust release executable (`LTO`, `opt-level = 3`, `panic = "abort"`) with Inno Setup 6 Windows installer, Linux x64/ARM64 bundles, and signed Android Universal / `arm64-v8a` / `armeabi-v7a` APKs published via GitHub Releases.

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

### Local Proxy & Tunnel Endpoints

| Listener | Default Bind | Protocol | Usage |
| --- | --- | --- | --- |
| **SOCKS5 Proxy** | `127.0.0.1:8086` (Desktop) / `127.0.0.1:8726` (Android) | SOCKS5 (TCP/UDP) | Browsers, Telegram, CLI tools, Android `hev-socks5-tunnel` |
| **HTTP Proxy** | `127.0.0.1:8087` (Desktop) / `127.0.0.1:8727` (Android) | HTTP / HTTPS CONNECT | Automatic Windows System Proxy, desktop apps & readiness probes |

---

## System Architecture

```mermaid
flowchart LR
    UI["OryvexPulse Native UI
(Rust egui Desktop · Kotlin Android · Hero Orb)"]
    CFG["Persistent Local Config
(PulseConfig JSON · Region · Carrier)"]
    PROC["Process Supervisor
(src/process.rs · Android VpnService)"]
    CARRIER["Outer Carrier Engine
(Aether Core · MASQUE · WireGuard · Gool · MIM)"]
    PSIPHON["Psiphon Tunnel & Country Router
(src/psiphon.rs · Signed Server List Sync)"]
    SYS["System Proxy / Android TUN & Exit Probe
(src/sysproxy.rs · WinINet · hev-socks5-tunnel)"]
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

### 1. Native Process Supervision (`src/process.rs` & Android `VpnService`)
- Spawns and monitors the bundled core engine asynchronously on dedicated background threads, streaming live log lines over bounded `mpsc` channels (`MAX_LOGS = 400`) without blocking the 60 FPS egui render loop.
- Automatically verifies real end-to-end tunnel readiness before activating the Windows system proxy or Android `hev-socks5-tunnel` interface, updates connection state transitions (`Disconnected → Connecting → Connected`), and cleanly terminates child processes on disconnect or exit.

### 2. Modular Argument & Profile Builder (`src/args.rs` & `src/config.rs`)
- Translates structured `PulseConfig` settings—carrier protocol, CDN endpoint set, scan mode, IPv4/IPv6 preference, TLS fragmentation, Psiphon role (`over` / `only` / `off`), and target country—into deterministic CLI arguments.
- Persists user preferences automatically to local JSON storage so your preferred country, carrier, and theme survive restarts.

### 3. Live Psiphon Server List Sync (`src/psiphon.rs`)
- Fetches and refreshes signed, compressed Psiphon server lists over HTTPS/SOCKS using `ureq`, `flate2`, `base64`, and `sha2` integrity checks directly from the UI without manual file editing.

### 4. Safe Windows System Proxy, Android TUN & Exit IP Verification (`src/sysproxy.rs` & `src/updater.rs`)
- Toggles Windows system proxy settings cleanly when connected and restores previous proxy state on disconnect or exit.
- On Android (API 24+ / Android 7.0+ & 8.0+), routes whole-device traffic through `libhev-socks5-tunnel.so` with strict readiness gating to prevent premature DNS deadlocks during MASQUE registration.
- Runs live exit-IP verification directly through the active local SOCKS5/HTTP tunnel and checks GitHub Releases for newer builds via `src/updater.rs`.

---

## Cross-Platform UI & Hero Connect Orb

- **Ink Obsidian & Royal Blue Palette:** Matte dark `#080A10` canvas, `#0E1320` bordered cards, `#2F6BFF` Royal Blue primary accent, `#16A34A` Emerald connected state, `#D97706` Amber connecting indicator, and full Light Mode toggle.
- **Hero Connect Card:** Centered circular **CONNECT / CANCEL / DISCONNECT** orb with hover glow, active route summary, inline **Exit Country** dropdown, and one-click **System Proxy** (Desktop) or **Whole-Device TUN** (Android) routing.
- **Tabbed Controls:** Clean separation across **Protocols**, **Psiphon**, **Proxy**, and optional **CF Relay** tabs plus a live scrollable log console with **Clear** and **Copy Logs** actions.

---

## Repository Structure

```text
OryvexPulse/
├── .github/
│   ├── assets/
│   │   └── oryvexpulse-banner.webp   # Official Ink Obsidian README hero banner
│   └── workflows/
│       ├── ci.yml                    # Rust check & unit test CI on Ubuntu
│       └── auto-release.yml          # SemVer auto-tag, Windows/Linux/Android build & GitHub Release
├── android/                          # Native Android 7.0+/8.0+ Kotlin app & Gradle build
│   ├── app/                          # VpnService, hev-socks5-tunnel bridge, UI & resources
│   ├── build.gradle.kts
│   └── settings.gradle.kts
├── android-core/                     # Go fallback core for Android (arm64-v8a & armeabi-v7a)
├── branding/
│   ├── oryvexpulse-icon-256.png      # Official app icon (256x256)
│   ├── oryvexpulse-icon-512.png      # High-DPI app icon (512x512)
│   ├── oryvexpulse-icon-64.rgba      # Embedded 64x64 RGBA window icon
│   ├── oryvexpulse-icon.ico          # Multi-size Windows icon
│   └── oryvexpulse-banner.png        # High-resolution PNG banner
├── cloudflare-relay/                 # Optional self-hosted Cloudflare Worker relay (DoH/ECH + Psiphon mirror)
│   ├── worker.js                     # ES Module Worker (/dns-query, /ech-key, /psiphon-servers, /?health=1)
│   ├── wrangler.toml                 # Wrangler deployment config
│   └── README.md                     # Manual & in-app one-click token deployment guide
├── installer/
│   └── windows/
│       └── OryvexPulse.iss           # Inno Setup 6 Windows installer script
├── scripts/
│   └── fetch-core-bundle.sh          # Core bundle fetcher for CI packaging
├── src/
│   ├── main.rs                       # Native egui app, Ink Obsidian theme & Hero Connect Orb
│   ├── args.rs                       # Core CLI argument builder
│   ├── cf_relay.rs                   # Optional Cloudflare Workers API deployer & health checker
│   ├── config.rs                     # Persistent config, CDN sets & ISO country list
│   ├── process.rs                    # Async child process supervisor & bundle verification
│   ├── psiphon.rs                    # Psiphon server list downloader & decoder
│   ├── sysproxy.rs                   # System proxy manager & tunnel exit-IP verifier
│   └── updater.rs                    # GitHub Releases update checker
├── Cargo.toml                        # Rust package & release optimization profile
└── README.md                         # Project documentation
```

---

## Usage & Build from Source

### Download Prebuilt Release
1. Download the latest package for your platform from [GitHub Releases](https://github.com/TernuxPJ/OryvexPulse/releases/latest):
   - **Windows (x64):** `OryvexPulse-Setup-x64.exe` (installer) or portable `.zip` archive.
   - **Linux (x64 / ARM64):** Portable `.tar.gz` release bundle.
   - **Android (7.0+ / 8.0+):** `OryvexPulse-android-universal.apk` (or ABI-specific `arm64-v8a` / `armeabi-v7a` APK).
2. Launch **OryvexPulse**, choose your **Exit Country** (or leave on **Auto**), and tap/click the **CONNECT** orb.
3. On Windows, enable **System Proxy** if you want all browsers and desktop apps routed automatically; on Android, grant the VPN permission prompt for whole-device routing.

### Build Desktop from Source (Rust 1.78+)
```bash
# Run unit tests & type checks
cargo check --all-targets
cargo test

# Build optimized native desktop release binary
cargo build --release
```

### Build Android APK from Source (JDK 17 + Android NDK + Gradle 8.7)
```bash
# Build Universal + ABI-split release APKs
gradle -p android assembleRelease --no-daemon --max-workers=2
```

### Linux System Dependencies (Ubuntu / Debian)
```bash
sudo apt-get update
sudo apt-get install -y libx11-dev libxi-dev libgl1-mesa-dev libxcb-render0-dev libxcb-shape0-dev libxcb-xfixes0-dev libxkbcommon-dev
```

---

## Automated CI & Releases

| Workflow | Trigger | Purpose |
| --- | --- | --- |
| [`.github/workflows/ci.yml`](.github/workflows/ci.yml) | Push to `main`, PRs, Manual | Runs `cargo check --all-targets` and `cargo test` on Ubuntu with Linux GUI libraries |
| [`.github/workflows/auto-release.yml`](.github/workflows/auto-release.yml) | Push to `main`, Manual (`patch`/`minor`/`major`) | Auto-bumps SemVer in `Cargo.toml`, bundles core assets, compiles Windows + Linux binaries, builds Inno Setup 6 installer & Android 7.0+/8.0+ Universal/ABI APKs, and publishes a GitHub Release |

---

## License

Licensed under **AGPL-3.0-or-later**. See [`LICENSE`](LICENSE) for full terms.
