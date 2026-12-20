package io.github.eslamasabry.oc.core.net.proxy

/** What one real probe of one proxy server found. [latencyMs] is measured, null when unknown. */
public data class ProxyProbeResult(
    public val endpointId: String,
    public val reachable: Boolean,
    public val latencyMs: Long?,
    /** A plain reason for a failure ("refused", "timed out", "auth refused", "not a proxy"); null on success. */
    public val failure: String?,
    public val checkedAtEpochMs: Long,
)

/**
 * Probes a proxy by dialling it and completing the protocol's own handshake (HTTP CONNECT or
 * SOCKS5), then closing. Implemented where sockets exist (`JvmProxyProber`); blocking by design,
 * so callers run it off the main thread.
 */
public fun interface ProxyProber {
    public fun probe(endpoint: ProxyEndpoint, timeoutMs: Long = 6_000): ProxyProbeResult
}
