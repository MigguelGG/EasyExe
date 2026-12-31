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
internal class WinePrefix(private val home: File) {
    private val prefix = home.resolve("p")
    private val temp = home.resolve("t")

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
        for ((name, file) in test.guests) {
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
        Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.bufferedReader().use {
            it.readLine() == "WINE REGISTRY Version 2"
        }
    } && Files.isDirectory(prefix.resolve("drive_c").toPath(), NOFOLLOW_LINKS)

    suspend fun attempt(test: WineVersion, module: Box64Package, runner: ProcessRunner): ProbeResult =
        coroutineScope {
            prepareDrive(test)
            val env = test.environment + mapOf(
                "WINEPREFIX" to prefix.absolutePath,
                "WINESERVER" to test.server,
                "WINEDLLOVERRIDES" to "mscoree,mshtml=",
            )
            // Both jobs are direct children. Never start a daemon or inherit a system Wine session.
            val failed = AtomicBoolean()
            val foreground = async {
                runner.run(module.wineServerCommand(test, versionOnly = false), temp, env,
                    timeoutMillis = 20_000).also { failed.set(it.timedOut || it.exitCode != 0) }
            }
            while (!foreground.isCompleted && !socketCreated()) delay(20)
            val ready = !foreground.isCompleted
            val client = if (!ready) null else runner.run(
                module.wineConsoleCommand(test), temp, env + ("WINELOADERNOEXEC" to "1"),
                timeoutMillis = 10_000, serverFailed = failed::get,
            )
            val server = foreground.await()
            val registry = hasRegistry()
            val interpreter = Box64Probe(false)
            val passed = client != null && !client.stoppedForServer && client.exitCode == 47 &&
                client.stdout == "easyexe-windows-x64/1\n" && server.exitCode == 0 &&
                interpreter.confirmedMode(client) && interpreter.confirmedMode(server) &&
                registry && prefix.resolve("drive_c/windows/system32/kernel32.dll").isFile
            val state = when {
                passed -> "Prefixo mínimo · console x64 confirmado"
                server.timedOut -> "Tempo esgotado no wineserver"
                server.exitCode != 0 -> "Falha no wineserver"
                registry -> "Prefixo parcial · registro presente"
                else -> "Prefixo não inicializado"
            }
            val summary = "$state · wineserver=${server.exitCode} · console=${client?.exitCode ?: "não iniciado"}"
            val events = buildList {
                fun log(name: String, result: ProcessResult, expected: Int) {
                    for ((channel, value) in listOf("stdout" to result.stdout, "stderr" to result.stderr)) {
                        value.lineSequence().filter { it.isNotBlank() }.distinct().take(16).forEach {
                            add(Event("[$name][$channel] $it", error = result.exitCode != expected && channel == "stderr"))
                        }
                    }
                    add(Event("[$name] ${result.elapsedMs} ms · timeout=${result.timedOut}",
                        exitCode = result.exitCode, error = result.timedOut || result.exitCode != expected))
                }
                log("wineserver", server, 0)
                if (client != null) log("console", client, 47)
                add(Event(summary, error = !passed))
            }
            ProbeResult(passed, summary, events, client ?: server, serverProcess = server, prefixRegistry = registry,
                socketObserved = ready)
        }
}
