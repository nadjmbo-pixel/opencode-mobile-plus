package io.github.eslamasabry.oc.android.platform

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.BufferedReader
import java.io.StringReader

/**
 * One WireGuard tunnel the app runs over Android's own [VpnService] (the GoBackend from
 * `com.wireguard.android:tunnel` supplies the wireguard-go engine and the service). The
 * configuration a person pastes is parsed by WireGuard's own parser: this class never invents a
 * key, an endpoint or an interface address.
 */
public class WireGuardTunnel(private val name: String, private val onState: (Tunnel.State) -> Unit = {}) :
    Tunnel {
    override fun getName(): String = name

    override fun onStateChange(newState: Tunnel.State) {
        onState(newState)
    }
}

/** What one start attempt did. */
public sealed interface VpnStart {
    /** The tunnel is up according to the backend. */
    public data class Started(public val tunnel: String) : VpnStart

    /** Android must ask the person to allow the VPN (VpnService.prepare returned an intent). */
    public data class NeedsPermission(public val intent: Intent) : VpnStart

    /** The pasted text is not a WireGuard configuration. */
    public data class Invalid(public val reason: String) : VpnStart

    /** The backend refused to bring the tunnel up. */
    public data class Failed(public val reason: String) : VpnStart
}

public data class VpnSnapshot(
    public val up: Boolean,
    public val tunnelName: String? = null,
    public val rxBytes: Long = 0,
    public val txBytes: Long = 0,
    public val failure: String? = null,
)

/**
 * Starts, stops and reads one WireGuard tunnel. One instance belongs to one app process; all
 * methods may be called from a background thread (the backend dials the network).
 */
public class WireGuardVpn(private val context: Context) {
    private val backend: Backend by lazy { GoBackend(context.applicationContext) }
    private var tunnel: WireGuardTunnel? = null
    private var runningName: String? = null
    private var lastFailure: String? = null

    /** VpnService.prepare: null when the app already holds the VPN consent. */
    public fun permissionIntent(): Intent? = VpnService.prepare(context)

    /** Brings the tunnel up from a WireGuard config text (the `[Interface]`/`[Peer]` format). */
    public fun start(name: String, configText: String): VpnStart {
        if (Tunnel.isNameInvalid(name)) {
            return VpnStart.Invalid("tunnel name must be 1-15 letters, digits, _, =, +, ., -")
        }
        val parsed = parseConfig(configText) ?: return VpnStart.Invalid("not a WireGuard configuration")
        permissionIntent()?.let { return VpnStart.NeedsPermission(it) }
        val next = WireGuardTunnel(name)
        return try {
            val state = backend.setState(next, Tunnel.State.UP, parsed)
            if (state == Tunnel.State.UP) {
                tunnel = next
                runningName = name
                lastFailure = null
                VpnStart.Started(name)
            } else {
                lastFailure = "the tunnel did not come up"
                VpnStart.Failed("the tunnel did not come up")
            }
        } catch (error: Exception) {
            lastFailure = plainReason(error)
            VpnStart.Failed(plainReason(error))
        }
    }

    /** Takes the tunnel down; true when the backend reports it down afterwards. */
    public fun stop(): Boolean {
        val current = tunnel ?: return true
        return try {
            backend.setState(current, Tunnel.State.DOWN, null)
            tunnel = null
            runningName = null
            true
        } catch (error: Exception) {
            lastFailure = plainReason(error)
            false
        }
    }

    /** Reads the live state, traffic counters and last failure; nothing here is cached optimism. */
    public fun snapshot(): VpnSnapshot {
        val current = tunnel ?: return VpnSnapshot(up = false, failure = lastFailure)
        return try {
            val up = backend.getState(current) == Tunnel.State.UP
            val stats = if (up) backend.getStatistics(current) else null
            VpnSnapshot(
                up = up,
                tunnelName = runningName,
                rxBytes = stats?.totalRx() ?: 0,
                txBytes = stats?.totalTx() ?: 0,
                failure = if (up) null else lastFailure,
            )
        } catch (error: Exception) {
            VpnSnapshot(up = false, tunnelName = runningName, failure = plainReason(error))
        }
    }

    private fun plainReason(error: Exception): String =
        when {
            error.message?.contains("not authorized", ignoreCase = true) == true -> "VPN permission was not granted"
            error.message?.contains("missing config", ignoreCase = true) == true -> "the configuration is incomplete"
            else -> "the VPN backend refused to start"
        }

    public companion object {
        /**
         * Parses WireGuard's own config format into WireGuard's [Config]; null when anything in it
         * is invalid (a missing key, a bad address, no peer). The parser is the library's, so the
         * rules are WireGuard's.
         */
        public fun parseConfig(configText: String): Config? =
            try {
                Config.parse(BufferedReader(StringReader(configText)))
            } catch (_: Exception) {
                null
            }
    }
}
