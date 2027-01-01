package dev.easyexe

import dev.easyexe.service.runtime.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.util.Properties
import java.util.zip.ZipFile

class Box64Test {
    @get:Rule val folder = TemporaryFolder()
    private val guest = ProcessResult("easyexe-x86_64/1\n", "", exitCode = 37, timedOut = false)
    private val interpreter = Box64Probe(dynarec = false)
    private val dynarec = Box64Probe(dynarec = true)
    private val interpreted = guest.copy(stderr = "EasyExe: interpreter\n")
    private val dispatched = guest.copy(stderr = "EasyExe: dispatch arm64\n")
    private val modes = listOf(interpreter to interpreted, dynarec to dispatched)

    @Test fun bothModesRequireExactGuestOutputAndExitStatus() {
        for ((probe, result) in modes) {
            assertTrue(probe.accepts(result))
            assertFalse(probe.accepts(result.copy(timedOut = true)))
            assertFalse(probe.accepts(result.copy(exitCode = 0)))
            assertFalse(probe.accepts(result.copy(stdout = "", stderr = result.stderr + result.stdout)))
            for (unexpected in listOf(
                "easyexe-x86_64/2\n", result.stdout.trimEnd(), result.stdout + "\n",
                "Box64\n" + result.stdout, result.stdout + result.stdout,
            )) {
                assertFalse(unexpected, probe.accepts(result.copy(stdout = unexpected)))
            }
        }
    }

    @Test fun eachModeRequiresItsOwnUnambiguousMarkerOnStderr() {
        assertFalse(dynarec.accepts(interpreted))
        assertFalse(interpreter.accepts(dispatched))
        for ((probe, result) in modes) {
            assertFalse(probe.accepts(guest))
            assertFalse(probe.accepts(guest.copy(stderr = result.stderr + "EasyExe: fallback\n")))
            assertFalse(probe.accepts(guest.copy(stderr = result.stderr + " [truncado]")))
            assertFalse(probe.accepts(guest.copy(stderr = interpreted.stderr + dispatched.stderr)))
            assertFalse(probe.accepts(guest.copy(stderr = "warning: " + result.stderr)))
            assertFalse(probe.accepts(guest.copy(stderr = result.stderr.trimEnd() + " disabled\n")))
            assertTrue(probe.accepts(guest.copy(stderr = "[BOX64] warning\n" + result.stderr)))
        }
    }

    @Test fun dynarecBannerAndBlockCreationDoNotProveDispatch() {
        for (banner in listOf(
            "BOX64_DYNAREC=1\n",
            "Box64 with Dynarec v0.4.3\n",
            "[BOX64] Dynarec for ARM64, with extension: ASIMD AES CRC32\n",
            "[BOX64] 8439| --- DynaRec Block 0x7f0a400501f8 created @0x401000:0x401030\n",
            "Dynarec disabled, using interpreter\n",
        )) {
            assertFalse(banner, dynarec.accepts(guest.copy(stderr = banner)))
        }
    }

    private val engine get() = File(folder.root, Component.BOX64.filename)
    private val guestFile get() = File(folder.root, "libeasyexe_x64.so")

    private val unix get() = File(folder.root, "libeasyexe_unix.so")
    private val shared get() = File(folder.root, "libeasyexe_shared.so")

    private fun runtimeFromApk(runner: ProcessRunner): RuntimeManager {
        val path = System.getProperty("box64.apk")
        assumeTrue("Informe o APK do módulo Box64", path != null)
        val props = Properties()
        ZipFile(path).use { apk ->
            fun entry(name: String) = checkNotNull(apk.getEntry(name)) { "Ausente no APK: $name" }
            apk.getInputStream(entry("assets/box64.properties")).use { props.load(it) }
            for (file in listOf(engine, guestFile, unix, shared)) {
                apk.getInputStream(entry("lib/arm64-v8a/${file.name}")).use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
                assertTrue(file.setExecutable(true))
            }
        }
        assertEquals("0.4.4", props.getProperty("version"))
        assertEquals(props.getProperty("sha256"), engine.inputStream().use { it.digest() })
        assertEquals(props.getProperty("guestSha256"), guestFile.inputStream().use { it.digest() })
        val arm = Device(listOf("arm64-v8a"), true)
        val catalog = NativeCatalog(folder.newFolder("app"), arm) { emptyMap() }
        val storage = RuntimeStorage(File(folder.root, "components"), File(folder.root, "cache"))
        return RuntimeManager(arm, catalog, storage, runner, { WinePackage(folder.root, System.getProperty("wine.apk")?.let(::File)) }) { Box64Package(folder.root, props) }
    }

