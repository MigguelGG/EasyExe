package dev.easyexe

import dev.easyexe.service.runtime.*
import org.junit.Assert.*
import org.junit.Test

class WineTraceTest {
    @Test fun handlesSplitMarkersLargeLinesAndAnUnterminatedTail() {
        val trace = WineTrace()
        val stream = StderrCapture(trace)
        val line = "EasyExe: interpreter\n"
        val data = ("first\n" + line.repeat(900) + "unexpected\n" + "a".repeat(20000) +
            "\nEasyExe: fallback\n" + "b".repeat(20000) + "\nlast").toByteArray()
        for (part in data.asList().chunked(37)) stream.write(part.toByteArray(), part.size)
        val text = stream.finish()
        assertTrue(text.startsWith("first\n" + line + "unexpected\n"))
        assertTrue(text.endsWith("last [truncado]"))
        assertTrue(text.length < 8300)
        assertFalse(trace.confirms(false)) // Even fallback in the omitted middle must invalidate the mode.
        assertTrue(trace.describe(true, 139).contains("sinal não confirmado"))
    }

    @Test fun aBoundSocketIsNotProofOfListeningOrHandshake() {
        val trace = WineTrace()
        trace.consume("EasyExe: interpreter")
        assertFalse(trace.started)
        val failed = ProcessResult("", "", 139, false, 98, wineTrace = trace)
        val report = Measurement(ProbeResult(false, "", emptyList(), failed, failed,
            prefixRegistry = false, socketObserved = true, clientStarted = false))
        assertTrue(report.describe().contains("cliente não iniciado"))
        assertFalse(report.describe().contains("exit=139"))
        trace.consume("wineserver: starting (pid=380)")
        assertTrue(trace.started)
        trace.consume("0024: init_first_thread() = ACCESS_DENIED")
        assertTrue(trace.describe(true, 139).contains("init_first_thread=false"))
        assertTrue(trace.describe(true, 139).contains("ACCESS_DENIED"))
    }

    @Test fun signalAndAffinityEvidenceCannotHideFallbackOrLeakSignalPayload() {
        val trace = WineTrace()
        trace.consume("EasyExe: dispatch arm64")
        trace.consume("EasyExe: glibc SIGCHLD installed")
        trace.consume("EasyExe: affinity denied")
        assertFalse(trace.consume("[BOX64] Signal 17: si_addr=0xabc987, TRAPNO=0, ERR=0"))
        trace.consume("EasyExe: fallback missing")
        trace.consume("EasyExe: fallback")
        trace.consume("[BOX64] Signal 11: si_addr=0x110016007, TRAPNO=14, ERR=21, RIP=0x110016007")
        val detail = trace.describe(true, 139)
        assertFalse(trace.confirms(true))
        assertTrue(detail.contains("motivo=missing"))
        assertTrue(detail.contains("afinidade=negada"))
        assertTrue(detail.contains("SIGCHLD=true"))
        assertFalse(detail.contains("abc987"))
        assertTrue(detail.contains("RIP=0x110016007"))
    }

    @Test fun identifiesLoaderEntryFromMappedBaseAndKeepsBootFailureSeparate() {
        val trace = WineTrace(false)
        trace.consume("0024:err:environ:run_wineboot failed to start wineboot c0000135")
        assertTrue(trace.bootFailed)
        assertFalse(trace.describe(false, 1).contains("falha="))
        trace.consume("""0024:trace:module:map_image_into_view mapping PE file L"private\ntdll.dll" at 0x7fffc20000-0x7ffffec000""")
        trace.consume("[BOX64] Signal 11: si_addr=0x7fffc34340, RIP=0x7fffc34340")
        trace.consume("""0024:warn:module:load_dll Failed to load module L"shell32.dll"; status=c0000135""")
        val detail = trace.describe(false, 1)
        assertTrue(detail.contains("wineboot=c0000135"))
        assertTrue(detail.contains("LdrInitializeThunk"))
        assertTrue(detail.contains("falha=shell32.dll"))
        assertFalse(detail.contains("private"))
    }

    @Test fun signalNeedsKernelMetadataAndDistinguishesChildren() {
        val trace = WineTrace()
        assertTrue(trace.nativeStatus(159)!!.contains("não confirmado"))
        trace.consume("EasyExe: host pid=59")
        trace.consume("EasyExe: SIGSYS 62 63 1 3221225655 291 /private")
        assertNull(trace.nativeStatus(0))
        trace.consume("EasyExe: SIGSYS 62 63 1 3221225655 291")
        assertEquals("SIGSYS filho pid=62 tid=63 SYS_SECCOMP arch=ARM64 syscall=291", trace.nativeStatus(0))
        trace.consume("EasyExe: SIGSYS 59 61 0")
        assertEquals("SIGSYS principal pid=59 tid=61 si_code=0", trace.nativeStatus(159))
    }

    @Test fun noTruncationAtExactCapacity() {
        for (n in listOf(4095, 4096, 4097, 8191, 8192)) {
            val data = "a".repeat(n - 1) + "b"
            val stream = StderrCapture(null)
            stream.write(data.toByteArray(), n)
            assertEquals(data, stream.finish())
        }
    }

    @Test fun exportRetainsSignalAndRelativeFramesButNeverRawArguments() {
        val trace = WineTrace()
        trace.consume("EasyExe: interpreter")
        trace.consume("wineserver: starting (pid=382)")
        trace.consume("0024: init_first_thread() = 0 { pid=0020 }")
        trace.consume("0024: create_file( name=/private/documents/example.exe )")
        trace.consume("[BOX64] EmulatedBT: box64(/private/wineserver64+1f2a) [0x1234]")
        trace.consume("[BOX64] 382|SIGSEGV @0x3020 (/private/lib) (x64pc=0x1234/secret, code=1/prot=0)")
        val server = ProcessResult("", "/private", 139, false, 98, wineTrace = trace)
        val result = ProbeResult(false, "", emptyList(), ProcessResult("", "", 143, false, 161, true),
            server, false, true, true)
        val diagnostics = Diagnostics()
        val report = RuntimeReport(Device(listOf("arm64-v8a"), true),
            mapOf(Component.BOX64 to ComponentStatus("0.4.4")), 0, false)
        diagnostics.deviceLines(Hardware("Redmi", "10", "-", "-", null), report)
        diagnostics.record(TestMode.PREFIX, Measurement(result))
        val payload = diagnostics.export(report).decodeToString()
        assertTrue(payload.contains("wineserver · interpretador"))
        assertTrue(payload.contains("init_first_thread=true"))
        assertTrue(payload.contains("init_process_done=false"))
        assertTrue(payload.contains("SIGSEGV x64pc=0x1234 code=1"))
        assertTrue(payload.contains("BT=x64 wineserver64+1f2a"))
        assertFalse(payload.contains("private"))
        assertFalse(payload.contains("secret"))
    }
}
