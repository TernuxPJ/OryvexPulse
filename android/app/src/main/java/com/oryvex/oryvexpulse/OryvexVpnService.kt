package com.oryvex.oryvexpulse

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import hev.htproxy.TProxyService
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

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

        fun start(ctx: Context, countryIso: String) {
            val intent = Intent(ctx, OryvexVpnService::class.java).apply {
                action = ACTION_START
                putExtra("country", countryIso)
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
                val country = intent?.getStringExtra("country") ?: ""
                startForegroundNotif("Connecting (${if (country.isEmpty()) "Auto" else country})...")
                startTunnel(country)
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

    private fun startTunnel(countryIso: String) {
        teardown()
        stopping = false
        val label = if (countryIso.isEmpty()) "Auto" else countryIso
        updateState("connecting", "Connecting ($label)...")

        workerThread = Thread {
            try {
                val nativeDir = applicationInfo.nativeLibraryDir
                val coreBin = File(nativeDir, "liboryvexpulse_core.so")
                if (!coreBin.exists()) {
                    LogBus.post("[error] Native core missing: ${coreBin.absolutePath}")
                    updateState("disconnected", "Core binary missing")
                    stopSelf()
                    return@Thread
                }
                val dataDir = File(filesDir, "pulse-data").apply { mkdirs() }
                val cmd = mutableListOf(
                    coreBin.absolutePath,
                    "-listen", "127.0.0.1:$SOCKS_PORT",
                    "-http-listen", "127.0.0.1:$HTTP_PORT",
                    "-data-dir", dataDir.absolutePath
                )
                if (countryIso.isNotEmpty()) {
                    cmd.add("-country")
                    cmd.add(countryIso)
                }
                LogBus.post("[core] Starting OryvexPulse Core ($label)...")
                val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
                coreProc = proc

                Thread {
                    runCatching {
                        proc.inputStream.bufferedReader().useLines { lines ->
                            lines.forEach { line -> LogBus.post(line) }
                        }
                    }
                }.start()

                var ready = false
                for (i in 0 until 90) {
                    if (stopping) return@Thread
                    if (!isProcAlive(proc)) {
                        LogBus.post("[core] Core exited early (code=${proc.exitValue()})")
                        break
                    }
                    if (probePort("127.0.0.1", SOCKS_PORT)) {
                        ready = true
                        break
                    }
                    Thread.sleep(500)
                }
                if (!ready || stopping) {
                    LogBus.post("[vpn] Tunnel core did not become ready.")
                    teardown()
                    stopSelf()
                    return@Thread
                }

                LogBus.post("[vpn] SOCKS5 127.0.0.1:$SOCKS_PORT ready. Creating Android TUN...")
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
                      port: $SOCKS_PORT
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

                val summary = "Connected · $label (VPN Active)"
                startForegroundNotif(summary)
                updateState("connected", summary)
                LogBus.post("[vpn] System-wide VPN active via hev-socks5-tunnel (API ${Build.VERSION.SDK_INT})")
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
            Socket().use { s -> s.connect(InetSocketAddress(host, port), 300) }
            true
        }.getOrDefault(false)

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
