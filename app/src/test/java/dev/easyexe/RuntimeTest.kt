package dev.easyexe

import dev.easyexe.service.runtime.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Properties
import java.util.zip.ZipFile

class RuntimeTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root
    private val arm = Device(listOf("arm64-v8a", "armeabi-v7a"), true)
    private val storage get() = RuntimeStorage(File(root, "components"), File(root, "cache"))

    @Test fun absentIncompatibleAndUntrustedComponentsFailBeforeStart() {
        val elf = File(root, Component.PROBE.filename)
        val metadata = NativeSpec("1", "0".repeat(64))
        val catalog = NativeCatalog(root, arm) { mapOf(Component.PROBE to metadata) }
        val runtime = RuntimeManager(arm, catalog, storage, ProcessRunner { error("Lançamento indevido") })
        val initial = runBlocking { runtime.inspect() }
        assertFalse(initial.probe.verified)
        assertTrue(initial.missingForWindows.contains("Wine"))
        assertEquals(4, initial.missingForWindows.size)
        assertFalse(Device(listOf("x86_64"), true).supportsArm64)
        assertFalse(Device(arm.abis, false).supportsArm64)
        elf.writeText("inválido")
        assertTrue(elf.setExecutable(true))
        assertThrows(IllegalStateException::class.java) { runBlocking { runtime.runProbe() } }
        assertFalse(NativeCatalog(root, arm) { emptyMap() }.inspect().getValue(Component.PROBE).verified)
        val otherVersion = NativeCatalog(root, arm) { mapOf(Component.PROBE to metadata.copy(version = "2")) }
        assertEquals("Versão incompatível.", otherVersion.inspect().getValue(Component.PROBE).issue)
    }

    @Test fun lowStorageRefusesBeforeOpeningOrAllocating() {
        val low = RuntimeStorage(File(root, "components"), File(root, "cache")) { 1024 }
        val pack = DataPack("shared", "1", 10, "0".repeat(64))
        assertThrows(IllegalStateException::class.java) {
            low.installData(pack) { throw AssertionError("Fonte aberta sem espaço") }
        }
        assertThrows(IllegalStateException::class.java) { low.startSession() }
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun dataIsSharedAndCorruptionCannotReplaceInstalledCopy() {
        val original = folder.newFile("library.json").apply { writeText("preservar") }
        val prefix = folder.newFolder("prefixes")
        val workspace = folder.newFolder("Workspace")
        val bytes = "data".toByteArray()
        val pack = DataPack("shared", "1", bytes.size.toLong(), bytes.inputStream().digest())
        val file = storage.installData(pack) { bytes.inputStream() }
        assertEquals(file, storage.installData(pack) { error("download duplicado") })
        for (bad in listOf("x", "bad!", "toolong")) {
            assertThrows(IllegalStateException::class.java) {
                storage.installData(pack.copy(version = "2", sha256 = "0".repeat(64))) { bad.byteInputStream() }
            }
        }
        assertEquals("data", file.readText())
        assertEquals(1, file.parentFile!!.list()!!.size)
        File(storage.startSession(), "tmp").writeText("cache")
        assertTrue(storage.hasRemovableFiles())
        storage.clearOptionalData()
        assertFalse(storage.hasRemovableFiles())
        assertEquals("preservar", original.readText())
        assertTrue(prefix.isDirectory && workspace.isDirectory)
    }

    @Test fun realChildDrainsLargeStreamsAndPropagatesFailure() {
        val command = listOf("/bin/sh", "-c",
            "head -c 131072 /dev/zero >&2; head -c 131072 /dev/zero; exit 17")
        val result = runBlocking { ProcessRunner().run(command, root) }
        assertEquals(17, result.exitCode)
        assertFalse(result.timedOut)
        assertTrue(result.stdout.endsWith("[truncado]") && result.stderr.endsWith("[truncado]"))
        assertThrows(IOException::class.java) {
            runBlocking { ProcessRunner().run(listOf(File(root, "missing").path), root) }
        }
    }

    @Test fun timeoutAndCancellationReapTheDirectChild() = runBlocking {
        val command = listOf("/bin/sleep", "15")
        val expired = ProcessRunner(100).run(command, root)
        assertTrue(expired.timedOut)
        val started = CompletableDeferred<Process>()
        val runner = ProcessRunner { it.start().also { child -> started.complete(child) } }
        val job = launch { runner.run(command, root) }
        val child = withTimeout(5000) { started.await() }
        job.cancelAndJoin()
        assertFalse(child.isAlive)
    }

    @Test fun realApkProbeUnderQemu() {
        val qemu = System.getProperty("probe.qemu")
        assumeTrue("Forneça -PprobeQemu para o teste ARM64", qemu != null)
        val elf = File(root, Component.PROBE.filename)
        val props = Properties()
        ZipFile(System.getProperty("probe.apk")).use { apk ->
            fun entry(path: String) = checkNotNull(apk.getEntry(path)) { "Ausente no APK: $path" }
            apk.getInputStream(entry("assets/easyexe-probe.properties")).use { props.load(it) }
            apk.getInputStream(entry("lib/arm64-v8a/${elf.name}")).use { input ->
                elf.outputStream().use { input.copyTo(it) }
            }
        }
        assertTrue(elf.setExecutable(true))
        val catalog = NativeCatalog(root, arm) {
            mapOf(Component.PROBE to NativeSpec(props.getProperty("version"), props.getProperty("sha256")))
        }
        val runner = ProcessRunner { builder ->
            builder.command(listOf(qemu) + builder.command())
            builder.start()
        }
        val runtime = RuntimeManager(arm, catalog, storage, runner)
        val result = runBlocking { runtime.runProbe() }
        println("QEMU AArch64: ${result.events}")
        assertTrue(result.events.toString(), result.passed)
        assertEquals(42, result.events.last().exitCode)
        assertEquals("[ARM64][stdout] easyexe-probe/1 arm64-v8a", result.events[0].message)
        assertEquals("[ARM64][stderr] easyexe-probe: stderr ok", result.events[1].message)
        elf.appendBytes(byteArrayOf(1))
        assertEquals("SHA-256 divergente.", runBlocking { runtime.inspect() }.probe.issue)
        assertThrows(IllegalStateException::class.java) { runBlocking { runtime.runProbe() } }
    }
}
