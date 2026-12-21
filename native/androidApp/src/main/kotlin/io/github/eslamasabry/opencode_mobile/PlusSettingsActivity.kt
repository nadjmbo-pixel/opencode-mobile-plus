package io.github.eslamasabry.opencode_mobile

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import io.github.eslamasabry.oc.android.platform.VpnSnapshot
import io.github.eslamasabry.oc.android.platform.VpnStart
import io.github.eslamasabry.oc.android.platform.plus.IpMonitorSettings
import io.github.eslamasabry.oc.android.platform.plus.ModelPriorityStore
import io.github.eslamasabry.oc.android.platform.plus.PlusRuntime
import io.github.eslamasabry.oc.core.model.ModelPriority
import io.github.eslamasabry.oc.core.model.ModelPriorityRule
import io.github.eslamasabry.oc.core.net.proxy.ProxyMode
import io.github.eslamasabry.oc.core.net.proxy.ProxyRouter
import io.github.eslamasabry.oc.core.net.proxy.PublicIpCheck
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * OpenCode Mobile Plus — Network & Models: real Android VpnService (WireGuard), proxy routing
 * and failover, Auto IP monitor and the Model Manager fallback order. Opened from Settings ›
 * Network & models. Everything shown is read from the real stores/probes/backend; nothing is a
 * preview value.
 */
class PlusSettingsActivity : ComponentActivity() {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var tab = 0
    private var vpnMessage: TextView? = null
    private var vpnStatus: TextView? = null
    private var vpnNameInput: EditText? = null
    private var vpnConfigInput: EditText? = null

    private var proxyStatus: TextView? = null
    private var proxyMessage: TextView? = null
    private var proxyList: LinearLayout? = null
    private var proxyInput: EditText? = null

    private var ipStatus: TextView? = null
    private var ipMessage: TextView? = null
    private var ipSwitch: Switch? = null
    private var ipInterval: EditText? = null
    private var ipPoller: Runnable? = null
    private var lastIpCheck: PublicIpCheck? = null

    private var modelMessage: TextView? = null
    private var modelList: LinearLayout? = null
    private var modelProviderInput: EditText? = null
    private var modelIdInput: EditText? = null

    private var pendingVpn: Pair<String, String>? = null

