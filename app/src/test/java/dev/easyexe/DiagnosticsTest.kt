package dev.easyexe

import dev.easyexe.data.Event
import dev.easyexe.service.runtime.*
import org.junit.Assert.*
import org.junit.Test

class DiagnosticsTest {
    @Test fun reportExcludesStreamsEventsAndUntrustedIdentifiers() {
        val report = RuntimeReport(
            Device(listOf("arm64-v8a"), true),
            mapOf(Component.BOX64 to ComponentStatus(version = "0.4.4")),
            freeBytes = 161L * 1048576, removable = false, prepared = true,
        )
        val diagnostics = Diagnostics()
        val privatePath = "/private/documents/example.exe"
        val result = ProbeResult(false, privatePath, listOf(Event(privatePath)),
            ProcessResult(privatePath, privatePath, 137, true, 5011))
        diagnostics.deviceLines(Hardware("Modelo", "10", "indisponível", "indisponível", null), report)
        diagnostics.record(TestMode.INTERPRETER, Measurement(result))
        val payload = diagnostics.export(report)
        val text = payload.toString(Charsets.UTF_8)
        assertTrue(payload.size in 1..4096)
        assertFalse(text.contains(privatePath))
        assertTrue(text.contains("exit=137 · 5011 ms · timeout=true"))
        assertTrue(text.contains("Dynarec · sem teste"))
        assertTrue(text.contains("RAM indisponível"))
        assertTrue(text.contains("161 MiB"))
        assertFalse(diagnostics.interpreterPassed)
        diagnostics.clear()
        assertThrows(IllegalStateException::class.java) { diagnostics.export(report) }
    }

    @Test fun repeatingOrCancellingInterpreterInvalidatesEarlierResults() {
        val diagnostics = Diagnostics()
        val pass = Measurement(Measurement.Status.PASSED, 20, 37, false)
        diagnostics.record(TestMode.INTERPRETER, pass)
        diagnostics.record(TestMode.DYNAREC, pass)
        assertTrue(diagnostics.interpreterPassed)
        diagnostics.record(TestMode.INTERPRETER, Measurement(Measurement.Status.CANCELLED))
        assertFalse(diagnostics.interpreterPassed)
        assertEquals("sem teste", diagnostics.states()[TestMode.DYNAREC])
    }
}
