package com.oryvex.oryvexpulse

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

class MainActivity : AppCompatActivity() {
    companion object {
        private const val VPN_REQ_CODE = 7701
    }

    private val bgCol = 0xFF08080A.toInt()
    private val cardCol = 0xFF0D0D10.toInt()
    private val borderCol = 0xFF1E293B.toInt()
    private val royalBlue = 0xFF2563EB.toInt()
    private val emerald = 0xFF10B981.toInt()
    private val amber = 0xFFF59E0B.toInt()
    private val textMain = 0xFFF8FAFC.toInt()
    private val textMuted = 0xFF94A3B8.toInt()

    private lateinit var logView: TextView
    private lateinit var orb: Button
    private lateinit var statusText: TextView
    private lateinit var countrySpinner: Spinner
    private var pendingCountryIso: String = ""

    private val countryPairs = listOf(
        "" to "Auto (Fastest)",
        "US" to "United States (US)",
        "DE" to "Germany (DE)",
        "NL" to "Netherlands (NL)",
        "GB" to "United Kingdom (GB)",
        "FR" to "France (FR)",
        "CA" to "Canada (CA)",
        "JP" to "Japan (JP)",
        "SG" to "Singapore (SG)",
        "FI" to "Finland (FI)",
        "SE" to "Sweden (SE)",
        "CH" to "Switzerland (CH)"
    )

