package io.github.eslamasabry.oc.android.platform.plus

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.eslamasabry.oc.core.model.ModelPriority
import io.github.eslamasabry.oc.core.model.ModelPriorityRule
import io.github.eslamasabry.oc.core.model.ModelPriorityState
import io.github.eslamasabry.oc.core.net.proxy.JvmProxyProber
import io.github.eslamasabry.oc.core.net.proxy.OkHttpIpFetcher
import io.github.eslamasabry.oc.core.net.proxy.ProxyEndpoint
import io.github.eslamasabry.oc.core.net.proxy.ProxyKind
import io.github.eslamasabry.oc.core.net.proxy.ProxyMode
import io.github.eslamasabry.oc.core.net.proxy.ProxyProbeResult
import io.github.eslamasabry.oc.core.net.proxy.ProxyRouter
import io.github.eslamasabry.oc.core.net.proxy.PublicIpCheck
import io.github.eslamasabry.oc.core.net.proxy.PublicIpMonitor
import io.github.eslamasabry.oc.android.platform.WireGuardVpn
import java.net.Authenticator
import java.net.PasswordAuthentication
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/** Saved Auto IP settings: whether polling runs while the screen is open and how often. */
public data class IpMonitorSettings(
    public val enabled: Boolean = false,
    public val intervalSeconds: Int = 60,
)

/**
 * The proxy list, chosen mode and health probes, persisted in app-private preferences. Every
 * change is applied to [ProxyRouter] immediately, so the next connection the app opens uses it.
 */
public class PlusProxyStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences("opencode_plus_proxy", Context.MODE_PRIVATE)

    public fun load() {
        val endpoints =
            try {
                val array = JSONArray(prefs.getString(KEY_ENDPOINTS, "[]"))
                buildList {
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        val kind = ProxyKind.fromWire(item.optString("kind")) ?: continue
                        val endpoint =
                            ProxyEndpoint(
                                id = item.optString("id"),
                                kind = kind,
                                host = item.optString("host"),
                                port = item.optInt("port"),
                                username = item.optString("username").ifBlank { null },
                                password = item.optString("password").ifBlank { null },
                            )
                        if (endpoint.id.isNotBlank() && endpoint.usable) add(endpoint)
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        ProxyRouter.route.setEndpoints(endpoints)
        val savedMode =
            ProxyMode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) }
                ?: ProxyMode.Direct
        when (savedMode) {
            ProxyMode.Direct -> ProxyRouter.route.useDirect()
            ProxyMode.Auto -> ProxyRouter.route.useAuto()
            ProxyMode.Selected -> {
                val selected = prefs.getString(KEY_SELECTED, null)
                if (selected != null && endpoints.any { it.id == selected }) {
                    ProxyRouter.route.select(selected)
                } else {
                    ProxyRouter.route.useDirect()
                }
            }
        }
    }

    private fun persist() {
        val state = ProxyRouter.route.state.value
        val array = JSONArray()
        for (endpoint in state.endpoints) {
            array.put(
                JSONObject()
                    .put("id", endpoint.id)
                    .put("kind", endpoint.kind.wireName)
                    .put("host", endpoint.host)
                    .put("port", endpoint.port)
                    .put("username", endpoint.username.orEmpty())
                    .put("password", endpoint.password.orEmpty())
            )
        }
        prefs
            .edit()
            .putString(KEY_ENDPOINTS, array.toString())
            .putString(KEY_MODE, state.mode.name)
            .putString(KEY_SELECTED, state.selectedId)
            .apply()
    }

    /** Adds one parsed endpoint under a fresh id, or returns null when the text is not a proxy. */
    public fun add(parsedText: String): ProxyEndpoint? {
        val id = "proxy-${System.currentTimeMillis()}"
        val endpoint = ProxyEndpoint.parse(parsedText, id) ?: return null
        ProxyRouter.route.upsert(endpoint)
        persist()
        return endpoint
    }

    public fun remove(id: String) {
        ProxyRouter.route.remove(id)
        persist()
    }

    public fun select(id: String) {
        ProxyRouter.route.select(id)
        persist()
    }

    public fun useDirect() {
        ProxyRouter.route.useDirect()
        persist()
    }

    public fun useAuto() {
        ProxyRouter.route.useAuto()
        persist()
    }

    /** Probes every configured endpoint for real; callers run this off the main thread. */
    public fun probeAll(timeoutMs: Long = 6_000): List<ProxyProbeResult> {
        val prober = JvmProxyProber()
        val endpoints = ProxyRouter.route.state.value.endpoints
        return endpoints.map { endpoint ->
            val result = prober.probe(endpoint, timeoutMs)
            ProxyRouter.route.recordProbe(endpoint.id, result)
            result
        }
    }

    /** Probes one configured endpoint for real; null when its id is no longer in the list. */
    public fun probeOne(id: String, timeoutMs: Long = 6_000): ProxyProbeResult? {
        val endpoint = ProxyRouter.route.state.value.endpoints.firstOrNull { it.id == id } ?: return null
        val result = JvmProxyProber().probe(endpoint, timeoutMs)
        ProxyRouter.route.recordProbe(id, result)
        return result
    }

    public companion object {
        private const val KEY_ENDPOINTS = "endpoints"
        private const val KEY_MODE = "mode"
        private const val KEY_SELECTED = "selected"
    }
}

