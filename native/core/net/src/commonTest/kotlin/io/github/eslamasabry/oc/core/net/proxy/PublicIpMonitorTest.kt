package io.github.eslamasabry.oc.core.net.proxy

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PublicIpMonitorTest {
    private fun info(ip: String, provider: String = "test") =
        PublicIpInfo(ip = ip, countryCode = "DZ", provider = provider, checkedAtEpochMs = 1)

    private class Answer(private val value: PublicIpInfo?) : IpFetcher {
        override suspend fun fetch(): PublicIpInfo? = value
    }

    @Test
    fun `N-IP-001 the first answer is not a change`() = runTest {
        val monitor = PublicIpMonitor(listOf(Answer(info("1.1.1.1"))))
        val result = monitor.check()
        assertIs<PublicIpCheck.Answered>(result)
        assertFalse(result.changed)
        assertNull(result.previous)
        assertEquals("1.1.1.1", monitor.lastKnown?.ip)
    }

    @Test
    fun `N-IP-002 a different address is a real change, with the old one kept`() = runTest {
        var call = 0
        val monitor =
            PublicIpMonitor(
                listOf(
                    object : IpFetcher {
                        override suspend fun fetch(): PublicIpInfo? =
                            if (call++ == 0) info("1.1.1.1") else info("9.9.9.9")
                    }
                )
            )
        monitor.check()
        val result = monitor.check()
        assertIs<PublicIpCheck.Answered>(result)
        assertTrue(result.changed)
        assertEquals("1.1.1.1", result.previous?.ip)
        assertEquals("9.9.9.9", result.info.ip)
    }

    @Test
    fun `N-IP-003 the same address twice is not a change`() = runTest {
        val monitor = PublicIpMonitor(listOf(Answer(info("8.8.8.8"))))
        monitor.check()
        val result = monitor.check()
        assertIs<PublicIpCheck.Answered>(result)
        assertFalse(result.changed)
    }

    @Test
    fun `N-IP-004 a silent service falls through to the next`() = runTest {
        val monitor = PublicIpMonitor(listOf(Answer(null), Answer(info("8.8.8.8", "second"))))
        val result = monitor.check()
        assertIs<PublicIpCheck.Answered>(result)
        assertEquals("second", result.info.provider)
    }

    @Test
    fun `N-IP-005 nobody answering is a failure, never an address`() = runTest {
        val monitor = PublicIpMonitor(listOf(Answer(null), Answer(null)))
        assertEquals(PublicIpCheck.Failed(2), monitor.check())
        assertNull(monitor.lastKnown)
    }

    @Test
    fun `N-IP-006 only real addresses pass the check`() {
        assertTrue(isValidIp("192.168.1.10"))
        assertTrue(isValidIp("2001:db8::1"))
        assertTrue(isValidIp("2a00:1450:4001:80f::200e"))
        assertFalse(isValidIp("256.1.1.1"))
        assertFalse(isValidIp("1.1.1"))
        assertFalse(isValidIp("<html>error</html>"))
        assertFalse(isValidIp("fe80::1%wlan0"))
        assertFalse(isValidIp("1:2:3:4:5:6:7:8:9"))
    }
}
