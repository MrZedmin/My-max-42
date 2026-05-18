package com.max.agent.models

import ai.nexa.core.LlmWrapper
import ai.nexa.core.LlmCreateInput
import ai.nexa.core.ModelConfig
import ai.nexa.core.GenerationConfig
import ai.nexa.core.ChatMessage
import android.content.Context
import kotlinx.coroutines.flow.Flow

/**
 * Dual-model manager using NEXA SDK.
 *
 * Two GGUF models, warm-swapped by releasing one LlmWrapper and loading the other.
 * Default backend: CPU (device_id = null, nGpuLayers = 0).
 * GPU: device_id = "GPUOpenCL", nGpuLayers = 999.
 * NPU: requires .nexa format + license key; reserved for future.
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

    private var activeWrapper: LlmWrapper? = null
    private var backend: Backend = Backend.CPU

    fun setBackend(newBackend: Backend) {
        backend = newBackend
    }

    private fun modelPath(modelFile: String): String {
        return "${context.filesDir}/$MODEL_DIR/$modelFile"
    }

    private fun buildCreateInput(modelFile: String, slot: ModelSlot): LlmCreateInput {
        val ctxSize = when (slot) {
            ModelSlot.Everyday -> 4096
            ModelSlot.Coding -> 8192
        }
        return LlmCreateInput(
            model_name = "",
            model_path = modelPath(modelFile),
            config = ModelConfig(
                nCtx = ctxSize,
                nGpuLayers = if (backend == Backend.GPU) 999 else 0
            ),
            plugin_id = "cpu_gpu",
            device_id = if (backend == Backend.GPU) "GPUOpenCL" else null
        )
    }

    fun isModelFilePresent(modelFile: String): Boolean {
        return java.io.File(modelPath(modelFile)).exists()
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

        val input = buildCreateInput(modelFile, slot)
        LlmWrapper.builder()
            .llmCreateInput(input)
            .build()
            .onSuccess { wrapper ->
                activeWrapper = wrapper
                currentState = ModelState(
                    slot = slot,
                    isLoaded = true,
                    modelName = modelFile,
                    backend = backend
                )
            }
            .onFailure { error ->
                currentState = ModelState()
                onError("Failed to load ${slot}: ${error.message}")
            }
    }

    fun releaseCurrent() {
        activeWrapper = null
        currentState = ModelState()
    }

    fun generateStream(
        messages: List<ChatMessage>,
        onToken: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val wrapper = activeWrapper
        if (wrapper == null) {
            onError("No model loaded.")
            return
        }
        try {
            wrapper.generateStreamFlow(messages.toTypedArray(), GenerationConfig())
                .collect { result ->
                    onToken(result)
                }
        } catch (e: Exception) {
            onError("Generation error: ${e.message}")
        }
    }

    fun swapModel(targetSlot: ModelSlot, onError: (String) -> Unit) {
        releaseCurrent()
        loadModel(targetSlot, onError)
    }
}
