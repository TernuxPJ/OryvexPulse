package com.oryvex.oryvexpulse

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.Inflater

data class PulseConfig(
    var protocol: String = "masque",           // masque | wg | gool | wg-over-masque | mim
    var masqueTransport: String = "h2",        // h2 | h3
    var masqueSni: String = "chatgpt.com",
    var fragmentEnabled: Boolean = true,
    var fragmentSize: String = "10-30",
    var fragmentDelay: String = "10-20",
    var echEnabled: Boolean = false,
    var scanMode: String = "balanced",         // balanced | fast | thorough | off
    var ipVersion: String = "v4",              // v4 | v6 | both
    var psiphonRole: String = "chain",         // chain | reverse | only | off
    var psiphonTransport: String = "direct",   // direct | cdn
    var psiphonRegion: String = "US",          // "" for Auto or 2-letter ISO
    var psiphonBundledList: Boolean = true,
    var quickReconnect: Boolean = true,
    var cfRelayEnabled: Boolean = false,
    var cfRelayUrl: String = "",
    var cfWorkerName: String = "oryvexpulse-relay",
    var bindPort: Int = 8725,
    var socksPort: Int = 8726,
    var httpPort: Int = 8727
) {
    fun overMasque(): Boolean = protocol == "masque" || protocol == "wg-over-masque" || protocol == "mim"

    fun routeBadge(): String {
        val protoLabel = when (protocol) {
            "masque" -> "MASQUE (${masqueTransport.uppercase()})"
            "wg" -> "WireGuard"
            "gool" -> "Gool"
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

    fun activeSocksPort(): Int = when (psiphonRole) {
        "chain" -> socksPort
        else -> socksPort
    }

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

            args.add("--ip")
            args.add(ipVersion)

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
                    val echDns = if (cfRelayEnabled && cfRelayUrl.trim().isNotEmpty()) {
                        "${cfRelayUrl.trim().trimEnd('/')}/dns-query"
                    } else {
                        DEFAULT_ECH_DNS
                    }
                    args.add("--ech-dns")
                    args.add(echDns)
                    args.add("--ech-domain")
                    args.add(DEFAULT_ECH_DOMAIN)
                }
            }
            args.add(if (quickReconnect) "--quick-reconnect" else "--no-quick-reconnect")
        }

        when (psiphonRole) {
            "chain" -> {
                args.add("--psiphon")
                args.add("--psiphon-bind")
                args.add("127.0.0.1:$socksPort")
                args.add("--psiphon-http")
                args.add("127.0.0.1:$httpPort")
            }
            "reverse" -> {
                args.add("--psiphon-reverse")
                args.add("--psiphon-bind")
                args.add("127.0.0.1:0")
                args.add("--http-proxy")
                args.add("127.0.0.1:$httpPort")
            }
            "only" -> {
                args.add("--psiphon-only")
                args.add("--psiphon-http")
                args.add("127.0.0.1:$httpPort")
            }
            else -> {
                args.add("--http-proxy")
                args.add("127.0.0.1:$httpPort")
            }
        }

        if (psiphonRole != "off") {
            args.add("--psiphon-mode")
            args.add(psiphonTransport)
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
        args.add("info")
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
            .putString("scanMode", scanMode)
            .putString("ipVersion", ipVersion)
            .putString("psiphonRole", psiphonRole)
            .putString("psiphonTransport", psiphonTransport)
            .putString("psiphonRegion", psiphonRegion)
            .putBoolean("psiphonBundledList", psiphonBundledList)
            .putBoolean("quickReconnect", quickReconnect)
            .putBoolean("cfRelayEnabled", cfRelayEnabled)
            .putString("cfRelayUrl", cfRelayUrl)
            .putString("cfWorkerName", cfWorkerName)
            .apply()
    }

    companion object {
        private const val PREFS = "oryvexpulse_cfg"
        private const val PSIPHON_URL = "https://s3.amazonaws.com//psiphon/web/mjr4-p23r-puwl/server_list_compressed"
        private const val DEFAULT_ECH_DNS = "https://dns.google/dns-query"
        private const val DEFAULT_ECH_DOMAIN = "cloudflare-ech.com"

        fun load(ctx: Context): PulseConfig {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return PulseConfig(
                protocol = p.getString("protocol", "masque") ?: "masque",
                masqueTransport = p.getString("masqueTransport", "h2") ?: "h2",
                masqueSni = p.getString("masqueSni", "chatgpt.com") ?: "chatgpt.com",
                fragmentEnabled = p.getBoolean("fragmentEnabled", true),
                fragmentSize = p.getString("fragmentSize", "10-30") ?: "10-30",
                fragmentDelay = p.getString("fragmentDelay", "10-20") ?: "10-20",
                echEnabled = p.getBoolean("echEnabled", false),
                scanMode = p.getString("scanMode", "balanced") ?: "balanced",
                ipVersion = p.getString("ipVersion", "v4") ?: "v4",
                psiphonRole = p.getString("psiphonRole", "chain") ?: "chain",
                psiphonTransport = p.getString("psiphonTransport", "direct") ?: "direct",
                psiphonRegion = p.getString("psiphonRegion", "US") ?: "US",
                psiphonBundledList = p.getBoolean("psiphonBundledList", true),
                quickReconnect = p.getBoolean("quickReconnect", true),
                cfRelayEnabled = p.getBoolean("cfRelayEnabled", false),
                cfRelayUrl = p.getString("cfRelayUrl", "") ?: "",
                cfWorkerName = p.getString("cfWorkerName", "oryvexpulse-relay") ?: "oryvexpulse-relay"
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
