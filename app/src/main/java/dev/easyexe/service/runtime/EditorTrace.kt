package dev.easyexe.service.runtime

/** Wine 10 -d1. Never keep wparam/lparam, window titles, paths or the raw line. */
internal class EditorTrace {
    private class Guest(val pid: Int) {
        var winPid: String? = null
        var terminated = false
        var requested: Int? = null
        var threadExit: Int? = null
        var threadRequest: Int? = null
        var keys = 0
        var chars = 0
        var buttons = 0
    }

    private val threads = mutableMapOf<String, Guest>()
    private var server: Int? = null
    private var explorer: Int? = null
    private var serverStatus = ""
    private var explorerStatus = ""
    private var signal = ""
    private val nativeFault = Regex("""\b(\d{1,10})\|(SIGSEGV|SIGABRT|SIGBUS|SIGILL|SIGFPE) @""")
    private val serverFault = NativeFaultTrace()
    private val clientFault = NativeFaultTrace()
    private var xFailure = false
    private var xOpcode: Int? = null
    private var xSequence: Long? = null
    private var protocolThread: String? = null
    private val protocolFailure = Regex("""Protocol error:([a-f0-9]{4}):""")
    private var observed = ""
    private var signals = 0

    // Box64 can resume after handling a signal. A marker by itself is not a fatal exit.
    @Synchronized fun observe(line: String, fromServer: Boolean) {
        (if (fromServer) serverFault else clientFault).observe(line)
        when {
            "X Error of failed request:" in line -> xFailure = true
            "Major opcode of failed request:" in line ->
                xOpcode = line.substringAfter("failed request:").trim().substringBefore(' ').toIntOrNull()
            "Serial number of failed request:" in line ->
                xSequence = line.substringAfter("failed request:").trim().toLongOrNull()
            fromServer && "Protocol error:" in line ->
                protocolThread = protocolFailure.find(line)?.groupValues?.get(1)
        }
        if ("|SIG" !in line) return
        val match = nativeFault.find(line) ?: return
        signals++
        observed = " sinalObservado=${match.groupValues[2]} tid=${match.groupValues[1]} total=$signals"
    }

    @Synchronized fun details(): String {
        val known = threads.values.map { it.pid }.toMutableSet()
        server?.let { known.add(it) }
        return listOfNotNull(
            if (xFailure) "Xlib erro op=${xOpcode ?: "?"} seq=${xSequence ?: "?"}" else null,
            protocolThread?.let { "Wine erro de protocolo tidWin=$it" },
            clientFault.summary("pipeCliente", known),
            serverFault.summary("pipeServidor", known),
        ).joinToString("\n")
    }

    private val start = Regex("""wineserver: starting \(pid=(\d{1,10})\)""")
    private val first = Regex("""init_first_thread\( unix_pid=(\d{1,10}),""")
    private val process = Regex("""init_first_thread\(\) = 0 \{ pid=([0-9a-f]{4}),""")
    private val message = Regex("""get_message\(\) = 0 \{ win=[0-9a-f]+, msg=([0-9a-f]{8}),""")
    private val exit = Regex("""exit_code=(-?\d{1,11})\b""")

    @Synchronized fun started(line: String) {
        server = start.matchEntire(line)?.groupValues?.get(1)?.toIntOrNull()
    }

    // Filter before taking the lock. Most requests are unrelated to input or process lifetime.
    fun protocol(line: String) {
        if (!line.startsWith("init_first_thread(", 6) && !line.startsWith("get_message() = 0 ", 6) &&
            !line.startsWith("terminate_process( handle=ffffffff,", 6) &&
            !line.startsWith("terminate_thread( handle=fffffffe,", 6) &&
            !line.startsWith("*killed*", 6) && !line.startsWith("*process killed*", 6)) return
        val id = line.take(4)
        if (id.toIntOrNull(16) == null) return
        synchronized(this) {
            if (line.startsWith("*process killed*", 6)) {
                threads.values.firstOrNull { it.winPid == id }?.terminated = true
                return
            }
            if (line.startsWith("init_first_thread( ", 6)) {
                val pid = first.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return
                if (explorer == null) explorer = pid
                if (threads.size < 64) threads[id] = Guest(pid)
                return
            }
            val guest = threads[id] ?: return
            when {
                line.startsWith("init_first_thread()", 6) ->
                    guest.winPid = process.find(line)?.groupValues?.get(1)
                line.startsWith("*killed*", 6) ->
                    guest.threadExit = exit.find(line)?.groupValues?.get(1)?.toIntOrNull()
                line.startsWith("terminate_thread(", 6) ->
                    guest.threadRequest = exit.find(line)?.groupValues?.get(1)?.toIntOrNull()
                line.startsWith("terminate_process(", 6) ->
                    guest.requested = exit.find(line)?.groupValues?.get(1)?.toIntOrNull()
                else -> when (message.find(line)?.groupValues?.get(1)) {
                    "00000100", "00000104" -> guest.keys++
                    "00000102", "00000106" -> guest.chars++
                    "00000201", "00000203" -> guest.buttons++
                    else -> Unit
                }
            }
        }
    }

    @Synchronized fun exited(server: Boolean, result: ProcessResult) {
        val code = result.exitCode
        val status = " exit=$code" + when {
            result.timedOut -> " timeout"
            result.stoppedForServer -> " interrompido"
            code in 129..159 -> " sinal possível=${code - 128}"
            else -> ""
        }
        if (server) serverStatus = status else explorerStatus = status
        result.wineTrace?.nativeStatus(code)?.let { signal = it }
    }

    @Synchronized fun snapshot(editorPid: Int): String = buildString {
        append("wineserver pid=${server ?: "?"}$serverStatus explorer pid=${explorer ?: "?"}$explorerStatus")
        append(" Notepad2 pid=${editorPid.takeIf { it > 0 } ?: "?"}")
        threads.values.firstOrNull { it.pid == editorPid }?.let {
            append(" WM(key/char/click)=${it.keys}/${it.chars}/${it.buttons}")
            it.requested?.let { code -> append(" exitSolicitado=$code") }
            it.threadRequest?.let { code -> append(" exitThreadSolicitado=$code") }
            it.threadExit?.let { code -> append(" exitThread=$code") }
            if (it.terminated) append(" processoEncerrado")
        }
        append(observed)
        if (signal.isNotEmpty()) append(" $signal")
    }
}
