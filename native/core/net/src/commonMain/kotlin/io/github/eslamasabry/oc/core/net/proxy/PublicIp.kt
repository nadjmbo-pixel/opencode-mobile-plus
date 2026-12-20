package io.github.eslamasabry.oc.core.net.proxy

/** One answered "what is my public address?" question, with where the answer came from. */
public data class PublicIpInfo(
    public val ip: String,
    /** ISO 3166-1 alpha-2, upper case, when the provider told us. */
    public val countryCode: String? = null,
    public val country: String? = null,
    /** The service that answered (its host name), never invented. */
    public val provider: String,
    public val checkedAtEpochMs: Long,
)

/** One service that answers the public-address question. */
public fun interface IpFetcher {
    public val name: String
        get() = "unknown"

    public suspend fun fetch(): PublicIpInfo?
}

/** The outcome of one [PublicIpMonitor.check]: an answer (with what changed), or that nobody answered. */
public sealed interface PublicIpCheck {
    public data class Answered(
        public val info: PublicIpInfo,
        public val previous: PublicIpInfo?,
        /** True only when both addresses are known and differ: the connection path really changed. */
        public val changed: Boolean,
    ) : PublicIpCheck

    public data class Failed(public val attempts: Int) : PublicIpCheck
}

/**
 * Asks the configured services in order and remembers the last answer, so a real change of path
 * (VPN on, proxy switched, Wi-Fi to mobile) is reported as changed and nothing else is.
 */
public class PublicIpMonitor(private val fetchers: List<IpFetcher>) {
    private var last: PublicIpInfo? = null

    public val lastKnown: PublicIpInfo?
        get() = last

    /** Forgets the last answer (after a deliberate route change, so the next check reports fresh). */
    public fun forget() {
        last = null
    }

    public suspend fun check(): PublicIpCheck {
        var attempts = 0
        for (fetcher in fetchers) {
            attempts += 1
            val info = fetcher.fetch() ?: continue
            val previous = last
            last = info
            val changed =
                previous != null &&
                    isValidIp(previous.ip) &&
                    isValidIp(info.ip) &&
                    previous.ip != info.ip
            return PublicIpCheck.Answered(info, previous, changed)
        }
        return PublicIpCheck.Failed(attempts)
    }
}

/**
 * A real address check: IPv4 dotted quad or a compressed IPv6. This is deliberately conservative —
 * a service that answers with words or HTML is a failure, not an address.
 */
public fun isValidIp(candidate: String): Boolean {
    val text = candidate.trim()
    if (text.isEmpty() || text.length > 45) return false
    if (text.count { it == '.' } == 3 && ':' !in text) {
        val parts = text.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } &&
                part.toIntOrNull()?.let { it in 0..255 } == true
        }
    }
    if (':' !in text) return false
    // IPv6: hex groups and at most one "::", no zone, no spaces.
    if (text.any { it == ' ' || it == '%' || it == '/' }) return false
    val doubleColons = Regex("::").findAll(text).count()
    if (doubleColons > 1) return false
    val groups = text.split(':')
    val hex = Regex("^[0-9a-fA-F]{1,4}$")
    var filled = 0
    for (group in groups) {
        if (group.isEmpty()) continue
        if (!hex.matches(group)) return false
        filled += 1
    }
    return if (doubleColons == 1) filled <= 7 else filled == 8
}
