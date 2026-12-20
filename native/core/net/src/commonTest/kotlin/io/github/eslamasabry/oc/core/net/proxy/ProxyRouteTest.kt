package io.github.eslamasabry.oc.core.net.proxy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProxyRouteTest {
    private fun endpoint(id: String, kind: ProxyKind = ProxyKind.Socks5, port: Int = 1080) =
        ProxyEndpoint(id, kind, "127.0.0.1", port)

    @Test
    fun `N-PROXY-001 every proxy shape people paste parses`() {
        val socks = ProxyEndpoint.parse("socks5://user:pass@example.org:1080")!!
        assertEquals(ProxyKind.Socks5, socks.kind)
        assertEquals("example.org", socks.host)
        assertEquals(1080, socks.port)
        assertEquals("user", socks.username)
        assertEquals("pass", socks.password)

        val plain = ProxyEndpoint.parse("10.0.0.2:3128")!!
        assertEquals(ProxyKind.Http, plain.kind)
        assertEquals("10.0.0.2", plain.host)
        assertEquals(3128, plain.port)
        assertNull(plain.username)

        val https = ProxyEndpoint.parse("https://proxy.example:8443")!!
        assertEquals(ProxyKind.Https, https.kind)
    }

    @Test
    fun `N-PROXY-002 what is not a proxy is refused, never guessed`() {
        assertNull(ProxyEndpoint.parse(""))
        assertNull(ProxyEndpoint.parse("   "))
        assertNull(ProxyEndpoint.parse("ftp://example.org:21"))
        assertNull(ProxyEndpoint.parse("example.org:notaport"))
        assertNull(ProxyEndpoint.parse("example.org:70000"))
        assertNull(ProxyEndpoint.parse(":8080"))
    }

    @Test
    fun `N-PROXY-003 direct is the default and no configured server is used`() {
        val route = ProxyRoute()
        assertNull(route.state.value.activeEndpoint())
        route.setEndpoints(listOf(endpoint("a")))
        assertNull(route.state.value.activeEndpoint())
        route.select("a")
        assertEquals("a", route.state.value.activeEndpoint()?.id)
        route.useDirect()
        assertNull(route.state.value.activeEndpoint())
    }

    @Test
    fun `N-PROXY-004 auto moves to the next server when one fails`() {
        val route = ProxyRoute()
        route.setEndpoints(listOf(endpoint("a"), endpoint("b")))
        route.useAuto()
        assertEquals("a", route.state.value.activeEndpoint()?.id)
        route.recordConnectFailure("a", "refused", 1_000)
        assertEquals("b", route.state.value.activeEndpoint()?.id)
        route.recordConnectFailure("b", "refused", 2_000)
        assertNull(route.state.value.activeEndpoint())
    }

    @Test
    fun `N-PROXY-005 a later healthy probe puts the server back in front`() {
        val route = ProxyRoute()
        route.setEndpoints(listOf(endpoint("a"), endpoint("b")))
        route.useAuto()
        route.recordConnectFailure("a", "refused", 1_000)
        route.recordProbe("a", ProxyProbeResult("a", true, 42, null, 2_000))
        assertEquals("a", route.state.value.activeEndpoint()?.id)
        assertEquals(42, route.state.value.health["a"]?.latencyMs)
    }

    @Test
    fun `N-PROXY-006 a chosen server survives a reload and is dropped with its row`() {
        val route = ProxyRoute()
        route.setEndpoints(listOf(endpoint("a"), endpoint("b")))
        route.select("b")
        route.setEndpoints(listOf(endpoint("b")))
        assertEquals("b", route.state.value.activeEndpoint()?.id)
        route.setEndpoints(listOf(endpoint("a")))
        assertNull(route.state.value.activeEndpoint())
    }

    @Test
    fun `N-PROXY-007 the same id replaces its row instead of duplicating it`() {
        val route = ProxyRoute()
        route.upsert(endpoint("a"))
        route.upsert(endpoint("a", port = 1081))
        assertEquals(1, route.state.value.endpoints.size)
        assertEquals(1081, route.state.value.endpoints.single().port)
    }

    @Test
    fun `N-PROXY-008 a password never survives a redacted copy`() {
        val endpoint = ProxyEndpoint("a", ProxyKind.Http, "h", 1, "user", "secret")
        assertTrue(endpoint.hasCredentials)
        assertNull(endpoint.redacted().password)
        assertEquals("secret", endpoint.password)
    }

    @Test
    fun `N-PROXY-009 unusable rows are recognised before dialling`() {
        assertFalse(ProxyEndpoint("a", ProxyKind.Http, "", 8080).usable)
        assertFalse(ProxyEndpoint("a", ProxyKind.Http, "host", 0).usable)
        assertTrue(ProxyEndpoint("a", ProxyKind.Http, "host", 8080).usable)
    }
}
