package com.jarvis.assistant.ai

/**
 * Stable process-wide owner for the currently loaded local model.
 * Both the chat router and Compose UI resolve the same engine instance.
 */
class LocalModelSession {
    @Volatile private var current: LocalModelAdapter? = null

    fun activeEngine(): LocalModelEngine? = current?.takeIf { it.isReady }

    @Synchronized
    fun activate(engine: LocalModelAdapter?) {
        val previous = current
        current = engine?.takeIf { it.isReady }
        if (previous != null && previous !== current) {
            runCatching { previous.close() }
        }
    }

    @Synchronized
    fun clear() {
        val previous = current
        current = null
        runCatching { previous?.close() }
    }
}
