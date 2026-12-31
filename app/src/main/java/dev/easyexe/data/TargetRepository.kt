package dev.easyexe.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.FileVisitResult
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.UUID

/** Acesso serializado pelo ViewModel. Os caminhos são relativos à instalação atual. */
class TargetRepository(private val root: File) {
    val workspace = File(root, "Workspace")
    private val prefixes = File(root, "prefixes")
    private val index = File(root, "library.json")
    private var library: Library? = null

    fun load(): Library {
        require(workspace.isDirectory || workspace.mkdirs()) { "Falha ao criar Workspace." }
        require(prefixes.isDirectory || prefixes.mkdirs()) { "Falha ao criar prefixes." }
        val result = if (!index.exists()) Library() else {
            val json = JSONObject(index.readText())
            val records = json.getJSONArray("targets")
            Library(
                targets = List(records.length()) { i ->
                    val item = records.getJSONObject(i)
                    val id = item.getString("id")
                    require(UUID.fromString(id).toString() == id)
                    target(id, item.getString("name"), Profile.valueOf(item.getString("profile")))
                        .copy(
                            architecture = Architecture.valueOf(item.getString("architecture")),
                            status = Status.valueOf(item.getString("status")),
                        )
                },
                defaultProfile = Profile.valueOf(json.getString("defaultProfile")),
            )
        }
        library = result
        return result
    }

    private fun target(id: String, name: String, profile: Profile): Target {
        val ext = name.substringAfterLast('.', "").lowercase()
        require(ext == "exe" || ext == "msi") { "Selecione um arquivo .exe ou .msi." }
        val prefix = File(prefixes, id)
        // Nomes fornecidos por um provedor SAF são apenas metadados.
        return Target(id, name, File(prefix, "target.$ext").path, prefix.path, profile)
    }

    fun importFile(displayName: String, open: () -> InputStream): Library {
        val current = checkNotNull(library)
        val name = displayName.substringAfterLast('/').substringAfterLast('\\')
            .filterNot { it.isISOControl() }.trim()
        val item = target(UUID.randomUUID().toString(), name, current.defaultProfile)
        val dir = File(item.prefix)
        check(dir.mkdir()) { "Falha ao criar o prefixo." }
        try {
            open().use { input ->
                FileOutputStream(item.path).use { output ->
                    require(input.copyTo(output) > 0) { "O arquivo está vazio." }
                    output.fd.sync()
                }
            }
            return save(current.copy(targets = listOf(item) + current.targets))
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    fun configure(id: String, profile: Profile, architecture: Architecture) =
        update(id) { it.copy(profile = profile, architecture = architecture) }

    fun markConsole(id: String, ok: Boolean) = update(id) {
        it.copy(status = if (ok) Status.CONSOLE_OK else Status.CONSOLE_FAILED)
    }

    fun markSimulated(id: String) = update(id) { it.copy(status = Status.SIMULATED) }

    private fun update(id: String, change: (Target) -> Target): Library {
        val current = checkNotNull(library)
        require(current.targets.any { it.id == id }) { "Item não encontrado." }
        return save(current.copy(targets = current.targets.map { if (it.id == id) change(it) else it }))
    }

    fun setDefault(profile: Profile): Library {
        require(profile != Profile.DEVEASY)
        return save(checkNotNull(library).copy(defaultProfile = profile))
    }

    fun delete(id: String): Pair<Library, Boolean> {
        val current = checkNotNull(library)
        val item = current.targets.single { it.id == id }
        val next = save(current.copy(targets = current.targets - item))
        // C: and the shared Wine modules are symlinks. Never recurse through them.
        val removed = runCatching {
            Files.walkFileTree(File(item.prefix).toPath(), object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.delete(file)
                    return FileVisitResult.CONTINUE
                }
                override fun postVisitDirectory(dir: Path, exc: java.io.IOException?): FileVisitResult {
                    if (exc != null) throw exc
                    Files.delete(dir)
                    return FileVisitResult.CONTINUE
                }
            })
        }.isSuccess
        return next to removed
    }

    private fun save(next: Library): Library {
        val records = JSONArray()
        next.targets.forEach { item ->
            records.put(JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("profile", item.profile.name)
                put("architecture", item.architecture.name)
                put("status", item.status.name)
            })
        }
        val json = JSONObject().put("defaultProfile", next.defaultProfile.name).put("targets", records)
        val temp = File.createTempFile("library", ".tmp", root)
        try {
            FileOutputStream(temp).use {
                it.write(json.toString().toByteArray())
                it.fd.sync()
            }
            Files.move(temp.toPath(), index.toPath(), ATOMIC_MOVE)
        } finally {
            temp.delete()
        }
        library = next
        return next
    }
}
