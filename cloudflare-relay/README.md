# OryvexPulse Optional Cloudflare Relay

An **optional** Cloudflare Worker relay for OryvexPulse (similar to OryvexVPN's Towix Relay).

## What It Provides
- `GET /?health=1` — Health and latency check for the OryvexPulse app.
- `GET/POST /dns-query` — DNS-over-HTTPS proxy so Aether's `--ech-dns` resolves `cloudflare-ech.com` cleanly even when `udp://1.1.1.1:53` is blocked.
- `GET /ech-key` — Live `cloudflare-ech.com` HTTPS/SVCB ECH key lookup.
- `GET /psiphon-servers` — Mirror for the official signed Psiphon server list when AWS S3 is blocked.
- `ALL /v0a*` — Cloudflare WARP / MASQUE registration API relay.

## Option 1: One-Click Deploy Inside OryvexPulse (Desktop & Android)
1. Create a Cloudflare API Token with **Account → Workers Scripts: Edit** and **Account → Account Settings: Read**.
2. Open **OryvexPulse → CF Relay (Optional)**.
3. Paste your API token (never saved to disk) and click **Deploy to Cloudflare**.
4. OryvexPulse deploys `worker.js` to `https://<worker>.<subdomain>.workers.dev`, enables the optional relay, and verifies `/?health=1`.

## Option 2: Manual Wrangler Deploy
```bash
cd cloudflare-relay
npx wrangler deploy
```