/** Loads and saves the Model Priority fallback order in app-private preferences. */
public class ModelPriorityStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences("opencode_plus_models", Context.MODE_PRIVATE)

    public fun load() {
        ModelPriority.replace(read())
    }

    public fun read(): ModelPriorityState {
        return try {
            val root = JSONObject(prefs.getString(KEY_STATE, "{}"))
            val rulesJson = root.optJSONArray("rules") ?: JSONArray()
            val rules =
                buildList {
                    for (index in 0 until rulesJson.length()) {
                        val item = rulesJson.optJSONObject(index) ?: continue
                        val provider = item.optString("providerId")
                        val model = item.optString("modelId")
                        if (provider.isNotBlank() && model.isNotBlank()) {
                            add(ModelPriorityRule(provider, model, item.optBoolean("enabled", true)))
                        }
                    }
                }
            val failuresJson = root.optJSONObject("failures") ?: JSONObject()
            val failures =
                buildMap {
                    val keys = failuresJson.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        put(key, failuresJson.optInt(key))
                    }
                }
            val coolingJson = root.optJSONArray("coolingDown") ?: JSONArray()
            val cooling =
                buildSet {
                    for (index in 0 until coolingJson.length()) {
                        val key = coolingJson.optString(index)
                        if (key.isNotEmpty()) add(key)
                    }
                }
            ModelPriorityState(
                rules = rules,
                failures = failures,
                coolingDown = cooling,
                failureThreshold = root.optInt("failureThreshold", 2).coerceIn(1, 20),
            )
        } catch (_: Exception) {
            ModelPriorityState()
        }
    }

    public fun save(state: ModelPriorityState) {
        ModelPriority.replace(state)
        val rules = JSONArray()
        for (rule in state.rules) {
            rules.put(
                JSONObject()
                    .put("providerId", rule.providerId)
                    .put("modelId", rule.modelId)
                    .put("enabled", rule.enabled)
            )
        }
        val failures = JSONObject()
        for ((key, count) in state.failures) failures.put(key, count)
        val cooling = JSONArray()
        for (key in state.coolingDown) cooling.put(key)
        val root =
            JSONObject()
                .put("rules", rules)
                .put("failures", failures)
                .put("coolingDown", cooling)
                .put("failureThreshold", state.failureThreshold)
        prefs.edit().putString(KEY_STATE, root.toString()).apply()
    }

    public companion object {
        private const val KEY_STATE = "state"
    }
}

/** Saves Auto IP monitor settings. */
public class IpSettingsStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences("opencode_plus_ip", Context.MODE_PRIVATE)

    public fun load(): IpMonitorSettings =
        IpMonitorSettings(
            enabled = prefs.getBoolean("enabled", false),
            intervalSeconds = prefs.getInt("intervalSeconds", 60).coerceIn(15, 3600),
        )

    public fun save(settings: IpMonitorSettings) {
        prefs
            .edit()
            .putBoolean("enabled", settings.enabled)
            .putInt("intervalSeconds", settings.intervalSeconds.coerceIn(15, 3600))
            .apply()
    }
}

