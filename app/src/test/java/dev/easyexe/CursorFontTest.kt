package dev.easyexe

import dev.easyexe.service.runtime.SoftX11
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CursorFontTest {
    private val screen = SoftX11(ByteArray(16))
    private val font = 0x100001
    private val cursor = font + 1
    private fun packet(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
    private fun request(op: Int, id: Int, size: Int = 8) =
        packet(size).put(op.toByte()).put(0).putShort((size / 4).toShort()).putInt(id)
    private fun open(name: String, id: Int = font) = request(45, id, 12 + (name.length + 3) / 4 * 4)
        .putShort(name.length.toShort()).putShort(0).put(name.toByteArray())
    private fun create(glyph: Int = 152) = request(94, cursor, 32)
        .putInt(font).putInt(font).putShort(glyph.toShort()).putShort(153)
    private fun run(vararg requests: ByteBuffer): ByteBuffer {
        val data = ByteArrayOutputStream()
        data.write(packet(48).put(108).put(0).putShort(11).putShort(0).putShort(18)
            .putShort(16).putShort(0).put("MIT-MAGIC-COOKIE-1".toByteArray()).array())
        requests.forEach { data.write(it.array()) }
        val out = ByteArrayOutputStream()
        screen.serve(ByteArrayInputStream(data.toByteArray()), out, 321)
        return ByteBuffer.wrap(out.toByteArray(), 136, out.size() - 136).slice().order(ByteOrder.LITTLE_ENDIAN)
    }

    @Test fun xlibCursorSurvivesCloseFontWithoutUnsolicitedReplies() {
        val response = run(open("CuRsOr"), create(), request(46, font),
            open("c?r*"), request(47, font), request(95, cursor), request(46, font),
            packet(4).put(43).put(0).putShort(1))
        val size = 60 + 154 * 12
        assertEquals(size + 32, response.remaining())
        assertEquals(5, response.getShort(2).toInt())
        assertEquals((size - 32) / 4, response.getInt(4))
        assertEquals(153, response.getShort(42).toInt())
        assertEquals(16, response.getShort(52).toInt())
        assertEquals(17, response.getShort(54).toInt())
        assertEquals(154, response.getInt(56))
        assertEquals(8, response.getShort(size + 2).toInt())
        assertEquals(0, screen.errors.get())
        assertEquals(2, screen.fontOpens)
        assertEquals(152, screen.lastGlyph)
        assertEquals(321, screen.lastFontPid)
    }

    @Test fun rejectsBadNamesLengthsCollisionsExpiredIdsAndUndefinedGlyphs() {
        val result = run(open("absent"), request(45, font), open("cursor", 123),
            open("cursor"), open("cursor"), create(154), create(), open("cursor", cursor),
            request(46, font), request(46, font), request(47, font), request(95, cursor), create())
        fun error(seq: Int, opcode: Int, code: Int, resource: Int = 0) {
            val i = result.position()
            assertEquals(0, result.get(i).toInt())
            assertEquals(code, result.get(i + 1).toInt())
            assertEquals(seq, result.getShort(i + 2).toInt())
            assertEquals(resource, result.getInt(i + 4))
            assertEquals(opcode, result.get(i + 10).toInt())
            result.position(i + 32)
        }
        error(1, 45, 15)
        error(2, 45, 16)
        error(3, 45, 14, 123)
        error(5, 45, 14, font)
        error(6, 94, 2, 154)
        error(8, 45, 14, cursor)
        error(10, 46, 7, font)
        error(11, 47, 7, font)
        error(13, 94, 7, font)
        assertFalse(result.hasRemaining())
        // Connection teardown also invalidates FIDs that were never explicitly closed.
        run(open("cursor", 0x200001))
        assertEquals(7, run(request(47, 0x200001)).get(1).toInt())
    }

    @Test fun advertisesOnlyMatchingNamesAndTerminatesInfoList() {
        fun list(op: Int, pattern: String) = request(op, 1 or (pattern.length shl 16), 12).put(pattern.toByteArray())
        val result = run(list(49, "fix*"), list(49, "C*"), list(50, "*"))
        assertEquals(0, result.getShort(8).toInt())
        assertEquals(1, result.getShort(40).toInt())
        assertEquals(6, result.get(64).toInt())
        assertEquals("cursor", String(result.array(), result.arrayOffset() + 65, 6))
        assertEquals(6, result.get(73).toInt())
        assertEquals(0, result.get(72 + 68 + 1).toInt())
        assertEquals(72 + 68 + 60, result.remaining())
    }
}