    @Test fun companionMustBePreparedAndAllBinariesIntactBeforeLaunch() = runBlocking {
        val runtime = runtimeFromApk(ProcessRunner { throw AssertionError("Lançamento indevido") })
        val installed = runtime.inspect()
        assertTrue(installed.toString(), installed.box64.verified)
        assertFalse(installed.prepared)
        expectRefusal { runtime.runBox64(dynarec = false) }
        runtime.prepareBox64()
        assertTrue(runtime.inspect().prepared)
        expectRefusal { runtime.runBox64(dynarec = true) }
        assertTrue(installed.unixAvailable)
        expectRefusal { runtime.runUnix() }
        for (file in listOf(guestFile, engine, unix, shared)) {
            RandomAccessFile(file, "rw").use { binary ->
                val offset = binary.length() - 1
                binary.seek(offset)
                val original = binary.readUnsignedByte()
                binary.seek(offset)
                binary.writeByte(original xor 1)
                assertFalse(file.name, runtime.inspect().box64.verified)
                expectRefusal { runtime.runBox64(dynarec = false) }
                binary.seek(offset)
                binary.writeByte(original)
            }
        }
        runtime.clearOptionalData()
        val cleared = runtime.inspect()
        assertTrue(cleared.toString(), cleared.box64.verified)
        assertFalse(cleared.prepared)
    }

    @Test fun previousBox64CanCheckVersionsButCannotRunTheBrokenPrefixPath() {
        val legacy = Properties().apply {
            setProperty("unixSha256", "unix")
            setProperty("wineLoader", "1")
            setProperty("wineServer", "1")
        }
        val module = Box64Package(folder.root, legacy)
        assertTrue(module.supportsWineServer)
        assertFalse(module.supportsWineSignals)
    }

    @Test fun unixRequiresDistinctProtocolAndInterpreterEvidence() {
        val success = ProcessResult("easyexe-unix/1\n", "EasyExe: interpreter\n", 38, false)
        assertTrue(UnixProbe.accepts(success))
        assertFalse(UnixProbe.accepts(interpreted))
        assertFalse(UnixProbe.accepts(success.copy(exitCode = 3)))
        assertFalse(UnixProbe.accepts(success.copy(stdout = "")))
        assertFalse(UnixProbe.accepts(success.copy(stderr = dispatched.stderr)))
        assertFalse(UnixProbe.accepts(success.copy(timedOut = true)))
    }

    @Test fun externalConsoleReexecutesChildAndRetainsTargetPrefix() = runBlocking {
        val fixture = System.getProperty("wine.child")
        assumeTrue("Requer laboratório Wine", fixture != null)
        val sysroot = requireNotNull(System.getProperty("box64.sysroot"))
        val qemu = requireNotNull(System.getProperty("probe.qemu"))
        // Box64 uses argv[0] to exec the Wine loader for Windows children. Only
        // this Linux test needs a relay because the host has no ARM64 binfmt.
        val relay = folder.newFile("relay")
        fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"
        val args = listOf(qemu, "-0", relay.path, "-L", sysroot, "-E",
            "LD_LIBRARY_PATH=$sysroot/system/lib64", engine.path)
        relay.writeText("#!/bin/sh\nexec " + args.joinToString(" ") { quote(it) } + " \"\$@\"\n")
        assertTrue(relay.setExecutable(true))
        val runtime = runtimeFromApk(ProcessRunner(15_000) { builder ->
            builder.command(listOf(relay.path) + builder.command().drop(1)).start()
        })
        ZipFile(System.getProperty("wine.apk")).use { apk ->
            for (key in listOf("loader", "ntdll", "unwind", "lzma", "server")) {
                val f = folder.root.resolve("libwine_$key.so")
                apk.getInputStream(apk.getEntry("lib/arm64-v8a/${f.name}")).use { input ->
                    f.outputStream().use { input.copyTo(it) }
                }
                assertTrue(f.setExecutable(true))
            }
        }
        val repo = dev.easyexe.data.TargetRepository(folder.root)
        repo.load()
        val target = repo.importFile("child.exe") { File(requireNotNull(fixture)).inputStream() }.targets.single()
        val program = WindowsProgram.fromImport(folder.root, target)
        runtime.prepareBox64()
        assertTrue(runtime.runBox64(false).passed)
        repeat(2) { index ->
            val result = runtime.runConsole(program)
            println("QEMU external child: $result")
            assertTrue(result.toString(), result.passed)
            assertEquals(0, result.serverProcess?.exitCode)
            assertEquals("easyexe-child-x64/1 exit=83\n", result.process.stdout)
            assertTrue(result.process.wineTrace!!.describe(false, 0).contains("registro anterior=${index > 0}"))
        }
        assertTrue(repo.delete(target.id).second)
        assertTrue(folder.root.resolve("components/wine-kernel32").isFile)
        assertFalse(program.directory.exists())
        Unit
    }

