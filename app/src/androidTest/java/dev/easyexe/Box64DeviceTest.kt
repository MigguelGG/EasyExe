package dev.easyexe

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.easyexe.service.runtime.ProbeResult
import dev.easyexe.service.runtime.androidRuntime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise the PackageManager installation and private data under the app UID. */
@RunWith(AndroidJUnit4::class)
class Box64DeviceTest {
    private val runtime = androidRuntime(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test fun installedBox64Interpreter() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("box64") == "true")
        prepareAndRunInterpreter()
    }

    @Test fun installedBox64DynarecAfterInterpreter() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("box64Dynarec") == "true")
        prepareAndRunInterpreter()
        assertGuest(runtime.runBox64(dynarec = true))
    }

    @Test fun installedDynamicUnix() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("unix") == "true")
        prepareAndRunInterpreter()
        val result = runtime.runUnix()
        assertTrue(result.events.toString(), result.passed)
        assertEquals(38, result.events.last().exitCode)
    }

    private suspend fun prepareAndRunInterpreter() {
        val installed = runtime.inspect()
        assertTrue(installed.toString(), installed.device.supportsArm64 && installed.box64.verified)
        runtime.prepareBox64()
        val prepared = runtime.inspect()
        assertTrue(prepared.toString(), prepared.prepared)
        assertGuest(runtime.runBox64(dynarec = false))
    }

    private fun assertGuest(result: ProbeResult) {
        assertTrue(result.events.toString(), result.passed)
        assertEquals(37, result.events.last().exitCode)
        assertTrue(result.events.toString(), result.events.any { it.message.endsWith("easyexe-x86_64/1") })
    }
}
