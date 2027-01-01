package dev.easyexe.service.runtime

import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Diagnostic only. A separate X11 connection owns the window until close. */
internal object X11Probe {
    private fun packet(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
    private fun ByteBuffer.u16(offset: Int) = getShort(offset).toInt() and 65535

    private fun DataInputStream.readPacket(size: Int, socket: Socket, deadline: Long): ByteBuffer {
        val bytes = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val left = (deadline - System.nanoTime()) / 1_000_000
            check(left > 0) { "Tempo do X11 esgotado." }
            socket.soTimeout = left.toInt()
            val count = read(bytes, offset, size - offset)
            check(count > 0) { "Conexão X11 encerrada. Confira a chave e o servidor." }
            offset += count
        }
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }

    fun cookie(key: String): ByteArray {
        require(key.matches(Regex("[0-9a-fA-F]{32}"))) { "Chave X11 inválida." }
        return ByteArray(16) { key.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }

    fun run(key: String): String = checkNotNull(inspect(key, create = true))

    // Query only WM_CLASS and map state. Never read titles, pixels or document contents.
    fun findEditor(key: String): Boolean = inspect(key, create = false) != null

    private fun inspect(key: String, create: Boolean): String? {
        val cookie = cookie(key)
        return Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", 6131), 1500)
            val end = System.nanoTime() + 4_000_000_000L
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            val setup = packet(48).put(108).put(0).putShort(11).putShort(0)
                .putShort(18).putShort(16).putShort(0)
                .put("MIT-MAGIC-COOKIE-1".toByteArray()).putShort(0).put(cookie)
            output.write(setup.array())
            val header = input.readPacket(8, socket, end)
            check(header.get(0).toInt() == 1 && header.u16(2) == 11) { "Servidor recusou X11." }
            val size = header.u16(6) * 4
            check(size in 72..262140) { "Tamanho X11 inválido." }
            val info = input.readPacket(size, socket, end)
            val screen = 32 + ((info.u16(16) + 3) and -4) + (info.get(21).toInt() and 255) * 8
            check(info.get(20).toInt() != 0 && screen + 40 <= size) { "Tela X11 ausente." }
            val root = info.getInt(screen)
            if (!create) {
                output.write(packet(8).put(15).put(0).putShort(2).putInt(root).array()) // QueryTree
                val tree = input.readPacket(32, socket, end)
                val count = tree.u16(16)
                check(tree.get(0).toInt() == 1 && count == tree.getInt(4) && count <= 4096)
                val ids = input.readPacket(count * 4, socket, end)
                for (i in count - 1 downTo maxOf(0, count - 64)) {
                    val id = ids.getInt(i * 4)
                    // GetProperty: WM_CLASS (67), STRING (31), at most 256 bytes.
                    output.write(packet(24).put(20).put(0).putShort(6).putInt(id)
                        .putInt(67).putInt(31).putInt(0).putInt(64).array())
                    val prop = input.readPacket(32, socket, end)
                    if (prop.get(0).toInt() == 0) continue // window destroyed
                    val units = prop.getInt(4)
                    check(units in 0..64)
                    val bytes = input.readPacket(units * 4, socket, end).array()
                    if (prop.getInt(8) != 31 || bytes.toString(Charsets.US_ASCII)
                            .substringBefore('\u0000').lowercase() != "notepad2.exe") continue
                    output.write(packet(8).put(3).put(0).putShort(2).putInt(id).array())
                    val attrs = input.readPacket(32, socket, end)
                    if (attrs.get(0).toInt() == 0) continue
                    check(attrs.getInt(4) == 3)
                    input.readPacket(12, socket, end)
                    if (attrs.get(26).toInt() != 2) continue
                    output.write(packet(8).put(14).put(0).putShort(2).putInt(id).array())
                    val geometry = input.readPacket(32, socket, end)
                    if (geometry.get(0).toInt() == 1 && geometry.u16(16) >= 100 && geometry.u16(18) >= 60) {
                        return@use "Notepad2"
                    }
                }
                return@use null
            }
            val width = info.u16(screen + 20)
            val height = info.u16(screen + 22)
            val window = info.getInt(4) or (info.getInt(8) and 1)
            check(width >= 240 && height >= 100 && window != 0) { "Tela ou recurso X11 incompatível." }

            // CreateWindow (CopyFromParent, background pixel + override redirect),
            // MapWindow, GetWindowAttributes. No event subscription or input capture.
            val requests = packet(56).put(1).put(0).putShort(10).putInt(window).putInt(root)
                .putShort(((width - 240) / 2).toShort()).putShort(((height - 100) / 2).toShort())
                .putShort(240).putShort(100).putShort(0).putShort(1).putInt(0)
                .putInt(0x202).putInt(0x7954d9).putInt(1)
                .put(8).put(0).putShort(2).putInt(window)
                .put(3).put(0).putShort(2).putInt(window)
            output.write(requests.array())
            val reply = input.readPacket(32, socket, end)
            check(reply.get(0).toInt() == 1 && reply.u16(2) == 3 && reply.getInt(4) == 3) {
                "Resposta X11 inválida ou erro ao mapear janela."
            }
            input.readPacket(12, socket, end)
            check(reply.get(26).toInt() == 2) { "Janela X11 não visível." }
            Thread.sleep(1500)
            "Janela X11 mapeada · ${width}×$height · teste sem Wine"
        }
    }
}
