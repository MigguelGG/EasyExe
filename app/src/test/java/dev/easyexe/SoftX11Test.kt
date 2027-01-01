package dev.easyexe

import dev.easyexe.service.runtime.SoftX11
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

class SoftX11Test {
    private val secret = ByteArray(16) { (it + 1).toByte() }
    private fun packet(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
    private fun auth() = packet(48).put(108).put(0).putShort(11).putShort(0).putShort(18)
        .putShort(16).putShort(0).put("MIT-MAGIC-COOKIE-1".toByteArray()).putShort(0).put(secret).array()

    @Test fun rejectsForeignSessionBeforeSetup() {
        val display = SoftX11(secret)
        val out = ByteArrayOutputStream()
        display.serve(ByteArrayInputStream(auth().apply { this[47] = 0 }), out)
        assertEquals(0, out.size())
        assertEquals(0, display.accepted.get())
    }

    @Test fun mapsTrueColorAndDisplaysOnlySubmittedPixels() {
        val display = SoftX11(secret)
        val input = PipedInputStream()
        val writer = PipedOutputStream(input)
        val replies = PipedInputStream()
        val reader = java.io.DataInputStream(replies)
        val output = PipedOutputStream(replies)
        val worker = thread(isDaemon = true) { display.serve(input, output, 987) }
        writer.use {
            writer.write(auth())
            val setup = packet(136)
            reader.readFully(setup.array())
            assertEquals(1, setup.get(0).toInt())
            val id = setup.getInt(12) or 1
            writer.write(packet(32).put(1).put(24).putShort(8).putInt(id).putInt(1)
                .putShort(3).putShort(4).putShort(160).putShort(100).putShort(0).putShort(1)
                .putInt(2).putInt(0).array())
            val wmClass = "notepad2.exe\u0000notepad2.exe\u0000".toByteArray()
            writer.write(packet(52).put(18).put(0).putShort(13).putInt(id).putInt(67).putInt(31)
                .putInt(8).putInt(wmClass.size).put(wmClass).array())
            writer.write(packet(8).put(8).put(0).putShort(2).putInt(id).array())
            writer.write(packet(28).put(72).put(2).putShort(7).putInt(id).putInt(0)
                .putShort(1).putShort(1).putInt(0).put(0).put(24).putShort(0).putInt(0x123456).array())
            // An empty clip on an independent GC must not overwrite the submitted pixel.
            val gc = id + 1
            writer.write(packet(16).put(55).put(0).putShort(4).putInt(gc).putInt(id).putInt(0).array())
            writer.write(packet(12).put(59).put(0).putShort(3).putInt(gc).putInt(0).array())
            writer.write(packet(28).put(72).put(2).putShort(7).putInt(id).putInt(gc)
                .putShort(1).putShort(1).putInt(0).put(0).put(24).putShort(0).putInt(0xabcdef).array())
            // Wine requests a virtual mouse warp immediately after the editor maps.
            writer.write(packet(24).put(41).put(0).putShort(6).putInt(1).putInt(1)
                .putLong(0).putShort(73).putShort(44).array())
            writer.write(packet(8).put(38).put(0).putShort(2).putInt(1).array())
            val reply = ByteArray(32)
            reader.readFully(reply)
            assertEquals(1, reply[0].toInt())
            val pointer = ByteBuffer.wrap(reply).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(73, pointer.getShort(16).toInt())
            assertEquals(44, pointer.getShort(18).toInt())
            val pixels = IntArray(SoftX11.W * SoftX11.H)
            assertTrue(display.frame(pixels))
            assertTrue(display.editorMapped)
            assertTrue(display.editorPixels)
            assertEquals(0xff123456.toInt(), pixels[4 * SoftX11.W + 3])
            assertEquals(2, display.images.get())
            assertEquals(0, display.errors.get())

            // Subscribe only to key and button events. A round trip synchronizes the reader.
            writer.write(packet(16).put(2).put(0).putShort(4).putInt(id).putInt(2048).putInt(15).array())
            writer.write(packet(12).put(42).put(0).putShort(3).putInt(id).putInt(0).array())
            // A later overlay has no input listener. It must not intercept taps or keys.
            val overlay = id + 2
            writer.write(packet(32).put(1).put(24).putShort(8).putInt(overlay).putInt(1)
                .putInt(0).putShort(200).putShort(100).putShort(0).putShort(1)
                .putInt(2).putInt(0).array())
            writer.write(packet(8).put(8).put(0).putShort(2).putInt(overlay).array())
            writer.write(packet(4).put(43).put(0).putShort(1).array())
            reader.readFully(reply)
            assertEquals(987, display.editorPid)
            assertEquals(id, pointer.getInt(8))
            fun event(type: Int, code: Int, modifiers: Int) {
                reader.readFully(reply)
                assertEquals(id, pointer.getInt(12))
                assertEquals(type, reply[0].toInt())
                assertEquals(code, reply[1].toInt() and 255)
                assertEquals(modifiers, pointer.getShort(28).toInt())
            }
            display.input(4, 1, 23, 34)
            display.input(5, 1, 23, 34)
            event(4, 1, 0)
            assertEquals(20, pointer.getShort(24).toInt())
            assertEquals(30, pointer.getShort(26).toInt())
            event(5, 1, 256)
            display.chord(39, 37, 50)
            event(2, 37, 0)
            event(2, 50, 4)
            event(2, 39, 5)
            event(3, 39, 5)
            event(3, 50, 5)
            event(3, 37, 4)
            display.chord(70, 64)
            event(2, 64, 0)
            event(2, 70, 8)
            event(3, 70, 8)
            event(3, 64, 8)
            display.chord(107, 133)
            event(2, 133, 0)
            event(2, 107, 64)
            event(3, 107, 64)
            event(3, 133, 64)
            assertEquals(16, display.queued.get())
            assertEquals(0, display.missing.get())
            writer.write(packet(4).put(44).put(0).putShort(1).array())
            val keys = ByteArray(40)
            reader.readFully(keys)
            assertTrue(keys.drop(8).all { it == 0.toByte() })

            // Motion must target the hit window even when a different window owns focus.
            fun select(window: Int, mask: Int) {
                writer.write(packet(16).put(2).put(0).putShort(4).putInt(window).putInt(2048).putInt(mask).array())
            }
            fun sync() {
                writer.write(packet(4).put(43).put(0).putShort(1).array())
                reader.readFully(reply)
                assertEquals(1, reply[0].toInt())
            }
            select(id, 79)
            select(overlay, 67)
            writer.write(packet(12).put(42).put(0).putShort(3).putInt(overlay).putInt(0).array())
            sync()
            assertEquals(overlay, pointer.getInt(8))
            display.input(4, 1, 23, 34)
            event(6, 0, 0)
            event(4, 1, 0)
            assertEquals(id, display.inputWindow)
            assertEquals(id, display.focus)
            writer.write(packet(8).put(10).put(0).putShort(2).putInt(id).array())
            sync()
            assertEquals(0, display.liveEditor)
            assertEquals(1, display.focus)
            display.releaseTouch()
            writer.write(packet(8).put(8).put(0).putShort(2).putInt(id).array())
            sync()
            assertEquals(id, display.liveEditor)
            display.input(4, 1, 23, 34)
            event(6, 0, 0)
            event(4, 1, 0)
            display.releaseTouch()
            event(5, 1, 256)
        }
        worker.join(2000)
        assertFalse(display.visible())
    }
}
