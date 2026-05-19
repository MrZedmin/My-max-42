package com.max.agent.selffix

import com.max.agent.agency.AgentLoop
import com.max.agent.models.ModelManager
import com.max.agent.terminal.TerminalEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Autonomous self-healing engine.
 *
 * When a failure is detected:
 * 1. Try immediate rule-based fix (fast, no model needed)
 * 2. If model is loaded → route to AgentLoop for full ReAct reasoning
 * 3. If no model → fall back to web search + shell retry
 *
 * AgentLoop is the "doctor". Rule-based fixes are first-aid.
 */
class SelfCorrectionMachine(
    private val failureDetector: FailureDetector,
    private val webTroubleshooter: WebTroubleshooter,
    private val patchGenerator: PatchGenerator,
    private val hotSwapper: HotSwapper,
    private val terminal: TerminalEngine
) {
    enum class Phase {
        NOMINAL, DIAGNOSING, RULE_FIX,
        AGENT_REASONING, RECOVERED, UNRECOVERABLE
    }

    data class Attempt(
        val failure: FailureDetector.Failure,
        val phase: Phase = Phase.DIAGNOSING,
        val log: List<String> = emptyList(),
        val resolved: Boolean = false
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _phase   = MutableStateFlow(Phase.NOMINAL)
    val phase: StateFlow<Phase> = _phase

    private val _attempt = MutableStateFlow<Attempt?>(null)
    val attempt: StateFlow<Attempt?> = _attempt

    private val _history = MutableStateFlow<List<Attempt>>(emptyList())
    val history: StateFlow<List<Attempt>> = _history

    // Set by MaxSystem after both SCM and AgentLoop are constructed
    var agentLoop: AgentLoop? = null
    var modelManager: ModelManager? = null

    // ── Public ────────────────────────────────────────────────────────────────

    fun startWatching() {
        scope.launch {
            failureDetector.events.collect { failure ->
                if (_phase.value == Phase.NOMINAL ||
                    _phase.value == Phase.RECOVERED ||
                    _phase.value == Phase.UNRECOVERABLE) {
                    handle(failure)
                }
            }
        }
    }

    fun resetToNominal() { _phase.value = Phase.NOMINAL }

    // ── Core loop ─────────────────────────────────────────────────────────────

    private suspend fun handle(failure: FailureDetector.Failure) = mutex.withLock {
        var a = Attempt(failure).log("⚡ ${failure.type}: ${failure.message}")
        set(a, Phase.DIAGNOSING)

        // Step 1 — Immediate rule-based fix (no model needed)
        set(a, Phase.RULE_FIX)
        val ruleFixed = tryRuleBasedFix(failure)
        if (ruleFixed != null) {
            a = a.log("✓ Rule-based fix applied: $ruleFixed")
            finalize(a, Phase.RECOVERED)
            return@withLock
        }

        // Step 2 — AgentLoop (requires model to be loaded)
        val loop = agentLoop
        val mm   = modelManager
        if (loop != null && mm != null && mm.currentState.value.isLoaded) {
            set(a, Phase.AGENT_REASONING)
            a = a.log("Routing to AgentLoop for reasoning…")
            try {
                val task = buildHealingTask(failure)
                var finalAnswer = ""
                loop.run(
                    userMessage          = task,
                    conversationHistory  = emptyList(),
                    onThought            = { t -> a = a.log("Thought: $t") },
                    onAction             = { act -> a = a.log("Action: ${act.type} — ${act.description}") },
                    onObservation        = { obs -> a = a.log("Observation: ${obs.take(200)}") },
                    onFinal              = { f -> finalAnswer = f }
                )
                a = a.log("✓ Agent result: $finalAnswer")
                finalize(a, Phase.RECOVERED)
            } catch (e: Exception) {
                a = a.log("✗ AgentLoop error: ${e.message}")
                finalize(a, Phase.UNRECOVERABLE)
            }
            return@withLock
        }

        // Step 3 — No model: web search + save patch source for later
        val results  = webTroubleshooter.searchForFix(failure.message)
        val webCtx   = results.take(3).joinToString("\n---\n") { "${it.title}\n${it.snippet}" }
        val patch    = patchGenerator.generate(failure.message, failure.context["code"] ?: "", webCtx)
        if (patch != null) {
            a = a.log("Patch source saved: ${patch.savedPath} — load a model for auto-apply.")
        } else {
            a = a.log("No model and no rule fix. Manual intervention required.")
        }
        finalize(a, Phase.UNRECOVERABLE)
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** Fast fixes that don't need the LLM. */
    private suspend fun tryRuleBasedFix(f: FailureDetector.Failure): String? {
        if (f.type != FailureDetector.FailureType.COMMAND_FAILURE) return null
        val cmd = f.context["command"] ?: return null
        val err = f.message

        val fixedCmd = when {
            err.contains("Permission denied") ->
                "chmod +x ${cmd.substringBefore(' ')} && $cmd"
            err.contains("No such file or directory") && cmd.startsWith("/") ->
                cmd.replace(Regex("^/[^/]+"), "")  // strip leading path component
            else -> return null
        }
        val result = terminal.exec(fixedCmd)
        return if (result.success) fixedCmd else null
    }

    private fun buildHealingTask(f: FailureDetector.Failure) = buildString {
        appendLine("SELF-HEALING TASK — fix this error autonomously.")
        appendLine()
        appendLine("Error type: ${f.type}")
        appendLine("Message: ${f.message}")
        if (!f.stackTrace.isNullOrBlank()) appendLine("Stack:\n${f.stackTrace.take(400)}")
        f.context.forEach { (k, v) -> appendLine("$k: $v") }
        appendLine()
        appendLine("Diagnose → fix → verify. Use EXECUTE_SCRIPT for Android API changes.")
        appendLine("Use SAVE_AUTORUN_SCRIPT if the fix must survive restarts.")
        appendLine("Use SHELL_COMMAND for shell-level issues.")
        appendLine("Report what you did in Final.")
    }

    private fun set(attempt: Attempt, phase: Phase) {
        _phase.value  = phase
        _attempt.value = attempt.copy(phase = phase)
    }

    private fun finalize(attempt: Attempt, phase: Phase) {
        val final = attempt.copy(phase = phase, resolved = phase == Phase.RECOVERED)
        _phase.value  = phase
        _attempt.value = final
        _history.value = (_history.value + final).takeLast(50)
    }

    private fun Attempt.log(msg: String) = copy(log = log + msg)
}
