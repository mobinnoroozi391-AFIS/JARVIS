package com.jarvis.assistant.ai

import com.jarvis.assistant.memory.JarvisMemory
import com.jarvis.assistant.memory.MemoryKind

sealed interface AssistantOutcome {
    data class Answer(val text: String, val source: String) : AssistantOutcome
    data class Failed(val reason: String) : AssistantOutcome
}

/**
 * Keeps the latency-sensitive path separate: deterministic Android actions should be attempted
 * before any remote model call. Unknown requests are sent to AI routing without blocking UI.
 */
class AssistantOrchestrator(
    private val router: AiRouter,
    private val memory: JarvisMemory
) {
    suspend fun answerUnknownCommand(command: String): AssistantOutcome {
        val context = memory.read().take(12).joinToString("\n") { "- ${it.text}" }
        val prompt = buildString {
            append("User request: ").append(command)
            if (context.isNotBlank()) append("\nRelevant saved context (may be incomplete):\n").append(context)
            append("\nIf this requires device action, explain the required tool/action clearly. Never claim execution.")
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
