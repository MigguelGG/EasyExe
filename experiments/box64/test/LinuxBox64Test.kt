package dev.easyexe

import dev.easyexe.service.runtime.ProcessRunner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Linux ARM64/glibc lab only. Neither the adapter nor its inputs ship in EasyExe. */
class LinuxBox64Test {
    @get:Rule val temp = TemporaryFolder()

    @Test fun linuxX64ViaArm64Box64() {
        val lab = File(requireNotNull(System.getProperty("box64.lab"))).absoluteFile
        val command = listOf(
            requireNotNull(System.getProperty("probe.qemu")), "-L", lab.resolve("usr/aarch64-linux-gnu").path,
            "-E", "BOX64_DYNAREC=0", "-E", "BOX64_LOG=1",
            lab.resolve("usr/bin/box64").path, lab.resolve("probe-x86_64").path,
        )
        val result = runBlocking { ProcessRunner(15_000).run(command, temp.root) }
        println(result)
        assertFalse(result.timedOut)
        assertTrue(result.stdout.lineSequence().any { it == "easyexe-x86_64/1" })
        assertEquals(37, result.exitCode)
    }
}
