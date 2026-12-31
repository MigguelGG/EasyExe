package dev.easyexe

import dev.easyexe.service.runtime.DataPack
import dev.easyexe.service.runtime.ProcessRunner
import dev.easyexe.service.runtime.RuntimeStorage
import dev.easyexe.service.runtime.digest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlin.system.measureTimeMillis

class ProcessAndStorageTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun serverFailureStopsTheClientWithoutReportingTimeout() = runBlocking {
        val result = ProcessRunner().run(listOf("/bin/sleep", "10"), folder.root, serverFailed = { true })
        assertTrue(result.stoppedForServer)
        assertFalse(result.timedOut)
        assertNotEquals(0, result.exitCode)
    }

    @Test fun inheritedPipesDoNotDelayExitOrTimeout() {
        // A server can inherit both pipes and remain alive after the launcher exits.
        val cmd = "sleep 3 & printf 'ready'; printf 'notice' >&2; sleep 0.15; "
        for (launcher in listOf("exit 23", "exec sleep 5")) {
            val expires = launcher != "exit 23"
            val elapsed = measureTimeMillis {
                val result = runBlocking {
                    ProcessRunner(if (expires) 500 else 5_000).run(
                        listOf("/bin/sh", "-c", cmd + launcher), folder.root,
                    )
                }
                println("Inherited pipes $launcher -> $result")
                assertEquals(expires, result.timedOut)
                if (!expires) assertEquals(23, result.exitCode)
                assertEquals("ready", result.stdout)
                assertEquals("notice", result.stderr)
            }
            assertTrue("Waited ${elapsed}ms for inherited pipes", elapsed < 2_000)
        }
    }

    @Test fun symbolicLinksCannotSubstituteComponentsOrRedirectCleanup() {
        val shared = folder.newFolder("components")
        val cache = folder.newFolder("cache")
        val userData = folder.newFolder("prefix")
        val storage = RuntimeStorage(shared, cache)
        val bytes = "verified".toByteArray()
        val source = userData.resolve("keep").apply { writeBytes(bytes) }
        val pack = DataPack("foo", "1", bytes.size.toLong(), bytes.inputStream().digest())
        Files.createSymbolicLink(shared.resolve("foo").toPath(), source.toPath())
        assertFalse(storage.contains(pack))
        val installed = storage.installData(pack) { bytes.inputStream() }
        assertFalse(Files.isSymbolicLink(installed.toPath()))
        assertTrue(storage.contains(pack))
        Files.createSymbolicLink(cache.resolve("link").toPath(), userData.toPath())
        storage.clearOptionalData()
        assertArrayEquals(bytes, source.readBytes())
        Files.createSymbolicLink(cache.toPath(), userData.toPath())
        assertThrows(IllegalStateException::class.java) { storage.startSession() }
        storage.clearOptionalData()
        assertFalse(Files.exists(cache.toPath(), NOFOLLOW_LINKS))
        assertArrayEquals(bytes, source.readBytes())
    }
}