/**
 * Stores the WireGuard configuration encrypted with an AES-GCM key kept in Android Keystore. The
 * key never leaves the keystore; the preference file holds only the IV and ciphertext.
 */
public class VpnConfigStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences("opencode_plus_vpn", Context.MODE_PRIVATE)

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    /** Returns true only after the encrypted configuration and name are written. */
    public fun save(name: String, configText: String): Boolean {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val ciphertext = cipher.doFinal(configText.toByteArray(Charsets.UTF_8))
            val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            val data = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            prefs
                .edit()
                .putString("name", name)
                .putString("iv", iv)
                .putString("data", data)
                .apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Returns the saved tunnel name and configuration, or null when none is stored or it cannot be read. */
    public fun load(): Pair<String, String>? {
        val name = prefs.getString("name", null)?.takeIf { it.isNotBlank() } ?: return null
        val iv = prefs.getString("iv", null) ?: return null
        val data = prefs.getString("data", null) ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)),
            )
            val plain = cipher.doFinal(Base64.decode(data, Base64.NO_WRAP))
            name to String(plain, Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    public fun clear() {
        prefs.edit().remove("name").remove("iv").remove("data").apply()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "opencode_plus_vpn_config"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/**
 * The Plus runtime installed once at app start ([install]): loads the saved proxy route and model
 * priority, installs SOCKS5 credential lookup, and owns the real Auto IP monitor and WireGuard
 * backend objects. Every network action performed here is real; failures are returned as results.
 */
public object PlusRuntime {
    @Volatile private var appContext: Context? = null
    @Volatile private var proxyStore: PlusProxyStore? = null
    @Volatile private var ipSettings: IpSettingsStore? = null
    @Volatile private var vpnStore: VpnConfigStore? = null
    @Volatile private var vpn: WireGuardVpn? = null
    @Volatile private var ipMonitor: PublicIpMonitor? = null

    public fun install(context: Context) {
        val app = context.applicationContext
        if (appContext === app) return
        synchronized(this) {
            if (appContext === app) return
            appContext = app
            proxyStore = PlusProxyStore(app).also { it.load() }
            ModelPriorityStore(app).load()
            ipSettings = IpSettingsStore(app)
            vpnStore = VpnConfigStore(app)
            ipMonitor = PublicIpMonitor(OkHttpIpFetcher.defaults())
            installSocksAuthenticator()
        }
    }

    public fun installed(): Boolean = appContext != null

    public fun proxyStore(): PlusProxyStore =
        proxyStore ?: error("PlusRuntime.install was not called")

    public fun ipSettings(): IpSettingsStore = ipSettings ?: error("PlusRuntime.install was not called")

    public fun vpnStore(): VpnConfigStore = vpnStore ?: error("PlusRuntime.install was not called")

    public fun ipMonitor(): PublicIpMonitor =
        ipMonitor ?: error("PlusRuntime.install was not called")

    public fun vpn(context: Context): WireGuardVpn {
        install(context)
        return vpn
            ?: synchronized(this) {
                vpn ?: WireGuardVpn(context.applicationContext).also { vpn = it }
            }
    }

    /** One real public-address check over the active route; call off the main thread. */
    public fun checkIpNow(): PublicIpCheck = runBlocking(Dispatchers.IO) { ipMonitor().check() }

    /** Java's SOCKS socket asks the default [Authenticator] for the active SOCKS5 endpoint's credential. */
    private fun installSocksAuthenticator() {
        Authenticator.setDefault(
            object : Authenticator() {
                override fun getPasswordAuthentication(): PasswordAuthentication? {
                    val endpoint = ProxyRouter.activeEndpoint() ?: return null
                    if (endpoint.kind != ProxyKind.Socks5 || !endpoint.hasCredentials) return null
                    if (requestingPort != endpoint.port) return null
                    val user = endpoint.username ?: return null
                    return PasswordAuthentication(user, (endpoint.password ?: "").toCharArray())
                }
            }
        )
    }
}