    @Test fun notepadWithOptionalGraphicsUnderQemu() = runBlocking {
        val packPath = System.getenv("EASYEXE_GRAPHICS_TEST")
        assumeTrue("Requires isolated Xvfb, X11 relay and editor fixture", packPath != null)
        val sysroot = requireNotNull(System.getProperty("box64.sysroot"))
        val qemu = requireNotNull(System.getProperty("probe.qemu"))
        val relay = folder.newFile("relay")
        fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"
        val args = listOf(qemu, "-0", relay.path, "-R", "512G", "-L", sysroot, "-E",
            "LD_LIBRARY_PATH=$sysroot/system/lib64", engine.path)
        relay.writeText("#!/bin/sh\nexec " + args.joinToString(" ") { quote(it) } + " \"\$@\"\n")
        assertTrue(relay.setExecutable(true))
        val runtime = runtimeFromApk(ProcessRunner(15_000) { builder ->
            builder.command(listOf(relay.path) + builder.command().drop(1)).start()
        })
        ZipFile(System.getProperty("wine.apk")).use { apk ->
            for (key in listOf("loader", "ntdll", "unwind", "lzma", "server")) {
                val file = folder.root.resolve("libwine_$key.so")
                apk.getInputStream(apk.getEntry("lib/arm64-v8a/${file.name}")).use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
                assertTrue(file.setExecutable(true))
            }
        }
        val pack = ZipFile(System.getProperty("probe.apk")).use { apk ->
            GraphicsPack(apk.getInputStream(apk.getEntry("assets/graphics.sha256")))
        }
        val repo = dev.easyexe.data.TargetRepository(folder.root)
        val library = repo.load()
        runtime.prepareBox64()
        assertTrue(runtime.runBox64(false).passed)
        runtime.installGraphics(pack) { File(requireNotNull(packPath)).inputStream() }
        val (updated, id) = runtime.registerEditor(pack, repo, library)
        val target = updated.targets.single()
        assertEquals(id, target.id)
        assertEquals(id, runtime.registerEditor(pack, repo, updated).second)
        val program = WindowsProgram.fromImport(folder.root, target, notepad = true)
        val cookie = File(requireNotNull(System.getenv("EASYEXE_TEST_XAUTHORITY"))).readBytes().takeLast(16).toByteArray()
        val result = runtime.runEditor(program, pack, 132, cookie)
        println(result)
        val saved = program.directory.resolve("editor32/drive_c/editor.txt")
        assertEquals(result.summary, "easyexe 032", saved.readText())
        assertTrue(result.summary, result.passed)
        // An optional second launch must keep the original bytes, including after cleanup.
        val reopen = System.getenv("EASYEXE_TEST_REOPEN")
        val edited = reopen == "edit"
        val expected = if (edited) "easyexe 032!" else "easyexe 032"
        if (reopen == "1" || edited) {
            val again = runtime.runEditor(program, pack, 132, cookie)
            println("QEMU reopen: " + again.summary)
            assertEquals(0, again.process.exitCode)
            assertEquals(0, again.serverProcess?.exitCode)
            assertEquals(edited, again.passed)
            assertEquals(edited, again.documentChanged)
            assertEquals(expected, saved.readText())
        }
        runtime.clearOptionalData()
        assertEquals(expected, saved.readText())
    }

