package com.oryvex.oryvexpulse

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

class MainActivity : AppCompatActivity() {
    companion object {
        private const val REQ_VPN = 4101
        private val BG = Color.parseColor("#08080A")
        private val CARD = Color.parseColor("#0D0D10")
        private val INPUT_BG = Color.parseColor("#13141A")
        private val BORDER = Color.parseColor("#1E222E")
        private val BLUE = Color.parseColor("#2563EB")
        private val EMERALD = Color.parseColor("#10B981")
        private val AMBER = Color.parseColor("#F59E0B")
        private val TEXT_PRI = Color.parseColor("#F3F4F6")
        private val TEXT_MUT = Color.parseColor("#9CA3AF")
    }

    private val countries = PulseConfig.KNOWN_COUNTRIES
    private lateinit var heroCountrySpinner: Spinner
    private lateinit var psiphonCountrySpinner: Spinner
    private var syncingCountry = false

    private lateinit var cfg: PulseConfig
    private lateinit var orbBtn: Button
    private lateinit var statusPill: TextView
    private lateinit var routePill: TextView
    private lateinit var orbSubLabel: TextView
    private lateinit var ipLabel: TextView
    private lateinit var cliPreviewText: TextView
    private lateinit var logView: TextView
    private lateinit var updateBanner: LinearLayout
    private lateinit var updateText: TextView
    private lateinit var tabProtocolsBtn: Button
    private lateinit var tabPsiphonBtn: Button
    private lateinit var tabProxyBtn: Button
    private lateinit var tabRelayBtn: Button
    private lateinit var tabProtocolsPane: LinearLayout
    private lateinit var tabPsiphonPane: LinearLayout
    private lateinit var tabProxyPane: LinearLayout
    private lateinit var tabRelayPane: LinearLayout
    private lateinit var relayEnabledBox: CheckBox
    private lateinit var relayUrlEdit: EditText
    private lateinit var relayTokenEdit: EditText
    private lateinit var relayStatusText: TextView
    private var latestRelease: ReleaseUpdate? = null
    private val logListener: (String) -> Unit = {
        runOnUiThread { logView.text = LogBus.snapshot() }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun pillBg(fill: Int, stroke: Int = Color.TRANSPARENT, radiusDp: Int = 14): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }

