// OryvexPulse Optional Cloudflare Relay Worker
// Provides:
//   - GET  /?health=1          -> health check JSON
//   - GET/POST /dns-query      -> DNS-over-HTTPS proxy (for Aether --ech-dns when UDP/53 is blocked)
//   - GET  /ech-key            -> live cloudflare-ech.com HTTPS/SVCB ECH key lookup
//   - GET  /psiphon-servers    -> signed Psiphon server_list_compressed mirror
//   - ALL  /v0a*               -> Cloudflare WARP / MASQUE registration API relay

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, PUT, PATCH, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Accept, Authorization",
};

const PSIPHON_LIST_URL =
  "https://s3.amazonaws.com/psiphon/web/mjr4-p23r-puwl/server_list_compressed";

export default {
  async fetch(request) {
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    // 1. Health check (?health=1 or /health)
    if (url.searchParams.get("health") === "1" || url.pathname === "/health") {
      return new Response(
        JSON.stringify({
          ok: true,
          service: "oryvexpulse-relay",
          version: "1.0.0",
          endpoints: ["/dns-query", "/ech-key", "/psiphon-servers"],
        }),
        {
          status: 200,
          headers: {
            "Content-Type": "application/json; charset=utf-8",
            "Cache-Control": "no-store",
            ...CORS_HEADERS,
          },
        }
      );
    }

    // 2. DNS-over-HTTPS proxy (/dns-query) for Aether --ech-dns
    if (url.pathname === "/dns-query") {
      const upstream = new URL("https://cloudflare-dns.com/dns-query");
      upstream.search = url.search;
      const fwdHeaders = new Headers();
      const accept = request.headers.get("Accept") || "application/dns-message";
      const contentType = request.headers.get("Content-Type");
      fwdHeaders.set("Accept", accept);
      if (contentType) fwdHeaders.set("Content-Type", contentType);

      const resp = await fetch(upstream.toString(), {
        method: request.method,
        headers: fwdHeaders,
        body: request.method === "POST" ? await request.arrayBuffer() : undefined,
      });
      const outHeaders = new Headers(resp.headers);
      for (const [k, v] of Object.entries(CORS_HEADERS)) outHeaders.set(k, v);
      return new Response(resp.body, {
        status: resp.status,
        headers: outHeaders,
      });
    }

    // 3. Live ECH key helper (/ech-key)
    if (url.pathname === "/ech-key") {
      const domain = url.searchParams.get("domain") || "cloudflare-ech.com";
      const dohResp = await fetch(
        `https://cloudflare-dns.com/dns-query?name=${encodeURIComponent(domain)}&type=HTTPS`,
        { headers: { Accept: "application/dns-json" } }
      );
      const data = await dohResp.json();
      const answers = Array.isArray(data.Answer) ? data.Answer : [];
      let ech = null;
      for (const ans of answers) {
        const m = String(ans.data || "").match(/ech=([A-Za-z0-9+/=]+)/);
        if (m) {
          ech = m[1];
          break;
        }
      }
      if (url.searchParams.get("raw") === "1") {
        return new Response(ech || "", {
          status: ech ? 200 : 404,
          headers: { "Content-Type": "text/plain; charset=utf-8", ...CORS_HEADERS },
        });
      }
      return new Response(JSON.stringify({ ok: Boolean(ech), domain, ech }), {
        status: ech ? 200 : 404,
        headers: { "Content-Type": "application/json; charset=utf-8", ...CORS_HEADERS },
      });
    }

    // 4. Signed Psiphon server list mirror (/psiphon-servers)
    if (url.pathname === "/psiphon-servers") {
      const resp = await fetch(PSIPHON_LIST_URL, {
        headers: { "User-Agent": "OryvexPulse-Relay/1.0" },
      });
      return new Response(resp.body, {
        status: resp.status,
        headers: {
          "Content-Type": "application/octet-stream",
          "Cache-Control": "public, max-age=1800",
          ...CORS_HEADERS,
        },
      });
    }

    // 5. WARP / MASQUE API relay (/v0a*)
    if (url.pathname.startsWith("/v0a")) {
      const target = new URL(`https://api.cloudflareclient.com${url.pathname}${url.search}`);
      const fwdHeaders = new Headers();
      for (const key of ["content-type", "authorization", "cf-client-version", "user-agent"]) {
        const val = request.headers.get(key);
        if (val) fwdHeaders.set(key, val);
      }
      const resp = await fetch(target.toString(), {
        method: request.method,
        headers: fwdHeaders,
        body: ["GET", "HEAD"].includes(request.method) ? undefined : await request.arrayBuffer(),
      });
      const outHeaders = new Headers(resp.headers);
      for (const [k, v] of Object.entries(CORS_HEADERS)) outHeaders.set(k, v);
      return new Response(resp.body, {
        status: resp.status,
        headers: outHeaders,
      });
    }

    return new Response(
      JSON.stringify({
        ok: true,
        service: "oryvexpulse-relay",
        hint: "Use ?health=1, /dns-query, /ech-key, or /psiphon-servers",
      }),
      {
        status: 200,
        headers: { "Content-Type": "application/json; charset=utf-8", ...CORS_HEADERS },
      }
    );
  },
};
