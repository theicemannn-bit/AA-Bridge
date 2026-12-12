package dev.caraalink.wireless

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * CarbitLink's ECP_PXC_MDNS_RESPOND: tells the car to connect back to the phone.
 *
 * [PORT] is only the documented default. The car advertises its real port in its
 * `_EasyConn._tcp` record, and a logged drive showed `10931` -- so callers must prefer the port
 * mDNS resolved over this constant. Sending the hello to the wrong port looks exactly like a car
 * that refuses to connect, which is a long afternoon wasted.
 */
object CarHello {
    const val PORT = 10930
    const val REQUEST = 0x70000010
    const val ANSWER = 0x70000011
    const val CARBITLINK_PACKAGE = "net.easyconn.carman.wws"

    fun packet(packageName: String): ByteArray {
        // Package names are [A-Za-z0-9._] only, so no JSON escaping is needed.
        val body = """{"phoneType":"Android","packageName":"$packageName"}""".toByteArray()
        val total = 16 + body.size
        return ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(REQUEST).putInt(total).putInt(REQUEST xor total).putInt(0).put(body).array()
    }

    /** The command of a reply, or null when fewer than the 16 header bytes arrived. */
    fun answerCommand(reply: ByteArray, length: Int): Int? =
        if (length < 16) null else ByteBuffer.wrap(reply, 0, 16).order(ByteOrder.LITTLE_ENDIAN).getInt(0)

    /** Returned by [probe] when the car accepted the connection but never answered. */
    const val NO_REPLY = -1

    /**
     * Sends the hello once and reports what came back.
     *
     * Returns the reply's command, [NO_REPLY] when the car accepted the connection but answered
     * nothing, or null when it could not be reached at all. [send] only needs a boolean, but a
     * drive log needs to tell "wrong port" (null) from "port right, car ignored us" ([NO_REPLY])
     * from "car answered something else" (some other command).
     */
    fun probe(host: String, local: InetAddress?, packageName: String, port: Int = PORT): Int? {
        val packet = packet(packageName)
        val s = Socket()
        try {
            if (local != null) s.bind(InetSocketAddress(local, 0))
            s.connect(InetSocketAddress(host, port), 3000)
        } catch (e: IOException) {
            runCatching { s.close() }
            return null
        }
        return try {
            s.use {
                it.soTimeout = 5000
                it.getOutputStream().write(packet)
                val reply = ByteArray(4096)
                answerCommand(reply, it.getInputStream().read(reply)) ?: NO_REPLY
            }
        } catch (e: IOException) {
            NO_REPLY
        }
    }

    /**
     * True when the car answered with [ANSWER]. Retries only a failed connect, 10 times 1 s apart, so a
     * silent car fails fast. [cancelled] lets a session that stopped mid-retry give up immediately
     * instead of holding the caller's thread for the rest of the ten seconds.
     */
    fun send(
        host: String,
        local: InetAddress?,
        packageName: String,
        port: Int = PORT,
        cancelled: () -> Boolean = { false },
    ): Boolean {
        repeat(10) {
            if (cancelled()) return false
            val command = probe(host, local, packageName, port)
            if (command == null) {
                // Nothing listening yet: the car may still be bringing its page up.
                Thread.sleep(1000)
                return@repeat
            }
            return command == ANSWER
        }
        return false
    }
}
