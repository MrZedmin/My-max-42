package com.max.agent.agency

import com.max.agent.models.ModelManager
import com.nexa.sdk.bean.ChatMessage
import com.nexa.sdk.bean.LlmStreamResult
import kotlinx.coroutines.flow.collect

/**
 * ReAct loop: Reason → Act → Observe → repeat until Final answer.
 *
 * Each iteration:
 *   1. Feed full context (history + steps so far) to the LLM.
 *   2. Parse the LLM output for Thought / Action / Final.
 *   3. If Action → execute via Agency, capture observation.
 *   4. If Final → done.
 *   5. Loop up to [maxSteps] times.
 *
 * This is what enables Max to fix himself, build new tools, and
 * verify results — without any human in the loop.
 */
class AgentLoop(
    private val modelManager: ModelManager,
    private val agency: Agency,
    private val maxSteps: Int = 6
) {

    data class Step(
        val thought: String,
        val action: Agency.Action?,
        val observation: String,
        val stepIndex: Int
    )

    /** Fires on every token during streaming so the UI can show live output. */
    var onToken: ((String) -> Unit)? = null

    /** Fires at the start of each reasoning step (Thought visible). */
    var onStep: ((Step) -> Unit)? = null

    /**
     * Run the full ReAct loop for [userMessage].
     *
     * @param systemPrompt  Already-built system prompt string.
     * @param history       Prior conversation turns (role/content pairs).
     * @param userMessage   The current user utterance.
     * @return              Max's final reply, stripped of internal scaffolding.
     */
    suspend fun run(
        systemPrompt: String,
        history: List<ChatMessage>,
        userMessage: String
    ): String {
        val steps = mutableListOf<Step>()

        for (i in 0 until maxSteps) {
            val prompt = buildPrompt(systemPrompt, history, userMessage, steps)
            val raw = generateFull(prompt)

            val thought     = parseSection(raw, "Thought") ?: raw.lines().firstOrNull() ?: ""
            val finalAnswer = parseSection(raw, "Final")
            val action      = agency.parseAction(raw)

            if (finalAnswer != null) {
                val step = Step(thought, null, finalAnswer, i)
                steps.add(step)
                onStep?.invoke(step)
                return finalAnswer.trim()
            }

            if (action != null) {
                val result      = agency.executeAction(action)
                val observation = when {
                    result.success && result.output.isNotBlank() -> result.output.take(600)
                    result.success                               -> "Done."
                    else                                         -> "Failed: ${result.error}"
                }
                val step = Step(thought, action, observation, i)
                steps.add(step)
                onStep?.invoke(step)
                // Loop — feed observation back to LLM in next round
                continue
            }

            // No action and no Final tag — treat as direct answer
            val step = Step(thought, null, "", i)
            steps.add(step)
            onStep?.invoke(step)
            return thought.trim()
        }

        // Max steps reached — return last observation or thought
        return steps.lastOrNull()?.let {
            if (it.observation.isNotBlank()) it.observation else it.thought
        } ?: "No result after $maxSteps steps."
    }

    // ── Internals ─────────────────────────────────────────────────────────────

    private fun isCodeTask(userMessage: String): Boolean =
        userMessage.contains(Regex("fix|repair|rewrite|compile|script|error|crash|bug|debug|kotlin|java|code|build|patch|source", RegexOption.IGNORE_CASE))

    private fun buildPrompt(
        system: String,
        history: List<ChatMessage>,
        userMessage: String,
        steps: List<Step>
    ): String {
        val sb = StringBuilder()

        // System
        sb.appendLine("[SYSTEM]")
        sb.appendLine(system)
        sb.appendLine()

        // Conversation history (last 6 turns max to save tokens)
        history.takeLast(6).forEach { msg ->
            sb.appendLine("[${msg.role.uppercase()}]")
            sb.appendLine(msg.content)
            sb.appendLine()
        }

        // Current user message
        sb.appendLine("[USER]")
        sb.appendLine(userMessage)
        sb.appendLine()

        // Inject prior steps so Max can see what he already tried
        if (steps.isNotEmpty()) {
            sb.appendLine("[WORK SO FAR]")
            steps.forEach { step ->
                sb.appendLine("Step ${step.stepIndex + 1}:")
                if (step.thought.isNotBlank()) sb.appendLine("  Thought: ${step.thought}")
                if (step.action != null)       sb.appendLine("  Action:  ${step.action.description}")
                if (step.observation.isNotBlank()) sb.appendLine("  Result:  ${step.observation}")
            }
            sb.appendLine()
        }

        // Instruction
        sb.appendLine("[MAX]")
        sb.append("Thought: ")

        return sb.toString()
    }

    private suspend fun generateFull(prompt: String, useCoderIfLoaded: Boolean = false): String {
        val slot = if (useCoderIfLoaded && modelManager.coderState.value.isLoaded)
            ModelManager.Slot.CODER else ModelManager.Slot.EVERYDAY
        val sb = StringBuilder()
        modelManager.generateStreamFlowForSlot(slot, prompt).collect { result ->
            when (result) {
                is LlmStreamResult.Token -> { sb.append(result.text); onToken?.invoke(result.text) }
                else -> {}
            }
        }
        return sb.toString()
    }

    private suspend fun callCoderFor(codePrompt: String): String {
        val coderEntry = modelManager.getCoderEntry()
        val wasLoaded = modelManager.coderState.value.isLoaded
        if (!wasLoaded && coderEntry != null) {
            modelManager.loadSlotAsync(ModelManager.Slot.CODER, coderEntry)
        }
        val result = generateFull(codePrompt, useCoderIfLoaded = true)
        if (!wasLoaded) modelManager.releaseSlot(ModelManager.Slot.CODER)
        return result
    }

    /** Extract the text after a label like "Thought:" or "Final:" */
    private fun parseSection(text: String, label: String): String? {
        val prefix = "$label:"
        val idx = text.indexOf(prefix, ignoreCase = true)
        if (idx == -1) return null
        val rest = text.substring(idx + prefix.length).trim()
        val stopAt = listOf("Thought:", "Final:", "Action:", "<action>")
            .mapNotNull { tag ->
                val pos = rest.indexOf(tag, ignoreCase = true)
                if (pos > 0) pos else null
            }.minOrNull() ?: rest.length
        return rest.substring(0, stopAt).trim().ifBlank { null }
    }
}
