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
        onPartial: (String) -> Unit = {},
        onStatus: (String) -> Unit = {}
    ): String = lock.withLock {
        onStatus("Starting the local AI engine…")
        val ai = engine ?: AiChat.getInferenceEngine(context.applicationContext).also { engine = it }

        if (ai.state.value is InferenceEngine.State.Uninitialized ||
            ai.state.value is InferenceEngine.State.Initializing) {
            onStatus("Initializing native AI engine…")
            withTimeout(120_000L) {
                ai.state.first { it is InferenceEngine.State.Initialized || it is InferenceEngine.State.Error }
            }
        }
        var current = ai.state.value
        if (current is InferenceEngine.State.Error) {
            // A failed generation can leave the native engine in Error. Reset it
            // when a model had previously loaded; do not mask native-library init failures.
            if (loadedPath == null) {
                throw IllegalStateException("Native AI engine failed: ${current.exception.message}", current.exception)
            }
            onStatus("Recovering the local AI engine after an earlier error…")
            ai.cleanUp()
            loadedPath = null
            current = ai.state.value
        }

        if (loadedPath != modelPath || current !is InferenceEngine.State.ModelReady) {
            if (current is InferenceEngine.State.ModelReady) {
                onStatus("Switching the local model…")
                ai.cleanUp()
            }
            onStatus("Loading the downloaded model. First load can take a few minutes…")
            ai.loadModel(modelPath)
            onStatus("Preparing the model for your message…")
            ai.setSystemPrompt(systemPrompt)
            loadedPath = modelPath
        }

        onStatus("Generating a reply on your phone…")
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
