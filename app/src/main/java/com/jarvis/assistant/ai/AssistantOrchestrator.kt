package com.jarvis.assistant.ai

import com.jarvis.assistant.AndroidToolExecutor
import com.jarvis.assistant.memory.MemoryKind
import com.jarvis.assistant.memory.MemoryRepository
import org.json.JSONArray
import org.json.JSONObject

sealed interface AssistantOutcome {
    data class Answer(val text: String, val source: String) : AssistantOutcome
    data class Failed(val reason: String) : AssistantOutcome
}

/**
 * Model-directed multi-step agent. The original user request and the complete
 * tool history are retained between planning rounds so the model can continue
 * a task instead of forgetting it after the first Android action.
 */
class AssistantOrchestrator(
    private val router: AiRouter,
    private val memory: MemoryRepository,
    private val tools: AndroidToolExecutor
) {
    companion object {
        private const val MAX_TOOL_ACTIONS = 8
        private const val MAX_STEPS_PER_PLAN = 5
    }

    suspend fun answerUnknownCommand(command: String): AssistantOutcome {
        val recent = memory.recent(12)
        val context = recent.joinToString("\n") { "- [" + it.kind + "] " + it.text }
        val history = mutableListOf<String>()
        var source = "AI"
        var actionCount = 0

        var prompt = buildString {
            append("You are JARVIS, a bilingual personal AI agent. Understand the user's complete intent and execute it as a sequence of actions when needed. Do not match fixed command phrases.")
            append("\nAvailable Android tools (only these are currently implemented): open_app {app:string}; web_search {query:string}; open_url {url:string}; dial_number {number:string}; open_settings {}; choose_file {mime_type?:string}; share_text {text:string}.")
            append("\nMULTI-STEP PROTOCOL: If the request needs actions, return one JSON object with a steps array, for example {\\"steps\\":[{\\"tool\\":\\"open_app\\",\\"args\\":{\\"app\\":\\"Telegram\\"}},{\\"tool\\":\\"web_search\\",\\"args\\":{\\"query\\":\\"...\\"}}]}. Each step has tool and args. You may return a single legacy {\\"tool\\":...} object for one action. Do not put prose outside the JSON when requesting tools.")
            append("\nPlan only actions supported by the available tools. open_app only launches an app; it cannot tap buttons, read chats, search inside Telegram, select contacts, or send messages. share_text only opens Android's share sheet and requires the user to select a recipient and confirm. Never pretend those unsupported actions were completed.")
            append("\nYou may request additional steps after seeing tool results. The total limit is $MAX_TOOL_ACTIONS actions. Avoid repeating a successful action.")
            append("\nWhen all requested actions that are possible with these tools are finished, answer naturally in the user's language. Never claim an action succeeded until its tool returns SUCCESS.")
            append("\nOriginal user request: ").append(command)
            if (context.isNotBlank()) append("\nRelevant saved memory:\n").append(context)
        }

        while (actionCount < MAX_TOOL_ACTIONS) {
            val result = router.answer(prompt)
            if (result.isFailure) {
                return if (history.isEmpty()) AssistantOutcome.Failed(result.exceptionOrNull()?.message ?: "AI unavailable.")
                else AssistantOutcome.Answer("بخشی از کار اجرا شد، اما ادامه برنامه‌ریزی ناموفق بود: " + (result.exceptionOrNull()?.message ?: "AI unavailable.") + "\n\nگزارش اجرا:\n" + history.joinToString("\n"), source)
            }
            val reply = result.getOrThrow()
            source = reply.provider
            val raw = reply.text.trim()
                .removePrefix("```json").removePrefix("```")
                .removeSuffix("```").trim()
            val json = extractJson(raw)
            if (json == null || (!json.has("steps") && !json.has("tool"))) {
                memory.remember("User: " + command, MemoryKind.SHORT_TERM)
                memory.remember("JARVIS: " + reply.text, MemoryKind.SHORT_TERM)
                return AssistantOutcome.Answer(reply.text, source)
            }

            val steps = mutableListOf<JSONObject>()
            val array = json.optJSONArray("steps")
            if (array != null) {
                for (i in 0 until minOf(array.length(), MAX_STEPS_PER_PLAN)) {
                    array.optJSONObject(i)?.let { steps += it }
                }
            } else {
                steps += json
            }
            if (steps.isEmpty()) {
                return AssistantOutcome.Failed("AI returned an empty or invalid action plan.")
            }

            val roundResults = mutableListOf<String>()
            for (step in steps) {
                if (actionCount >= MAX_TOOL_ACTIONS) break
                val toolName = step.optString("tool").trim()
                val args = step.optJSONObject("args") ?: JSONObject()
                if (toolName.isBlank()) {
                    roundResults += "ERROR: step has no tool name"
                    continue
                }
                val toolResult = tools.execute(toolName, args)
                actionCount++
                val entry = "Action $actionCount ($toolName): $toolResult"
                history += entry
                roundResults += entry
            }
            prompt = buildString {
                append("Continue the ORIGINAL user request. Do not forget any part of it.")
                append("\nOriginal user request: ").append(command)
                append("\nActions already executed, in order:\n").append(history.joinToString("\n"))
                append("\nBased on these results, decide whether another supported action is required. Do not repeat successful actions. If the task is complete or remaining parts require unsupported in-app UI automation, explain that clearly and return a normal-language final answer. Otherwise return another JSON steps plan using only the listed tools.")
                append("\nRemaining action budget: ").append(MAX_TOOL_ACTIONS - actionCount)
            }
        }

        return AssistantOutcome.Answer(
            "برای جلوگیری از اجرای بی‌پایان، سقف $MAX_TOOL_ACTIONS عملیات رسید.\nگزارش اجرا:\n" + history.joinToString("\n"),
            source
        )
    }

    private fun extractJson(raw: String): JSONObject? {
        runCatching { JSONObject(raw) }.getOrNull()?.let { return it }
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull()
        }
        return null
    }
}
