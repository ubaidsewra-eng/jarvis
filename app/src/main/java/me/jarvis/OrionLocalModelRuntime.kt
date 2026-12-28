package me.jarvis

import android.content.Context
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * One-model-at-a-time local inference manager. Keeping only one model loaded
 * avoids trying to hold three ~1.1 GB models in phone RAM simultaneously.
 */
object OrionLocalModelRuntime {
    private val lock = Mutex()
    private var engine: InferenceEngine? = null
    private var loadedPath: String? = null

    suspend fun generate(
        context: Context,
        modelPath: String,
        systemPrompt: String,
        prompt: String,
        onPartial: (String) -> Unit = {}
    ): String = lock.withLock {
        val ai = engine ?: AiChat.getInferenceEngine(context.applicationContext).also { engine = it }

        if (ai.state.value is InferenceEngine.State.Uninitialized ||
            ai.state.value is InferenceEngine.State.Initializing) {
            withTimeout(120_000L) {
                ai.state.first { it is InferenceEngine.State.Initialized || it is InferenceEngine.State.Error }
            }
        }
        val current = ai.state.value
        if (current is InferenceEngine.State.Error) {
            throw IllegalStateException("Native AI engine is in an error state: ${current.exception.message}", current.exception)
        }

        if (loadedPath != modelPath || ai.state.value !is InferenceEngine.State.ModelReady) {
            if (ai.state.value is InferenceEngine.State.ModelReady) ai.cleanUp()
            ai.loadModel(modelPath)
            ai.setSystemPrompt(systemPrompt)
            loadedPath = modelPath
        }

        val output = StringBuilder()
        ai.sendUserPrompt(prompt, 256).collect { token ->
            output.append(token)
            onPartial(output.toString())
        }
        output.toString().ifBlank { throw IllegalStateException("The local model returned an empty answer.") }
    }

    fun unload() {
        val ai = engine ?: return
        if (ai.state.value is InferenceEngine.State.ModelReady) ai.cleanUp()
        loadedPath = null
    }
}
