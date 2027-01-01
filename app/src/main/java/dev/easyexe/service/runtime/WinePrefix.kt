package dev.easyexe.service.runtime

import dev.easyexe.data.Event
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.atomic.AtomicBoolean

/** Prefix state is owned by Wine. Directories alone cannot establish successful initialization. */
internal class WinePrefix(
    private val prefix: File,
    private val dynarec: Boolean,
    private val temp: File,
    private val program: WindowsProgram? = null,
    private val graphics: GraphicsSession? = null,
) {

    // Never replace existing data or follow a redirect outside this lab prefix.
    private fun prepareDrive(test: WineVersion) {
        fun directory(parent: File, name: String): File {
            val dir = parent.resolve(name)
            if (!Files.exists(dir.toPath(), NOFOLLOW_LINKS)) Files.createDirectory(dir.toPath())
            check(Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS)) { "Diretório inválido no prefixo: $name" }
            return dir
        }
        fun link(file: File, target: File) {
            val path = file.toPath()
            if (!Files.exists(path, NOFOLLOW_LINKS)) Files.createSymbolicLink(path, target.toPath())
            check(Files.isSymbolicLink(path) && Files.readSymbolicLink(path) == target.toPath()) {
                "Mapeamento incompatível no prefixo: ${file.name}"
            }
        }
        val drive = directory(prefix, "drive_c")
        // Kotlin File.resolve treats "c:" as a rooted DOS path, even on Linux.
        link(File(directory(prefix, "dosdevices"), "c:"), File("../drive_c"))
        val system = directory(directory(drive, "windows"), "system32")
        program?.let { link(drive.resolve(if (graphics != null) "Notepad2.exe" else "target.exe"), it.executable) }
        for ((name, file) in test.guests) {
            if (program != null && name == "ping.exe") continue
            link((if (name == "ping.exe") drive else system).resolve(name), file)
        }
    }

    private fun socketCreated(): Boolean = temp.listFiles().orEmpty().any { base ->
        base.name.startsWith("wine-") && Files.isDirectory(base.toPath(), NOFOLLOW_LINKS) &&
            base.listFiles().orEmpty().any { server ->
                server.name.startsWith("server-") && Files.isDirectory(server.toPath(), NOFOLLOW_LINKS) &&
                    try {
                        val socket = server.resolve("socket").toPath()
                        Files.readAttributes(socket, BasicFileAttributes::class.java, NOFOLLOW_LINKS).isOther
                    } catch (_: NoSuchFileException) {
                        false // Server is starting or already shut down.
                    }
            }
    }

    private fun hasRegistry() = listOf("system.reg", "user.reg", "userdef.reg").all { name ->
        val file = prefix.resolve(name)
        Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.inputStream().buffered().use { input ->
            "WINE REGISTRY Version 2".all { input.read() == it.code } &&
                input.read() in listOf(10, 13, -1)
        }
    } && Files.isDirectory(prefix.resolve("drive_c").toPath(), NOFOLLOW_LINKS)

    suspend fun attempt(test: WineVersion, module: Box64Package, runner: ProcessRunner): ProbeResult =
        coroutineScope {
            val existingRegistry = hasRegistry()
            prepareDrive(test)
            graphics?.seed(prefix)
            val before = graphics?.fingerprint(prefix)
            val external = program != null
            val mode = Box64Probe(dynarec)
            val env = test.environment + mode.environment + mapOf(
                "BOX64_SHOWSEGV" to "1",
                "BOX64_SHOWBT" to "1",
                "WINEPREFIX" to prefix.absolutePath,
                "WINESERVER" to test.server,
                "WINEDLLOVERRIDES" to "mscoree,mshtml=",
            )
            val launchEnv = if (graphics == null) env else env + graphics.environment(test, temp)
            // Both jobs are direct children. Never start a daemon or inherit a system Wine session.
            val failed = AtomicBoolean()
            val serverTrace = WineTrace(serverSession = graphics?.trace)
            val foreground = async {
                runner.run(module.wineServerCommand(test, versionOnly = false), temp, launchEnv,
                    trace = serverTrace,
                    beforeStop = if (graphics == null) null else suspend {
                        // Ask Wine to disconnect its own clients while the prefix, lock and socket
                        // still exist. Never signal Android processes by name or by a stored PID.
                        if (serverTrace.started && socketCreated()) {
                            runner.run(listOf(module.command().first(), test.server, "-k"), temp,
                                launchEnv, timeoutMillis = 4_000)
                        }
                        Unit
                    },
                    timeoutMillis = if (graphics == null) 60_000 else 630_000).also {
                    graphics?.trace?.exited(true, it)
                    failed.set(it.timedOut || it.exitCode != 0)
                }
            }
            // bind() makes the path visible before listen(). Wine 10 prints its -d1
            // startup message only after open_master_socket() has returned.
            // Do not start the client before the server has installed its guest SIGCHLD handler.
            var socket = false
            val startup = System.nanoTime()
            while (!foreground.isCompleted) {
                if (graphics != null && System.nanoTime() - startup > 30_000_000_000L) {
                    error("Wine · wineserver sem inicialização confirmada em 30 s.")
                }
                socket = socketCreated()
                if (socket && serverTrace.started && serverTrace.childHandler) break
                delay(20)
            }
            val ready = socket && serverTrace.started && serverTrace.childHandler && !foreground.isCompleted
            val client = if (!ready) null else runner.run(
                if (graphics == null) module.wineConsoleCommand(test, external)
                // Wine 10's implicit explorer launch waits only 10 s for input idle. Let
                // explorer initialize winex11 first, then create the editor on the default
                // display. No named or sized virtual desktop. We observe explorer's exit.
                else listOf(module.command().first(), test.loader, "C:\\windows\\system32\\explorer.exe",
                    "/desktop", "C:\\Notepad2.exe", "/n", "/f0", "C:\\editor.txt"),
                temp, launchEnv + mapOf(
                    "WINELOADERNOEXEC" to "1", "WINEDEBUG" to if (graphics == null) "+module,+loaddll" else "+loaddll",
                ),
                trace = WineTrace(existingRegistry, clientSession = graphics?.trace), timeoutMillis = if (graphics == null) 35_000 else 600_000, serverFailed = failed::get,
            )
            if (client != null) graphics?.trace?.exited(false, client)
            // Explorer can delegate to the existing shell and exit while Notepad2 still
            // owns the display. The foreground server (-p0) tracks the last Wine client.
            // Keep the prefix, X11, DLLs and sockets alive until then, within its deadline.
            if (graphics != null && client != null && client.exitCode != 0 && !foreground.isCompleted) {
                if (kotlinx.coroutines.withTimeoutOrNull(15_000) { foreground.await() } == null) {
                    foreground.cancel()
                    foreground.join()
                    error("Explorer saiu com ${client.exitCode} · sessão Wine encerrada.")
                }
            }
            val server = foreground.await()
            val registry = hasRegistry()
            val expectedExit = if (external) 0 else 47
            val changed = graphics?.let { it.fingerprint(prefix) != before }
            val passed = changed != false && client != null && !client.timedOut && !server.timedOut &&
                !client.stoppedForServer && client.exitCode == expectedExit &&
                (external || client.stdout == "easyexe-windows-x64/1\n") && server.exitCode == 0 &&
                mode.confirmedMode(client) && mode.confirmedMode(server) &&
                registry && prefix.resolve("drive_c/windows/system32/kernel32.dll").isFile
            val state = when {
                graphics != null -> {
                    when {
                        client == null -> "Notepad2 · cliente não iniciado"
                        server.timedOut || client.timedOut -> "Notepad2 · tempo esgotado"
                        client.exitCode != 0 -> "Notepad2 · explorer saiu com ${client.exitCode} · editor.txt alterado=$changed"
                        !passed -> "Notepad2 · edição não confirmada · editor.txt alterado=$changed"
                        else -> "Notepad2 · editor.txt alterado · reabra para verificar"
                    }
                }
                external && client?.timedOut == true -> "Tempo esgotado no console"
                external && passed -> "Console externo · saída 0"
                passed -> "Prefixo mínimo · console x64 confirmado"
                server.timedOut -> "Tempo esgotado no wineserver"
                server.exitCode != 0 -> "Falha no wineserver"
                external -> "Console externo · verifique a saída"
                registry -> "Prefixo parcial · registro presente"
                else -> "Prefixo não inicializado"
            }
            val summary = "${mode.label} · $state · wineserver=${server.exitCode} · ${if (graphics == null) "console" else "explorer"}=${client?.exitCode ?: "não iniciado"}"
            val events = buildList {
                fun log(name: String, result: ProcessResult, expected: Int) {
                    for ((channel, value) in listOf("stdout" to result.stdout, "stderr" to result.stderr)) {
                        val lines = value.lines().filter { it.isNotBlank() }
                        val visible = if (lines.size <= 16) lines else lines.take(8) + "[…]" + lines.takeLast(8)
                        visible.forEach {
                            add(Event("[$name][$channel] $it", error = result.exitCode != expected && channel == "stderr"))
                        }
                    }
                    result.wineTrace?.let { add(Event(it.describe(name == "wineserver", result.exitCode))) }
                    add(Event("[$name] ${result.elapsedMs} ms · timeout=${result.timedOut}",
                        exitCode = result.exitCode, error = result.timedOut || result.exitCode != expected))
                }
                log("wineserver", server, 0)
                if (client != null) log(if (graphics == null) "console" else "explorer", client, expectedExit)
                add(Event(summary, error = !passed))
            }
            ProbeResult(passed, summary, events, client ?: server, serverProcess = server, prefixRegistry = registry,
                socketObserved = socket, clientStarted = client != null, documentChanged = changed)
        }
}
