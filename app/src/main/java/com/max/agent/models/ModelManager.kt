package com.max.agent.models

import android.content.Context
import com.nexa.sdk.LlmWrapper
import com.nexa.sdk.bean.ChatMessage
import com.nexa.sdk.bean.GenerationConfig
import com.nexa.sdk.bean.LlmCreateInput
import com.nexa.sdk.bean.LlmStreamResult
import com.nexa.sdk.bean.ModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

class ModelManager(private val context: Context) {

    enum class ModelSlot(val fileName: String, val displayName: String) {
        Everyday(
            "Qwen3-4B-Instruct-abliterated-Q4_K_M.gguf",
            "Qwen3-4B (Everyday)"
        ),
        Coding(
            "Qwen2.5-Coder-7B-Instruct-abliterated-Q4_K_M.gguf",
            "Qwen2.5-Coder-7B (Coding)"
        )
    }

    data class ModelState(
        val isLoaded: Boolean = false,
        val isLoading: Boolean = false,
        val modelName: String = "",
        val error: String? = null
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _currentState = MutableStateFlow(ModelState())
    val currentState: StateFlow<ModelState> = _currentState

    private var wrapper: LlmWrapper? = null

    private fun modelFile(slot: ModelSlot): File =
        File(context.filesDir, "models/${slot.fileName}")

    fun loadModel(slot: ModelSlot, onComplete: (Boolean) -> Unit = {}) {
        releaseCurrent()
        _currentState.value = ModelState(isLoading = true, modelName = slot.displayName)
        scope.launch {
            val file = modelFile(slot)
            if (!file.exists()) {
                _currentState.value = ModelState(
                    error = "Model not found: ${slot.fileName}\nPlace it in: ${context.filesDir}/models/"
                )
                onComplete(false)
                return@launch
            }
            LlmWrapper.builder()
                .llmCreateInput(
                    LlmCreateInput(
                        model_name = "",
                        model_path = file.absolutePath,
                        config = ModelConfig(
                            nCtx = 4096,
                            nGpuLayers = 0,
                            max_tokens = 2048
                        ),
                        plugin_id = "cpu_gpu",
                        device_id = null
                    )
                )
                .build()
                .onSuccess { w ->
                    wrapper = w
                    _currentState.value = ModelState(isLoaded = true, modelName = slot.displayName)
                    onComplete(true)
                }
                .onFailure { e ->
                    _currentState.value = ModelState(error = "Load failed: ${e.message}")
                    onComplete(false)
                }
        }
    }

    suspend fun applyChatTemplate(messages: List<ChatMessage>): String? =
        wrapper
            ?.applyChatTemplate(messages.toTypedArray(), null, false)
            ?.getOrNull()
            ?.formattedText

    fun generateStreamFlow(prompt: String, maxTokens: Int = 2048): Flow<LlmStreamResult> {
        val w = wrapper ?: error("No model loaded")
        return w.generateStreamFlow(prompt, GenerationConfig(maxTokens = maxTokens))
    }

    suspend fun stopStream() {
        wrapper?.stopStream()
    }

    fun releaseCurrent() {
        wrapper?.destroy()
        wrapper = null
        val s = _currentState.value
        if (s.isLoaded || s.isLoading || s.error != null) {
            _currentState.value = ModelState()
        }
    }
}
