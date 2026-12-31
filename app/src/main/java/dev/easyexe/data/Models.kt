package dev.easyexe.data

enum class Profile { SAFE, OPTIMIZED, DEVEASY }
enum class Architecture(val label: String) { AUTO("Auto"), X86("x86"), X64("x64") }
enum class Status(val label: String) { IMPORTED("Importado"), SIMULATED("Simulado"), CONSOLE_OK("Console · 0"), CONSOLE_FAILED("Console · verificar") }

data class Target(
    val id: String,
    val name: String,
    val path: String,
    val prefix: String,
    val profile: Profile,
    val architecture: Architecture = Architecture.AUTO,
    val status: Status = Status.IMPORTED,
)

data class Library(
    val targets: List<Target> = emptyList(),
    val defaultProfile: Profile = Profile.SAFE,
)

data class Event(
    val message: String,
    val exitCode: Int? = null,
    val error: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
)
