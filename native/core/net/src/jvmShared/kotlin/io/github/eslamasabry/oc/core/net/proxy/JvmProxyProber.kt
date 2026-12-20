package io.github.eslamasabry.oc.core.net.proxy

import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Route
import okhttp3.Authenticator as OkHttpAuthenticator

/** The proxy refused the handshake for a reason we can name (auth, wrong protocol). */
private class ProxyHandshakeRefused(val reason: String) : IOException(reason)

/** The proxy as `java.net` sees it: HTTP CONNECT for Http/Https, SOCKS for Socks5. */
public fun ProxyEndpoint.toJavaProxy(): Proxy =
    when (kind) {
        ProxyKind.Http,
        ProxyKind.Https -> Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port))
        ProxyKind.Socks5 -> Proxy(Proxy.Type.SOCKS, InetSocketAddress(host, port))
    }

/** Answers an HTTP proxy's 407 once with the endpoint's credential; never invents one. */
public fun proxyAuthenticatorFor(endpoint: ProxyEndpoint): OkHttpAuthenticator? {
    val user = endpoint.username ?: return null
    val pass = endpoint.password ?: ""
    return OkHttpAuthenticator { _, response ->
        if (response.request.header("Proxy-Authorization") != null) null
        else response.request.newBuilder().header("Proxy-Authorization", Credentials.basic(user, pass)).build()
    }
}

/**
 * Dials a proxy and finishes its own handshake against a real HTTPS origin, so "healthy" means
 * traffic can pass, not merely that a port is open. The origin is configurable; the default is the
 * public-address service the Auto IP page already asks.
 */
public class JvmProxyProber(
    private val targetHost: String = "api.ipify.org",
    private val targetPort: Int = 443,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : ProxyProber {
    override fun probe(endpoint: ProxyEndpoint, timeoutMs: Long): ProxyProbeResult {
        val started = nowMs()
        if (!endpoint.usable) {
            return ProxyProbeResult(endpoint.id, false, null, "not a proxy", started)
        }
        val timeout = timeoutMs.coerceIn(500, 60_000).toInt()
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(endpoint.host, endpoint.port), timeout)
                socket.soTimeout = timeout
                when (endpoint.kind) {
                    ProxyKind.Socks5 -> socks5Handshake(socket, endpoint)
                    ProxyKind.Http,
                    ProxyKind.Https -> httpConnect(socket, endpoint)
                }
            }
            ProxyProbeResult(endpoint.id, true, (nowMs() - started).coerceAtLeast(0), null, nowMs())
        } catch (error: ProxyHandshakeRefused) {
            failure(endpoint, error.reason, started)
        } catch (error: SocketTimeoutException) {
            failure(endpoint, "timed out", started)
        } catch (error: ConnectException) {
            failure(endpoint, "refused", started)
        } catch (error: UnknownHostException) {
            failure(endpoint, "host not found", started)
        } catch (error: NoRouteToHostException) {
            failure(endpoint, "no route", started)
        } catch (error: IOException) {
            failure(endpoint, "connection failed", started)
        }
    }

    private fun failure(endpoint: ProxyEndpoint, reason: String, started: Long): ProxyProbeResult =
        ProxyProbeResult(endpoint.id, false, null, reason, nowMs().takeIf { it >= started } ?: started)

    private fun httpConnect(socket: Socket, endpoint: ProxyEndpoint) {
        val target = "$targetHost:$targetPort"
        val request = buildString {
            append("CONNECT $target HTTP/1.1\r\n")
            append("Host: $target\r\n")
            if (endpoint.hasCredentials) {
                val token =
                    Base64.getEncoder()
                        .encodeToString("${endpoint.username}:${endpoint.password ?: ""}".toByteArray())
                append("Proxy-Authorization: Basic $token\r\n")
            }
            append("\r\n")
        }
        socket.getOutputStream().apply {
            write(request.toByteArray())
            flush()
        }
        val input = socket.getInputStream()
        val statusLine = readLine(input) ?: throw ProxyHandshakeRefused("not a proxy")
        val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: throw ProxyHandshakeRefused("not a proxy")
        // Consume the response headers so the socket ends on a clean boundary before it is closed.
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
        }
        when {
            status == 200 -> Unit
            status == 407 -> throw ProxyHandshakeRefused("auth refused")
            status == 403 -> throw ProxyHandshakeRefused("proxy refused the target")
            else -> throw ProxyHandshakeRefused("not a proxy")
        }
    }

    private fun socks5Handshake(socket: Socket, endpoint: ProxyEndpoint) {
        val output = socket.getOutputStream()
        val input = socket.getInputStream()
        val withAuth = endpoint.hasCredentials
        val methods = if (withAuth) byteArrayOf(0x05, 0x02, 0x00, 0x02) else byteArrayOf(0x05, 0x01, 0x00)
        output.write(methods)
        output.flush()
        val reply = readExactly(input, 2) ?: throw ProxyHandshakeRefused("not a proxy")
        if (reply[0] != 0x05.toByte()) throw ProxyHandshakeRefused("not a proxy")
        when (reply[1].toInt() and 0xFF) {
            0x00 -> Unit
            0x02 -> {
                if (!withAuth) throw ProxyHandshakeRefused("auth required")
                val user = (endpoint.username ?: "").toByteArray()
                val pass = (endpoint.password ?: "").toByteArray()
                if (user.size > 255 || pass.size > 255) throw ProxyHandshakeRefused("credential too long")
                output.write(byteArrayOf(0x01, user.size.toByte()) + user + byteArrayOf(pass.size.toByte()) + pass)
                output.flush()
                val auth = readExactly(input, 2) ?: throw ProxyHandshakeRefused("not a proxy")
                if (auth[1].toInt() != 0x00) throw ProxyHandshakeRefused("auth refused")
            }
            0xFF -> throw ProxyHandshakeRefused("auth refused")
            else -> throw ProxyHandshakeRefused("not a proxy")
        }
        val host = targetHost.toByteArray()
        val portHi = (targetPort shr 8) and 0xFF
        val portLo = targetPort and 0xFF
        output.write(
            byteArrayOf(0x05, 0x01, 0x00, 0x03, host.size.toByte()) + host + byteArrayOf(portHi.toByte(), portLo.toByte())
        )
        output.flush()
        val head = readExactly(input, 4) ?: throw ProxyHandshakeRefused("not a proxy")
        if (head[0] != 0x05.toByte()) throw ProxyHandshakeRefused("not a proxy")
        when (head[1].toInt() and 0xFF) {
            0x00 -> Unit
            0x02 -> throw ProxyHandshakeRefused("proxy refused the target")
            0x04 -> throw ProxyHandshakeRefused("host unreachable")
            0x05 -> throw ProxyHandshakeRefused("connection refused")
            else -> throw ProxyHandshakeRefused("proxy error ${head[1].toInt() and 0xFF}")
        }
        // Skip the bound address: IPv4 (4), domain (1 length + n) or IPv6 (16), then the 2-byte port.
        val skip =
            when (head[3].toInt() and 0xFF) {
                0x01 -> 4
                0x04 -> 16
                0x03 -> {
                    val length = readExactly(input, 1)?.first()?.toInt()?.and(0xFF) ?: 0
                    length
                }
                else -> 0
            }
        readExactly(input, skip + 2)
    }

    private fun readLine(input: java.io.InputStream): String? {
        val buffer = StringBuilder()
        while (buffer.length < 8_192) {
            val byte = input.read()
            if (byte < 0) return if (buffer.isEmpty()) null else buffer.toString()
            if (byte == '\n'.code) return buffer.toString().trimEnd('\r')
            buffer.append(byte.toChar())
        }
        return buffer.toString()
    }

    private fun readExactly(input: java.io.InputStream, count: Int): ByteArray? {
        if (count <= 0) return ByteArray(0)
        val bytes = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = input.read(bytes, read, count - read)
            if (n < 0) return null
            read += n
        }
        return bytes
    }
}

