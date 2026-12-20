package io.github.eslamasabry.oc.android.platform

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WireGuardVpnTest {
    private val privateKey = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
    private val publicKey = "ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8="

    @Test
    fun `N-VPN-001 a complete WireGuard configuration parses with WireGuard's own parser`() {
        val config =
            WireGuardVpn.parseConfig(
                """
                [Interface]
                PrivateKey = $privateKey
                Address = 10.7.0.2/32
                DNS = 1.1.1.1

                [Peer]
                PublicKey = $publicKey
                Endpoint = 203.0.113.10:51820
                AllowedIPs = 0.0.0.0/0, ::/0
                """.trimIndent()
            )
        assertNotNull(config)
        assertNotNull(config!!.peers)
    }

    @Test
    fun `N-VPN-002 a malformed key is refused, never guessed`() {
        assertNull(
            WireGuardVpn.parseConfig(
                """
                [Interface]
                PrivateKey = not-a-key
                Address = 10.7.0.2/32

                [Peer]
                PublicKey = $publicKey
                Endpoint = 203.0.113.10:51820
                AllowedIPs = 0.0.0.0/0
                """.trimIndent()
            )
        )
    }

    @Test
    fun `N-VPN-003 a configuration without a peer is refused`() {
        assertNull(
            WireGuardVpn.parseConfig(
                """
                [Interface]
                PrivateKey = $privateKey
                Address = 10.7.0.2/32
                """.trimIndent()
            )
        )
    }

    @Test
    fun `N-VPN-004 empty text is not a tunnel`() {
        assertNull(WireGuardVpn.parseConfig(""))
        assertNull(WireGuardVpn.parseConfig("   "))
    }
}
