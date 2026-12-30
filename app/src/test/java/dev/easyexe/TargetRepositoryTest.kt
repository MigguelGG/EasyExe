package dev.easyexe

import dev.easyexe.data.Architecture
import dev.easyexe.data.Profile
import dev.easyexe.data.Status
import dev.easyexe.data.TargetRepository
import dev.easyexe.service.MockRunner
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream

class TargetRepositoryTest {
    @get:Rule val folder = TemporaryFolder()
    private fun repository() = TargetRepository(folder.root).also { it.load() }

    @Test fun restartRestoresLibraryAndWorkspace() {
        val repo = repository()
        assertTrue(File(folder.root, "Workspace").isDirectory)
        val first = repo.importFile("editor.EXE") { "original".byteInputStream() }.targets.single()
        assertEquals(Profile.SAFE, first.profile)
        assertEquals(Architecture.AUTO, first.architecture)
        assertEquals(File(folder.root, "prefixes/${first.id}"), File(first.prefix))
        assertEquals("original", File(first.path).readText())
        repo.configure(first.id, Profile.DEVEASY, Architecture.X64)
        repo.setDefault(Profile.OPTIMIZED)
        val next = repo.importFile("tool.MsI") { "second".byteInputStream() }
        assertEquals(Profile.OPTIMIZED, next.targets.first().profile)
        assertEquals(Profile.DEVEASY, next.targets.last().profile)
        assertEquals(Architecture.X64, next.targets.last().architecture)
        assertEquals(next, TargetRepository(folder.root).load())
    }

    @Test fun duplicateNamesHaveIndependentPrefixesAndDeletionIsLocal() {
        val repo = repository()
        val original = folder.newFile("setup.exe").apply { writeText("sample") }
        val a = repo.importFile(original.name) { original.inputStream() }.targets.single()
        val b = repo.importFile("../../setup.exe") { original.inputStream() }.targets.first()
        assertEquals(a.name, b.name)
        assertNotEquals(a.prefix, b.prefix)
        assertEquals(File(b.prefix), File(b.path).parentFile)
        assertTrue(repo.delete(a.id).second)
        assertFalse(File(a.prefix).exists())
        assertTrue(original.exists())
        assertEquals("sample", File(b.path).readText())
        assertEquals(listOf(b), repository().load().targets)
    }

    @Test fun invalidOrInterruptedCopyLeavesNoRecordOrPrefix() {
        val repo = repository()
        assertThrows(IllegalArgumentException::class.java) {
            repo.importFile("setup.exe.txt") { error("Não deveria abrir o arquivo") }
        }
        assertThrows(IllegalArgumentException::class.java) {
            repo.importFile("empty.msi") { "".byteInputStream() }
        }
        assertThrows(IOException::class.java) {
            repo.importFile("interrupted.exe") {
                object : InputStream() {
                    var remaining = 1024
                    override fun read(): Int = if (remaining-- > 0) 1 else throw IOException("Interrompido")
                }
            }
        }
        assertTrue(File(folder.root, "prefixes").listFiles()!!.isEmpty())
        assertTrue(repository().load().targets.isEmpty())
    }

    @Test fun simulationOnlyEmitsEventsAndStatusPersists() {
        val repo = repository()
        val item = repo.importFile("test.msi") { "untouched".byteInputStream() }.targets.single()
        val events = MockRunner().run(item)
        assertTrue(events.first().message.contains("MOCK"))
        assertEquals(0, events.last().exitCode)
        assertEquals("untouched", File(item.path).readText())
        repo.markSimulated(item.id)
        assertEquals(Status.SIMULATED, repository().load().targets.single().status)
    }

    @Test fun corruptIndexIsNotOverwritten() {
        val index = folder.newFile("library.json").apply { writeText("{") }
        assertThrows(org.json.JSONException::class.java) { repository() }
        assertEquals("{", index.readText())
    }
}
