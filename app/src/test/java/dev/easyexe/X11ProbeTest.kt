package dev.easyexe

import dev.easyexe.service.runtime.X11Probe
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class X11ProbeTest {
    @Test fun refusesInvalidKeysBeforeConnecting() {
        for (bad in listOf("", "a".repeat(31), "z".repeat(32), "0".repeat(33))) {
            assertThrows(IllegalArgumentException::class.java) { X11Probe.run(bad) }
        }
    }

    @Test fun privateDisplayDeniesWrongCookieAndMapsAuthenticatedWindow() {
        val path = System.getenv("EASYEXE_TEST_XAUTHORITY")
        assumeTrue(path != null)
        // Only the one-record file created by experiments/wine/x11-server.py --xvfb.
        val key = File(requireNotNull(path)).readBytes().takeLast(16).joinToString("") { "%02x".format(it) }
        val wrong = (if (key.first() == '0') "1" else "0") + key.drop(1)
        assertThrows(IllegalStateException::class.java) { X11Probe.run(wrong) }
        assertTrue(X11Probe.run(key).contains("1024×720"))
        assertTrue(!X11Probe.findEditor(key))
    }
}
