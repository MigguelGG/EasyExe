package dev.easyexe

import dev.easyexe.service.runtime.GraphicsPack
import dev.easyexe.service.runtime.GraphicsSession
import dev.easyexe.service.runtime.RuntimeStorage
import dev.easyexe.service.runtime.WineVersion
import dev.easyexe.service.runtime.digest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GraphicsPackTest {
    @get:Rule val folder = TemporaryFolder()

    private fun archive(name: String, contents: String) = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use {
            it.putNextEntry(ZipEntry(name))
            it.write(contents.toByteArray())
        }
    }.toByteArray().inputStream()

    @Test fun boundedInstallationRejectsCorruptionAndNeverEscapes() {
        val pack = GraphicsPack(("${"abc".byteInputStream().digest()} 3 sample.dll").byteInputStream())
        val storage = RuntimeStorage(folder.newFolder("shared"), folder.newFolder("cache")) { Long.MAX_VALUE }
        val root = storage.graphicsDirectory()
        for ((name, body) in listOf("../out" to "abc", "sample.dll" to "abd", "sample.dll" to "abcd")) {
            assertThrows(IllegalStateException::class.java) { pack.install(root, storage) { archive(name, body) } }
            assertFalse(storage.hasGraphics())
            assertFalse(root.parentFile!!.resolve("out").exists())
        }
        pack.install(root, storage) { archive("sample.dll", "abc") }
        assertTrue(root.isDirectory)
        pack.verify(root)
        val file = root.resolve("sample.dll")
        Files.delete(file.toPath())
        val external = folder.newFile("external").apply { writeText("abc") }
        Files.createSymbolicLink(file.toPath(), external.toPath())
        assertThrows(IllegalStateException::class.java) { pack.verify(root) }
        storage.clearOptionalData()
        assertEquals("abc", external.readText())
    }

    @Test fun seedPreservesDocumentsAndBindsAuthorityToTheSession() {
        val source = folder.newFolder("source")
        for (name in listOf("system.reg", "user.reg", "userdef.reg", "timestamp")) source.resolve(name).writeText(name)
        val session = GraphicsSession(source, 1234, ByteArray(16) { it.toByte() })
        val prefix = folder.newFolder("prefix")
        val drive = prefix.resolve("drive_c").apply { mkdir() }
        session.seed(prefix)
        val original = session.fingerprint(prefix)
        drive.resolve("editor.txt").writeText("minha edição")
        prefix.resolve("user.reg").writeText("saved")
        session.seed(prefix)
        assertNotEquals(original, session.fingerprint(prefix))
        assertEquals("minha edição", drive.resolve("editor.txt").readText())
        assertEquals("saved", prefix.resolve("user.reg").readText())
        val temp = folder.newFolder("temp")
        val env = session.environment(WineVersion(folder.root), temp)
        assertEquals(":1234", env["DISPLAY"])
        assertEquals(temp.resolve("icons").path, env["XCURSOR_PATH"])
        assertTrue(temp.resolve("icons").isDirectory)
        val bytes = temp.resolve("Xauthority").readBytes()
        assertEquals(48, bytes.size)
        assertEquals("1234", String(bytes, 6, 4))
        assertArrayEquals(ByteArray(16) { it.toByte() }, bytes.takeLast(16).toByteArray())
    }
}
