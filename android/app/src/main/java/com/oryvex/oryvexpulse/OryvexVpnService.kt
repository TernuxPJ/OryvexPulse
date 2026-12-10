package com.oryvex.oryvexpulse

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.Os
import androidx.core.app.NotificationCompat
import hev.htproxy.TProxyService
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class OryvexVpnService : VpnService() {
    companion object {
        private const val CHANNEL_ID = "oryvexpulse_vpn"
        private const val NOTIF_ID = 2041
        const val ACTION_START = "com.oryvex.oryvexpulse.START"
        const val ACTION_STOP = "com.oryvex.oryvexpulse.STOP"
        const val SOCKS_PORT = 8726
        const val HTTP_PORT = 8727

        @Volatile var state: String = "disconnected"
        @Volatile var activeSummary: String = ""
        @Volatile var stateListener: ((String, String) -> Unit)? = null

        private fun updateState(newState: String, summary: String = "") {
            state = newState
            activeSummary = summary
            stateListener?.invoke(newState, summary)
        }

        fun start(ctx: Context) {
            val intent = Intent(ctx, OryvexVpnService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        }

        fun stop(ctx: Context) {
            val intent = Intent(ctx, OryvexVpnService::class.java).apply { action = ACTION_STOP }
            ctx.startService(intent)
        }
    }

    private var coreProc: Process? = null
    private var tunFd: ParcelFileDescriptor? = null
    private var workerThread: Thread? = null
    @Volatile private var stopping = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                teardown()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val cfg = PulseConfig.load(this)
                startForegroundNotif("Connecting: ${cfg.routeBadge()}")
                startTunnel(cfg)
                return START_STICKY
            }
        }
    }

    private fun startForegroundNotif(text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "OryvexPulse VPN", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), piFlags)
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("OryvexPulse VPN")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
        startForeground(NOTIF_ID, notif)
    }

    private fun ensureSymlink(target: File, link: File) {
        if (!target.exists()) return
        runCatching {
            if (link.exists()) link.delete()
            Os.symlink(target.absolutePath, link.absolutePath)
        }
    }

    private fun launchAetherProcess(
        cfg: PulseConfig,
        aetherBin: File,
        nativeDir: File,
        dataDir: File,
        binDir: File,
        forceNoEch: Boolean
    ): Process {
        ensureSymlink(File(nativeDir, "libpsiphon_tunnel_core.so"), File(binDir, "psiphon-tunnel-core"))
        ensureSymlink(File(nativeDir, "liblyrebird.so"), File(binDir, "lyrebird"))
        val entriesFile = if (cfg.psiphonBundledList) PulseConfig.ensurePsiphonEntries(this) else null
        val args = cfg.buildAetherArgs(entriesFile?.absolutePath, forceNoEch = forceNoEch)
        val cmd = mutableListOf(aetherBin.absolutePath).apply { addAll(args) }
        LogBus.post("[core] Launching Aether Core: ${cfg.cliPreview(forceNoEch)}")
        val pb = ProcessBuilder(cmd)
            .directory(dataDir)
            .redirectErrorStream(true)
        val env = pb.environment()
        val oldPath = env["PATH"] ?: "/system/bin:/system/xbin"
        env["PATH"] = "${binDir.absolutePath}:${nativeDir.absolutePath}:$oldPath"
        env["HOME"] = dataDir.absolutePath
        env["XDG_DATA_HOME"] = dataDir.absolutePath
        val psiphonLib = File(nativeDir, "libpsiphon_tunnel_core.so")
        val lyrebirdLib = File(nativeDir, "liblyrebird.so")
        if (psiphonLib.exists()) {
            env["AETHER_PSIPHON_BIN"] = psiphonLib.absolutePath
        }
        if (lyrebirdLib.exists()) {
            env["AETHER_LYREBIRD_BIN"] = lyrebirdLib.absolutePath
        }
        env["TMPDIR"] = cacheDir.absolutePath
        env["NO_COLOR"] = "1"
        env["RUST_LOG_STYLE"] = "never"
        return pb.start()
    }

    private fun startTunnel(cfg: PulseConfig) {
        teardown()
        stopping = false
        val badge = cfg.routeBadge()
        updateState("connecting", "Connecting: $badge")

        workerThread = Thread {
            try {
                val nativeDir = File(applicationInfo.nativeLibraryDir)
                val dataDir = File(filesDir, "pulse-data").apply { mkdirs() }
                val binDir = File(filesDir, "bin").apply { mkdirs() }

                val aetherBin = File(nativeDir, "liboryvex_aether.so")
                val fallbackBin = File(nativeDir, "liboryvexpulse_core.so")
                val useAether = aetherBin.exists()

                if (!useAether && !fallbackBin.exists()) {
                    LogBus.post("[error] Native core missing in ${nativeDir.absolutePath}")
                    updateState("disconnected", "Core binary missing")
                    stopSelf()
                    return@Thread
                }

                var ready = false
                var forceNoEch = false
                val maxRuns = if (useAether && cfg.echEnabled) 2 else 1

                for (runIdx in 0 until maxRuns) {
                    if (stopping) break
                    val echFailed = AtomicBoolean(false)

                    val proc = if (useAether) {
                        launchAetherProcess(cfg, aetherBin, nativeDir, dataDir, binDir, forceNoEch)
                    } else {
                        val cmd = mutableListOf(
                            fallbackBin.absolutePath,
                            "-listen", "127.0.0.1:${cfg.socksPort}",
                            "-http-listen", "127.0.0.1:${cfg.httpPort}",
                            "-data-dir", dataDir.absolutePath
                        )
                        if (cfg.psiphonRegion.isNotBlank()) {
                            cmd.add("-country")
                            cmd.add(cfg.psiphonRegion.uppercase())
                        }
                        LogBus.post("[core] Launching ARMv7 Core ($badge)...")
                        ProcessBuilder(cmd)
                            .directory(dataDir)
                            .redirectErrorStream(true)
                            .start()
                    }
                    coreProc = proc

                    Thread {
                        runCatching {
                            proc.inputStream.bufferedReader().useLines { lines ->
                                lines.forEach { line ->
                                    val lower = line.lowercase()
                                    if (lower.contains("no ech key to offer") || lower.contains("error: ech(")) {
                                        echFailed.set(true)
                                    }
                                    LogBus.post(line)
                                }
                            }
                        }
                    }.start()

                    LogBus.post("[vpn] Waiting for Aether + Psiphon tunnel to pass real traffic on 127.0.0.1:${cfg.socksPort}...")
                    val deadline = System.currentTimeMillis() + 110_000L
                    var attempt = 0
                    while (System.currentTimeMillis() < deadline && !stopping) {
                        if (!isProcAlive(proc)) {
                            LogBus.post("[core] Core exited early (code=${proc.exitValue()})")
                            // Give log reader a brief moment to flush final error line
                            try { Thread.sleep(250) } catch (_: Throwable) {}
                            break
                        }
                        if (probePort("127.0.0.1", cfg.socksPort) && probeTunnelTraffic(cfg.socksPort, cfg.httpPort, attempt)) {
                            ready = true
                            break
                        }
                        attempt++
                        try { Thread.sleep(1500) } catch (_: Throwable) {}
                    }

                    if (ready || stopping) break

                    if (useAether && !forceNoEch && echFailed.get()) {
                        LogBus.post("[vpn] ECH DNS blocked on this network — retrying cleanly without ECH...")
                        runCatching { proc.destroy() }
                        coreProc = null
                        forceNoEch = true
                        continue
                    }
                    break
                }

                if (!ready || stopping) {
                    LogBus.post("[vpn] Tunnel did not pass real traffic within timeout.")
                    teardown()
                    stopSelf()
                    return@Thread
                }

                LogBus.post("[vpn] Real traffic verified through 127.0.0.1:${cfg.socksPort}! Establishing Android TUN...")
                val builder = Builder()
                    .setSession("OryvexPulse")
                    .setMtu(8500)
                    .addAddress("10.240.0.1", 30)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("8.8.8.8")
                runCatching { builder.addDisallowedApplication(packageName) }

                val pfd = builder.establish()
                if (pfd == null) {
                    LogBus.post("[vpn] Failed to establish VpnService interface.")
                    teardown()
                    stopSelf()
                    return@Thread
                }
                tunFd = pfd

                val tproxyCfg = File(cacheDir, "tproxy.yml")
                tproxyCfg.writeText(
                    """
                    tunnel:
                      mtu: 8500
                    socks5:
                      port: ${cfg.socksPort}
                      address: 127.0.0.1
                      udp: 'udp'
                    misc:
                      task-stack-size: 81920
                      connect-timeout: 5000
                      read-write-timeout: 60000
                      log-level: warn
                    """.trimIndent()
                )
                System.loadLibrary("hev-socks5-tunnel")
                val ok = TProxyService.TProxyStartService(tproxyCfg.absolutePath, pfd.fd)
                if (!ok) {
                    LogBus.post("[vpn] TProxyStartService returned false.")
                    teardown()
                    stopSelf()
                    return@Thread
                }

                val summary = if (forceNoEch) "Connected · $badge (no-ECH)" else "Connected · $badge"
                startForegroundNotif(summary)
                updateState("connected", summary)
                LogBus.post("[vpn] Whole-device VPN active via hev-socks5-tunnel (API ${Build.VERSION.SDK_INT})")
            } catch (t: Throwable) {
                LogBus.post("[error] ${t.javaClass.simpleName}: ${t.message}")
                teardown()
                stopSelf()
            }
        }
        workerThread?.start()
    }

    private fun isProcAlive(p: Process): Boolean =
        runCatching { p.exitValue(); false }.getOrDefault(true)

    private fun probePort(host: String, port: Int): Boolean =
        runCatching {
            Socket().use { s -> s.connect(InetSocketAddress(host, port), 350) }
            true
        }.getOrDefault(false)

    private fun probeTunnelTraffic(socksPort: Int, httpPort: Int, attempt: Int): Boolean {
        val urls = arrayOf(
            "http://cp.cloudflare.com/generate_204",
            "http://connectivitycheck.gstatic.com/generate_204",
            "http://1.1.1.1/cdn-cgi/trace"
        )
        // Prefer local HTTP proxy (remote DNS inside tunnel) so local ISP DNS poisoning cannot break the probe
        if (probePort("127.0.0.1", httpPort)) {
            val httpOk = runCatching {
                val proxy = java.net.Proxy(java.net.Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", httpPort))
                val conn = (java.net.URL(urls[attempt % urls.size]).openConnection(proxy) as java.net.HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                }
                val code = conn.responseCode
                conn.disconnect()
                code in 200..399
            }.getOrDefault(false)
            if (httpOk) return true
        }
        // Fallback: direct IP probe through SOCKS5 (avoids local DNS lookup)
        return runCatching {
            val proxy = java.net.Proxy(java.net.Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
            val conn = (java.net.URL("http://1.1.1.1/cdn-cgi/trace").openConnection(proxy) as java.net.HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                instanceFollowRedirects = false
                requestMethod = "GET"
            }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..399
        }.getOrDefault(false)
    }

    private fun teardown() {
        stopping = true
        runCatching { TProxyService.TProxyStopService() }
        runCatching { tunFd?.close() }
        tunFd = null
        runCatching { coreProc?.destroy() }
        coreProc = null
        updateState("disconnected", "Disconnected")
    }

    override fun onRevoke() {
        teardown()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }
}
