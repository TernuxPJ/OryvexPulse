package com.oryvex.oryvexpulse

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

object CloudflareRelayDeployer {
    private const val CF_API_ROOT = "https://api.cloudflare.com/client/v4"

    private const val WORKER_JS = """// OryvexPulse Optional Cloudflare Relay Worker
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
    if (url.pathname === "/dns-query") {
      const upstream = new URL("https://cloudflare-dns.com/dns-query");
      upstream.search = url.search;
      const fwdHeaders = new Headers();
      fwdHeaders.set("Accept", request.headers.get("Accept") || "application/dns-message");
      const ct = request.headers.get("Content-Type");
      if (ct) fwdHeaders.set("Content-Type", ct);
      const resp = await fetch(upstream.toString(), {
        method: request.method,
        headers: fwdHeaders,
        body: request.method === "POST" ? await request.arrayBuffer() : undefined,
      });
      const outHeaders = new Headers(resp.headers);
      for (const [k, v] of Object.entries(CORS_HEADERS)) outHeaders.set(k, v);
      return new Response(resp.body, { status: resp.status, headers: outHeaders });
    }
    if (url.pathname === "/ech-key") {
      const domain = url.searchParams.get("domain") || "cloudflare-ech.com";
      const dohResp = await fetch(
        "https://cloudflare-dns.com/dns-query?name=" + encodeURIComponent(domain) + "&type=HTTPS",
        { headers: { Accept: "application/dns-json" } }
      );
      const data = await dohResp.json();
      const answers = Array.isArray(data.Answer) ? data.Answer : [];
      let ech = null;
      for (const ans of answers) {
        const m = String(ans.data || "").match(/ech=([A-Za-z0-9+/=]+)/);
        if (m) { ech = m[1]; break; }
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
    if (url.pathname.startsWith("/v0a")) {
      const target = new URL("https://api.cloudflareclient.com" + url.pathname + url.search);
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
      return new Response(resp.body, { status: resp.status, headers: outHeaders });
    }
    return new Response(
      JSON.stringify({ ok: true, service: "oryvexpulse-relay" }),
      { status: 200, headers: { "Content-Type": "application/json; charset=utf-8", ...CORS_HEADERS } }
    );
  },
};
"""

    private fun sanitizeWorkerName(raw: String): String {
        val cleaned = raw.trim().lowercase().map { c ->
            if (c in 'a'..'z' || c in '0'..'9' || c == '-') c else '-'
        }.joinToString("").trim('-')
        return if (cleaned.isEmpty()) "oryvexpulse-relay" else cleaned
    }

    private fun request(
        method: String,
        url: String,
        token: String,
        contentType: String? = null,
        body: ByteArray? = null
    ): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 25_000
            setRequestProperty("Authorization", "Bearer $token")
            if (contentType != null) setRequestProperty("Content-Type", contentType)
            if (body != null) {
                doOutput = true
                setFixedLengthStreamingMode(body.size)
            }
        }
        if (body != null) {
            conn.outputStream.use { it.write(body) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        return code to text
    }

    private fun parseCfError(prefix: String, code: Int, body: String): String {
        val msg = runCatching {
            val errs = JSONObject(body).optJSONArray("errors")
            if (errs != null && errs.length() > 0) errs.getJSONObject(0).optString("message", "") else ""
        }.getOrDefault("")
        return if (msg.isNotBlank()) "$prefix (HTTP $code): $msg" else "$prefix (HTTP $code)"
    }

    fun deploy(apiToken: String, workerName: String): Result<String> = runCatching {
        val token = apiToken.trim()
        require(token.isNotEmpty()) { "Cloudflare API token is required." }
        val name = sanitizeWorkerName(workerName)

        // 1. Discover Account ID
        val (acctCode, acctBody) = request("GET", "$CF_API_ROOT/accounts?per_page=20", token)
        if (acctCode !in 200..299) error(parseCfError("Account lookup failed", acctCode, acctBody))
        val accounts = JSONObject(acctBody).optJSONArray("result")
        if (accounts == null || accounts.length() == 0) {
            error("No Cloudflare account found for this token (needs Account Settings: Read & Workers Scripts: Edit).")
        }
        val accountId = accounts.getJSONObject(0).getString("id")

        // 2. Discover or claim workers.dev subdomain
        val subUrl = "$CF_API_ROOT/accounts/$accountId/workers/subdomain"
        val (subCode, subBody) = request("GET", subUrl, token)
        var subdomain = if (subCode in 200..299) {
            JSONObject(subBody).optJSONObject("result")?.optString("subdomain", "") ?: ""
        } else {
            ""
        }
        if (subdomain.isBlank()) {
            val candidate = "oryvex-${accountId.take(8).lowercase()}"
            val claimPayload = JSONObject().put("subdomain", candidate).toString().toByteArray(Charsets.UTF_8)
            val (cCode, cBody) = request("PUT", subUrl, token, "application/json", claimPayload)
            if (cCode !in 200..299) error(parseCfError("Could not claim workers.dev subdomain", cCode, cBody))
            subdomain = JSONObject(cBody).optJSONObject("result")?.optString("subdomain", candidate) ?: candidate
        }

        // 3. Upload ES Module worker script via multipart/form-data
        val boundary = "----OryvexPulseAndroidCF942671"
        val metadata = """{"main_module":"worker.js","compatibility_date":"2025-01-01"}"""
        val baos = ByteArrayOutputStream()
        baos.write("--$boundary\r\nContent-Disposition: form-data; name=\"metadata\"\r\nContent-Type: application/json\r\n\r\n$metadata\r\n".toByteArray(Charsets.UTF_8))
        baos.write("--$boundary\r\nContent-Disposition: form-data; name=\"worker.js\"; filename=\"worker.js\"\r\nContent-Type: application/javascript+module\r\n\r\n".toByteArray(Charsets.UTF_8))
        baos.write(WORKER_JS.toByteArray(Charsets.UTF_8))
        baos.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))

        val uploadUrl = "$CF_API_ROOT/accounts/$accountId/workers/scripts/$name"
        val (upCode, upBody) = request(
            "PUT",
            uploadUrl,
            token,
            "multipart/form-data; boundary=$boundary",
            baos.toByteArray()
        )
        if (upCode !in 200..299) error(parseCfError("Worker upload failed", upCode, upBody))

        // 4. Enable workers.dev subdomain route
        val enableUrl = "$CF_API_ROOT/accounts/$accountId/workers/scripts/$name/subdomain"
        val enablePayload = """{"enabled":true}""".toByteArray(Charsets.UTF_8)
        val (enCode, enBody) = request("POST", enableUrl, token, "application/json", enablePayload)
        if (enCode !in 200..299) error(parseCfError("Enabling workers.dev route failed", enCode, enBody))

        "https://$name.$subdomain.workers.dev"
    }

    fun testHealth(relayUrl: String): Result<Long> = runCatching {
        val base = relayUrl.trim().trimEnd('/')
        require(base.startsWith("https://") || base.startsWith("http://")) {
            "Relay URL must start with https://"
        }
        val t0 = System.currentTimeMillis()
        val conn = (URL("$base/?health=1").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "OryvexPulse-Android-HealthCheck")
        }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code !in 200..299) error("HTTP $code")
        val ok = JSONObject(body).optBoolean("ok", false)
        if (!ok) error("Relay returned ok=false")
        System.currentTimeMillis() - t0
    }
}
