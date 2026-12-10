<p align="center">
  <img src="branding/oryvexpulse-256.png" width="108" height="108" alt="OryvexPulse" />
</p>

<p align="center">
  <img src=".github/assets/oryvexpulse-banner.webp" width="100%" alt="OryvexPulse Banner" />
</p>

# OryvexPulse

**OryvexPulse** is a fast, native cross-platform desktop client (Windows, macOS, Linux) built in Rust for adaptive multi-carrier tunneling powered by **Astral Core**.

## Key Features
- **Multi-Carrier Transports:** Switch seamlessly between **MASQUE** (HTTP/2 & HTTP/3), **WireGuard**, **Gool**, and **MIM** carriers.
- **Astral Core Multi-Region Routing:** Route through 25+ global exit countries with automatic server list verification and live updates.
- **DPI & Fragmentation Controls:** Built-in TLS ClientHello fragmentation, custom SNI targeting, IPv4/IPv6 dual-stack, and balanced/fast scan profiles.
- **Zero-Conflict Local Proxy:** Automatic stale-core cleanup, OS dynamic free-port selection (avoiding Windows Hyper-V/WSL excluded port ranges), and automatic system proxy configuration on ready.

## Oryvex Ecosystem
- **[OryvexVPN](https://github.com/TernuxPJ/OryvexVPN)** — Full Windows & Android VPN client with 11 adaptive routing engines, per-app split tunneling, and WinTUN / Android VpnService.
- **[OryvexSNI](https://github.com/TernuxPJ/OryvexSNI)** — Clean-IP & TLS/SNI endpoint scanner.
- **[OryvexVirtualVP](https://github.com/TernuxPJ/OryvexVirtualVP)** — Public server-directory & release mirror.
