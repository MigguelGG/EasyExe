package dev.easyexe.service

import dev.easyexe.data.Event
import dev.easyexe.data.Target

class MockRunner {
    fun run(target: Target) = listOf(
        Event("MOCK  ${target.name} · ${target.profile} · ${target.architecture.label}"),
        Event("Simulação concluída. Nenhum processo iniciado.", exitCode = 0),
    )
}
