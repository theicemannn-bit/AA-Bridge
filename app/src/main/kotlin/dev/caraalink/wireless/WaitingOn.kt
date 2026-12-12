package dev.caraalink.wireless

/**
 * Which way the session is waiting for the car, so the waiting screen can give the right
 * instructions. The mechanics are identical -- ports open, discovery runs, the car dials in -- but
 * "join my hotspot" and "we are already on the same network" are different jobs for the driver,
 * and telling them the wrong one wastes a drive.
 */
enum class WaitingOn {
    /** No waiting session. */
    NONE,

    /** The phone is the access point; the car has to join it. */
    HOTSPOT,

    /** Both are on one network already: a router, or the car's own hotspot the phone joined. */
    SHARED_NETWORK,
}
