package dev.easyexe

import dev.easyexe.service.runtime.WindowsSubsystem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

class WindowsProgramTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun identifiesSubsystemAndRejectsNonAmd64DllsAndInvalidOffsets() {
        val file = folder.newFile()
        val pe = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        pe.putShort(0, 0x5a4d).putInt(60, 64).putInt(64, 0x4550)
        pe.putShort(68, 0x8664.toShort()).putShort(70, 2).putShort(84, 240)
        pe.putShort(86, 2).putShort(88, 0x20b).putShort(156, 3)
        fun read(): WindowsSubsystem {
            file.writeBytes(pe.array())
            return WindowsSubsystem.inspect(file)
        }
        assertEquals(WindowsSubsystem.CONSOLE, read())
        pe.putShort(156, 2)
        assertEquals(WindowsSubsystem.WINDOW, read())
        pe.putShort(86, 0x2002)
        assertThrows(IllegalArgumentException::class.java) { read() }
        pe.putShort(86, 2).putShort(68, 0x14c)
        assertThrows(IllegalArgumentException::class.java) { read() }
        pe.putShort(68, 0x8664.toShort()).putInt(60, Int.MAX_VALUE)
        assertThrows(IllegalArgumentException::class.java) { read() }
        pe.putInt(60, 64)
        read()
        val link = Files.createSymbolicLink(folder.root.resolve("link").toPath(), file.toPath())
        assertThrows(IllegalArgumentException::class.java) { WindowsSubsystem.inspect(link.toFile()) }
    }
}
