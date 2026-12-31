package com.jarvis.assistant.ai

import com.jarvis.assistant.AndroidToolExecutor
import com.jarvis.assistant.memory.MemoryKind
import com.jarvis.assistant.memory.MemoryRepository
import org.json.JSONObject

sealed interface AssistantOutcome {
    data class Answer(val text: String, val source: String) : AssistantOutcome
    data class Failed(val reason: String) : AssistantOutcome
}

/** Model-directed tool loop with a strict allow-list and verified Android results. */
class AssistantOrchestrator(
    private val router: AiRouter,
    private val memory: MemoryRepository,
    private val tools: AndroidToolExecutor
) {
    suspend fun answerUnknownCommand(command: String): AssistantOutcome {
        val recent = memory.recent(12)
        val context = recent.joinToString("\n") { "- [" + it.kind + "] " + it.text }
        var prompt = buildString {
            append("You are JARVIS, a bilingual personal AI agent. Understand intent; do not match fixed command phrases.")
            append("\nAvailable Android tools: open_app {app:string}; web_search {query:string}; open_url {url:string}; dial_number {number:string}; open_settings {}; choose_file {mime_type?:string}; share_text {text:string}.")
            append("\nWhen a tool is needed, return exactly one JSON object: {\"tool\":\"tool_name\",\"args\":{...}}. Otherwise answer normally in the user language.")
            append("\nNever claim an action succeeded until the tool returns SUCCESS. Never claim a message was sent; share_text only opens a share sheet.")
            append("\nUser request: ").append(command)
            if (context.isNotBlank()) append("\nRelevant saved memory:\n").append(context)
        }
        var source = "AI"
        repeat(3) {
            val result = router.answer(prompt)
            if (result.isFailure) return AssistantOutcome.Failed(result.exceptionOrNull()?.message ?: "AI unavailable.")
            val reply = result.getOrThrow()
            source = reply.provider
            val raw = reply.text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (json == null || !json.has("tool")) {
                memory.remember("User: " + command, MemoryKind.SHORT_TERM)
                memory.remember("JARVIS: " + reply.text, MemoryKind.SHORT_TERM)
                return AssistantOutcome.Answer(reply.text, source)
            }
            val toolResult = tools.execute(json.optString("tool"), json.optJSONObject("args") ?: JSONObject())
            prompt = if (toolResult.startsWith("ERROR:")) {
                "Android tool execution failed: " + toolResult + "\nExplain the limitation honestly or choose another available tool. Do not claim success."
            } else {
                "Android tool execution result: " + toolResult + "\nNow respond naturally in the user language. Do not repeat the same action."
            }
        }
        return AssistantOutcome.Failed("The agent reached its tool-call limit before producing a final answer.")
    }
}