    private fun makeSpinner(items: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit): Spinner {
        return Spinner(this).apply {
            background = pillBg(INPUT_BG, BORDER, 10)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            adapter = object : ArrayAdapter<String>(this@MainActivity, android.R.layout.simple_spinner_item, items) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    return (super.getView(position, convertView, parent) as TextView).apply {
                        setTextColor(TEXT_PRI); textSize = 13f
                    }
                }
                override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                    return (super.getDropDownView(position, convertView, parent) as TextView).apply {
                        setTextColor(TEXT_PRI); setBackgroundColor(CARD); setPadding(dp(14), dp(10), dp(14), dp(10)); textSize = 13f
                    }
                }
            }
            setSelection(selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) = onSelect(pos)
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
    }

    private fun makeEdit(initial: String, onChanged: (String) -> Unit): EditText = EditText(this).apply {
        setText(initial)
        setTextColor(TEXT_PRI)
        setHintTextColor(TEXT_MUT)
        textSize = 13f
        background = pillBg(INPUT_BG, BORDER, 10)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setSingleLine(true)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { onChanged(s?.toString() ?: "") }
        })
    }

    private fun addFieldRow(parent: LinearLayout, label: String, control: View) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(4))
        }
        row.addView(TextView(this).apply {
            text = label; setTextColor(TEXT_MUT); textSize = 12f; setPadding(0, 0, 0, dp(4))
        })
        row.addView(control, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        parent.addView(row)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = PulseConfig.load(this)
        val verName = runCatching { packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0" }.getOrDefault("1.0.0")

        val scroll = ScrollView(this).apply { setBackgroundColor(BG); isFillViewport = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(22))
        }
        scroll.addView(root)

        // Header bar
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "ORYVEX"; setTextColor(Color.WHITE); textSize = 11f; setTypeface(null, Typeface.BOLD)
            background = pillBg(BLUE, radiusDp = 8); setPadding(dp(9), dp(4), dp(9), dp(4))
        })
        header.addView(TextView(this).apply {
            text = "  OryvexPulse v$verName"; setTextColor(TEXT_PRI); textSize = 17f; setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val checkUpdBtn = Button(this).apply {
            text = "Updates"; isAllCaps = false; textSize = 12f; setTextColor(TEXT_PRI)
            background = pillBg(INPUT_BG, BORDER, 10); setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { runUpdateCheck(verName, manual = true) }
        }
        header.addView(checkUpdBtn)
        root.addView(header)

        // Status pills row
        val pillsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(10))
        }
        statusPill = TextView(this).apply {
            text = "Disconnected"; setTextColor(Color.WHITE); textSize = 11f; setTypeface(null, Typeface.BOLD)
            background = pillBg(Color.parseColor("#374151"), radiusDp = 12); setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        routePill = TextView(this).apply {
            text = cfg.routeBadge(); setTextColor(Color.WHITE); textSize = 11f; setTypeface(null, Typeface.BOLD)
            background = pillBg(BLUE, radiusDp = 12); setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            }
        }
        pillsRow.addView(statusPill); pillsRow.addView(routePill)
        root.addView(pillsRow)

        // Update banner
        updateBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = pillBg(Color.parseColor("#172554"), BLUE, 12)
            setPadding(dp(12), dp(10), dp(12), dp(10)); visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        updateText = TextView(this).apply {
            setTextColor(TEXT_PRI); textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val dlBtn = Button(this).apply {
            text = "Download"; isAllCaps = false; textSize = 12f; setTextColor(Color.WHITE)
            background = pillBg(BLUE, radiusDp = 8); setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener {
                val u = latestRelease?.apkUrl ?: latestRelease?.pageUrl ?: return@setOnClickListener
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
            }
        }
        updateBanner.addView(updateText); updateBanner.addView(dlBtn)
        root.addView(updateBanner)

        // Centered Hero Card (matches Windows desktop layout!)
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = pillBg(CARD, BORDER, 16); setPadding(dp(16), dp(20), dp(16), dp(16))
        }
        orbBtn = Button(this).apply {
            text = "CONNECT"; textSize = 17f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(BLUE); setStroke(dp(4), Color.parseColor("#60A5FA"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(136), dp(136))
            setOnClickListener { toggleVpn() }
        }
        heroCard.addView(orbBtn)

        orbSubLabel = TextView(this).apply {
            text = cfg.routeBadge(); setTextColor(TEXT_MUT); textSize = 12f; gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(8))
        }
        heroCard.addView(orbSubLabel)

        val initCountryIdx = countries.indexOfFirst { it.first.equals(cfg.psiphonRegion, ignoreCase = true) }.coerceAtLeast(0)
        heroCountrySpinner = makeSpinner(countries.map { it.second }, initCountryIdx) { pos ->
            if (syncingCountry) return@makeSpinner
            syncingCountry = true
            cfg.psiphonRegion = countries[pos].first
            if (::psiphonCountrySpinner.isInitialized && psiphonCountrySpinner.selectedItemPosition != pos) {
                psiphonCountrySpinner.setSelection(pos)
            }
            onConfigChanged()
            syncingCountry = false
        }
        heroCard.addView(heroCountrySpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        // Quick action row: Check Exit IP + Update Psiphon Servers
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
        }
        val checkIpBtn = Button(this).apply {
            text = "Check Exit IP"; isAllCaps = false; textSize = 12f; setTextColor(TEXT_PRI)
            background = pillBg(INPUT_BG, BORDER, 10); setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { checkExitIp() }
        }
        val updateServersBtn = Button(this).apply {
            text = "Update Psiphon Servers"; isAllCaps = false; textSize = 12f; setTextColor(TEXT_PRI)
            background = pillBg(INPUT_BG, BORDER, 10); setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            }
            setOnClickListener { updatePsiphonServers() }
        }
        quickRow.addView(checkIpBtn); quickRow.addView(updateServersBtn)
        heroCard.addView(quickRow)

        ipLabel = TextView(this).apply {
            text = "SOCKS5: 127.0.0.1:${cfg.socksPort}  |  HTTP: 127.0.0.1:${cfg.httpPort}  |  Exit IP: Not checked"
            setTextColor(TEXT_MUT); textSize = 11f; gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0)
        }
        heroCard.addView(ipLabel)
        root.addView(heroCard)

        // 3 Windows-style Settings Tabs
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, dp(10))
        }
        fun makeTabBtn(title: String, idx: Int): Button = Button(this).apply {
            text = title; isAllCaps = false; textSize = 11.5f; setTextColor(TEXT_PRI)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) leftMargin = dp(6)
            }
            setOnClickListener { selectTab(idx) }
        }
        tabProtocolsBtn = makeTabBtn("Protocols", 0)
        tabPsiphonBtn = makeTabBtn("Psiphon", 1)
        tabProxyBtn = makeTabBtn("Proxy", 2)
        tabRelayBtn = makeTabBtn("CF Relay", 3)
        tabBar.addView(tabProtocolsBtn); tabBar.addView(tabPsiphonBtn); tabBar.addView(tabProxyBtn); tabBar.addView(tabRelayBtn)
        root.addView(tabBar)

        // Tab 0: Protocols & Tunnel Settings (100% Windows Desktop parity)
        tabProtocolsPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = pillBg(CARD, BORDER, 14); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        tabProtocolsPane.addView(TextView(this).apply {
            text = "Protocols & Tunnel Settings"; setTextColor(TEXT_PRI); textSize = 14.5f; setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })
        val protocols = listOf("masque", "wg", "gool", "mim", "wg-over-masque")
        addFieldRow(tabProtocolsPane, "Protocol", makeSpinner(protocols, protocols.indexOf(cfg.protocol).coerceAtLeast(0)) {
            cfg.protocol = protocols[it]; onConfigChanged()
        })
        val transportVals = listOf("h2", "h3")
        val transportLabels = listOf("HTTP/2 (TCP)", "HTTP/3 (QUIC)")
        addFieldRow(tabProtocolsPane, "Tunnel Transport", makeSpinner(transportLabels, transportVals.indexOf(cfg.masqueTransport).coerceAtLeast(0)) {
            cfg.masqueTransport = transportVals[it]; onConfigChanged()
        })
        addFieldRow(tabProtocolsPane, "TLS SNI", makeEdit(cfg.masqueSni) {
            cfg.masqueSni = it; onConfigChanged()
        }.apply { hint = "chatgpt.com" })

        tabProtocolsPane.addView(CheckBox(this).apply {
            text = "Enable TLS ClientHello Fragment (--fragment)"; isChecked = cfg.fragmentEnabled; setTextColor(TEXT_PRI); textSize = 13f
            setOnCheckedChangeListener { _, checked -> cfg.fragmentEnabled = checked; onConfigChanged() }
        })
        val fragRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sizeBox = makeEdit(cfg.fragmentSize) { cfg.fragmentSize = it; onConfigChanged() }.apply { hint = "10-30" }
        val delayBox = makeEdit(cfg.fragmentDelay) { cfg.fragmentDelay = it; onConfigChanged() }.apply { hint = "10-20" }
        fragRow.addView(sizeBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        fragRow.addView(delayBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) })
        addFieldRow(tabProtocolsPane, "Fragment Size (bytes) / Delay (ms)", fragRow)

        val echDetailsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (cfg.echEnabled) View.VISIBLE else View.GONE
        }
        addFieldRow(echDetailsBox, "ECH DoH DNS (--ech-dns)", makeEdit(cfg.echDns) {
            cfg.echDns = it; onConfigChanged()
        }.apply { hint = PulseConfig.DEFAULT_ECH_DNS })
        addFieldRow(echDetailsBox, "ECH Domain (--ech-domain)", makeEdit(cfg.echDomain) {
            cfg.echDomain = it; onConfigChanged()
        }.apply { hint = PulseConfig.DEFAULT_ECH_DOMAIN })

        tabProtocolsPane.addView(CheckBox(this).apply {
            text = "Enable Encrypted Client Hello (--ech auto)"; isChecked = cfg.echEnabled; setTextColor(TEXT_PRI); textSize = 13f
            setOnCheckedChangeListener { _, checked ->
                cfg.echEnabled = checked
                echDetailsBox.visibility = if (checked) View.VISIBLE else View.GONE
                onConfigChanged()
            }
        })
        tabProtocolsPane.addView(echDetailsBox)

        val scans = listOf("turbo", "balanced", "thorough", "verified", "ironclad")
        addFieldRow(tabProtocolsPane, "Endpoint Scan Mode (--scan)", makeSpinner(scans, scans.indexOf(cfg.scanMode).coerceAtLeast(0)) {
            cfg.scanMode = scans[it]; onConfigChanged()
        })
        val noizeList = listOf("auto", "off", "light", "firewall", "balanced", "gfw", "aggressive")
        addFieldRow(tabProtocolsPane, "Obfuscation (--noize)", makeSpinner(noizeList, noizeList.indexOf(cfg.obfuscation).coerceAtLeast(0)) {
            cfg.obfuscation = noizeList[it]; onConfigChanged()
        })
        val ipList = listOf("v4", "v6", "both")
        addFieldRow(tabProtocolsPane, "IP Version (--ip)", makeSpinner(ipList, ipList.indexOf(cfg.ipVersion).coerceAtLeast(0)) {
            cfg.ipVersion = ipList[it]; onConfigChanged()
        })
        addFieldRow(tabProtocolsPane, "Custom Peer (--peer, optional)", makeEdit(cfg.peer) {
            cfg.peer = it; onConfigChanged()
        }.apply { hint = "ip:port (optional)" })
        val dnsLocRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dnsBox = makeEdit(cfg.dns) { cfg.dns = it; onConfigChanged() }.apply { hint = "DNS (optional)" }
        val exitLocBox = makeEdit(cfg.exitLoc) { cfg.exitLoc = it; onConfigChanged() }.apply { hint = "Exit loc (optional)" }
        dnsLocRow.addView(dnsBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        dnsLocRow.addView(exitLocBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) })
        addFieldRow(tabProtocolsPane, "Custom DNS / WARP Exit Loc", dnsLocRow)

        tabProtocolsPane.addView(CheckBox(this).apply {
            text = "Enable Quick Reconnect (--quick-reconnect)"; isChecked = cfg.quickReconnect; setTextColor(TEXT_PRI); textSize = 13f
            setOnCheckedChangeListener { _, checked -> cfg.quickReconnect = checked; onConfigChanged() }
        })
        root.addView(tabProtocolsPane)

        // Tab 1: Psiphon Country Routing & CDN Fronting (All 32 Countries + All 8 CDN Fronting Sets)
        tabPsiphonPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = pillBg(CARD, BORDER, 14); setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
        }
        tabPsiphonPane.addView(TextView(this).apply {
            text = "Psiphon Country Routing & CDN Fronting"; setTextColor(TEXT_PRI); textSize = 14.5f; setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })
        val roleVals = listOf("chain", "reverse", "only", "off")
        val roleLabels = listOf(
            "Chain: Protocol -> Psiphon (Country Exit)",
            "Reverse: Psiphon -> Protocol (H2)",
            "Psiphon Only (Direct)",
            "Off (Protocol Only)"
        )
        addFieldRow(tabPsiphonPane, "Psiphon Mode Role", makeSpinner(roleLabels, roleVals.indexOf(cfg.psiphonRole).coerceAtLeast(0)) {
            cfg.psiphonRole = roleVals[it]; onConfigChanged()
        })

        val cIdx = countries.indexOfFirst { it.first.equals(cfg.psiphonRegion, ignoreCase = true) }.coerceAtLeast(0)
        psiphonCountrySpinner = makeSpinner(countries.map { it.second }, cIdx) { pos ->
            if (syncingCountry) return@makeSpinner
            syncingCountry = true
            cfg.psiphonRegion = countries[pos].first
            if (::heroCountrySpinner.isInitialized && heroCountrySpinner.selectedItemPosition != pos) {
                heroCountrySpinner.setSelection(pos)
            }
            onConfigChanged()
            syncingCountry = false
        }
        addFieldRow(tabPsiphonPane, "Target Country (--psiphon-region · ${countries.size} regions)", psiphonCountrySpinner)

        val pTransVals = listOf("auto", "cdn", "direct")
        val pTransLabels = listOf("Auto", "CDN Fronting Only", "Direct Only")
        addFieldRow(tabPsiphonPane, "Psiphon Transport (--psiphon-mode)", makeSpinner(pTransLabels, pTransVals.indexOf(cfg.psiphonTransport).coerceAtLeast(0)) {
            cfg.psiphonTransport = pTransVals[it]; onConfigChanged()
        })

        // All 8 CDN Fronting Sets (2-column grid matching Desktop ALL_CDN_SETS)
        val cdnSetsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val allSets = PulseConfig.ALL_CDN_SETS
        var setIdx = 0
        while (setIdx < allSets.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (col in 0..1) {
                val itemIdx = setIdx + col
                if (itemIdx < allSets.size) {
                    val (key, label) = allSets[itemIdx]
                    val cb = CheckBox(this).apply {
                        text = label; isChecked = cfg.psiphonCdnSets.contains(key)
                        setTextColor(TEXT_PRI); textSize = 12.5f
                        setOnCheckedChangeListener { _, checked ->
                            if (checked) {
                                if (!cfg.psiphonCdnSets.contains(key)) cfg.psiphonCdnSets.add(key)
                            } else {
                                cfg.psiphonCdnSets.remove(key)
                            }
                            onConfigChanged()
                        }
                    }
                    row.addView(cb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                } else {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
            }
            cdnSetsContainer.addView(row)
            setIdx += 2
        }
        addFieldRow(tabPsiphonPane, "CDN Fronting Sets (--psiphon-cdn-sets)", cdnSetsContainer)

        addFieldRow(tabPsiphonPane, "Custom CDN IPs / Domains (--psiphon-cdn-ips)", makeEdit(cfg.psiphonCdnIps) {
            cfg.psiphonCdnIps = it; onConfigChanged()
        }.apply { hint = "1.2.3.4,cdn.example.com (optional)" })

        addFieldRow(tabPsiphonPane, "Custom CDN Fronting SNI (--psiphon-cdn-sni)", makeEdit(cfg.psiphonCdnSni) {
            cfg.psiphonCdnSni = it; onConfigChanged()
        }.apply { hint = "fronting.example.com (optional)" })

        tabPsiphonPane.addView(CheckBox(this).apply {
            text = "Use Bundled Signed Psiphon Server List"; isChecked = cfg.psiphonBundledList; setTextColor(TEXT_PRI); textSize = 13f
            setOnCheckedChangeListener { _, checked -> cfg.psiphonBundledList = checked; onConfigChanged() }
        })
        root.addView(tabPsiphonPane)

        // Tab 2: Proxy & CLI Preview (100% Windows Desktop parity)
        tabProxyPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = pillBg(CARD, BORDER, 14); setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
        }
        tabProxyPane.addView(TextView(this).apply {
            text = "Proxy & CLI Preview"; setTextColor(TEXT_PRI); textSize = 14.5f; setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })
        val portsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val bindPortBox = makeEdit(cfg.bindPort.toString()) { s ->
            s.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { cfg.bindPort = it; onConfigChanged() }
        }.apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = "8725" }
        val socksPortBox = makeEdit(cfg.socksPort.toString()) { s ->
            s.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { cfg.socksPort = it; onConfigChanged() }
        }.apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = "8726" }
        val httpPortBox = makeEdit(cfg.httpPort.toString()) { s ->
            s.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { cfg.httpPort = it; onConfigChanged() }
        }.apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = "8727" }
        portsRow.addView(bindPortBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        portsRow.addView(socksPortBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        portsRow.addView(httpPortBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addFieldRow(tabProxyPane, "Bind / SOCKS5 / HTTP Ports", portsRow)

        tabProxyPane.addView(CheckBox(this).apply {
            text = "Enable Local HTTP Proxy"; isChecked = cfg.enableHttpProxy; setTextColor(TEXT_PRI); textSize = 13f
            setOnCheckedChangeListener { _, checked -> cfg.enableHttpProxy = checked; onConfigChanged() }
        })

        val logLevels = listOf("info", "debug", "warn", "error")
        addFieldRow(tabProxyPane, "Core Log Level (--log-level)", makeSpinner(logLevels, logLevels.indexOf(cfg.logLevel).coerceAtLeast(0)) {
            cfg.logLevel = logLevels[it]; onConfigChanged()
        })

        cliPreviewText = TextView(this).apply {
            text = cfg.cliPreview(); setTextColor(Color.parseColor("#93C5FD")); textSize = 11.5f; typeface = Typeface.MONOSPACE
            background = pillBg(INPUT_BG, BORDER, 10); setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        addFieldRow(tabProxyPane, "Effective Aether Core Command", cliPreviewText)

        val resetBtn = Button(this).apply {
            text = "Reset All Settings to Defaults"; isAllCaps = false; textSize = 12.5f; setTextColor(Color.WHITE)
            background = pillBg(Color.parseColor("#374151"), BORDER, 10); setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
            setOnClickListener {
                cfg = PulseConfig()
                cfg.save(this@MainActivity)
                LogBus.post("[oryvexpulse] Settings reset to defaults (Protocol + Psiphon Chain).")
                Toast.makeText(this@MainActivity, "Settings reset to defaults", Toast.LENGTH_SHORT).show()
                recreate()
            }
        }
        tabProxyPane.addView(resetBtn)
        root.addView(tabProxyPane)

        // Tab 3: Cloudflare Relay (Optional)
        tabRelayPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = pillBg(CARD, BORDER, 14); setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
        }
        tabRelayPane.addView(TextView(this).apply {
            text = "Cloudflare Relay (Optional)"; setTextColor(TEXT_PRI); textSize = 14.5f; setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
        })
        tabRelayPane.addView(TextView(this).apply {
            text = "Optional personal Cloudflare Worker relay. Routes ECH DNS-over-HTTPS (--ech-dns) and Psiphon list updates through your own worker when UDP/53 or 1.1.1.1 is blocked. Your API token is used once to deploy and is never saved."
            setTextColor(TEXT_MUT); textSize = 11.5f; setPadding(0, 0, 0, dp(8))
        })
        relayEnabledBox = CheckBox(this).apply {
            text = "Enable Optional Cloudflare Relay"; isChecked = cfg.cfRelayEnabled; setTextColor(TEXT_PRI); textSize = 13f
            setOnCheckedChangeListener { _, checked -> cfg.cfRelayEnabled = checked; onConfigChanged() }
        }
        tabRelayPane.addView(relayEnabledBox)

        relayUrlEdit = makeEdit(cfg.cfRelayUrl) { cfg.cfRelayUrl = it; onConfigChanged() }.apply {
            hint = "https://oryvexpulse-relay.<subdomain>.workers.dev"
        }
        addFieldRow(tabRelayPane, "Relay Worker URL", relayUrlEdit)

        val workerNameEdit = makeEdit(cfg.cfWorkerName) { cfg.cfWorkerName = it; onConfigChanged() }.apply {
            hint = "oryvexpulse-relay"
        }
        addFieldRow(tabRelayPane, "Worker Name", workerNameEdit)

        relayTokenEdit = makeEdit("") {}.apply {
            hint = "Cloudflare API Token (Edit Workers · not saved)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        addFieldRow(tabRelayPane, "Cloudflare API Token (One-Time Deploy)", relayTokenEdit)

        val relayBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, dp(4))
        }
        val deployBtn = Button(this).apply {
            text = "Deploy with Token"; isAllCaps = false; textSize = 12f; setTextColor(Color.WHITE)
            background = pillBg(BLUE, radiusDp = 10); setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { deployCloudflareRelay() }
        }
        val testRelayBtn = Button(this).apply {
            text = "Test Relay"; isAllCaps = false; textSize = 12f; setTextColor(TEXT_PRI)
            background = pillBg(INPUT_BG, BORDER, 10); setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            }
            setOnClickListener { testCloudflareRelay() }
        }
        val getTokenBtn = Button(this).apply {
            text = "Get Token"; isAllCaps = false; textSize = 12f; setTextColor(TEXT_PRI)
            background = pillBg(INPUT_BG, BORDER, 10); setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            }
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://dash.cloudflare.com/profile/api-tokens")))
            }
        }
        relayBtnRow.addView(deployBtn); relayBtnRow.addView(testRelayBtn); relayBtnRow.addView(getTokenBtn)
        tabRelayPane.addView(relayBtnRow)

        relayStatusText = TextView(this).apply {
            text = ""; setTextColor(EMERALD); textSize = 12f; setPadding(0, dp(6), 0, 0)
        }
        tabRelayPane.addView(relayStatusText)
        root.addView(tabRelayPane)

        // Live Core Logs card
        val logHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(14), 0, dp(6))
        }
        logHeader.addView(TextView(this).apply {
            text = "Live Core Logs"; setTextColor(TEXT_PRI); textSize = 13f; setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        logHeader.addView(Button(this).apply {
            text = "Copy"; isAllCaps = false; textSize = 11f; setTextColor(TEXT_PRI)
            background = pillBg(INPUT_BG, BORDER, 8); setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("OryvexPulse Logs", LogBus.snapshot()))
                Toast.makeText(this@MainActivity, "Logs copied", Toast.LENGTH_SHORT).show()
            }
        })
        logHeader.addView(Button(this).apply {
            text = "Clear"; isAllCaps = false; textSize = 11f; setTextColor(TEXT_PRI)
            background = pillBg(INPUT_BG, BORDER, 8); setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6) }
            setOnClickListener { LogBus.clear(); logView.text = "" }
        })
        root.addView(logHeader)

        logView = TextView(this).apply {
            setTextColor(Color.parseColor("#D1D5DB")); textSize = 11f; typeface = Typeface.MONOSPACE
            background = pillBg(CARD, BORDER, 12); setPadding(dp(12), dp(10), dp(12), dp(10))
            minLines = 7; text = LogBus.snapshot().ifEmpty { "[ready] Aether Core + Psiphon Android 7.0+/8.0+ Universal ready." }
        }
        root.addView(logView)

        setContentView(scroll)
        selectTab(0)
        OryvexVpnService.stateListener = { st, summary -> runOnUiThread { renderState(st, summary) } }
        LogBus.addListener(logListener)
        renderState(OryvexVpnService.state, OryvexVpnService.activeSummary)
        runUpdateCheck(verName, manual = false)
    }

    private fun onConfigChanged() {
        cfg.save(this)
        if (::routePill.isInitialized) routePill.text = cfg.routeBadge()
        if (::orbSubLabel.isInitialized) orbSubLabel.text = cfg.routeBadge()
        if (::cliPreviewText.isInitialized) cliPreviewText.text = cfg.cliPreview()
        if (::ipLabel.isInitialized) {
            ipLabel.text = "SOCKS5: 127.0.0.1:${cfg.socksPort}  |  HTTP: 127.0.0.1:${cfg.httpPort}  |  Exit IP: Not checked"
        }
    }

    private fun selectTab(idx: Int) {
        tabProtocolsPane.visibility = if (idx == 0) View.VISIBLE else View.GONE
        tabPsiphonPane.visibility = if (idx == 1) View.VISIBLE else View.GONE
        tabProxyPane.visibility = if (idx == 2) View.VISIBLE else View.GONE
        tabRelayPane.visibility = if (idx == 3) View.VISIBLE else View.GONE
        tabProtocolsBtn.background = pillBg(if (idx == 0) BLUE else INPUT_BG, if (idx == 0) BLUE else BORDER, 10)
        tabPsiphonBtn.background = pillBg(if (idx == 1) BLUE else INPUT_BG, if (idx == 1) BLUE else BORDER, 10)
        tabProxyBtn.background = pillBg(if (idx == 2) BLUE else INPUT_BG, if (idx == 2) BLUE else BORDER, 10)
        tabRelayBtn.background = pillBg(if (idx == 3) BLUE else INPUT_BG, if (idx == 3) BLUE else BORDER, 10)
    }

    private fun toggleVpn() {
        if (OryvexVpnService.state == "connected" || OryvexVpnService.state == "connecting") {
            OryvexVpnService.stop(this)
            return
        }
        cfg.save(this)
        val prep = VpnService.prepare(this)
        if (prep != null) startActivityForResult(prep, REQ_VPN) else OryvexVpnService.start(this)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN && resultCode == RESULT_OK) OryvexVpnService.start(this)
    }

    private fun renderState(state: String, summary: String) {
        val (label, bgColor, ringColor, pillColor) = when (state) {
            "connected" -> arrayOf("DISCONNECT", EMERALD, Color.parseColor("#6EE7B7"), EMERALD)
            "connecting" -> arrayOf("CANCEL", AMBER, Color.parseColor("#FDE68A"), AMBER)
            else -> arrayOf("CONNECT", BLUE, Color.parseColor("#60A5FA"), Color.parseColor("#374151"))
        }
        orbBtn.text = label as String
        orbBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(bgColor as Int); setStroke(dp(4), ringColor as Int)
        }
        statusPill.text = when (state) {
            "connected" -> "Connected"
            "connecting" -> "Connecting..."
            else -> "Disconnected"
        }
        statusPill.background = pillBg(pillColor as Int, radiusDp = 12)
        orbSubLabel.text = summary.ifEmpty { cfg.routeBadge() }
    }

    private fun checkExitIp() {
        ipLabel.text = "Checking exit IP..."
        Thread {
            val res = runCatching {
                val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", cfg.socksPort))
                val conn = (URL("https://api.ipify.org").openConnection(proxy) as HttpURLConnection).apply {
                    connectTimeout = 10_000; readTimeout = 10_000
                }
                conn.inputStream.bufferedReader().use { it.readText().trim() }
            }.getOrElse { "Unavailable (${it.message})" }
            runOnUiThread {
                ipLabel.text = "SOCKS5: 127.0.0.1:${cfg.socksPort}  |  Exit IP: $res"
            }
        }.start()
    }

    private fun updatePsiphonServers() {
        LogBus.post("[psiphon] Downloading official signed Psiphon server list...")
        Thread {
            val res = PulseConfig.downloadPsiphonServers(this)
            runOnUiThread {
                res.onSuccess { count ->
                    LogBus.post("[psiphon] Updated $count verified Psiphon server entries.")
                    Toast.makeText(this, "Updated $count Psiphon servers", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    LogBus.post("[psiphon] Update failed: ${err.message}")
                    Toast.makeText(this, "Update failed: ${err.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun runUpdateCheck(currentVer: String, manual: Boolean) {
        Thread {
            val res = UpdateChecker.check(currentVer)
            runOnUiThread {
                res.onSuccess { rel ->
                    if (rel != null) {
                        latestRelease = rel
                        updateText.text = "New update available: v${rel.version}"
                        updateBanner.visibility = View.VISIBLE
                    } else if (manual) {
                        Toast.makeText(this, "You are on the latest version (v$currentVer)", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure { err ->
                    if (manual) Toast.makeText(this, "Update check failed: ${err.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun deployCloudflareRelay() {
        val token = relayTokenEdit.text?.toString()?.trim().orEmpty()
        if (token.isEmpty()) {
            relayStatusText.setTextColor(AMBER)
            relayStatusText.text = "Paste a Cloudflare API Token first."
            return
        }
        val name = cfg.cfWorkerName.trim().ifEmpty { "oryvexpulse-relay" }
        relayStatusText.setTextColor(TEXT_MUT)
        relayStatusText.text = "Deploying worker '$name' to Cloudflare..."
        LogBus.post("[cf-relay] Deploying worker '$name' via Cloudflare API...")
        Thread {
            val res = CloudflareRelayDeployer.deploy(token, name)
            runOnUiThread {
                res.onSuccess { url ->
                    cfg.cfRelayUrl = url
                    cfg.cfRelayEnabled = true
                    relayUrlEdit.setText(url)
                    relayEnabledBox.isChecked = true
                    relayTokenEdit.setText("")
                    onConfigChanged()
                    relayStatusText.setTextColor(EMERALD)
                    relayStatusText.text = "Deployed & enabled: $url"
                    LogBus.post("[cf-relay] Deployed successfully: $url")
                    Toast.makeText(this, "Cloudflare Relay deployed!", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    relayStatusText.setTextColor(AMBER)
                    relayStatusText.text = "Deploy failed: ${err.message}"
                    LogBus.post("[cf-relay] Deploy failed: ${err.message}")
                }
            }
        }.start()
    }

    private fun testCloudflareRelay() {
        val url = cfg.cfRelayUrl.trim()
        if (url.isEmpty()) {
            relayStatusText.setTextColor(AMBER)
            relayStatusText.text = "Enter or deploy a Relay URL first."
            return
        }
        relayStatusText.setTextColor(TEXT_MUT)
        relayStatusText.text = "Testing relay health..."
        Thread {
            val res = CloudflareRelayDeployer.testHealth(url)
            runOnUiThread {
                res.onSuccess { ms ->
                    relayStatusText.setTextColor(EMERALD)
                    relayStatusText.text = "Relay online ($ms ms)"
                    LogBus.post("[cf-relay] Health check OK ($ms ms)")
                }.onFailure { err ->
                    relayStatusText.setTextColor(AMBER)
                    relayStatusText.text = "Test failed: ${err.message}"
                    LogBus.post("[cf-relay] Health check failed: ${err.message}")
                }
            }
        }.start()
    }

    override fun onDestroy() {
        LogBus.removeListener(logListener)
        OryvexVpnService.stateListener = null
        super.onDestroy()
    }
}
