package com.max.agent.models

import android.content.Context
import java.io.File

/**
 * Model inference abstraction.
 *
 * No external SDK dependency at compile time. The inference backend
 * is wired at runtime via the InferenceEngine interface.
 * Default implementation: NEXA SDK (plug in when available).
 *
 * Models: two GGUF files stored in {internal_storage}/models/
 */
class ModelManager(private val context: Context) {

    companion object {
        const val EVERYDAY_MODEL = "Qwen3-4B-Instruct-abliterated-Q4_K_M.gguf"
        const val CODING_MODEL = "Qwen2.5-Coder-7B-Instruct-abliterated-Q4_K_M.gguf"
        private const val MODEL_DIR = "models"
    }

    sealed class ModelSlot {
        data object Everyday : ModelSlot()
        data object Coding : ModelSlot()
    }

    enum class Backend { CPU, GPU }

    data class ModelState(
        val slot: ModelSlot? = null,
        val isLoaded: Boolean = false,
        val modelName: String = "",
        val backend: Backend = Backend.CPU
    )

    var currentState: ModelState = ModelState()
        private set

    private var backend: Backend = Backend.CPU
    private var engine: InferenceEngine? = null

    fun setBackend(newBackend: Backend) {
        backend = newBackend
    }

    fun setEngine(newEngine: InferenceEngine) {
        engine = newEngine
    }

    fun modelPath(modelFile: String): String {
        return "${context.filesDir}/$MODEL_DIR/$modelFile"
    }

    fun isModelFilePresent(modelFile: String): Boolean {
        return File(modelPath(modelFile)).exists()
    }

    fun loadModel(slot: ModelSlot, onError: (String) -> Unit) {
        releaseCurrent()

        val modelFile = when (slot) {
            ModelSlot.Everyday -> EVERYDAY_MODEL
            ModelSlot.Coding -> CODING_MODEL
        }

        if (!isModelFilePresent(modelFile)) {
            onError("Model file not found: $modelFile. Place it in ${context.filesDir}/$MODEL_DIR/")
            return
        }

        engine?.loadModel(modelPath(modelFile), backend) {
            it.onSuccess {
                currentState = ModelState(slot = slot, isLoaded = true, modelName = modelFile, backend = backend)
            }.onFailure { error ->
                currentState = ModelState()
                onError("Failed to load ${slot}: ${error.message}")
            }
        } ?: onError("No inference engine set. Install NEXA SDK or compatible engine.")
    }

    fun releaseCurrent() {
        engine?.releaseModel()
        currentState = ModelState()
    }

    fun swapModel(targetSlot: ModelSlot, onError: (String) -> Unit) {
        releaseCurrent()
        loadModel(targetSlot, onError)
    }
}

/**
 * Pluggable inference backend.
 *
 * Implementations:
 * - NexaInferenceEngine (ai.nexa:core)
 * - LlamaCppEngine (llama.cpp via JNI)
 */
interface InferenceEngine {
    fun loadModel(path: String, backend: ModelManager.Backend, callback: (Result<Unit>) -> Unit)
    fun releaseModel()
    suspend fun generate(messages: List<ChatMessage>): Result<String>
    suspend fun generateStream(messages: List<ChatMessage>, onToken: (String) -> Unit): Result<Unit>
}

data class ChatMessage(
    val role: String,
    val content: String
) {
    companion object {
        fun system(content: String) = ChatMessage("system", content)
        fun user(content: String) = ChatMessage("user", content)
        fun assistant(content: String) = ChatMessage("assistant", content)
    }
}
