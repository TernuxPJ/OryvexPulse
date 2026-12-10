<p align="center">
  <img src="branding/oryvex-aether-banner.png" width="100%" alt="Oryvex Aether Banner" />
</p>

<p align="center">
  <img src="branding/oryvex-aether-icon-256.png" width="108" height="108" alt="Oryvex Aether" />
</p>

<h1 align="center">Oryvex Aether</h1>

<p align="center">
  <strong>Native Rust MASQUE + Psiphon Multi-Country Anti-Censorship VPN Client</strong><br/>
  Ink Obsidian &amp; Royal Blue Desktop GUI · Full PattN-Parity Controls · Automated Signed Psiphon Server Bundling
</p>

<p align="center">
  <a href="https://oryvex.top"><img src="https://img.shields.io/badge/Website-oryvex.top-2F6BFF?style=for-the-badge" alt="Website" /></a>
  <img src="https://img.shields.io/badge/Platforms-Windows%20%7C%20Linux%20%7C%20macOS-0A101D?style=for-the-badge" alt="Platforms" />
  <img src="https://img.shields.io/badge/Route-MASQUE%20%2B%20Psiphon%20Chain-16A34A?style=for-the-badge" alt="MASQUE + Psiphon" />
  <img src="https://img.shields.io/badge/License-AGPL--3.0-1F2937?style=for-the-badge" alt="AGPL-3.0" />
</p>

<p align="center">
  <a href="#overview">Overview</a> ·
  <a href="#system-architecture">Architecture</a> ·
  <a href="#routing-modes">Routing Modes</a> ·
  <a href="#pattn-parity-settings">Settings</a> ·
  <a href="#automated-build--release">CI/CD</a> ·
  <a href="#repository-structure">Structure</a> ·
  <a href="#build--development">Build</a>
</p>

---

## Overview

**Oryvex Aether** is a native **Rust** desktop VPN client designed with the **Oryvex Ink Obsidian & Royal Blue** design system (`#080A10` obsidian canvas, 1px `#1E293B` architectural borders, `#2F6BFF` Royal Blue accents). It pairs Cloudflare **MASQUE** (HTTP/3 QUIC or HTTP/2 TCP with custom SNI, TLS ClientHello fragmentation, and ECH) with **Psiphon** chained egress so you can bypass aggressive ISP censorship **and select your exact exit country** (`DE`, `NL`, `US`, `GB`, `FR`, `CA`, `JP`, `SG`, and 30+ regions) with 1-click System Proxy support.

### Key Capabilities at a Glance
- **MASQUE + Psiphon Chained Country Routing:** Defaults to `MASQUE -> Psiphon` (`--protocol masque --psiphon --psiphon-region <CC>`), combining MASQUE DPI resilience with Psiphon multi-country exit selection.
- **100% PattN-Parity Settings:** Full interactive controls for Protocol (`masque`, `wg`, `gool`, `mim`, `wg-over-masque`), HTTP/3 vs HTTP/2 transport, custom MASQUE SNI (`chatgpt.com`), ClientHello `--fragment` size/delay, `--ech auto`, `--scan` modes, `--noize` obfuscation, Psiphon CDN fronting sets (`cloudflare`, `fastly`, `cloudfront`, `akamai`, `bunny`, `vercel`, `github`), custom CDN IPs/SNI, and local SOCKS5/HTTP ports.
- **Official Signed Psiphon Server List Verification:** Automatically bundles and verifies Psiphon's official `server_list_compressed` (zlib unpack + RSA public key SHA-256 digest + `>= 50` entries check) with 1-click live updates inside the GUI.
- **1-Click System Proxy & Live Exit IP Probe:** Toggles OS system proxy on Windows, macOS, and Linux, and probes your active tunnel exit IP & country directly through `myip.oryvex.top/api`.
- **Zero-Touch Automated Releases:** GitHub Actions automatically computes the next SemVer tag, builds all 4 desktop targets, fetches & verifies the latest `patterniha/Aether` core + `psiphon-tunnel-core` + `lyrebird` + `psiphon_servers.dat`, generates `SHA256SUMS.txt`, and publishes a complete GitHub Release.

---

## System Architecture

```mermaid
flowchart LR
    APP["Browser & System Apps
(1-Click OS System Proxy / SOCKS5 / HTTP)"]
    UI["Oryvex Aether GUI (Rust · egui)
Ink Obsidian & Royal Blue · Country Picker"]
    CORE["Aether Core (Rust)
MASQUE (H3/H2) · Fragment · ECH · Scan"]
    PSIPHON["psiphon-tunnel-core
Signed Server List · CDN Fronting · --psiphon-region"]
    EXIT["Selected Country Exit IP
(DE · NL · US · GB · JP · SG · ...)"]

    APP --> UI
    UI --> CORE
    CORE -- "Chained Inside MASQUE Tunnel" --> PSIPHON
    PSIPHON --> EXIT
```