    private val logListener: (String) -> Unit = {
        runOnUiThread { logView.text = LogBus.snapshot() }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun cardBg(fill: Int, stroke: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            setStroke(dp(1), stroke)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun orbBg(fill: Int, ring: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke(dp(5), ring)
        }

    private fun lpMatch(l: Int, t: Int, r: Int, b: Int) =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(l, t, r, b) }

    private fun label(text: String, color: Int, sizeSp: Float, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = sizeSp
            if (bold) setTypeface(null, Typeface.BOLD)
        }

    private fun renderVpnState(st: String, summary: String) {
        when (st) {
            "connected" -> {
                orb.text = "DISCONNECT"
                orb.background = orbBg(emerald, 0xFF34D399.toInt())
                statusText.text = summary.ifEmpty { "Connected (VPN Active)" }
            }
            "connecting" -> {
                orb.text = "CANCEL"
                orb.background = orbBg(amber, 0xFFFBBF24.toInt())
                statusText.text = summary.ifEmpty { "Connecting..." }
            }
            else -> {
                orb.text = "CONNECT"
                orb.background = orbBg(royalBlue, 0xFF60A5FA.toInt())
                statusText.text = summary.ifEmpty { "Ready · Android ${Build.VERSION.RELEASE}" }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val versionName = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0"
        }.getOrDefault("1.0.0")

        val scroll = ScrollView(this).apply { setBackgroundColor(bgCol) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(24))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        scroll.addView(root)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badge = label("ORYVEX", Color.WHITE, 11f, true).apply {
            background = cardBg(royalBlue, royalBlue, 6)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        val title = label("  OryvexPulse v$versionName", textMain, 18f, true)
        val checkBtn = Button(this).apply {
            text = "Updates"
            isAllCaps = false
            setTextColor(textMain)
            background = cardBg(0xFF141820.toInt(), borderCol, 8)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        header.addView(badge)
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(checkBtn)
        root.addView(header, lpMatch(0, 0, 0, dp(10)))

        val updateBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = cardBg(0xFF172554.toInt(), royalBlue, 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
        }
        val updateLabel = label("", Color.WHITE, 13f, true)
        val updateAction = Button(this).apply {
            text = "Download"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = cardBg(royalBlue, royalBlue, 8)
        }
        updateBanner.addView(updateLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        updateBanner.addView(updateAction)
        root.addView(updateBanner, lpMatch(0, 0, 0, dp(12)))

        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = cardBg(cardCol, borderCol, 16)
            setPadding(dp(16), dp(22), dp(16), dp(22))
        }
        statusText = label("Ready · Android ${Build.VERSION.RELEASE}", textMuted, 13f).apply {
            gravity = Gravity.CENTER
        }
        orb = Button(this).apply {
            text = "CONNECT"
            isAllCaps = true
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = orbBg(royalBlue, 0xFF60A5FA.toInt())
        }
        heroCard.addView(orb, LinearLayout.LayoutParams(dp(150), dp(150)))
        heroCard.addView(statusText, lpMatch(0, dp(14), 0, 0))
        root.addView(heroCard, lpMatch(0, 0, 0, dp(14)))

        val settingsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(cardCol, borderCol, 14)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        countrySpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                countryPairs.map { it.second }
            )
            background = cardBg(0xFF141820.toInt(), borderCol, 10)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val ipBtn = Button(this).apply {
            text = "Check Exit IP"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = cardBg(0xFF1E293B.toInt(), borderCol, 10)
            setOnClickListener {
                LogBus.post("[geoip] Checking exit IP...")
                Thread {
                    val res = runCatching {
                        val proxy = if (OryvexVpnService.state == "connected") {
                            Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", OryvexVpnService.HTTP_PORT))
                        } else {
                            Proxy.NO_PROXY
                        }
                        val conn = (URL("https://api.ipify.org").openConnection(proxy) as HttpURLConnection).apply {
                            connectTimeout = 8000
                            readTimeout = 8000
                        }
                        conn.inputStream.bufferedReader().use { it.readText().trim() }
                    }
                    res.onSuccess { ip -> LogBus.post("[geoip] Exit IP: $ip") }
                        .onFailure { e -> LogBus.post("[geoip] Failed: ${e.message}") }
                }.start()
            }
        }
        settingsCard.addView(label("Exit Country", textMuted, 12f))
        settingsCard.addView(countrySpinner, lpMatch(0, dp(4), 0, dp(10)))
        settingsCard.addView(label("Local SOCKS5: 127.0.0.1:8726 · HTTP: 127.0.0.1:8727", textMuted, 11f), lpMatch(0, 0, 0, dp(10)))
        settingsCard.addView(ipBtn, lpMatch(0, 0, 0, 0))
        root.addView(settingsCard, lpMatch(0, 0, 0, dp(14)))

        val logsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(cardCol, borderCol, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        logsCard.addView(label("Live Core Logs", textMain, 13f, true), lpMatch(0, 0, 0, dp(6)))
        logView = TextView(this).apply {
            setTextColor(textMuted)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            text = LogBus.snapshot()
        }
        logsCard.addView(logView, lpMatch(0, 0, 0, 0))
        root.addView(logsCard, lpMatch(0, 0, 0, 0))

        LogBus.addListener(logListener)
        OryvexVpnService.stateListener = { st, sum -> runOnUiThread { renderVpnState(st, sum) } }
        renderVpnState(OryvexVpnService.state, OryvexVpnService.activeSummary)

        if (LogBus.snapshot().isEmpty()) {
            LogBus.post("[init] OryvexPulse v$versionName · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        }

        orb.setOnClickListener {
            if (OryvexVpnService.state == "disconnected") {
                pendingCountryIso = countryPairs[countrySpinner.selectedItemPosition].first
                val prep = VpnService.prepare(this)
                if (prep != null) {
                    @Suppress("DEPRECATION")
                    startActivityForResult(prep, VPN_REQ_CODE)
                } else {
                    OryvexVpnService.start(this, pendingCountryIso)
                }
            } else {
                OryvexVpnService.stop(this)
            }
        }

        fun runUpdateCheck(manual: Boolean) {
            if (manual) LogBus.post("[updater] Checking GitHub releases for TernuxPJ/OryvexPulse...")
            Thread {
                val res = UpdateChecker.check(versionName)
                runOnUiThread {
                    res.onSuccess { upd ->
                        if (upd != null) {
                            updateLabel.text = "New version v${upd.version} available"
                            updateBanner.visibility = View.VISIBLE
                            updateAction.setOnClickListener {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(upd.apkUrl ?: upd.pageUrl)))
                            }
                            LogBus.post("[updater] Update available: v${upd.version}")
                        } else if (manual) {
                            LogBus.post("[updater] Up to date (v$versionName)")
                        }
                    }.onFailure { err ->
                        if (manual) LogBus.post("[updater] Check failed: ${err.message}")
                    }
                }
            }.start()
        }
        checkBtn.setOnClickListener { runUpdateCheck(true) }
        runUpdateCheck(false)

        setContentView(scroll)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_REQ_CODE) {
            if (resultCode == Activity.RESULT_OK) {
                OryvexVpnService.start(this, pendingCountryIso)
            } else {
                LogBus.post("[vpn] VPN permission denied by user.")
            }
        }
    }

    override fun onDestroy() {
        LogBus.removeListener(logListener)
        OryvexVpnService.stateListener = null
        super.onDestroy()
    }
}
