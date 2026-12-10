package com.oryvex.oryvexpulse

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.Inflater

data class PulseConfig(
    // Core Protocol & Tunnel Settings (100% parity with Windows/Linux Desktop)
    var protocol: String = "masque",           // masque | wg | gool | mim | wg-over-masque
    var masqueTransport: String = "h2",        // h3 | h2
    var masqueSni: String = "chatgpt.com",
    var fragmentEnabled: Boolean = true,
    var fragmentSize: String = "10-30",
    var fragmentDelay: String = "10-20",
    var echEnabled: Boolean = false,
    var echDns: String = DEFAULT_ECH_DNS,
    var echDomain: String = DEFAULT_ECH_DOMAIN,
    var scanMode: String = "balanced",         // turbo | balanced | thorough | verified | ironclad
    var obfuscation: String = "auto",          // auto | off | light | firewall | balanced | gfw | aggressive
    var ipVersion: String = "v4",              // v4 | v6 | both
    var dns: String = "",                      // optional custom DNS (--dns)
    var peer: String = "",                     // optional custom peer ip:port (--peer)
    var exitLoc: String = "",                  // optional WARP exit loc (--exit-loc)
    var quickReconnect: Boolean = true,

    // Psiphon Country Routing & CDN Fronting
    var psiphonRole: String = "chain",         // chain | reverse | only | off
    var psiphonRegion: String = "",            // "" = Auto (Best Available) or 2-letter ISO
    var psiphonTransport: String = "auto",     // auto | cdn | direct
    var psiphonCdnSets: MutableList<String> = mutableListOf("cloudflare", "fastly", "cloudfront"),
    var psiphonCdnIps: String = "",            // optional --psiphon-cdn-ips
    var psiphonCdnSni: String = "",            // optional --psiphon-cdn-sni
    var psiphonBundledList: Boolean = true,

    // Optional Cloudflare Worker Relay
    var cfRelayEnabled: Boolean = false,
    var cfRelayUrl: String = "",
    var cfWorkerName: String = "oryvexpulse-relay",

    // Local Listeners & Logging
    var bindPort: Int = 8725,
    var socksPort: Int = 8726,
    var enableHttpProxy: Boolean = true,
    var httpPort: Int = 8727,
    var logLevel: String = "info"              // info | debug | warn | error
) {
    fun overMasque(): Boolean = protocol == "masque" || protocol == "wg-over-masque" || protocol == "mim"

    fun routeBadge(): String {
        val protoLabel = when (protocol) {
            "masque" -> "MASQUE (${masqueTransport.uppercase()})"
            "wg" -> "WireGuard"
            "gool" -> "WARP-in-WARP"
            "wg-over-masque" -> "WG/MASQUE (${masqueTransport.uppercase()})"
            "mim" -> "MIM (${masqueTransport.uppercase()})"
            else -> protocol.uppercase()
        }
        val regLabel = if (psiphonRegion.isBlank()) "Auto" else psiphonRegion.uppercase()
        return when (psiphonRole) {
            "chain" -> "$protoLabel -> Psiphon ($regLabel)"
            "reverse" -> "Psiphon ($regLabel) -> $protoLabel"
            "only" -> "Psiphon Only ($regLabel)"
            else -> protoLabel
        }
    }

    fun activeSocksPort(): Int = socksPort

    fun buildAetherArgs(entriesPath: String?, forceNoEch: Boolean = false): List<String> {
        val args = mutableListOf<String>()
        val masqueOverH2 = overMasque() && (masqueTransport == "h2" || psiphonRole == "reverse")
        val primaryBind = if (psiphonRole == "chain") bindPort else socksPort

        args.add("--bind")
        args.add("127.0.0.1:$primaryBind")

        if (psiphonRole != "only") {
            val coreProto = if (protocol == "wg-over-masque") "gool" else protocol
            args.add("--protocol")
            args.add(coreProto)
            if (protocol == "gool") args.add("--gool-classic")

            args.add("--scan")
            args.add(scanMode)

            if (obfuscation != "auto" && !masqueOverH2) {
                args.add("--noize")
                args.add(obfuscation)
            }

            args.add("--ip")
            args.add(ipVersion)

            if (dns.trim().isNotEmpty()) {
                args.add("--dns")
                args.add(dns.trim())
            }
            if (exitLoc.trim().isNotEmpty()) {
                args.add("--exit-loc")
                args.add(exitLoc.trim())
            }
            if (peer.trim().isNotEmpty()) {
                args.add("--peer")
                args.add(peer.trim())
            }

            if (overMasque()) {
                val sni = masqueSni.trim().ifEmpty { "chatgpt.com" }
                args.add("--masque-sni")
                args.add(sni)
                if (masqueOverH2) args.add("--h2")

                if (fragmentEnabled) {
                    args.add("--fragment")
                    if (fragmentSize.trim().isNotEmpty()) {
                        args.add("--fragment-size")
                        args.add(fragmentSize.trim())
                    }
                    if (fragmentDelay.trim().isNotEmpty()) {
                        args.add("--fragment-delay")
                        args.add(fragmentDelay.trim())
                    }
                }
                if (echEnabled && !forceNoEch) {
                    args.add("--ech")
                    args.add("auto")
                    val resolvedEchDns = when {
                        cfRelayEnabled && cfRelayUrl.trim().isNotEmpty() ->
                            "${cfRelayUrl.trim().trimEnd('/')}/dns-query"
                        echDns.trim().isNotEmpty() -> echDns.trim()
                        else -> DEFAULT_ECH_DNS
                    }
                    val resolvedEchDomain = echDomain.trim().ifEmpty { DEFAULT_ECH_DOMAIN }
                    args.add("--ech-dns")
                    args.add(resolvedEchDns)
                    args.add("--ech-domain")
                    args.add(resolvedEchDomain)
                }
            }
            args.add(if (quickReconnect) "--quick-reconnect" else "--no-quick-reconnect")
        }

        when (psiphonRole) {
            "chain" -> {
                args.add("--psiphon")
                args.add("--psiphon-bind")
                args.add("127.0.0.1:$socksPort")
                if (enableHttpProxy) {
                    args.add("--psiphon-http")
                    args.add("127.0.0.1:$httpPort")
                }
            }
            "reverse" -> {
                args.add("--psiphon-reverse")
                args.add("--psiphon-bind")
                args.add("127.0.0.1:0")
                if (enableHttpProxy) {
                    args.add("--http-proxy")
                    args.add("127.0.0.1:$httpPort")
                }
            }
            "only" -> {
                args.add("--psiphon-only")
                if (enableHttpProxy) {
                    args.add("--psiphon-http")
                    args.add("127.0.0.1:$httpPort")
                }
            }
            else -> {
                if (enableHttpProxy) {
                    args.add("--http-proxy")
                    args.add("127.0.0.1:$httpPort")
                }
            }
        }

        if (psiphonRole != "off") {
            args.add("--psiphon-mode")
            args.add(psiphonTransport)

            if (psiphonTransport != "direct") {
                if (psiphonCdnIps.trim().isNotEmpty()) {
                    args.add("--psiphon-cdn-ips")
                    args.add(psiphonCdnIps.trim())
                }
                val cleanSets = psiphonCdnSets.map { it.trim() }.filter { it.isNotEmpty() }
                if (cleanSets.isNotEmpty()) {
                    args.add("--psiphon-cdn-sets")
                    args.add(cleanSets.joinToString(","))
                }
            }
            if (psiphonCdnSni.trim().isNotEmpty()) {
                args.add("--psiphon-cdn-sni")
                args.add(psiphonCdnSni.trim())
            }

            val reg = psiphonRegion.trim().uppercase()
            if (reg.length == 2 && reg.all { it in 'A'..'Z' }) {
                args.add("--psiphon-region")
                args.add(reg)
            }
            if (psiphonBundledList && !entriesPath.isNullOrBlank()) {
                args.add("--psiphon-server-entries")
                args.add(entriesPath)
            }
        }

        args.add("--log-level")
        args.add(logLevel.ifBlank { "info" })
        return args
    }

    fun cliPreview(forceNoEch: Boolean = false): String =
        "oryvex-core " + buildAetherArgs("psiphon_entries.txt", forceNoEch).joinToString(" ")

    fun save(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("protocol", protocol)
            .putString("masqueTransport", masqueTransport)
            .putString("masqueSni", masqueSni)
            .putBoolean("fragmentEnabled", fragmentEnabled)
            .putString("fragmentSize", fragmentSize)
            .putString("fragmentDelay", fragmentDelay)
            .putBoolean("echEnabled", echEnabled)
            .putString("echDns", echDns)
            .putString("echDomain", echDomain)
            .putString("scanMode", scanMode)
            .putString("obfuscation", obfuscation)
            .putString("ipVersion", ipVersion)
            .putString("dns", dns)
            .putString("peer", peer)
            .putString("exitLoc", exitLoc)
            .putBoolean("quickReconnect", quickReconnect)
            .putString("psiphonRole", psiphonRole)
            .putString("psiphonRegion", psiphonRegion)
            .putString("psiphonTransport", psiphonTransport)
            .putString("psiphonCdnSets", psiphonCdnSets.joinToString(","))
            .putString("psiphonCdnIps", psiphonCdnIps)
            .putString("psiphonCdnSni", psiphonCdnSni)
            .putBoolean("psiphonBundledList", psiphonBundledList)
            .putBoolean("cfRelayEnabled", cfRelayEnabled)
            .putString("cfRelayUrl", cfRelayUrl)
            .putString("cfWorkerName", cfWorkerName)
            .putInt("bindPort", bindPort)
            .putInt("socksPort", socksPort)
            .putBoolean("enableHttpProxy", enableHttpProxy)
            .putInt("httpPort", httpPort)
            .putString("logLevel", logLevel)
            .apply()
    }

    companion object {
        private const val PREFS = "oryvexpulse_cfg"
        private const val PSIPHON_URL = "https://s3.amazonaws.com//psiphon/web/mjr4-p23r-puwl/server_list_compressed"
        const val DEFAULT_ECH_DNS = "https://dns.google/dns-query"
        const val DEFAULT_ECH_DOMAIN = "cloudflare-ech.com"

        val ALL_CDN_SETS: List<Pair<String, String>> = listOf(
            "cloudflare" to "Cloudflare",
            "fastly" to "Fastly",
            "cloudfront" to "CloudFront",
            "psiphon-akamai" to "Akamai",
            "psiphon-bunny" to "Bunny",
            "vercel" to "Vercel",
            "github" to "GitHub",
            "curated-fronting" to "Curated Fronting"
        )

        val KNOWN_COUNTRIES: List<Pair<String, String>> = listOf(
            "" to "Auto (Best Available)",
            "DE" to "Germany (DE)",
            "NL" to "Netherlands (NL)",
            "US" to "United States (US)",
            "GB" to "United Kingdom (GB)",
            "FR" to "France (FR)",
            "CA" to "Canada (CA)",
            "CH" to "Switzerland (CH)",
            "SE" to "Sweden (SE)",
            "FI" to "Finland (FI)",
            "NO" to "Norway (NO)",
            "DK" to "Denmark (DK)",
            "AT" to "Austria (AT)",
            "BE" to "Belgium (BE)",
            "ES" to "Spain (ES)",
            "IT" to "Italy (IT)",
            "PL" to "Poland (PL)",
            "CZ" to "Czechia (CZ)",
            "RO" to "Romania (RO)",
            "BG" to "Bulgaria (BG)",
            "HU" to "Hungary (HU)",
            "IE" to "Ireland (IE)",
            "PT" to "Portugal (PT)",
            "EE" to "Estonia (EE)",
            "LV" to "Latvia (LV)",
            "SK" to "Slovakia (SK)",
            "RS" to "Serbia (RS)",
            "JP" to "Japan (JP)",
            "SG" to "Singapore (SG)",
            "AU" to "Australia (AU)",
            "IN" to "India (IN)",
            "BR" to "Brazil (BR)"
        )

        fun load(ctx: Context): PulseConfig {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val savedScan = p.getString("scanMode", "balanced") ?: "balanced"
            val validScan = if (savedScan in listOf("turbo", "balanced", "thorough", "verified", "ironclad")) savedScan else "balanced"
            val savedSets = p.getString("psiphonCdnSets", null)
            val cdnSets = if (savedSets == null) {
                mutableListOf("cloudflare", "fastly", "cloudfront")
            } else {
                savedSets.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
            }
            return PulseConfig(
                protocol = p.getString("protocol", "masque") ?: "masque",
                masqueTransport = p.getString("masqueTransport", "h2") ?: "h2",
                masqueSni = p.getString("masqueSni", "chatgpt.com") ?: "chatgpt.com",
                fragmentEnabled = p.getBoolean("fragmentEnabled", true),
                fragmentSize = p.getString("fragmentSize", "10-30") ?: "10-30",
                fragmentDelay = p.getString("fragmentDelay", "10-20") ?: "10-20",
                echEnabled = p.getBoolean("echEnabled", false),
                echDns = p.getString("echDns", DEFAULT_ECH_DNS) ?: DEFAULT_ECH_DNS,
                echDomain = p.getString("echDomain", DEFAULT_ECH_DOMAIN) ?: DEFAULT_ECH_DOMAIN,
                scanMode = validScan,
                obfuscation = p.getString("obfuscation", "auto") ?: "auto",
                ipVersion = p.getString("ipVersion", "v4") ?: "v4",
                dns = p.getString("dns", "") ?: "",
                peer = p.getString("peer", "") ?: "",
                exitLoc = p.getString("exitLoc", "") ?: "",
                quickReconnect = p.getBoolean("quickReconnect", true),
                psiphonRole = p.getString("psiphonRole", "chain") ?: "chain",
                psiphonRegion = p.getString("psiphonRegion", "") ?: "",
                psiphonTransport = p.getString("psiphonTransport", "auto") ?: "auto",
                psiphonCdnSets = cdnSets,
                psiphonCdnIps = p.getString("psiphonCdnIps", "") ?: "",
                psiphonCdnSni = p.getString("psiphonCdnSni", "") ?: "",
                psiphonBundledList = p.getBoolean("psiphonBundledList", true),
                cfRelayEnabled = p.getBoolean("cfRelayEnabled", false),
                cfRelayUrl = p.getString("cfRelayUrl", "") ?: "",
                cfWorkerName = p.getString("cfWorkerName", "oryvexpulse-relay") ?: "oryvexpulse-relay",
                bindPort = p.getInt("bindPort", 8725).coerceIn(1024, 65535),
                socksPort = p.getInt("socksPort", 8726).coerceIn(1024, 65535),
                enableHttpProxy = p.getBoolean("enableHttpProxy", true),
                httpPort = p.getInt("httpPort", 8727).coerceIn(1024, 65535),
                logLevel = p.getString("logLevel", "info") ?: "info"
            )
        }

        fun ensurePsiphonEntries(ctx: Context): File? {
            val dataDir = File(ctx.filesDir, "pulse-data").apply { mkdirs() }
            val entriesFile = File(dataDir, "psiphon_entries.txt")
            if (entriesFile.exists() && entriesFile.length() > 1000) return entriesFile
            return runCatching {
                val raw = ctx.assets.open("psiphon_servers.dat").use { it.readBytes() }
                decodeCompressedList(raw, entriesFile)
                entriesFile
            }.getOrNull()
        }

        fun downloadPsiphonServers(ctx: Context): Result<Int> = runCatching {
            val cfg = load(ctx)
            val urls = mutableListOf<String>()
            if (cfg.cfRelayEnabled && cfg.cfRelayUrl.trim().isNotEmpty()) {
                urls.add("${cfg.cfRelayUrl.trim().trimEnd('/')}/psiphon-servers")
            }
            urls.add(PSIPHON_URL)

            var lastErr: Throwable? = null
            for (u in urls) {
                val res = runCatching {
                    val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 20_000
                        readTimeout = 45_000
                        setRequestProperty("User-Agent", "OryvexPulse-Android")
                    }
                    val code = conn.responseCode
                    if (code !in 200..299) error("HTTP $code")
                    val raw = conn.inputStream.use { it.readBytes() }
                    val dataDir = File(ctx.filesDir, "pulse-data").apply { mkdirs() }
                    val entriesFile = File(dataDir, "psiphon_entries.txt")
                    decodeCompressedList(raw, entriesFile)
                }
                if (res.isSuccess) return@runCatching res.getOrThrow()
                lastErr = res.exceptionOrNull()
            }
            throw (lastErr ?: IllegalStateException("Download failed"))
        }

        private fun decodeCompressedList(raw: ByteArray, outFile: File): Int {
            val inflater = Inflater()
            inflater.setInput(raw)
            val baos = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n <= 0) break
                baos.write(buf, 0, n)
            }
            inflater.end()
            val json = JSONObject(baos.toString("UTF-8"))
            val data = json.getString("data")
            val lines = data.lines().filter { it.isNotBlank() }
            if (lines.size < 20) error("Server list too small (${lines.size})")
            outFile.writeText(lines.joinToString("\n"))
            return lines.size
        }
    }
}
