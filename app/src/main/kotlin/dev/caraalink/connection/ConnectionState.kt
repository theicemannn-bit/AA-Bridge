package dev.caraalink.connection

import dev.caraalink.wireless.HotspotStatus
import dev.caraalink.wireless.NearbyDevice
import dev.caraalink.wireless.RememberedCar
import dev.caraalink.wireless.WaitingOn

/**
 * Lifecycle state of the USB link to the head unit. Shared between the
 * foreground service, the connection-diagnostics screen, and the USB
 * sniffer — all three read/update this instead of keeping their own copy.
 */
enum class ConnectionPhase {
    DISCONNECTED,
    ATTACHED,
    SNIFFING,
    STREAMING,
    RECONNECTING,
    ERROR,
}

enum class CarLink { NONE, CABLE, WIRELESS, HOTSPOT }

/** Wireless progress for Home; IDLE once connected or when nothing is happening. */
enum class WirelessPhase { IDLE, SEARCHING, CONNECTING, NOT_FOUND, FAILED, RECONNECTING, WIFI_OFF, WAITING_HOTSPOT }

data class ConnectionSnapshot(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val accessoryManufacturer: String? = null,
    val accessoryModel: String? = null,
    val bytesRead: Long = 0,
    val bytesWritten: Long = 0,
    val lastError: String? = null,
    val reconnectAttempts: Int = 0,
    val carName: String? = null,
    val link: CarLink = CarLink.NONE,
    val wireless: WirelessPhase = WirelessPhase.IDLE,
    /** A device with the remembered car's name but another address, offered as a one-tap choice. */
    val suggestion: NearbyDevice? = null,
    /** The car the wireless search is for; kept after NOT_FOUND or FAILED so Try again retries it. */
    val target: RememberedCar? = null,
    /**
     * Our own address on the hotspot, e.g. `192.168.43.1`. Shown while waiting, because a head
     * unit that has to be pointed at an address by hand needs to know which one.
     */
    val hotspotAddress: String? = null,
    /** How far the hotspot search got; the waiting screen words the failure differently per value. */
    val hotspotStatus: HotspotStatus = HotspotStatus.IDLE,
    /** The address that answered on our hotspot, once one has. */
    val hotspotPeer: String? = null,
    /** Hotspot vs shared network, so the waiting screen words its instructions correctly. */
    val waitingOn: WaitingOn = WaitingOn.NONE,
)

/**
 * Process-wide holder for [ConnectionSnapshot]. No persistence, no
 * cross-process IPC — just a shared in-memory spot so the service and the UI
 * agree on current state without wiring a bound-service interface for what's
 * still an early scaffold.
 */
object ConnectionStateHolder {
    @Volatile
    var snapshot: ConnectionSnapshot = ConnectionSnapshot()
        private set

    private val listeners = mutableListOf<(ConnectionSnapshot) -> Unit>()

    @Synchronized
    fun update(transform: (ConnectionSnapshot) -> ConnectionSnapshot) {
        snapshot = transform(snapshot)
        listeners.toList().forEach { it(snapshot) }
    }

    @Synchronized
    fun addListener(listener: (ConnectionSnapshot) -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun removeListener(listener: (ConnectionSnapshot) -> Unit) {
        listeners.remove(listener)
    }
}