    @Test fun wineLoaderUnderQemu() = checkPrefix(sendChildSignal = false)

    @Test fun wineHandlesSigchldInBothModesUnderQemu() = checkPrefix(sendChildSignal = true)

    private fun checkPrefix(sendChildSignal: Boolean) = runBlocking {
        val path = System.getProperty("wine.apk")
        assumeTrue("Informe -PwineLab=true e o laboratório Bionic", path != null)
        val sysroot = requireNotNull(System.getProperty("box64.sysroot"))
        val qemu = requireNotNull(System.getProperty("probe.qemu"))
        val foreground = java.util.concurrent.atomic.AtomicReference<Process>()
        val runtime = runtimeFromApk(ProcessRunner(15_000) { builder ->
            // Use a 39-bit address space in the ordinary run. Keep the full range for SIGCHLD.
            val limit = if (sendChildSignal) emptyList() else listOf("-R", "512G")
            val prefix = listOf(qemu) + limit + listOf("-L", sysroot, "-E", "LD_LIBRARY_PATH=$sysroot/system/lib64")
            val command = builder.command().toList()
            if (sendChildSignal && "WINELOADERNOEXEC" in builder.environment()) {
                // User-mode QEMU does not reproduce native ptrace attach notifications.
                // Deliver the real signal only to this test's waiting foreground server.
                val server = checkNotNull(foreground.getAndSet(null))
                check(server.isAlive)
                // The Android compile stub omits Process.pid(), available on the JDK 17 test host.
                val pid = Process::class.java.getMethod("pid").invoke(server) as Long
                check(ProcessBuilder("/bin/kill", "-s", "CHLD", pid.toString()).start().waitFor() == 0)
            }
            builder.command(prefix + command).start().also {
                if ("-f" in command) foreground.set(it)
            }
        })
        fun checkServer(result: ProbeResult) {
            val details = Measurement(result).details()
            val trace = details.first()
            assertTrue(details.toString(), details.last().contains("RX x64/R ARM"))
            assertTrue(details.toString(), details.last().contains("kernelbase.dll"))
            assertFalse(details.toString(), details.last().contains("falha RX"))
            assertTrue(trace, trace.contains("sigaction=true"))
            assertTrue(trace, trace.contains("afinidade=ok"))
            assertTrue(trace, trace.contains("init_first_thread=true"))
            assertTrue(trace, trace.contains("init_process_done=true"))
            if (sendChildSignal) assertTrue(trace, trace.contains("SIGCHLD=true"))
        }
        assertFalse(runtime.inspect().wineLab.verified)
        ZipFile(path).use { apk ->
            for (key in listOf("loader", "ntdll", "unwind", "lzma", "server")) {
                val file = folder.root.resolve("libwine_$key.so")
                apk.getInputStream(apk.getEntry("lib/arm64-v8a/${file.name}")).use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
                assertTrue(file.setExecutable(true))
            }
        }
        val report = runtime.inspect()
        assertTrue(report.toString(), report.wineLab.verified && report.wineSupported)
        assertTrue("Wine" in report.missingForWindows)
        runtime.prepareBox64()
        expectRefusal { runtime.runWineVersion() }
        assertTrue(runtime.runBox64(false).passed)
        val result = runtime.runWineVersion()
        println("QEMU Wine: ${result.process}")
        assertTrue(result.toString(), result.passed)
        assertEquals("wine-10.0 (Debian 10.0~repack-6)\n", result.process.stdout)
        assertTrue(report.wineServerAvailable)
        val server = runtime.runWineServer()
        println("QEMU wineserver: ${server.process}")
        assertTrue(server.toString(), server.passed)
        expectRefusal { runtime.runWinePrefix(dynarec = true) }
        val prefix = runtime.runWinePrefix()
        println("QEMU prefix: $prefix")
        assertEquals(0, prefix.serverProcess?.exitCode)
        assertEquals(true, prefix.prefixRegistry)
        assertTrue(prefix.toString(), prefix.passed)
        assertFalse(prefix.process.timedOut)
        checkServer(prefix)
        assertEquals(47, prefix.process.exitCode)
        assertEquals("easyexe-windows-x64/1\n", prefix.process.stdout)
        val lab = folder.root.resolve("wine10/p")
        assertEquals(lab.resolve("drive_c"), File(lab, "dosdevices/c:").canonicalFile)
        val marker = lab.resolve("wineserver").readText()
        val firstKeyTime = lab.resolve("system.reg").readLines().first { it.startsWith("#time=") }
        val saved = lab.resolve("drive_c/retained.txt")
        saved.writeText("retained")
        runtime.clearOptionalData()
        runtime.prepareBox64()
        assertTrue(runtime.runBox64(false).passed)
        val reopened = runtime.runWinePrefix()
        println("QEMU prefix reopened: $reopened")
        assertTrue(reopened.toString(), reopened.passed)
        checkServer(reopened)
        assertTrue(Measurement(reopened).details().last().contains("registro anterior=true"))
        assertEquals(marker, lab.resolve("wineserver").readText())
        assertEquals("retained", saved.readText())
        assertTrue(firstKeyTime in lab.resolve("system.reg").readLines())
        assertFalse(folder.root.resolve("wine10/t").exists())
        assertTrue(runtime.inspect().labPrefix)
        assertTrue(runtime.runBox64(true).passed)
        val dynamic = runtime.runWinePrefix(dynarec = true)
        println("QEMU prefix Dynarec: $dynamic")
        assertTrue(dynamic.toString(), dynamic.passed)
        checkServer(dynamic)
        assertTrue(folder.root.resolve("wine10/d/system.reg").isFile)
        assertFalse(folder.root.resolve("wine10/d/drive_c/retained.txt").exists())
        assertEquals("retained", saved.readText())
        runtime.removeLabPrefix()
        assertFalse(runtime.inspect().labPrefix)
        assertFalse(folder.root.resolve("cache").list().orEmpty().any { it.startsWith("wine-") })
        folder.root.resolve("libwine_ntdll.so").appendBytes(byteArrayOf(1))
        assertFalse(runtime.inspect().wineLab.verified)
        expectRefusal { runtime.runWineVersion() }
    }

