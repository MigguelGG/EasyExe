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

    @Test fun rotatesOnlyTwoBoundedSessionsAndKeepsRecentSamples() {
        val journal = EditorJournal(folder.root)
        val history = SessionHistory()
        journal.save("antigo".toByteArray())
        journal.save("anterior".toByteArray(), rotate = true)
        repeat(30) { history.sample("amostra=$it") }
        journal.save("atual".toByteArray(), history.sample("fim"), rotate = true)
        val text = String(EditorJournal(folder.root).read()!!)
        assertTrue("anterior" in text && "fim" in text && "amostra=29" in text)
        assertFalse("antigo" in text || "amostra=10" in text)
        assertTrue(history.sample("ç".repeat(20000)).size <= 12288)
        journal.clear()
        assertNull(journal.read())
    }

    @Test fun distinguishesEditorMessagesAndExitFromExplorerWithoutText() {
        val session = EditorTrace()
        val trace = WineTrace(serverSession = session)
        trace.consume("wineserver: starting (pid=12)")
        trace.consume("0024: init_first_thread( unix_pid=13, unix_tid=13, debug_level=0 )")
        trace.consume("0074: init_first_thread( unix_pid=14, unix_tid=14, debug_level=0 )")
        trace.consume("0074: init_first_thread() = 0 { pid=0070, tid=0074 }")
        trace.consume("0024: get_message() = 0 { win=00010088, msg=00000100, wparam=secret }")
        for (code in listOf("100", "102", "201")) {
            assertFalse(trace.consume("0074: get_message() = 0 { win=00010088, msg=00000$code, wparam=secret }"))
        }
        trace.consume("0074: terminate_process( handle=ffffffff, exit_code=0 )")
        trace.consume("0074: *killed* exit_code=0")
        trace.consume("0070: *process killed*")
        trace.consume("[BOX64] 14|SIGSEGV @0xabc (secret)")
        session.exited(false, ProcessResult("", "", 139, false))
        val output = session.snapshot(14)
        assertTrue(output, "wineserver pid=12 explorer pid=13 exit=139 sinal possível=11" in output)
        assertTrue(output, "Notepad2 pid=14 WM(key/char/click)=1/1/1" in output)
        assertTrue(output, "exitSolicitado=0 exitThread=0 processoEncerrado" in output)
        assertTrue(output, "sinalObservado=SIGSEGV tid=14" in output)
        assertFalse("secret" in output)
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
        val aborted = CountDownLatch(1)
        X11Output(peer) { aborted.countDown() }.use { queue ->
            val data = byteArrayOf(1, 2)
            queue.write(data)
            data[0] = 9
            queue.write(3)
            assertEquals(0, bytes.size())
            gate.countDown()
            assertTrue(done.await(2, TimeUnit.SECONDS))
            assertArrayEquals(byteArrayOf(1, 2, 3), bytes.toByteArray())
            assertEquals(1L, aborted.count)
            assertThrows(java.io.IOException::class.java) { queue.write(ByteArray(1024 * 1024 + 1)) }
            assertTrue(aborted.await(2, TimeUnit.SECONDS))
        }
    }

    @Test fun preservesLastFaultContextAcrossRestartWithoutPathsOrStackWords() {
        val session = EditorTrace()
        val server = WineTrace(serverSession = session)
        val client = WineTrace(clientSession = session)
        server.consume("0074: init_first_thread( unix_pid=14, unix_tid=14, debug_level=0 )")
        repeat(2) {
            client.consume("EmulatedBT: box64(/private/secret/wine-kernelbase+36361) [0x27f546361]")
            client.consume("[BOX64] 14|SIGSEGV @0x1234 (/private/test) (x64pc=0x27f546361/secret) (code=1/prot=0)")
            client.consume("RSP-0x20:0x12345678")
            client.consume("RAX:0x3456 RCX:0x0")
            client.consume("[BOX64] Signal 11: si_addr=0x0, TRAPNO=14, ERR=4, RIP=0x27f546361")
            client.consume("Context has been changed in Sigactionhanlder, doing siglongjmp to resume emu")
        }
        client.consume("X Error of failed request: BadRequest")
        client.consume("  Major opcode of failed request:  45 (X_OpenFont)")
        client.consume("  Serial number of failed request:  990")
        server.consume("0074: *killed* exit_code=1")
        val ring = SessionHistory()
        repeat(40) { ring.sample("req=$it") }
        EditorJournal(folder.root).save("relatório".toByteArray(), ring.sample(session.snapshot(14), session.details()))
        val saved = String(EditorJournal(folder.root).read()!!)
        for (value in listOf("pid=14", "tid=14", "x64pc=0x27f546361", "si_addr=0x0", "RCX=0x0",
            "mesmoPC=2", "retomadaObservada=true", "x64:wine-kernelbase+36361", "op=45 seq=990", "exitThread=1"))
            assertTrue(saved, value in saved)
        assertFalse("private" in saved || "secret" in saved || "12345678" in saved)
        assertFalse("exitSolicitado" in saved)
    }
}