---

## Routing Modes

| Mode | Core Flags | Traffic Path | Best Use Case |
| --- | --- | --- | --- |
| **Chain (Default)** | `--protocol masque --psiphon --psiphon-region <CC>` | `App -> MASQUE -> Psiphon (Country)` | Bypassing strict DPI with MASQUE while exiting in a chosen country via Psiphon. |
| **Reverse** | `--protocol masque --h2 --psiphon-reverse` | `App -> Psiphon -> MASQUE (H2)` | Reaching Cloudflare MASQUE through Psiphon CDN fronting when direct MASQUE IPs are blocked. |
| **Psiphon Only** | `--psiphon-only --psiphon-region <CC>` | `App -> Psiphon (Country)` | Pure Psiphon country routing with CDN fronting sets and signed server list. |
| **MASQUE Only** | `--protocol masque` | `App -> MASQUE Edge` | Lowest-latency nearest-edge Cloudflare MASQUE tunnel without Psiphon hop. |

---

## PattN-Parity Settings

Every setting persists automatically in `oryvex-aether-config.json` and updates the live CLI preview in real time:
- **MASQUE & Protocol:** `protocol`, `h3`/`h2`, `--masque-sni`, `--fragment` + `--fragment-size` + `--fragment-delay`, `--ech auto` + `--ech-dns` + `--ech-domain`, `--scan`, `--noize`, `--ip`, `--peer`, `--dns`, `--exit-loc`, `--quick-reconnect`.
- **Psiphon & Country:** `chain`/`reverse`/`only`/`off`, `--psiphon-region`, `--psiphon-mode` (`auto`/`cdn`/`direct`), `--psiphon-cdn-sets`, `--psiphon-cdn-ips`, `--psiphon-cdn-sni`, `--psiphon-server-entries`.
- **Proxy & System:** `--bind` (default `1819`), `--psiphon-bind` (default `1821`), `--psiphon-http` / `--http-proxy` (default `1822`), 1-click System Proxy, and `--log-level`.

---

## Automated Build & Release

Pushing to `main` (or triggering `workflow_dispatch` with `patch`/`minor`/`major`) automatically runs `.github/workflows/auto-release.yml`:
1. Computes & pushes the next SemVer tag (`v1.0.0`, `v1.0.1`, ...).
2. Compiles native Rust GUI binaries for **Windows x64**, **Linux x64**, **macOS x64**, and **macOS ARM64**.
3. Runs `scripts/fetch-aether-bundle.sh` on each target to download & SHA-256 verify `aether`, `psiphon-tunnel-core`, `lyrebird`, and RSA-verify `psiphon_servers.dat`.
4. Publishes ready-to-run ZIP / `.tar.gz` bundles + `SHA256SUMS.txt` on GitHub Releases.

---

## Repository Structure

```text
oryvex-aether/
├── .github/workflows/
│   ├── auto-release.yml       # Auto-tag, 4-platform build, core/Psiphon bundler & GitHub Release
│   └── ci.yml                 # Rust check & unit tests on push / PR
├── branding/                  # Oryvex Aether banner, 256/512 PNG icons, .ico, embedded 64x64 RGBA
├── scripts/
│   └── fetch-aether-bundle.sh # Automated Aether core + signed Psiphon server list verifier
├── src/
│   ├── main.rs                # Native egui Ink Obsidian & Royal Blue VPN GUI
│   ├── config.rs              # PattN-parity settings schema & JSON persistence
│   ├── args.rs                # Exact Aether CLI argument builder + unit tests
│   ├── psiphon.rs             # Zlib unpacker, RSA key-digest verifier, country parser & updater
│   ├── process.rs             # Aether core supervisor & live log/region parser
│   └── sysproxy.rs            # Cross-platform System Proxy controller & myip.oryvex.top probe
└── Cargo.toml
```

---

## Build & Development

```bash
# 1. Fetch Aether core, Psiphon binary & signed server list into ./bin
bash scripts/fetch-aether-bundle.sh linux-64 ./bin   # or windows-64 / macos-arm64

# 2. Run unit tests
cargo test

# 3. Build and launch Oryvex Aether GUI
cargo build --release
./target/release/oryvex-aether
```

---

## License

Licensed under **AGPL-3.0-or-later** (compatible with `patterniha/Aether` and `psiphon-tunnel-core`). Built in the **Oryvex** ecosystem ([oryvex.top](https://oryvex.top)).
