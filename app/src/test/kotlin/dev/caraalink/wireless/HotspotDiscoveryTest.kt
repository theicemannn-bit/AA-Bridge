package dev.caraalink.wireless

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hotspot path cannot be fully tested without a car, but its bounded, pure parts can: which
 * hosts get swept, and which port the hello is sent to.
 */
class HotspotDiscoveryTest {

    private fun v4(text: String) = InetAddress.getByName(text) as Inet4Address

    @Test
    fun sweepsOnlyItsOwnSlash24AndNeverItself() {
        val hosts = HotspotDiscovery.hostsToScan(v4("192.168.43.1"))

        assertEquals(253, hosts.size)
        assertFalse("the phone's own address is not a candidate", "192.168.43.1" in hosts)
        assertTrue("192.168.43.2" in hosts)
        assertTrue("192.168.43.254" in hosts)
        assertFalse("192.168.44.2" in hosts)
        assertFalse("192.168.43.0" in hosts)
        assertFalse("192.168.43.255" in hosts)
    }

    @Test
    fun aDifferentLastOctetStillSweepsTheSameSlash24() {
        // Some OEM hotspots hand the phone a host address that is not .1 (e.g. Huawei .3).
        val hosts = HotspotDiscovery.hostsToScan(v4("172.20.10.3"))

        assertEquals(253, hosts.size)
        assertFalse("172.20.10.3" in hosts)
        assertTrue("172.20.10.1" in hosts)
        assertTrue("172.20.10.254" in hosts)
    }

    @Test
    fun nothingListeningMeansNoHostAnswered() {
        // Port 1 on a guaranteed-dead local address: the sweep must report absence, not throw.
        assertFalse(HotspotDiscovery.isOpen("127.0.0.1", 1, timeoutMs = 100))
        assertNull(HotspotDiscovery.hotspotAddress(emptyList()))
    }

    @Test
    fun anEmptyNetworkListIsReportedInsteadOfHanging() {
        var logged = ""
        val target = HotspotDiscovery.findAndGreet(
            log = { logged = it },
            mdnsLookup = { throw AssertionError("must not look up mDNS without an interface") },
            networks = emptyList(),
        )

        assertNull(target)
        // Matching on log prose is brittle; these two tokens are what the diagnostic has to name.
        assertTrue("log should name the missing interface: $logged", logged.contains("IPv4"))
        assertTrue("log should blame the hotspot: $logged", logged.contains("hotspot"))
    }

    @Test
    fun aCarFoundByMdnsIsGreetedWithoutSweeping() {
        val lines = mutableListOf<String>()
        val target = HotspotDiscovery.findAndGreet(
            log = { lines += it },
            // The sweep would take 20s; reaching it here means mDNS was ignored.
            mdnsLookup = { HotspotDiscovery.CarEndpoint("192.168.43.99", 10930) },
            networks = listOf(HotspotDiscovery.LocalNetwork("wlan1", v4("192.168.43.1"))),
            cancelled = { false },
        )

        assertEquals("192.168.43.99", target?.host)
        assertTrue("mDNS hit is logged", lines.any { it.contains("mDNS found the car") })
    }

    @Test
    fun theHelloGoesToThePortTheCarAdvertised() {
        // A logged CarbitLink head unit advertised 10931, not CarHello.PORT (10930). Sending to the
        // default there looked exactly like a car refusing to connect.
        val lines = mutableListOf<String>()
        val target = HotspotDiscovery.findAndGreet(
            log = { lines += it },
            mdnsLookup = { HotspotDiscovery.CarEndpoint("10.240.124.149", 10931) },
            networks = listOf(HotspotDiscovery.LocalNetwork("ap0", v4("10.240.124.138"))),
            cancelled = { false },
        )

        assertEquals(10931, target?.port)
        assertTrue(
            "the hello must name the advertised port: $lines",
            lines.any { it.contains("hello to 10.240.124.149:10931") },
        )
    }

    @Test
    fun stoppingCancelsDiscoveryImmediately() {
        val target = HotspotDiscovery.findAndGreet(
            log = { },
            mdnsLookup = { throw AssertionError("must not look up mDNS after the session stopped") },
            networks = listOf(HotspotDiscovery.LocalNetwork("wlan1", v4("192.168.43.1"))),
            cancelled = { true },
        )

        assertNull(target)
    }

    @Test
    fun theSweepProbesTheAdvertisedPortFirst() {
        // 10931 before the documented 10930: the real head unit answered on the former.
        assertEquals(10931, HotspotDiscovery.HELLO_PORTS.first())
        assertTrue(HotspotDiscovery.HELLO_PORTS.contains(CarHello.PORT))
    }

    @Test
    fun theHotspotIsChosenOverTheHomeWifiThePhoneSitsOn() {
        val networks = listOf(
            HotspotDiscovery.LocalNetwork("wlan0", v4("192.168.1.6")),
            HotspotDiscovery.LocalNetwork("ap0", v4("10.240.124.138")),
        )

        val sweepable = HotspotDiscovery.sweepableNetworks(networks, stationIface = "wlan0")

        // Sweeping 192.168.1.0/24 is someone else's network, so the hotspot goes first.
        assertEquals("ap0", sweepable.first().iface)
        // ...but the station stays as a fallback rather than being dropped.
        assertEquals(listOf("ap0", "wlan0"), sweepable.map { it.iface })
        assertTrue(HotspotDiscovery.looksLikeAccessPoint("ap0"))
        assertTrue(HotspotDiscovery.looksLikeAccessPoint("swlan0"))
        assertTrue(HotspotDiscovery.looksLikeAccessPoint("softap0"))
        assertTrue(HotspotDiscovery.looksLikeAccessPoint("wlan1"))
        assertFalse(HotspotDiscovery.looksLikeAccessPoint("wlan0"))
    }

    @Test
    fun aSharedNetworkWithNoHotspotIsStillSwept() {
        // The case "phone joined the car's own Wi-Fi": no ap0 exists at all. Returning an empty
        // list here is exactly the bug that made a shared network look unsupported.
        val networks = listOf(HotspotDiscovery.LocalNetwork("wlan0", v4("192.168.1.6")))

        val sweepable = HotspotDiscovery.sweepableNetworks(networks, stationIface = "wlan0")

        assertEquals(listOf("wlan0"), sweepable.map { it.iface })
    }

    @Test
    fun aSecondStationIsNotMistakenForAnAccessPoint() {
        // "apn0" starts with "ap" but is a mobile interface; a loose prefix test would put it first.
        assertFalse(HotspotDiscovery.looksLikeAccessPoint("apn0"))
        assertFalse(HotspotDiscovery.looksLikeAccessPoint("ap0x"))
        assertTrue(HotspotDiscovery.looksLikeAccessPoint("ap10"))
    }

    @Test
    fun hotspotStatusStartsIdleSoTheWaitingScreenShowsNoStaleFailure() {
        assertEquals(HotspotStatus.IDLE, dev.caraalink.connection.ConnectionSnapshot().hotspotStatus)
        assertNull(dev.caraalink.connection.ConnectionSnapshot().hotspotAddress)
    }
}
