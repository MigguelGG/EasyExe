package dev.easyexe.service.runtime

import dev.easyexe.data.Target
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.UUID

/** Only the private, immutable-by-convention import path is a launch candidate.
 * PE inspection selects a subsystem. It cannot establish that an executable is safe. */
internal enum class WindowsSubsystem {
    CONSOLE, WINDOW;

    companion object {
        fun inspect(file: File): WindowsSubsystem {
            require(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) { "EXE ausente ou redirecionado." }
            return RandomAccessFile(file, "r").use { input ->
                fun word() = java.lang.Short.reverseBytes(input.readShort()).toInt() and 0xffff
                require(input.length() >= 64 && word() == 0x5a4d) { "Cabeçalho MZ inválido." }
                input.seek(60)
                val pe = Integer.reverseBytes(input.readInt()).toLong()
                require(pe >= 64 && pe + 24 <= input.length()) { "Cabeçalho PE fora do arquivo." }
                input.seek(pe)
                require(input.readInt() == 0x50450000 && word() == 0x8664) { "Requer Windows x64 (AMD64)." }
                val sections = word()
                input.seek(pe + 20)
                val optional = word()
                val flags = word()
                require(sections in 1..96 && optional >= 112 &&
                    pe + 24 + optional + sections * 40 <= input.length() &&
                    flags and 0x2002 == 2 && word() == 0x20b) { "Esperado um executável PE32+ x64." }
                input.seek(pe + 24 + 68)
                when (word()) {
                    3 -> CONSOLE
                    2 -> WINDOW
                    else -> error("Subsistema Windows não suportado.")
                }
            }
        }
    }
}

internal class WindowsProgram private constructor(val directory: File, val executable: File) {
    companion object {
        const val NOTEPAD_SHA = "c6086336a827a9852ee5cf6f46ffb7b1fccf82f194132a0c8a217d1240654f9f"
        fun fromImport(files: File, target: Target, notepad: Boolean = false): WindowsProgram {
            require(UUID.fromString(target.id).toString() == target.id)
            val root = files.resolve("prefixes")
            val dir = root.resolve(target.id)
            val exe = dir.resolve("target.exe")
            require(Files.isDirectory(root.toPath(), NOFOLLOW_LINKS) &&
                Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS) &&
                target.path == exe.path && target.prefix == dir.path) { "Importação EXE inválida." }
            if (notepad) {
                check(WindowsSubsystem.inspect(exe) == WindowsSubsystem.WINDOW &&
                    exe.inputStream().use { it.digest() } == NOTEPAD_SHA) {
                    "Selecione o Notepad2 portátil 4.2.25 x64 original."
                }
            } else check(WindowsSubsystem.inspect(exe) == WindowsSubsystem.CONSOLE) {
                "PE gráfico x64 · use NOTEPAD2 X64 em CONFIG para o teste gráfico."
            }
            return WindowsProgram(dir, exe)
        }
    }
}
