package dev.easyexe

import dev.easyexe.service.runtime.*
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SessionTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun recoversBoundedReportAfterProcessRestartAndClearsIt() {
        val data = "X11 · sessão em andamento".toByteArray()
        EditorJournal(folder.root).save(data)
        folder.root.resolve("last-editor.tmp").writeText("interrompido")
        val next = EditorJournal(folder.root)
        assertArrayEquals(data, Diagnostics().bundle(null, next.read()))
        assertThrows(IllegalArgumentException::class.java) { next.save(ByteArray(4097)) }
        assertArrayEquals(data, next.read())
        next.clear()
        assertNull(next.read())
    }

    @Test fun activeServerLockIsDetectedWithoutDeletingAnything() {
        val temp = folder.newFolder("wt")
        val lock = temp.resolve("wine-abc123/server-123/lock")
        lock.parentFile!!.mkdirs()
        val storage = RuntimeStorage(folder.newFolder("components"), folder.newFolder("cache"))
        java.io.RandomAccessFile(lock, "rw").use { handle ->
            handle.channel.lock(0, 1, false).use { assertTrue(storage.serverLocked(temp)) }
        }
        assertFalse(storage.serverLocked(temp))
        assertTrue(lock.isFile)
    }

    @Test fun slowSocketCannotBlockTheSenderOrChangeQueuedEventBytes() {
        val gate = CountDownLatch(1)
        val done = CountDownLatch(1)
        val bytes = java.io.ByteArrayOutputStream()
        val peer = object : OutputStream() {
            override fun write(value: Int) {
                gate.await(2, TimeUnit.SECONDS)
                bytes.write(value)
                if (bytes.size() == 3) done.countDown()
            }
            override fun flush() = error("Unbuffered socket must not wait for reader")
        }
        X11Output(peer) { fail() }.use { queue ->
            val data = byteArrayOf(1, 2)
            queue.write(data)
            data[0] = 9
            queue.write(3)
            assertEquals(0, bytes.size())
            gate.countDown()
            assertTrue(done.await(2, TimeUnit.SECONDS))
            assertArrayEquals(byteArrayOf(1, 2, 3), bytes.toByteArray())
            assertThrows(java.io.IOException::class.java) { queue.write(ByteArray(1024 * 1024 + 1)) }
        }
    }
}
