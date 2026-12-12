package dev.caraalink.link

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SocketTransportTest {

    private fun ip(text: String): InetAddress = InetAddress.getByName(text)

    @Test
    fun wifiDirectIsAlwaysAccepted() {
        // Only the paired car can reach the phone's p2p interface, so it needs no opt-in.
        assertTrue(SocketTransport.acceptsPeerOn("p2p-wlan0-0", ip("192.168.49.1"), allowLan = false))
        assertTrue(SocketTransport.acceptsPeerOn("p2p0", null, allowLan = false))
    }

    @Test
    fun aHotspotPeerIsAcceptedOnlyWhenAllowedAndOnALocalAddress() {
        assertTrue(SocketTransport.acceptsPeerOn("wlan0", ip("192.168.43.100"), allowLan = true))
        assertTrue(SocketTransport.acceptsPeerOn("ap0", ip("10.0.0.7"), allowLan = true))
        assertTrue(SocketTransport.acceptsPeerOn("swlan0", ip("172.20.10.2"), allowLan = true))
        // The hotspot switch is off: a hotspot is a shared network, so it stays refused.
        assertFalse(SocketTransport.acceptsPeerOn("wlan0", ip("192.168.43.100"), allowLan = false))
    }

    @Test
    fun aPublicOrLoopbackPeerIsNeverAcceptedEvenWithAllowLan() {
        assertFalse(SocketTransport.acceptsPeerOn("wlan0", ip("8.8.8.8"), allowLan = true))
        assertFalse(SocketTransport.acceptsPeerOn("rmnet0", ip("100.64.1.1"), allowLan = true))
        assertFalse(SocketTransport.acceptsPeerOn("lo", ip("127.0.0.1"), allowLan = true))
        assertFalse(SocketTransport.acceptsPeerOn(null, ip("192.168.1.5"), allowLan = true))
        assertFalse(SocketTransport.acceptsPeerOn("wlan0", null, allowLan = true))
    }

    @Test
    fun privateAddressesCoverRfc1918AndLinkLocal() {
        assertTrue(SocketTransport.isPrivateAddress(ip("10.1.2.3")))
        assertTrue(SocketTransport.isPrivateAddress(ip("172.16.0.1")))
        assertTrue(SocketTransport.isPrivateAddress(ip("172.31.255.254")))
        assertTrue(SocketTransport.isPrivateAddress(ip("192.168.0.1")))
        assertTrue(SocketTransport.isPrivateAddress(ip("169.254.3.3")))
        assertFalse(SocketTransport.isPrivateAddress(ip("172.15.0.1")))
        assertFalse(SocketTransport.isPrivateAddress(ip("172.32.0.1")))
        assertFalse(SocketTransport.isPrivateAddress(ip("192.169.0.1")))
    }
}
