package io.github.eslamasabry.oc.core.net.proxy

import java.io.BufferedReader
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Probes against real sockets on loopback: the handshake code (HTTP CONNECT and SOCKS5) is the
 * code that ships, and the servers below answer it byte for byte like the protocols say. The
 * origin the prober asks is a real HTTPS host; the stubs accept the CONNECT and close, so these
 * tests prove the handshake, not egress through someone's proxy.
 */
class JvmProxyProberTest {
    private val servers = mutableListOf<ServerSocket>()

    @AfterTest
    fun closeServers() {
        servers.forEach { runCatching { it.close() } }
    }

    private fun httpProxy(requiredAuth: String? = null): Int {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        servers += server
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket =
                    try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                thread(isDaemon = true) {
                    socket.use { client ->
                        val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                        reader.readLine() ?: return@use
                        val headers =
                            generateSequence { reader.readLine() }
                                .takeWhile { it.isNotEmpty() }
                                .toList()
                        val auth =
                            headers.firstOrNull { it.startsWith("Proxy-Authorization:", ignoreCase = true) }
                                ?.substringAfter(':')
                                ?.trim()
                        val answer =
                            if (requiredAuth != null && auth != requiredAuth) {
                                "HTTP/1.1 407 Proxy Authentication Required\r\nContent-Length: 0\r\n\r\n"
                            } else {
                                "HTTP/1.1 200 Connection established\r\n\r\n"
                            }
                        client.getOutputStream().apply {
                            write(answer.toByteArray())
                            flush()
                        }
                        runCatching { Thread.sleep(50) }
                    }
                }
            }
        }
        return server.localPort
    }

    private fun socks5Proxy(): Int {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        servers += server
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket =
                    try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                thread(isDaemon = true) {
                    socket.use { client ->
                        val input = DataInputStream(client.getInputStream())
                        val output = client.getOutputStream()
                        val version = input.readUnsignedByte()
                        val methods = input.readUnsignedByte()
                        repeat(methods) { input.readUnsignedByte() }
                        check(version == 5)
                        output.write(byteArrayOf(0x05, 0x00))
                        output.flush()
                        val head = ByteArray(4)
                        input.readFully(head)
                        when (head[3].toInt()) {
                            0x01 -> input.skipNBytes(4)
                            0x03 -> input.skipNBytes(input.readUnsignedByte().toLong())
                            0x04 -> input.skipNBytes(16)
                        }
                        input.skipNBytes(2)
                        output.write(
                            byteArrayOf(0x05, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
                        )
                        output.flush()
                        runCatching { Thread.sleep(50) }
                    }
                }
            }
        }
        return server.localPort
    }

    @Test
    fun `N-PROXY-010 a CONNECT proxy that answers 200 is healthy`() {
        val port = httpProxy()
        val endpoint = ProxyEndpoint("p", ProxyKind.Http, "127.0.0.1", port)
        val result = JvmProxyProber().probe(endpoint, 2_000)
        assertTrue(result.reachable, result.failure)
        assertNull(result.failure)
        assertTrue((result.latencyMs ?: -1) >= 0)
    }

    @Test
    fun `N-PROXY-011 a SOCKS5 proxy that completes the handshake is healthy`() {
        val port = socks5Proxy()
        val endpoint = ProxyEndpoint("p", ProxyKind.Socks5, "127.0.0.1", port)
        val result = JvmProxyProber().probe(endpoint, 2_000)
        assertTrue(result.reachable, result.failure)
    }

    @Test
    fun `N-PROXY-012 a 407 without the credential is an auth refusal, not health`() {
        val port = httpProxy(requiredAuth = "Basic dXNlcjpwYXNz")
        val endpoint = ProxyEndpoint("p", ProxyKind.Http, "127.0.0.1", port)
        val result = JvmProxyProber().probe(endpoint, 2_000)
        assertFalse(result.reachable)
        assertEquals("auth refused", result.failure)
    }

    @Test
    fun `N-PROXY-013 the same 407 passes with the endpoint's own credential`() {
        val port = httpProxy(requiredAuth = "Basic dXNlcjpwYXNz")
        val endpoint = ProxyEndpoint("p", ProxyKind.Http, "127.0.0.1", port, "user", "pass")
        val result = JvmProxyProber().probe(endpoint, 2_000)
        assertTrue(result.reachable, result.failure)
    }

    @Test
    fun `N-PROXY-014 a closed port is a refusal, with a plain reason`() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        server.close()
        val endpoint = ProxyEndpoint("p", ProxyKind.Http, "127.0.0.1", port)
        val result = JvmProxyProber().probe(endpoint, 1_000)
        assertFalse(result.reachable)
        assertTrue(result.failure in setOf("refused", "timed out"), result.failure ?: "no reason")
    }

    @Test
    fun `N-PROXY-015 an unusable row is refused before a socket is opened`() {
        val result = JvmProxyProber().probe(ProxyEndpoint("p", ProxyKind.Http, "", 0), 1_000)
        assertFalse(result.reachable)
        assertEquals("not a proxy", result.failure)
    }
}
