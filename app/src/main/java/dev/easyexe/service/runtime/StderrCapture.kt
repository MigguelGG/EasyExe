package dev.easyexe.service.runtime

import java.io.ByteArrayOutputStream

/** Keep the first and last 4 KiB without ever buffering an unbounded line. */
internal class StderrCapture(private val trace: WineTrace?) {
    private val head = ByteArrayOutputStream()
    private val tail = ByteArray(4096)
    private var cursor = 0
    private var total = 0L
    private val line = ByteArrayOutputStream()
    private var oversized = false

    fun write(bytes: ByteArray, count: Int) {
        if (trace == null) {
            retain(bytes, count)
            return
        }
        for (i in 0 until count) {
            line.write(bytes[i].toInt())
            val end = bytes[i] == 10.toByte()
            if (end || line.size() == 4096) {
                if (oversized || !end || trace.consume(line.toString("UTF-8").dropLast(1))) {
                    retain(line.toByteArray(), line.size())
                }
                oversized = !end
                line.reset()
            }
        }
    }

    private fun retain(bytes: ByteArray, count: Int) {
        total += count
        val first = minOf(count, tail.size - head.size())
        head.write(bytes, 0, first)
        var offset = first
        while (offset < count) {
            val n = minOf(count - offset, tail.size - cursor)
            bytes.copyInto(tail, cursor, offset, offset + n)
            cursor = (cursor + n) % tail.size
            offset += n
        }
    }

    fun finish(): String {
        if (line.size() > 0) {
            if (!oversized) trace?.consume(line.toString("UTF-8"))
            retain(line.toByteArray(), line.size())
            line.reset()
        }
        val result = ByteArrayOutputStream()
        head.writeTo(result)
        val truncated = total > tail.size * 2
        if (truncated) result.write("\n[trecho intermediário omitido]\n".toByteArray())
        if (total >= tail.size * 2) result.write(tail, cursor, tail.size - cursor)
        result.write(tail, 0, cursor)
        return result.toString("UTF-8") + if (truncated) " [truncado]" else ""
    }
}
