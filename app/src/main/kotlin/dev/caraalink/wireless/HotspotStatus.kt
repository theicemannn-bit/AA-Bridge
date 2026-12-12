package dev.caraalink.wireless

/**
 * How far the hotspot search got. Shown on the waiting screen, because the two failures need
 * different actions from the driver: NOT_FOUND means the car never answered on our network,
 * GREETED means it did and is being asked to dial in (so the phone side is doing its job).
 */
enum class HotspotStatus {
    /** Nothing attempted yet. */
    IDLE,

    /** Looking for the car on the network we hand out (mDNS, then a /24 sweep). */
    SEARCHING,

    /** Found the car and sent CarbitLink's "connect back to me"; waiting for it to dial in. */
    GREETED,

    /** Nothing answered on our network: the car is on the hotspot but not reachable. */
    NOT_FOUND,
}
