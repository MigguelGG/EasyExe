package dev.easyexe.service.runtime

/** Parse before the head/tail cut. Only fixed labels, offsets and addresses may leave the device. */
internal class WineTrace(private val existingRegistry: Boolean? = null, private val serverSession: EditorTrace? = null,
    private val clientSession: EditorTrace? = null) {
    private val loaded = linkedSetOf<String>()
    private val failed = linkedSetOf<String>()
    private var ntdllBase: Long? = null
    private var guestRx = false
    var bootFailed = false
        private set

    // Keep only allowlisted module names, never paths or arbitrary loader messages.
    private val graphicalModules = linkedSetOf<String>()
    private var noDriver = false
    private var shmUnavailable = false
    private var rootPid: String? = null
    private var sysSignal: String? = null

    // Child processes can inherit stderr. Compare the sender with the first Box64
    // marker on this pipe instead of blaming the foreground program for every signal.
    fun nativeStatus(exit: Int): String? = sysSignal ?: when (exit) {
        159 -> "exit 159 · SIGSYS não confirmado"
        else -> null
    }

    private fun nativeLine(line: String) {
        if (rootPid == null) rootPid = host.matchEntire(line)?.groupValues?.get(1)
        val fields = sigsys.matchEntire(line)?.groupValues ?: return
        val (pid, tid, code, arch, number) = fields.drop(1)
        if (sysSignal != null && pid != rootPid) return
        val origin = when {
            rootPid == null -> "origem incerta"
            rootPid == pid -> "principal"
            else -> "filho"
        }
        val detail = if (code == "1" && number.isNotEmpty()) {
            val abi = if (arch == "3221225655") "ARM64" else arch
            "SYS_SECCOMP arch=$abi syscall=$number"
        } else "si_code=$code"
        sysSignal = "SIGSYS $origin pid=$pid tid=$tid $detail"
    }

    fun graphics() = "módulos=${graphicalModules.joinToString(",").ifEmpty { "sem registro" }} · nodrv=$noDriver · fallback SHM=$shmUnavailable · falha boot=$bootFailed"

    private fun loader(line: String): Boolean {
        if ("nodrv_CreateWindow" in line) noDriver = true
        if (line == "EasyExe: guest RX host R") guestRx = true
        if (line == "EasyExe: guest RX failed") errors.add("falha RX")
        if (!bootFailed && "failed to start wineboot" in line) {
            bootFailed = true
            bootStatus.find(line)?.let { errors.add("wineboot=" + it.groupValues[1]) }
        }
        if (":trace:module:" in line || ":trace:loaddll:" in line) {
            if ("mapping PE file" in line && "ntdll.dll" in line) {
                ntdllBase = base.find(line)?.groupValues?.get(1)?.toLongOrNull(16)
            }
            if (":loaddll:build_module Loaded " in line) {
                modules.firstOrNull { line.contains(it, ignoreCase = true) }?.let { loaded.add(it) }
                graphicNames.firstOrNull { line.contains(it, ignoreCase = true) }?.let { graphicalModules.add(it) }
            }
            return false
        }
        if ("failed to set " in line && " protection on " in line) errors.add("proteção PE")
        if ("could not load " in line || "Failed to load module " in line ||
            "failed to initialize" in line || "failed to delay load " in line ||
            ":import_dll Library " in line || " protection on " in line) {
            modules.firstOrNull { line.contains(it, ignoreCase = true) }?.let { failed.add(it) }
        }
        return true
    }

    @Volatile var started = false
        private set
    @Volatile var childHandler = false
        private set
    private var childSignal = false
    private var affinity: String? = null
    private var fallbackReason: String? = null
    private var connected = false
    private var initialized = false
    private var request: String? = null
    private var reply: String? = null
    private var fault: String? = null
    private val frames = linkedSetOf<String>()
    private val errors = linkedSetOf<String>()
    private val markers = mutableSetOf<String>()
    private var repeats = 0

    fun confirms(dynarec: Boolean) = markers == setOf(if (dynarec) DISPATCH else INTERPRETER)

    // Do not retain Wine protocol arguments (paths, registry data, etc.).
    fun consume(line: String): Boolean {
        if (serverSession != null && line.length > 6 && line[4] == ':' && line[5] == ' ') {
            serverSession.protocol(line)
            return false
        }
        if (line != INTERPRETER) (serverSession ?: clientSession)?.observe(line, serverSession != null)
        if (line == "EasyExe: X11 shmget unavailable") {
            if (shmUnavailable) return false
            shmUnavailable = true
        }
        if ("wine: failed to update" in line && "wine.inf" in line) bootFailed = true
        if (line.startsWith("EasyExe: ")) nativeLine(line)
        if (line == INTERPRETER || line == DISPATCH || line == FALLBACK) {
            if (markers.add(line)) return true
            repeats++
            return false
        }
        if (!loader(line)) return false
        when (line) {
            "EasyExe: glibc SIGCHLD installed" -> childHandler = true
            "EasyExe: affinity ok" -> affinity = "ok"
            "EasyExe: affinity denied" -> affinity = "negada"
            "EasyExe: affinity error" -> affinity = "erro"
            "EasyExe: fallback forced", "EasyExe: fallback missing", "EasyExe: fallback incomplete",
            "EasyExe: fallback step", "EasyExe: fallback trap" -> {
                if (fallbackReason == null) fallbackReason = line.substringAfterLast(' ')
                return false
            }
        }
        // si_addr for SIGCHLD may contain a UID/PID. Never retain it in the report.
        if ("Signal 17: si_addr=" in line) {
            childSignal = true
            return false
        }
        if (line.startsWith("wineserver: starting")) {
            serverSession?.started(line)
            started = true
        }
        if (line.length > 6 && line[4] == ':') {
            val match = protocol.find(line)
            if (match != null) {
                val operation = match.groupValues[1]
                request = operation.takeIf { it in knownRequests } ?: "outra"
                reply = match.groupValues[2].takeIf { it in knownStatus }
                if (reply == "0") {
                    if (operation == "init_first_thread") connected = true
                    if (operation == "init_process_done") initialized = true
                }
                return false
            }
            if (descriptor.containsMatchIn(line)) return false
        }
        if (fault == null && ("SIGSEGV" in line || "Signal 11" in line || "signal 11" in line)) {
            fault = when {
                "SIGSEGV @" in line -> "SIGSEGV" + fields.findAll(line).take(3).joinToString("") { " " + it.value }
                "uncaught target signal 11" in line -> "SIGSEGV (QEMU)"
                "Signal 11:" in line -> "sinal 11 reportado" + fields.findAll(line).take(3).joinToString("") { " " + it.value }
                else -> null
            }
        }
        if (fault != null && "Signal 11:" in line && ntdllBase != null &&
            rip.find(line)?.groupValues?.get(1)?.toLongOrNull(16) == ntdllBase!! + 0x14340L) {
            // RVA of LdrInitializeThunk in the SHA-256 pinned Debian ntdll.dll.
            errors.add("ntdll+14340 LdrInitializeThunk")
        }
        if (frames.size < 4 && "BT: " in line) {
            val kind = when {
                "EmulatedBT: " in line -> "x64"
                "NativeBT: " in line -> "ARM"
                else -> return true
            }
            val frame = line.substringAfter("BT: ")
            val relative = moduleOffset.find(frame)?.value
            val pc = address.findAll(frame).lastOrNull()?.value
            if (relative != null || pc != null) frames.add("$kind ${relative ?: pc}")
        }
        if ("Permission denied" in line || "Operation not permitted" in line) errors.add("acesso negado")
        if ("failed to load l_intl.nls" in line) errors.add("l_intl.nls ausente")
        if ("c0000135" in line) errors.add("c0000135")
        if ("Connection refused" in line) errors.add("conexão recusada")
        if ("failed to start wineboot" in line) errors.add("wineboot incompleto")
        return true
    }

    fun describe(server: Boolean, exit: Int): String = buildList {
        add(if (server) "wineserver" else "console")
        add(when {
            confirms(false) -> "interpretador"
            confirms(true) -> "Dynarec"
            FALLBACK in markers -> if (DISPATCH in markers) "Dynarec + fallback" else "fallback"
            else -> "modo incerto"
        })
        nativeStatus(exit)?.let { add(it) }
        fallbackReason?.let { add("motivo=$it") }
        if (repeats > 0) add("repetições=$repeats")
        if (server) {
            add("início=$started")
            add("sigaction=$childHandler")
            add("SIGCHLD=$childSignal")
            add("afinidade=${affinity ?: "sem leitura"}")
            add("init_first_thread=$connected")
            add("init_process_done=$initialized")
            request?.let { add("última operação=$it" + (reply?.let { code -> " ($code)" } ?: "")) }
        }
        existingRegistry?.let { add("registro anterior=$it") }
        if (guestRx) add("RX x64/R ARM")
        if (failed.isNotEmpty()) add("falha=" + failed.take(3).joinToString(","))
        addAll(errors)
        if (loaded.isNotEmpty()) add("carregado=" + loaded.take(4).joinToString(","))
        if (fault != null) add("observado=$fault")
        else if (exit == 139) add("139 compatível com SIGSEGV, sinal não confirmado")
        if (frames.isNotEmpty()) add("BT=" + frames.joinToString(" > "))
        else if (exit == 139) add("BT indisponível")
    }.joinToString(" · ")

    private companion object {
        val host = Regex("EasyExe: host pid=([0-9]{1,10})")
        val sigsys = Regex("EasyExe: SIGSYS ([0-9]{1,10}) ([0-9]{1,10}) ([0-9]{1,10})(?: ([0-9]{1,10}) ([0-9]{1,10}))?")
        const val INTERPRETER = "EasyExe: interpreter"
        const val DISPATCH = "EasyExe: dispatch arm64"
        const val FALLBACK = "EasyExe: fallback"
        val graphicNames = listOf("Notepad2.exe", "win32u.dll", "winex11.drv", "wineboot.exe")
        val modules = listOf("ntdll.dll", "kernel32.dll", "kernelbase.dll", "apisetschema.dll",
            "msvcrt.dll", "ucrtbase.dll", "advapi32.dll", "ws2_32.dll", "shell32.dll", "ole32.dll")
        val base = Regex("""ntdll\.dll" at 0x([0-9a-f]{1,16})-""")
        val rip = Regex("""\bRIP=0x([0-9a-f]{1,16})\b""")
        val bootStatus = Regex("""failed to start wineboot ([0-9a-f]{1,8})\b""")
        val knownRequests = setOf("init_first_thread", "init_process_done", "create_key", "open_key",
            "set_key_value", "get_key_value", "open_mapping", "create_mapping", "get_mapping_info",
            "map_image_view", "get_handle_fd", "create_file", "new_process", "terminate_process", "select")
        val knownStatus = setOf("0", "ACCESS_DENIED", "INVALID_PARAMETER", "NO_MEMORY", "NOT_IMPLEMENTED",
            "OBJECT_NAME_NOT_FOUND", "OBJECT_PATH_NOT_FOUND", "INVALID_HANDLE", "DISK_FULL")
        val protocol = Regex("""^[0-9a-f]{4}: ([a-z_0-9]+)\((?:\) = ([A-Z0-9_]+)\b)?""")
        val descriptor = Regex("""^[0-9a-f]{4}: \*fd\* """)
        val fields = Regex("""\b(?:x64pc|RIP|si_addr|code)=(?:0x[0-9a-f]{1,16}|-?[0-9]{1,4})\b""")
        val address = Regex("""0x[0-9a-f]{1,16}\b""")
        val moduleOffset = Regex("""(?:wineserver64|wine64|libwine_server\.so|libeasyexe_box64\.so|ntdll\.so|wine-(?:kernelbase|kernel32|ntdll))\+(?:0x)?[0-9a-f]{1,16}\b""")
    }
}
