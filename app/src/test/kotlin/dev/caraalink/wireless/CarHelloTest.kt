package dev.caraalink.wireless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.nio.ByteBuffer
import kotlin.concurrent.thread
import java.nio.ByteOrder

class CarHelloTest {
    @Test
    fun packetMatchesCarbitLinkHeader() {
        val body = """{"phoneType":"Android","packageName":"io.github.alimorgaan.aabridge"}"""
        val p = CarHello.packet("io.github.alimorgaan.aabridge")
        val bb = ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x70000010, bb.getInt(0))
        assertEquals(16 + body.length, bb.getInt(4))
        assertEquals(0x70000010 xor (16 + body.length), bb.getInt(8))
        assertEquals(0, bb.getInt(12))
        assertEquals(body, String(p, 16, p.size - 16))
    }

    @Test
    fun answerCommandReadsTheHeader() {
        val reply = byteArrayOf(0x11, 0, 0, 0x70, 0x10, 0, 0, 0, 0x01, 0, 0, 0x70, 0, 0, 0, 0)
        assertEquals(0x70000011, CarHello.answerCommand(reply, 16))
        assertNull(CarHello.answerCommand(reply, 15))
    }

    @Test
    fun silentCarFailsFastSoTheFallbackCanRun() {
        val server = ServerSocket(0)
        thread(isDaemon = true) { runCatching { server.accept() } }
        val start = System.currentTimeMillis()
        assertFalse(CarHello.send("127.0.0.1", null, "io.github.alimorgaan.aabridge", server.localPort))
        assertTrue("took ${System.currentTimeMillis() - start} ms", System.currentTimeMillis() - start < 8_000)
        server.close()
    }

    @Test
    fun probeSeparatesWrongPortFromASilentCar() {
        // Nothing listening: the port is wrong, or the car has no page up yet.
        val closed = ServerSocket(0).also { it.close() }.localPort
        assertNull(CarHello.probe("127.0.0.1", null, "io.github.alimorgaan.aabridge", closed))

        // Something listening that accepts and says nothing: the port is right, the car ignored us.
        val silent = ServerSocket(0)
        thread(isDaemon = true) { runCatching { silent.accept() } }
        assertEquals(
            CarHello.NO_REPLY,
            CarHello.probe("127.0.0.1", null, "io.github.alimorgaan.aabridge", silent.localPort),
        )
        silent.close()
    }
}
