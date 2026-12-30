package dev.easyexe

import dev.easyexe.service.Releases
import dev.easyexe.service.runtime.ProcessResult
import dev.easyexe.service.runtime.WineVersion
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException

class ReleasesTest {
    private fun release(tag: String, draft: Boolean = false, pre: Boolean = false) =
        Releases.check("0.2.9") {
            Releases.Response(200, """{"draft":$draft,"prerelease":$pre,"tag_name":"$tag","html_url":"https://example.org"}""")
        }

    @Test fun onlyOfficialNewerStableTagsCanOpen() {
        assertEquals("https://github.com/MigguelGG/EasyExe/releases/tag/v0.2.10", release("v0.2.10").page)
        assertNotNull(release("v1.0.0").page)
        for (tag in listOf("v0.2.9", "v0.1.99", "v1.0.0-beta", "v1.0.0/..", "other", "v01.0.0")) {
            assertNull(release(tag).page)
        }
        assertNull(release("v1.0.0", draft = true).page)
        assertNull(release("v1.0.0", pre = true).page)
    }

    @Test fun handlesPrivateEmptyRateLimitedBrokenAndOfflineResponses() {
        for (code in listOf(404, 403, 429, 500, 301, 200)) {
            val result = Releases.check("0.2.4") { Releases.Response(code, "invalid") }
            assertNull(result.page)
            if (code == 404) assertTrue(result.message.contains("privado"))
        }
        assertNull(Releases.check("0.2.4") { throw IOException() }.page)
        assertNull(Releases.check("0.2.4") { throw SocketTimeoutException() }.page)
        assertThrows(IOException::class.java) { Releases.readBounded(ByteArray(262145).inputStream()) }
    }

    @Test fun loaderSuccessNeedsVersionInterpreterAndZeroExit() {
        val test = WineVersion(File("."))
        val result = ProcessResult("wine-10.0 (Debian 10.0~repack-6)\n", "EasyExe: interpreter\n", 0, false)
        assertTrue(test.accepts(result))
        assertFalse(test.accepts(result.copy(stdout = "wine-10.0\n")))
        assertFalse(test.accepts(result.copy(exitCode = 1)))
        assertFalse(test.accepts(result.copy(timedOut = true)))
        assertFalse(test.accepts(result.copy(stderr = "")))
    }
}
