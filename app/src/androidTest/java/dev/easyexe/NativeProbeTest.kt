package dev.easyexe

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.easyexe.service.runtime.androidRuntime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Must run under the installed app UID on Android ARM64, never through adb shell. */
@RunWith(AndroidJUnit4::class)
class NativeProbeTest {
    @Test fun installedArm64Process() = runBlocking {
        val runtime = androidRuntime(InstrumentationRegistry.getInstrumentation().targetContext)
        val report = runtime.inspect()
        assertTrue(report.toString(), report.device.supportsArm64 && report.probe.verified)
        val result = runtime.runProbe()
        assertTrue(result.events.toString(), result.passed)
        assertEquals(42, result.events.last().exitCode)
    }
}
