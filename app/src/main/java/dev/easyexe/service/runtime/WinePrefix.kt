package dev.easyexe.service.runtime

import dev.easyexe.data.Event
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Prefix state is owned by Wine. Directories alone cannot establish successful initialization. */
internal class WinePrefix(private val home: File) {
    private val prefix = home.resolve("p")
    private val temp = home.resolve("t")

    private fun socketCreated(): Boolean = temp.listFiles().orEmpty().any { base ->
        base.name.startsWith("wine-") && Files.isDirectory(base.toPath(), NOFOLLOW_LINKS) &&
            base.listFiles().orEmpty().any { server ->
                server.name.startsWith("server-") && Files.isDirectory(server.toPath(), NOFOLLOW_LINKS) &&
                    Files.exists(server.resolve("socket").toPath(), NOFOLLOW_LINKS)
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
            val env = test.environment + mapOf(
                "WINEPREFIX" to prefix.absolutePath,
                "WINESERVER" to test.server,
            )
            // Both jobs are direct children. Never start a daemon or inherit a system Wine session.
            val foreground = async {
                runner.run(module.wineServerCommand(test, versionOnly = false), temp, env)
            }
            while (!foreground.isCompleted && !socketCreated()) delay(20)
            val client = if (foreground.isCompleted) null else runner.run(
                module.wineBootCommand(test), temp, env + ("WINELOADERNOEXEC" to "1"),
            )
            val server = foreground.await()
            val registry = hasRegistry()
            val interpreter = Box64Probe(false)
            val passed = client != null && client.exitCode == 0 && server.exitCode == 0 &&
                interpreter.confirmedMode(client) && interpreter.confirmedMode(server) &&
                registry && prefix.resolve("drive_c/windows/system32/kernel32.dll").isFile
            val state = when {
                passed -> "Prefixo inicializado"
                registry -> "Prefixo parcial · registro presente"
                else -> "Prefixo não inicializado"
            }
            val summary = "$state · wineserver=${server.exitCode} · wineboot=${client?.exitCode ?: "não iniciado"}"
            val events = buildList {
                fun log(name: String, result: ProcessResult) {
                    for ((channel, value) in listOf("stdout" to result.stdout, "stderr" to result.stderr)) {
                        value.lineSequence().filter { it.isNotBlank() }.distinct().take(16).forEach {
                            add(Event("[$name][$channel] $it", error = result.exitCode != 0 && channel == "stderr"))
                        }
                    }
                    add(Event("[$name] ${result.elapsedMs} ms · timeout=${result.timedOut}",
                        exitCode = result.exitCode, error = result.timedOut || result.exitCode != 0))
                }
                log("wineserver", server)
                if (client != null) log("wineboot", client)
                add(Event(summary, error = !passed))
            }
            ProbeResult(passed, summary, events, client ?: server, serverProcess = server, prefixRegistry = registry)
        }
}
