package io.github.eslamasabry.oc.core.net.proxy

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How the app reaches the network. Direct is the shipped default and never a hidden proxy. */
public enum class ProxyMode {
    Direct,
    Selected,
    Auto,
}

public enum class ProxyHealthStatus {
    Unknown,
    Healthy,
    Failed,
}

/** The last real probe of one endpoint; null numbers mean "not measured", never a made-up zero. */
public data class ProxyHealth(
    public val status: ProxyHealthStatus,
    public val latencyMs: Long? = null,
    public val checkedAtEpochMs: Long? = null,
    /** A plain, short reason ("refused", "no route", "timed out", "auth refused"); never server text. */
    public val detail: String? = null,
)

public data class ProxyRouteState(
    public val endpoints: List<ProxyEndpoint> = emptyList(),
    public val mode: ProxyMode = ProxyMode.Direct,
    public val selectedId: String? = null,
    public val health: Map<String, ProxyHealth> = emptyMap(),
) {
    public val selected: ProxyEndpoint?
        get() = endpoints.firstOrNull { it.id == selectedId }

    /** Healthy first, then unknown, then failed; the list's own order breaks ties. */
    public fun orderedByHealth(): List<ProxyEndpoint> =
        endpoints.sortedBy { endpoint ->
            when (health[endpoint.id]?.status ?: ProxyHealthStatus.Unknown) {
                ProxyHealthStatus.Healthy -> 0
                ProxyHealthStatus.Unknown -> 1
                ProxyHealthStatus.Failed -> 2
            }
        }

    /** The endpoint a connection should use now, or null for a direct connection. */
    public fun activeEndpoint(): ProxyEndpoint? =
        when (mode) {
            ProxyMode.Direct -> null
            ProxyMode.Selected -> selected
            // Auto uses the first healthy server, then an unprobed one, and only gives up (null =
            // direct) when every configured server is known to have failed.
            ProxyMode.Auto ->
                orderedByHealth().firstOrNull { endpoint ->
                    health[endpoint.id]?.status != ProxyHealthStatus.Failed
                }
        }
}

/**
 * The proxy list and which of its servers is in use (plan: proxy system).
 *
 * One route is shared by the whole app: every connection the app opens reads
 * [ProxyRouteState.activeEndpoint] when it is created, so a change applies to the next
 * connection, not to one that is already running. The class is pure: it never dials anything; the
 * prober does, and reports through [recordProbe] / [recordConnectFailure].
 */
public class ProxyRoute {
    private val mutable = MutableStateFlow(ProxyRouteState())

    public val state: StateFlow<ProxyRouteState> = mutable.asStateFlow()

    /** Replaces the list; the selection survives by id, the health of removed servers is dropped. */
    public fun setEndpoints(endpoints: List<ProxyEndpoint>) {
        mutable.update { current ->
            val ids = endpoints.map { it.id }.toSet()
            current.copy(
                endpoints = endpoints,
                selectedId = current.selectedId?.takeIf { it in ids },
                health = current.health.filterKeys { it in ids },
            )
        }
    }

    /** Adds one server (a duplicate id replaces it) and, in Auto mode, puts it at the end of the order. */
    public fun upsert(endpoint: ProxyEndpoint) {
        mutable.update { current ->
            val existing = current.endpoints.indexOfFirst { it.id == endpoint.id }
            val endpoints =
                if (existing >= 0) {
                    current.endpoints.toMutableList().also { it[existing] = endpoint }
                } else {
                    current.endpoints + endpoint
                }
            current.copy(endpoints = endpoints)
        }
    }

    public fun remove(id: String) {
        mutable.update { current ->
            current.copy(
                endpoints = current.endpoints.filterNot { it.id == id },
                selectedId = current.selectedId?.takeIf { it != id },
                health = current.health - id,
            )
        }
    }

    /** Direct: no proxy at all. */
    public fun useDirect() {
        mutable.update { it.copy(mode = ProxyMode.Direct) }
    }

    /** One server, chosen by a person; a failed server stays chosen until they change it. */
    public fun select(id: String) {
        mutable.update { current ->
            if (current.endpoints.none { it.id == id }) current
            else current.copy(mode = ProxyMode.Selected, selectedId = id)
        }
    }

    /** Every server in turn: the first healthy one is used and a failure moves to the next. */
    public fun useAuto() {
        mutable.update { it.copy(mode = ProxyMode.Auto) }
    }

    public fun recordProbe(endpointId: String, result: ProxyProbeResult) {
        mutable.update { current ->
            current.copy(
                health =
                    current.health +
                        (
                            endpointId to
                                ProxyHealth(
                                    status =
                                        if (result.reachable) ProxyHealthStatus.Healthy
                                        else ProxyHealthStatus.Failed,
                                    latencyMs = result.latencyMs,
                                    checkedAtEpochMs = result.checkedAtEpochMs,
                                    detail = result.failure,
                                )
                        ),
            )
        }
    }

    /**
     * A connection through [endpointId] failed before anything was sent. In Auto mode the next
     * healthy-or-unknown server becomes active; the failed one is retried only after a later probe
     * says it is healthy again.
     */
    public fun recordConnectFailure(endpointId: String, detail: String? = null, nowMs: Long = 0) {
        mutable.update { current ->
            current.copy(
                health =
                    current.health +
                        (
                            endpointId to
                                ProxyHealth(
                                    status = ProxyHealthStatus.Failed,
                                    checkedAtEpochMs = nowMs,
                                    detail = detail,
                                )
                        ),
            )
        }
    }
}

/**
 * The one route the app reads. Connections take a snapshot when they are built
 * ([ProxyRouteState.activeEndpoint]); the settings screen observes [state].
 */
public object ProxyRouter {
    public val route: ProxyRoute = ProxyRoute()

    public fun activeEndpoint(): ProxyEndpoint? = route.state.value.activeEndpoint()
}