    @Test fun realCompanionUnderQemu() = runBlocking {
        val sysroot = System.getProperty("box64.sysroot")
        assumeTrue("Informe o sysroot Android para o QEMU", sysroot != null)
        val qemu = requireNotNull(System.getProperty("probe.qemu"))
        val runner = ProcessRunner(15_000) { builder ->
            val prefix = listOf(qemu, "-L", sysroot, "-E", "LD_LIBRARY_PATH=$sysroot/system/lib64")
            builder.command(prefix + builder.command())
            builder.start()
        }
        val runtime = runtimeFromApk(runner)
        runtime.prepareBox64()
        for (enabled in listOf(false, true)) {
            val result = runtime.runBox64(dynarec = enabled)
            println("QEMU Box64: dynarec=$enabled ${result.events}")
            assertTrue(result.events.toString(), result.passed)
            assertEquals(37, result.events.last().exitCode)
            assertTrue(result.events.any { it.message.endsWith("easyexe-x86_64/1") })
        }
        val dynamic = runtime.runUnix()
        println("QEMU Unix: ${dynamic.events}")
        assertTrue(dynamic.events.toString(), dynamic.passed)
        assertEquals("easyexe-unix/1\n", dynamic.process.stdout)
        assertEquals(38, dynamic.process.exitCode)
        assertFalse(dynamic.process.timedOut)

        // Host-only fault injection. The real guest must fail when dlopen cannot find its DSO.
        val missing = runner.run(listOf(engine.path, unix.path, folder.root.resolve("missing.so").path),
            folder.root, UnixProbe.environment)
        println("QEMU Unix missing DSO: $missing")
        assertFalse(missing.timedOut)
        assertEquals(3, missing.exitCode)
        assertEquals("", missing.stdout)
        assertTrue(shared.delete())
        expectRefusal { runtime.runUnix() }
        guestFile.appendBytes(byteArrayOf(1))
        expectRefusal { runtime.runBox64(dynarec = true) }
        runtime.clearOptionalData()
        assertFalse(runtime.inspect().prepared)
    }

    private suspend fun expectRefusal(block: suspend () -> Unit) {
        try {
            block()
            fail("A execução deveria ter sido recusada")
        } catch (_: IllegalStateException) {
            // Validation must stop execution before ProcessRunner starts a child.
        }
    }
}