    private val vpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val pending = pendingVpn
            pendingVpn = null
            when {
                result.resultCode != Activity.RESULT_OK -> {
                    vpnMessage?.text = "VPN permission was not granted."
                }
                pending == null -> Unit
                else -> startVpn(pending.first, pending.second)
            }
        }

    private val tabs = listOf("VPN", "Proxy", "Auto IP", "Models")
    private val tabButtons = mutableListOf<Button>()
    private lateinit var contentHost: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PlusRuntime.install(applicationContext)
        @Suppress("DEPRECATION")
        window.statusBarColor = BG
        @Suppress("DEPRECATION")
        window.navigationBarColor = BG
        tab = savedInstanceState?.getInt("tab", 0) ?: 0
        setContentView(buildRoot())
        selectTab(tab)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
    }

    override fun onDestroy() {
        ipPoller?.let { main.removeCallbacks(it) }
        ipPoller = null
        io.shutdown()
        super.onDestroy()
    }

    private fun buildRoot(): View {
        val root =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(BG)
                fitsSystemWindows = true
            }
        val header =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(20.dp(), 18.dp(), 20.dp(), 10.dp())
            }
        header.addView(textView("OpenCode Mobile Plus", 24, TEXT, true))
        header.addView(
            textView("Network & model manager", 13, MUTED, false).apply {
                setPadding(0, 4.dp(), 0, 14.dp())
            }
        )
        val tabRow =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
        tabs.forEachIndexed { index, title ->
            val button =
                Button(this).apply {
                    text = title
                    isAllCaps = false
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    minimumHeight = 0
                    minHeight = 0
                    setPadding(8.dp(), 10.dp(), 8.dp(), 10.dp())
                    setOnClickListener { selectTab(index) }
                }
            tabButtons += button
            tabRow.addView(
                button,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(3.dp(), 0, 3.dp(), 0)
                },
            )
        }
        header.addView(tabRow)
        root.addView(header)
        contentHost = FrameLayout(this)
        root.addView(
            contentHost,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        return root
    }

    private fun selectTab(index: Int) {
        tab = index
        ipPoller?.let { main.removeCallbacks(it) }
        ipPoller = null
        tabButtons.forEachIndexed { i, button ->
            button.setBackgroundDrawable(rounded(if (i == index) ACCENT else FIELD, 12))
            button.setTextColor(if (i == index) BG else MUTED)
        }
        vpnMessage = null
        vpnStatus = null
        vpnNameInput = null
        vpnConfigInput = null
        proxyStatus = null
        proxyMessage = null
        proxyList = null
        proxyInput = null
        ipStatus = null
        ipMessage = null
        ipSwitch = null
        ipInterval = null
        modelMessage = null
        modelList = null
        modelProviderInput = null
        modelIdInput = null
        contentHost.removeAllViews()
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val body =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16.dp(), 12.dp(), 16.dp(), 32.dp())
            }
        scroll.addView(body)
        contentHost.addView(
            scroll,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        when (index) {
            0 -> buildVpnTab(body)
            1 -> buildProxyTab(body)
            2 -> buildIpTab(body)
            else -> buildModelTab(body)
        }
    }

    // ---------------------------------------------------------------- VPN

    private fun buildVpnTab(body: LinearLayout) {
        val card = card()
        card.addView(textView("WireGuard VPN", 18, TEXT, true))
        val saved = runCatching { PlusRuntime.vpnStore().load() }.getOrNull()
        val status = textView("Reading VPN status…", 14, ACCENT, true)
        status.setPadding(0, 8.dp(), 0, 0)
        card.addView(status)
        vpnStatus = status
        val note =
            textView(
                "Runs through Android's own VpnService using WireGuard's userspace engine. " +
                    "The saved configuration is encrypted with an Android Keystore key.",
                12,
                MUTED,
                false,
            )
        note.setPadding(0, 6.dp(), 0, 0)
        card.addView(note)
        body.addView(card)

        val nameCard = card()
        nameCard.addView(textView("Tunnel name", 13, MUTED, true))
        val nameField =
            field("plus-vpn").apply {
                setText(saved?.first ?: "plus-vpn")
            }
        vpnNameInput = nameField
        nameCard.addView(nameField, matchWrap(top = 6))
        body.addView(nameCard)

        val configCard = card()
        configCard.addView(textView("WireGuard configuration", 13, MUTED, true))
        val configField =
            field("Paste [Interface] / [Peer] configuration from your WireGuard provider", multiline = true).apply {
                setText(saved?.second.orEmpty())
            }
        vpnConfigInput = configField
        configCard.addView(configField, matchWrap(top = 6))
        body.addView(configCard)

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val start = actionButton("Start VPN", primary = true) {
            val name = vpnNameInput?.text?.toString()?.trim().orEmpty().ifBlank { "plus-vpn" }
            val config = vpnConfigInput?.text?.toString().orEmpty()
            if (config.isBlank()) {
                vpnMessage?.text = "Paste a WireGuard configuration first."
            } else {
                startVpn(name, config)
            }
        }
        val stop = actionButton("Stop VPN", primary = false) {
            vpnMessage?.text = "Stopping…"
            val app = applicationContext
            io.execute {
                val stopped = runCatching { PlusRuntime.vpn(app).stop() }.getOrDefault(false)
                main.post {
                    if (isDestroyed) return@post
                    vpnMessage?.text = if (stopped) "VPN stopped." else "The VPN backend did not stop the tunnel."
                    refreshVpnStatus()
                }
            }
        }
        buttons.addView(start, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6.dp() })
        buttons.addView(stop, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 6.dp() })
        body.addView(buttons)

        val saveRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val save = actionButton("Save configuration", primary = false) {
            val name = vpnNameInput?.text?.toString()?.trim().orEmpty().ifBlank { "plus-vpn" }
            val config = vpnConfigInput?.text?.toString().orEmpty()
            if (config.isBlank()) {
                vpnMessage?.text = "Nothing to save: the configuration is empty."
            } else {
                val app = applicationContext
                io.execute {
                    val ok = runCatching { PlusRuntime.vpnStore().save(name, config) }.getOrDefault(false)
                    main.post {
                        if (isDestroyed) return@post
                        vpnMessage?.text =
                            if (ok) "Configuration saved (AES-GCM, Android Keystore)."
                            else "Could not encrypt and save the configuration on this phone."
                    }
                }
            }
        }
        val refresh = actionButton("Refresh status", primary = false) { refreshVpnStatus() }
        saveRow.addView(save, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6.dp() })
        saveRow.addView(refresh, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 6.dp() })
        body.addView(saveRow, matchWrap(top = 10))

        val message = textView("", 13, WARNING, false)
        message.setPadding(0, 10.dp(), 0, 0)
        vpnMessage = message
        body.addView(message)

        refreshVpnStatus()
    }

    private fun startVpn(name: String, config: String) {
        vpnMessage?.text = "Starting VPN…"
        val app = applicationContext
        io.execute {
            val result = runCatching { PlusRuntime.vpn(app).start(name, config) }
                .getOrElse { VpnStart.Failed("VPN backend error") }
            main.post {
                if (isDestroyed) return@post
                when (result) {
                    is VpnStart.Started -> {
                        runCatching { PlusRuntime.vpnStore().save(name, config) }
                        vpnMessage?.text = "Connected: ${result.tunnel}"
                        refreshVpnStatus()
                    }
                    is VpnStart.NeedsPermission -> {
                        pendingVpn = name to config
                        vpnMessage?.text = "Android asks for VPN permission…"
                        try {
                            vpnPermission.launch(result.intent)
                        } catch (_: Exception) {
                            pendingVpn = null
                            vpnMessage?.text = "Could not open Android's VPN permission dialog."
                        }
                    }
                    is VpnStart.Invalid -> vpnMessage?.text = "Invalid configuration: ${result.reason}"
                    is VpnStart.Failed -> vpnMessage?.text = "VPN failed: ${result.reason}"
                }
            }
        }
    }

    private fun refreshVpnStatus() {
        val app = applicationContext
        io.execute {
            val snapshot: VpnSnapshot? = runCatching { PlusRuntime.vpn(app).snapshot() }.getOrNull()
            main.post {
                if (isDestroyed) return@post
                val view = vpnStatus ?: return@post
                view.text =
                    when {
                        snapshot == null -> "Status unavailable"
                        snapshot.up ->
                            "Connected · ${snapshot.tunnelName ?: "tunnel"}\n" +
                                "RX ${formatBytes(snapshot.rxBytes)} · TX ${formatBytes(snapshot.txBytes)}"
                        else ->
                            "Disconnected" + (snapshot.failure?.let { " · $it" } ?: "")
                    }
            }
        }
    }

    // ---------------------------------------------------------------- Proxy

    private fun buildProxyTab(body: LinearLayout) {
        val card = card()
        card.addView(textView("Connection route", 18, TEXT, true))
        val status = textView(proxyStatusText(), 14, ACCENT, true)
        status.setPadding(0, 8.dp(), 0, 0)
        card.addView(status)
        proxyStatus = status
        val note =
            textView(
                "Direct uses no proxy. Auto tries healthy servers first and falls back to the next one. " +
                    "HTTP CONNECT and SOCKS5 are supported; TLS-to-proxy (https://) is not offered by OkHttp.",
                12,
                MUTED,
                false,
            )
        note.setPadding(0, 6.dp(), 0, 0)
        card.addView(note)
        body.addView(card)

        val modes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val direct = actionButton("Direct", primary = false) {
            PlusRuntime.proxyStore().useDirect()
            refreshProxyViews()
        }
        val auto = actionButton("Auto failover", primary = true) {
            PlusRuntime.proxyStore().useAuto()
            refreshProxyViews()
        }
        modes.addView(direct, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6.dp() })
        modes.addView(auto, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 6.dp() })
        body.addView(modes, matchWrap(bottom = 10))

        val addCard = card()
        addCard.addView(textView("Add a proxy server", 13, MUTED, true))
        val input = field("socks5://user:pass@host:1080  or  host:3128")
        proxyInput = input
        addCard.addView(input, matchWrap(top = 6))
        val addRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val add = actionButton("Add", primary = true) {
            val text = proxyInput?.text?.toString().orEmpty().trim()
            val added = PlusRuntime.proxyStore().add(text)
            if (added == null) {
                proxyMessage?.text = "Not a proxy. Use [http|https|socks5://][user:pass@]host:port."
            } else {
                proxyInput?.setText("")
                proxyMessage?.text = "Added ${added.label}"
                refreshProxyViews()
            }
        }
        val probeAllButton = actionButton("Probe all", primary = false) { probeAll() }
        addRow.addView(add, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6.dp() })
        addRow.addView(probeAllButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 6.dp() })
        addCard.addView(addRow, matchWrap(top = 8))
        body.addView(addCard)

        val message = textView("", 13, WARNING, false)
        message.setPadding(0, 0, 0, 10.dp())
        proxyMessage = message
        body.addView(message)

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        proxyList = list
        body.addView(list)
        rebuildProxyList()
    }

    private fun proxyStatusText(): String {
        val state = ProxyRouter.route.state.value
        val active = state.activeEndpoint()
        val mode =
            when (state.mode) {
                ProxyMode.Direct -> "Direct"
                ProxyMode.Selected -> "Selected server"
                ProxyMode.Auto -> "Auto failover"
            }
        val activeText =
            when {
                active != null -> active.label
                state.mode == ProxyMode.Direct -> "no proxy"
                state.endpoints.isEmpty() -> "no servers configured"
                else -> "no usable server"
            }
        return "Mode: $mode\nActive: $activeText"
    }

    private fun refreshProxyViews() {
        proxyStatus?.text = proxyStatusText()
        rebuildProxyList()
    }

    private fun rebuildProxyList() {
        val container = proxyList ?: return
        container.removeAllViews()
        val state = ProxyRouter.route.state.value
        if (state.endpoints.isEmpty()) {
            container.addView(textView("No proxy servers yet. Add one above to use or probe it.", 13, MUTED, false))
            return
        }
        for (endpoint in state.endpoints) {
            val item = card()
            val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val title =
                textView(endpoint.label, 15, TEXT, true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            header.addView(title)
            if (endpoint.hasCredentials) {
                header.addView(textView("auth", 11, MUTED, true))
            }
            item.addView(header)
            val health = state.health[endpoint.id]
            val healthText =
                when {
                    health == null -> "Not probed yet"
                    health.status.name == "Healthy" ->
                        "Healthy · " + (health.latencyMs?.let { "$it ms" } ?: "latency unknown")
                    else -> "Failed" + (health.detail?.let { " · $it" } ?: "")
                }
            val healthColor =
                when {
                    health == null -> MUTED
                    health.status.name == "Healthy" -> ACCENT
                    else -> DANGER
                }
            val healthView = textView(healthText, 12, healthColor, false)
            healthView.setPadding(0, 4.dp(), 0, 8.dp())
            item.addView(healthView)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val selected =
                state.mode == ProxyMode.Selected && state.selectedId == endpoint.id
            val use = actionButton(if (selected) "In use" else "Use", primary = !selected) {
                PlusRuntime.proxyStore().select(endpoint.id)
                proxyMessage?.text = "Using ${endpoint.label}"
                refreshProxyViews()
            }
            val probe = actionButton("Probe", primary = false) { probeOne(endpoint.id, endpoint.label) }
            val delete = actionButton("Delete", primary = false) {
                PlusRuntime.proxyStore().remove(endpoint.id)
                if (state.activeEndpoint()?.id == endpoint.id) PlusRuntime.proxyStore().useDirect()
                proxyMessage?.text = "Removed ${endpoint.label}"
                refreshProxyViews()
            }
            val lp = { margin: Int ->
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(margin, 0, margin, 0)
                }
            }
            row.addView(use, lp(3))
            row.addView(probe, lp(3))
            row.addView(delete, lp(3))
            item.addView(row)
            container.addView(item)
        }
    }

    private fun probeAll() {
        proxyMessage?.text = "Probing every configured proxy…"
        val app = applicationContext
        io.execute {
            val results = runCatching { PlusRuntime.proxyStore().probeAll() }.getOrElse { emptyList() }
            main.post {
                if (isDestroyed) return@post
                proxyMessage?.text =
                    if (results.isEmpty()) "No proxies configured to probe."
                    else "Probed ${results.size}: ${results.count { it.reachable }} healthy, ${results.count { !it.reachable }} failed."
                refreshProxyViews()
            }
        }
    }

    private fun probeOne(id: String, label: String) {
        proxyMessage?.text = "Probing $label…"
        val app = applicationContext
        io.execute {
            val result = runCatching { PlusRuntime.proxyStore().probeOne(id) }.getOrNull()
            main.post {
                if (isDestroyed) return@post
                proxyMessage?.text =
                    when {
                        result == null -> "$label is no longer configured."
                        result.reachable -> "$label is healthy (${result.latencyMs ?: "?"} ms)."
                        else -> "$label failed: ${result.failure ?: "unknown reason"}."
                    }
                refreshProxyViews()
            }
        }
    }

    // ---------------------------------------------------------------- Auto IP

    private fun buildIpTab(body: LinearLayout) {
        val card = card()
        card.addView(textView("Auto IP monitor", 18, TEXT, true))
        val status = textView(ipStatusText(), 14, ACCENT, true)
        status.setPadding(0, 8.dp(), 0, 0)
        card.addView(status)
        ipStatus = status
        val note =
            textView(
                "Checks the real public address through the active route (ipify, then ipinfo, then ifconfig.co) " +
                    "and reports only when the address actually changes.",
                12,
                MUTED,
                false,
            )
        note.setPadding(0, 6.dp(), 0, 0)
        card.addView(note)
        body.addView(card)

        val settings = PlusRuntime.ipSettings().load()
        val settingCard = card()
        val switchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        switchRow.addView(
            textView("Monitor while this screen is open", 14, TEXT, false),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val toggle = Switch(this).apply { isChecked = settings.enabled }
        ipSwitch = toggle
        switchRow.addView(toggle)
        settingCard.addView(switchRow)
        settingCard.addView(textView("Interval (seconds, 15–3600)", 13, MUTED, true).apply { setPadding(0, 10.dp(), 0, 0) })
        val interval = field("60").apply { setText(settings.intervalSeconds.toString()) }
        ipInterval = interval
        settingCard.addView(interval, matchWrap(top = 6))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val save = actionButton("Save settings", primary = true) {
            val seconds = ipInterval?.text?.toString()?.trim()?.toIntOrNull()
            if (seconds == null || seconds !in 15..3600) {
                ipMessage?.text = "Enter a whole number of seconds between 15 and 3600."
            } else {
                val enabled = ipSwitch?.isChecked == true
                PlusRuntime.ipSettings().save(IpMonitorSettings(enabled, seconds))
                ipMessage?.text =
                    if (enabled) "Saving: polling every $seconds s while this screen is open."
                    else "Saving: automatic polling is off."
                rescheduleIpPolling()
            }
        }
        val check = actionButton("Check now", primary = false) { checkIpNow(manual = true) }
        row.addView(save, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6.dp() })
        row.addView(check, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 6.dp() })
        settingCard.addView(row, matchWrap(top = 8))
        body.addView(settingCard)

        val message = textView("", 13, WARNING, false)
        message.setPadding(0, 0, 0, 8.dp())
        ipMessage = message
        body.addView(message)
        rescheduleIpPolling()
    }

    private fun ipStatusText(): String {
        val check = lastIpCheck
        if (check == null) {
            val known = PlusRuntime.ipMonitor().lastKnown
            return if (known == null) "No check yet."
            else "${known.ip}\nLast known · ${known.provider}"
        }
        return when (check) {
            is PublicIpCheck.Answered -> {
                val info = check.info
                val place =
                    listOfNotNull(info.country, info.countryCode).joinToString(" ").takeIf { it.isNotBlank() }
                val line1 = info.ip
                val line2 =
                    listOfNotNull(
                        place?.let { "Country: $it" },
                        "via ${info.provider}",
                        "at ${formatTime(info.checkedAtEpochMs)}",
                    ).joinToString(" · ")
                val previous = check.previous
                val change =
                    when {
                        check.changed && previous != null -> "Changed from ${previous.ip}"
                        previous != null -> "Same address as before"
                        else -> "First check this session"
                    }
                "$line1\n$line2\n$change"
            }
            is PublicIpCheck.Failed ->
                "Could not reach any public-IP service (${check.attempts} attempts)."
        }
    }

    private fun checkIpNow(manual: Boolean) {
        if (manual) ipMessage?.text = "Checking public IP…"
        io.execute {
            val result = runCatching { PlusRuntime.checkIpNow() }.getOrElse { PublicIpCheck.Failed(0) }
            main.post {
                if (isDestroyed) return@post
                lastIpCheck = result
                ipStatus?.text = ipStatusText()
                if (manual) {
                    ipMessage?.text =
                        if (result is PublicIpCheck.Answered) "Checked just now."
                        else "No public-IP service answered; try again or check the connection."
                }
            }
        }
    }

    private fun rescheduleIpPolling() {
        ipPoller?.let { main.removeCallbacks(it) }
        ipPoller = null
        if (tab != 2) return
        val settings = PlusRuntime.ipSettings().load()
        if (!settings.enabled) return
        val poller =
            object : Runnable {
                override fun run() {
                    if (tab != 2 || isDestroyed) return
                    val current = PlusRuntime.ipSettings().load()
                    if (!current.enabled) return
                    checkIpNow(manual = false)
                    main.postDelayed(this, current.intervalSeconds * 1000L)
                }
            }
        ipPoller = poller
        main.postDelayed(poller, settings.intervalSeconds * 1000L)
    }

    // ---------------------------------------------------------------- Models

    private fun buildModelTab(body: LinearLayout) {
        val card = card()
        card.addView(textView("Smart model manager", 18, TEXT, true))
        val note =
            textView(
                "Fallback priority used when the chosen model is missing or unusable in a chat. " +
                    "Answered models are tried in this order, then the same provider, then other providers listed here. " +
                    "Models disabled or cooling down after repeated failures are skipped.",
                12,
                MUTED,
                false,
            )
        note.setPadding(0, 8.dp(), 0, 0)
        card.addView(note)
        body.addView(card)

        val addCard = card()
        addCard.addView(textView("Add fallback model", 13, MUTED, true))
        val provider = field("provider id (e.g. anthropic)")
        val modelId = field("model id (e.g. claude-sonnet-4)")
        modelProviderInput = provider
        modelIdInput = modelId
        addCard.addView(provider, matchWrap(top = 6))
        addCard.addView(modelId, matchWrap(top = 6))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val add = actionButton("Add to priority", primary = true) {
            val p = modelProviderInput?.text?.toString().orEmpty().trim()
            val m = modelIdInput?.text?.toString().orEmpty().trim()
            if (p.isEmpty() || m.isEmpty()) {
                modelMessage?.text = "Enter both a provider id and a model id."
            } else {
                val store = ModelPriorityStore(applicationContext)
                store.save(ModelPriority.state().withRule(ModelPriorityRule(p, m, enabled = true)))
                modelProviderInput?.setText("")
                modelIdInput?.setText("")
                modelMessage?.text = "Added $p / $m to the fallback order."
                rebuildModelList()
            }
        }
        val clear = actionButton("Clear failures", primary = false) {
            val store = ModelPriorityStore(applicationContext)
            ModelPriority.clearCooldowns()
            store.save(ModelPriority.state())
            modelMessage?.text = "Failure counts and cooldowns cleared."
            rebuildModelList()
        }
        row.addView(add, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6.dp() })
        row.addView(clear, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 6.dp() })
        addCard.addView(row, matchWrap(top = 8))
        body.addView(addCard)

        val message = textView("", 13, WARNING, false)
        message.setPadding(0, 0, 0, 10.dp())
        modelMessage = message
        body.addView(message)

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        modelList = list
        body.addView(list)
        rebuildModelList()
    }

    private fun rebuildModelList() {
        val container = modelList ?: return
        container.removeAllViews()
        val state = ModelPriority.state()
        val store = ModelPriorityStore(applicationContext)
        if (state.rules.isEmpty()) {
            container.addView(
                textView("No fallback priority set. The app keeps its built-in behaviour.", 13, MUTED, false)
            )
            return
        }
        state.rules.forEachIndexed { index, rule ->
            val item = card()
            val title = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            title.addView(
                textView("${index + 1}. ${rule.providerId} / ${rule.modelId}", 15, TEXT, true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            val toggle = Switch(this).apply { isChecked = rule.enabled }
            toggle.setOnCheckedChangeListener { _, checked ->
                store.save(ModelPriority.state().withRule(rule.copy(enabled = checked)))
                modelMessage?.text = if (checked) "Enabled ${rule.providerId} / ${rule.modelId}" else "Disabled ${rule.providerId} / ${rule.modelId}"
                rebuildModelList()
            }
            title.addView(toggle)
            item.addView(title)
            val cooling = state.isCoolingDown(rule.providerId, rule.modelId)
            val failures = state.failureCount(rule.providerId, rule.modelId)
            val info =
                (if (rule.enabled) "Enabled" else "Disabled") +
                    " · failures: $failures" +
                    if (cooling) " · cooling down" else ""
            val infoView = textView(info, 12, if (cooling) DANGER else MUTED, false)
            infoView.setPadding(0, 4.dp(), 0, 8.dp())
            item.addView(infoView)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val up = actionButton("Up", primary = false) {
                store.save(ModelPriority.state().withMoved(rule.providerId, rule.modelId, up = true))
                rebuildModelList()
            }
            val down = actionButton("Down", primary = false) {
                store.save(ModelPriority.state().withMoved(rule.providerId, rule.modelId, up = false))
                rebuildModelList()
            }
            val remove = actionButton("Remove", primary = false) {
                store.save(ModelPriority.state().withoutRule(rule.providerId, rule.modelId))
                modelMessage?.text = "Removed ${rule.providerId} / ${rule.modelId}"
                rebuildModelList()
            }
            val lp = { margin: Int ->
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(margin, 0, margin, 0)
                }
            }
            row.addView(up, lp(3))
            row.addView(down, lp(3))
            row.addView(remove, lp(3))
            item.addView(row)
            container.addView(item)
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun Int.dp(): Int = (this * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = radiusDp.dp().toFloat()
        }

    private fun textView(value: String, sizeSp: Int, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            text = value
            textSize = sizeSp.toFloat()
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun card(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(CARD, 16)
            setPadding(16.dp(), 14.dp(), 16.dp(), 14.dp())
            layoutParams = matchWrap(bottom = 12)
        }

    private fun field(hintText: String, multiline: Boolean = false): EditText =
        EditText(this).apply {
            hint = hintText
            setHintTextColor(MUTED)
            setTextColor(TEXT)
            textSize = 14f
            background = rounded(FIELD, 12)
            setPadding(20, 14, 20, 14)
            if (multiline) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                gravity = Gravity.TOP or Gravity.START
                minLines = 7
                setHorizontallyScrolling(false)
                isSingleLine = false
            } else {
                inputType = InputType.TYPE_CLASS_TEXT
                isSingleLine = true
            }
        }

    private fun actionButton(label: String, primary: Boolean, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (primary) BG else TEXT)
            background = rounded(if (primary) ACCENT else FIELD, 12)
            setPadding(10.dp(), 10.dp(), 10.dp(), 10.dp())
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            setOnClickListener { onClick() }
        }

    private fun matchWrap(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, top.dp(), 0, bottom.dp())
        }

    private fun formatBytes(bytes: Long): String =
        when {
            bytes >= 1_048_576 -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
            bytes >= 1_024 -> String.format(Locale.US, "%.1f KB", bytes / 1_024.0)
            else -> "$bytes B"
        }

    private fun formatTime(epochMs: Long): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(epochMs))

    private companion object {
        val BG: Int = Color.parseColor("#0E1117")
        val CARD: Int = Color.parseColor("#181D27")
        val FIELD: Int = Color.parseColor("#232A38")
        val TEXT: Int = Color.parseColor("#F3F5F8")
        val MUTED: Int = Color.parseColor("#9AA4B2")
        val ACCENT: Int = Color.parseColor("#4ADE80")
        val WARNING: Int = Color.parseColor("#FBBF24")
        val DANGER: Int = Color.parseColor("#F87171")
    }
}
