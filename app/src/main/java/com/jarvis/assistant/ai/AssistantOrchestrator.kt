package com.jarvis.assistant.ai

import com.jarvis.assistant.memory.MemoryKind
import com.jarvis.assistant.memory.MemoryRepository

sealed interface AssistantOutcome {
    data class Answer(val text: String, val source: String) : AssistantOutcome
    data class Failed(val reason: String) : AssistantOutcome
}

/** Main conversation uses Room as its single durable memory source. */
class AssistantOrchestrator(
    private val router: AiRouter,
    private val memory: MemoryRepository
) {
    suspend fun answerUnknownCommand(command: String): AssistantOutcome {
        val recent = memory.recent(12)
        val context = recent.joinToString("\n") { "- [${it.kind}] ${it.text}" }
        val prompt = buildString {
            append("You are JARVIS, a personal assistant. Respond naturally in the user's language.")
            append("\nUser request: ").append(command)
            if (context.isNotBlank()) append("\nRelevant saved memory:\n").append(context)
            append("\nDo not claim to have performed device actions unless a device tool returned verified success.")
        }
        val result = router.answer(prompt)
        return result.fold(
            onSuccess = {
                memory.remember("User: $command", MemoryKind.SHORT_TERM)
                memory.remember("JARVIS: ${it.text}", MemoryKind.SHORT_TERM)
                AssistantOutcome.Answer(it.text, it.provider)
            },
            onFailure = { AssistantOutcome.Failed(it.message ?: "All AI engines unavailable.") }
        )
    }
}
