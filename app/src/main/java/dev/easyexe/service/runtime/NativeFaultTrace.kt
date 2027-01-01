package dev.easyexe.service.runtime

/** One bounded Box64 report per stderr pipe. No paths, arbitrary messages or stack contents. */
internal class NativeFaultTrace {
    private var remaining = 0
    private var tid = 0
    private var signal = ""
    private val values = linkedMapOf<String, String>()
    private val frames = linkedSetOf<String>()
    private val pendingHost = linkedSetOf<String>()
    private val pendingGuest = linkedSetOf<String>()
    private var resumed = false
    private var occurrences = 0
    private var lastPc: String? = null

    fun observe(line: String) {
        // Box64 0.4.4 signals.c emits the backtrace BEFORE the TID|signal header.
        // Keep only the immediately preceding block, with room for both architectures.
        if ("EmulatedBT: " in line || "NativeBT: " in line) {
            val guest = "EmulatedBT: " in line
            val pending = if (guest) pendingGuest else pendingHost
            if (pending.size < 3) {
                val frame = line.substringAfter("BT: ")
                val location = module.find(frame)?.value ?: address.findAll(frame).lastOrNull()?.value ?: return
                pending.add((if (guest) "x64:" else "host:") + location)
            }
            return
        }
        if ("|SIG" in line) {
            val header = marker.find(line) ?: return
            tid = header.groupValues[1].toIntOrNull() ?: return
            signal = header.groupValues[2]
            remaining = 40
            values.clear()
            frames.clear()
            frames.addAll(pendingHost)
            frames.addAll(pendingGuest)
            pendingHost.clear()
            pendingGuest.clear()
            resumed = false
            values["pcHost"] = header.groupValues[3]
            capture(fields, line)
            val pc = values["x64pc"]
            occurrences = if (pc != null && pc == lastPc) occurrences + 1 else 1
            lastPc = pc
            return
        }
        pendingHost.clear()
        pendingGuest.clear()
        if (remaining <= 0) return
        remaining--
        when {
            "Signal 11: si_addr=" in line -> capture(fields, line)
            "Context has been changed" in line && "resume emu" in line -> {
                resumed = true
                remaining = 0
            }
            line.trimStart().startsWith('R') && ":0x" in line -> capture(registers, line)
        }
    }

    private fun capture(regex: Regex, line: String) {
        for (match in regex.findAll(line)) values[match.groupValues[1]] = match.groupValues[2]
    }

    fun summary(source: String, mainPids: Set<Int>): String? {
        if (signal.isEmpty()) return null
        // Notepad2 inherits explorer's stderr. Only attribute an exact main-thread match.
        return buildString {
            append("$source $signal tid=$tid pid=${tid.takeIf { it in mainPids } ?: "?"}")
            append(" mesmoPC=$occurrences retomadaObservada=$resumed")
            values.forEach { (name, value) -> append(" $name=$value") }
            append(" BT=" + frames.joinToString(" > ").ifEmpty { "indisponível" })
        }
    }

    private companion object {
        val marker = Regex("""\b(\d{1,10})\|(SIGSEGV|SIGABRT|SIGBUS|SIGILL|SIGFPE) @(0x[0-9a-fA-F]{1,16})\b""")
        val fields = Regex("""\b(x64pc|si_addr|RIP|code|ERR|TRAPNO|prot)=(0x[0-9a-fA-F]{1,16}|-?\d{1,8})\b""")
        val registers = Regex("""(?:^|\s)(R[ABCD]X|R[SB]P|R[SD]I|R[89]|R1[0-5]):(0x[0-9a-fA-F]{1,16})\b""")
        val module = Regex("""\b(?:libeasyexe_box64\.so|libwine_server\.so|libwine_ntdll\.so|wine-(?:kernelbase|kernel32|ntdll)|ntdll\.dll|Notepad2\.exe|win32u\.dll|winex11\.drv|libX11\.so\.6)\+(?:0x)?[0-9a-fA-F]{1,16}\b""")
        val address = Regex("""0x[0-9a-fA-F]{1,16}\b""")
    }
}
