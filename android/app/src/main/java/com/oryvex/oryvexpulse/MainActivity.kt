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

    private val countries = listOf(
        "US" to "United States (US)",
        "" to "Auto (Fastest)",
        "DE" to "Germany (DE)",
        "NL" to "Netherlands (NL)",
        "GB" to "United Kingdom (GB)",
        "FR" to "France (FR)",
        "CA" to "Canada (CA)",
        "JP" to "Japan (JP)",
        "SG" to "Singapore (SG)",
        "FI" to "Finland (FI)",
        "CH" to "Switzerland (CH)",
        "SE" to "Sweden (SE)",
        "AT" to "Austria (AT)",
        "PL" to "Poland (PL)"
    )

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
            setPadding(0, dp(10), 0, dp(10))
        }
        heroCard.addView(orbSubLabel)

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
            text = "SOCKS5: 127.0.0.1:${OryvexVpnService.SOCKS_PORT}  |  HTTP: 127.0.0.1:${OryvexVpnService.HTTP_PORT}  |  Exit IP: Not checked"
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
        tabProxyBtn = makeTabBtn("CLI", 2)
        tabRelayBtn = makeTabBtn("CF Relay", 3)
        tabBar.addView(tabProtocolsBtn); tabBar.addView(tabPsiphonBtn); tabBar.addView(tabProxyBtn); tabBar.addView(tabRelayBtn)
        root.addView(tabBar)

        // Tab 0: Protocols & Tunnel Settings
        tabProtocolsPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = pillBg(CARD, BORDER, 14); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        tabProtocolsPane.addView(TextView(this).apply {
            text = "Protocols & Tunnel Settings"; setTextColor(TEXT_PRI); textSize = 14.5f; setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })
        val protocols = listOf("masque", "wg", "gool", "wg-over-masque", "mim")
        addFieldRow(tabProtocolsPane, "Protocol", makeSpinner(protocols, protocols.indexOf(cfg.protocol).coerceAtLeast(0)) {
            cfg.protocol = protocols[it]; onConfigChanged()
        })
        val transports = listOf("h2", "h3")
        addFieldRow(tabProtocolsPane, "Tunnel Transport", makeSpinner(transports, transports.indexOf(cfg.masqueTransport).coerceAtLeast(0)) {
            cfg.masqueTransport = transports[it]; onConfigChanged()
        })
        addFieldRow(tabProtocolsPane, "TLS SNI", makeEdit(cfg.masqueSni) {
            cfg.masqueSni = it; onConfigChanged()
        })
        tabProtocolsPane.addView(CheckBox(this).apply {
            text = "Enable TLS ClientHello Fragment (--fragment)"; isChecked = cfg.fragmentEnabled; setTextColor(TEXT_PRI); textSize = 13f
            setOnCheckedChangeListener { _, checked -> cfg.fragmentEnabled = checked; onConfigChanged() }
        })
        val fragRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sizeBox = makeEdit(cfg.fragmentSize) { cfg.fragmentSize = it; onConfigChanged() }
        val delayBox = makeEdit(cfg.fragmentDelay) { cfg.fragmentDelay = it; onConfigChanged() }
        fragRow.addView(sizeBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        fragRow.addView(delayBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) })
        addFieldRow(tabProtocolsPane, "Fragment Size (bytes) / Delay (ms)", fragRow)
        tabProtocolsPane.addView(CheckBox(this).apply {
            text = "Enable Encrypted Client Hello (--ech auto)"; isChecked = cfg.echEnabled; setTextColor(TEXT_PRI); textSize = 13f
            setOnCheckedChangeListener { _, checked -> cfg.echEnabled = checked; onConfigChanged() }
        })
        val scans = listOf("balanced", "fast", "thorough", "off")
        addFieldRow(tabProtocolsPane, "Endpoint Scan Mode", makeSpinner(scans, scans.indexOf(cfg.scanMode).coerceAtLeast(0)) {
            cfg.scanMode = scans[it]; onConfigChanged()
        })
        root.addView(tabProtocolsPane)

        // Tab 1: Psiphon & Country
        tabPsiphonPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = pillBg(CARD, BORDER, 14); setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
        }
        tabPsiphonPane.addView(TextView(this).apply {
            text = "Psiphon & Country Routing"; setTextColor(TEXT_PRI); textSize = 14.5f; setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })
        val roles = listOf("chain", "reverse", "only", "off")
        addFieldRow(tabPsiphonPane, "Psiphon Role", makeSpinner(roles, roles.indexOf(cfg.psiphonRole).coerceAtLeast(0)) {
            cfg.psiphonRole = roles[it]; onConfigChanged()
        })
        val pTrans = listOf("direct", "cdn")
        addFieldRow(tabPsiphonPane, "Psiphon Transport", makeSpinner(pTrans, pTrans.indexOf(cfg.psiphonTransport).coerceAtLeast(0)) {
            cfg.psiphonTransport = pTrans[it]; onConfigChanged()
        })
        val cIdx = countries.indexOfFirst { it.first.equals(cfg.psiphonRegion, ignoreCase = true) }.coerceAtLeast(0)
        addFieldRow(tabPsiphonPane, "Exit Country", makeSpinner(countries.map { it.second }, cIdx) {
            cfg.psiphonRegion = countries[it].first; onConfigChanged()
        })
        tabPsiphonPane.addView(CheckBox(this).apply {
            text = "Use Bundled Signed Psiphon Server List"; isChecked = cfg.psiphonBundledList; setTextColor(TEXT_PRI); textSize = 13f
            setOnCheckedChangeListener { _, checked -> cfg.psiphonBundledList = checked; onConfigChanged() }
        })
        root.addView(tabPsiphonPane)

        // Tab 2: Proxy & CLI Preview
        tabProxyPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = pillBg(CARD, BORDER, 14); setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
        }
        tabProxyPane.addView(TextView(this).apply {
            text = "Proxy & CLI Preview"; setTextColor(TEXT_PRI); textSize = 14.5f; setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })
        cliPreviewText = TextView(this).apply {
            text = cfg.cliPreview(); setTextColor(Color.parseColor("#93C5FD")); textSize = 11.5f; typeface = Typeface.MONOSPACE
            background = pillBg(INPUT_BG, BORDER, 10); setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        addFieldRow(tabProxyPane, "Effective Aether Core Command", cliPreviewText)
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
        routePill.text = cfg.routeBadge()
        orbSubLabel.text = cfg.routeBadge()
        cliPreviewText.text = cfg.cliPreview()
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
                val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", OryvexVpnService.SOCKS_PORT))
                val conn = (URL("https://api.ipify.org").openConnection(proxy) as HttpURLConnection).apply {
                    connectTimeout = 10_000; readTimeout = 10_000
                }
                conn.inputStream.bufferedReader().use { it.readText().trim() }
            }.getOrElse { "Unavailable (${it.message})" }
            runOnUiThread {
                ipLabel.text = "SOCKS5: 127.0.0.1:${OryvexVpnService.SOCKS_PORT}  |  Exit IP: $res"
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
