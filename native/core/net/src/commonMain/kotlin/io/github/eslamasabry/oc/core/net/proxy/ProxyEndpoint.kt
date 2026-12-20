package io.github.eslamasabry.oc.core.net.proxy

/**
 * One proxy server a person typed or imported. The app talks to it exactly as described here:
 * nothing is synthesised and no default server exists.
 *
 * [Https] means "the proxy itself expects a TLS connection". OkHttp (the app's transport) speaks
 * HTTP CONNECT and SOCKS5 only, so an [Https] entry is reached with a CONNECT handshake like
 * [Http]; the probe reports that the TLS-to-proxy leg is not offered instead of pretending.
 */
public enum class ProxyKind(public val wireName: String) {
    Http("http"),
    Https("https"),
    Socks5("socks5");

    public companion object {
        public fun fromWire(name: String): ProxyKind? =
            entries.firstOrNull { it.wireName.equals(name, ignoreCase = true) }
    }
}

/**
 * A proxy server: where it is and, when the server asks for one, the credential to present.
 *
 * [id] is stable for the list (a UUID made by the UI); [label] is what a person reads.
 */
public data class ProxyEndpoint(
    public val id: String,
    public val kind: ProxyKind,
    public val host: String,
    public val port: Int,
    public val username: String? = null,
    public val password: String? = null,
) {
    public val label: String
        get() = "${kind.wireName}://$host:$port"

    /** True when the endpoint can be dialled at all; the prober still has the last word. */
    public val usable: Boolean
        get() = host.isNotBlank() && !host.contains(' ') && port in 1..65535

    /** True when the proxy asks the client to authenticate. */
    public val hasCredentials: Boolean
        get() = !username.isNullOrEmpty()

    /** The same endpoint with the password removed, for logs and reports. */
    public fun redacted(): ProxyEndpoint = copy(password = null)

    public companion object {
        /**
         * Parses one line in any of the shapes people paste:
         * `socks5://user:pass@host:1080`, `http://host:8080`, `host:3128` (HTTP assumed).
         * Null when the line is not a proxy at all; a malformed port is also null, never 0.
         */
        public fun parse(
            text: String,
            id: String = text.trim(),
        ): ProxyEndpoint? {
            val raw = text.trim()
            if (raw.isEmpty()) return null
            val (scheme, rest) =
                if ("://" in raw) {
                    val at = raw.indexOf("://")
                    raw.substring(0, at) to raw.substring(at + 3)
                } else {
                    ProxyKind.Http.wireName to raw
                }
            val kind = ProxyKind.fromWire(scheme) ?: return null
            val authority = rest.substringBefore('/')
            val userInfo = authority.substringBeforeLast('@', missingDelimiterValue = "")
            val hostPort = authority.substringAfterLast('@')
            val host = hostPort.substringBeforeLast(':', missingDelimiterValue = hostPort)
            val portText = hostPort.substringAfterLast(':', missingDelimiterValue = "")
            if (host.isBlank() || portText.isBlank()) return null
            val port = portText.toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            val user = userInfo.substringBefore(':', missingDelimiterValue = "").ifEmpty { null }
            val pass = if (':' in userInfo) userInfo.substringAfter(':') else null
            return ProxyEndpoint(
                id = id,
                kind = kind,
                host = host,
                port = port,
                username = user,
                password = pass,
            )
        }
    }
}