/**
 * Asks one public-address service over the route the app is using now (the active proxy, or the
 * device's own connection when there is none — which is also the path a running VPN changes).
 */
public class OkHttpIpFetcher(
    private val url: String,
    override val name: String,
    private val parse: (String) -> Pair<String, String?> = { body ->
        body.trim().lineSequence().firstOrNull().orEmpty().trim() to null
    },
    private val proxyProvider: () -> ProxyEndpoint? = { ProxyRouter.activeEndpoint() },
    private val timeoutMs: Long = 8_000,
) : IpFetcher {
    override suspend fun fetch(): PublicIpInfo? =
        withContext(Dispatchers.IO) {
            val endpoint = proxyProvider()?.takeIf { it.usable }
            val client =
                OkHttpClient.Builder()
                    .connectTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .readTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .callTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .apply {
                        if (endpoint != null) {
                            proxy(endpoint.toJavaProxy())
                            proxyAuthenticatorFor(endpoint)?.let { proxyAuthenticator(it) }
                        }
                    }
                    .build()
            try {
                val request =
                    Request.Builder()
                        .url(url)
                        .header("User-Agent", "OpenCodeMobile-Plus")
                        .header("Accept", "text/plain, application/json")
                        .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val body = response.body?.string() ?: return@use null
                    val (ip, country) = parse(body)
                    if (!isValidIp(ip)) return@use null
                    PublicIpInfo(
                        ip = ip.trim(),
                        countryCode = country,
                        provider = name,
                        checkedAtEpochMs = System.currentTimeMillis(),
                    )
                }
            } catch (_: IOException) {
                null
            } finally {
                client.dispatcher.executorService.shutdown()
                client.connectionPool.evictAll()
            }
        }

    public companion object {
        /** The services the Auto IP page asks, in order; all are real and public. */
        public fun defaults(): List<IpFetcher> =
            listOf(
                OkHttpIpFetcher("https://api.ipify.org", "ipify"),
                OkHttpIpFetcher(
                    "https://ipinfo.io/json",
                    "ipinfo",
                    parse = { body ->
                        val ip = Regex("\"ip\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.getOrNull(1).orEmpty()
                        val country =
                            Regex("\"country\"\\s*:\\s*\"([A-Za-z]{2})\"")
                                .find(body)
                                ?.groupValues
                                ?.getOrNull(1)
                                ?.uppercase()
                        ip to country
                    },
                ),
                OkHttpIpFetcher("https://ifconfig.co/ip", "ifconfig.co"),
            )
    }
}
