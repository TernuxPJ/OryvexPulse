package com.oryvex.oryvexpulse

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private val bgCol = 0xFF08080A.toInt()
    private val cardCol = 0xFF0D0D10.toInt()
    private val borderCol = 0xFF1E293B.toInt()
    private val royalBlue = 0xFF2563EB.toInt()
    private val emerald = 0xFF10B981.toInt()
    private val textMain = 0xFFF8FAFC.toInt()
    private val textMuted = 0xFF94A3B8.toInt()

    private lateinit var logView: TextView
    private val logLines = ArrayDeque<String>()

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

    private fun appendLog(line: String) {
        logLines.addLast(line)
        while (logLines.size > 60) logLines.removeFirst()
        logView.text = logLines.joinToString("\n")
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

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badge = label("ORYVEX", Color.WHITE, 11f, true).apply {
            background = cardBg(royalBlue, royalBlue, 6)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        val title = label("  OryvexPulse v$versionName", textMain, 19f, true)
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

        // Update banner (hidden until newer release is detected)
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

        // Hero Connect Orb Card
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = cardBg(cardCol, borderCol, 16)
            setPadding(dp(16), dp(22), dp(16), dp(22))
        }
        var connected = OryvexService.isRunning
        val statusText = label(if (connected) "Connected" else "Ready to connect · Android ${Build.VERSION.RELEASE}", textMuted, 13f).apply {
            gravity = Gravity.CENTER
        }
        val orb = Button(this).apply {
            text = if (connected) "DISCONNECT" else "CONNECT"
            isAllCaps = true
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = orbBg(if (connected) emerald else royalBlue, if (connected) 0xFF34D399.toInt() else 0xFF60A5FA.toInt())
        }
        heroCard.addView(orb, LinearLayout.LayoutParams(dp(148), dp(148)))
        heroCard.addView(statusText, lpMatch(0, dp(14), 0, 0))
        root.addView(heroCard, lpMatch(0, 0, 0, dp(14)))

        // Settings Card
        val settingsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(cardCol, borderCol, 14)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        
        val protocols = arrayOf("masque (h2)", "masque (h3)", "wireguard", "gool")
        val countries = arrayOf("Auto (Fastest)", "United States (US)", "Germany (DE)", "Netherlands (NL)", "United Kingdom (GB)", "France (FR)", "Canada (CA)", "Japan (JP)", "Singapore (SG)")
        val protoSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, protocols)
            background = cardBg(0xFF141820.toInt(), borderCol, 10)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val countrySpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, countries)
            background = cardBg(0xFF141820.toInt(), borderCol, 10)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val endpointLabel = label("SOCKS5: 127.0.0.1:8726  |  HTTP: 127.0.0.1:8727", textMuted, 12f)
        settingsCard.addView(label("Outer Carrier & Transport", textMuted, 12f))
        settingsCard.addView(protoSpinner, lpMatch(0, dp(4), 0, dp(10)))
        settingsCard.addView(label("Exit Country", textMuted, 12f))
        settingsCard.addView(countrySpinner, lpMatch(0, dp(4), 0, dp(10)))
        settingsCard.addView(endpointLabel, lpMatch(0, dp(2), 0, 0))
        val routeSummaryProvider = { "${protoSpinner.selectedItem} -> ${countrySpinner.selectedItem}" }

        root.addView(settingsCard, lpMatch(0, 0, 0, dp(14)))

        // Live Logs Card
        val logsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(cardCol, borderCol, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        logsCard.addView(label("Live Logs", textMain, 13f, true), lpMatch(0, 0, 0, dp(6)))
        logView = TextView(this).apply {
            setTextColor(textMuted)
            textSize = 11f
            typeface = Typeface.MONOSPACE
        }
        logsCard.addView(logView, lpMatch(0, 0, 0, 0))
        root.addView(logsCard, lpMatch(0, 0, 0, 0))

        appendLog("[init] OryvexPulse v$versionName (MASQUE + Psiphon) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")

        orb.setOnClickListener {
            connected = !connected
            val summary = routeSummaryProvider()
            if (connected) {
                OryvexService.start(this, summary)
                orb.text = "DISCONNECT"
                orb.background = orbBg(emerald, 0xFF34D399.toInt())
                statusText.text = "Connected · $summary"
                appendLog("[tunnel] Started foreground service ($summary)")
            } else {
                OryvexService.stop(this)
                orb.text = "CONNECT"
                orb.background = orbBg(royalBlue, 0xFF60A5FA.toInt())
                statusText.text = "Disconnected"
                appendLog("[tunnel] Stopped service")
            }
        }

        fun runUpdateCheck(manual: Boolean) {
            if (manual) appendLog("[updater] Checking GitHub releases for TernuxPJ/OryvexPulse...")
            Thread {
                val res = UpdateChecker.check(versionName)
                runOnUiThread {
                    res.onSuccess { upd ->
                        if (upd != null) {
                            updateLabel.text = "New version v${upd.version} available"
                            updateBanner.visibility = View.VISIBLE
                            updateAction.setOnClickListener {
                                val url = upd.apkUrl ?: upd.pageUrl
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                            appendLog("[updater] Update available: v${upd.version}")
                        } else if (manual) {
                            appendLog("[updater] Up to date (v$versionName)")
                        }
                    }.onFailure { err ->
                        if (manual) appendLog("[updater] Check failed: ${err.message}")
                    }
                }
            }.start()
        }

        checkBtn.setOnClickListener { runUpdateCheck(true) }
        runUpdateCheck(false)

        setContentView(scroll)
    }
}
