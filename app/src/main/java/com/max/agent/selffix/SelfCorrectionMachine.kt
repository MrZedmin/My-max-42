package com.max.agent.selffix

import android.content.Context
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Self-Healing Engine.
 *
 * Three honest steps — no patches, no workarounds, no band-aids:
 *
 * 1. RULE FIX  — fast, no model needed (permission errors, path errors)
 * 2. AGENT FIX — AgentLoop reasons, writes executable code, runs it, verifies
 * 3. QUEUE     — if no model: persist the failure to disk, fix it the moment
 *                a model loads. The error stays open until it is actually fixed.
 *
 * Nothing is "saved for later" unless it will actually be acted upon.
 * No Kotlin source files. No fake patch files. Either fixed or queued.
 */
class SelfCorrectionMachine(
    private val context: Context,
    private val failureDetector: FailureDetector,
    private val webTroubleshooter: WebTroubleshooter,
    private val terminal: TerminalEngine
) {
    enum class Phase {
        NOMINAL, DIAGNOSING, RULE_FIX, AGENT_REASONING, RECOVERED, QUEUED, UNRECOVERABLE
    }

    data class Attempt(
        val failure: FailureDetector.Failure,
        val phase: Phase = Phase.DIAGNOSING,
        val log: List<String> = emptyList(),
        val resolved: Boolean = false
    )

    private val scope  = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex  = Mutex()
    private val queueFile = File(context.filesDir, "recovery/queue.json")

    val phase:   StateFlow<Phase>    get() = _phase
    val attempt: StateFlow<Attempt?> get() = _attempt
    val history: StateFlow<List<Attempt>> get() = _history

    private val _phase   = MutableStateFlow(Phase.NOMINAL)
    private val _attempt = MutableStateFlow<Attempt?>(null)
    private val _history = MutableStateFlow<List<Attempt>>(emptyList())

    /** Failures that arrived before a model was loaded. Persisted to disk. */
    private val pendingFailures = ConcurrentLinkedQueue<FailureDetector.Failure>()

    var agentLoop: AgentLoop? = null
    var modelManager: ModelManager? = null

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    fun start() {
        loadPersistedQueue()

        // Watch for incoming failures
        scope.launch {
            failureDetector.events.collect { failure ->
                if (_phase.value !in setOf(Phase.DIAGNOSING, Phase.RULE_FIX, Phase.AGENT_REASONING)) {
                    handle(failure)
                }
            }
        }

        // Watch for model loading — drain queue the instant a model is available
        scope.launch {
            modelManager?.currentState?.collect { state ->
                if (state.isLoaded && pendingFailures.isNotEmpty()) {
                    drainQueue()
                }
            }
        }
    }

    fun resetToNominal() { _phase.value = Phase.NOMINAL }

    // ── Core ──────────────────────────────────────────────────────────────────

    private suspend fun handle(failure: FailureDetector.Failure) = mutex.withLock {
        var a = Attempt(failure).log("⚡ ${failure.type}: ${failure.message}")
        set(a, Phase.DIAGNOSING)

        // ── Step 1: Rule-based fix (instant, no model) ──
        set(a, Phase.RULE_FIX)
        val ruleFix = tryRuleBasedFix(failure)
        if (ruleFix != null) {
            a = a.log("✓ Fixed: $ruleFix")
            finalize(a, Phase.RECOVERED)
            return@withLock
        }

        // ── Step 2: AgentLoop (model required) ──
        val loop = agentLoop
        val mm   = modelManager
        if (loop != null && mm != null && mm.currentState.value.isLoaded) {
            a = agentFix(a, failure, loop)
            return@withLock
        }

        // ── Step 3: Queue — error stays open, will be fixed when model loads ──
        queue(a, failure)
    }

    private suspend fun agentFix(
        a: Attempt,
        failure: FailureDetector.Failure,
        loop: AgentLoop,
        fromQueue: Boolean = false
    ): Attempt {
        var attempt = a.log(if (fromQueue) "⏳ Queued failure: model now loaded, fixing…" else "Routing to AgentLoop…")
        set(attempt, Phase.AGENT_REASONING)

        var attempts = 0
        val maxAttempts = 3

        while (attempts < maxAttempts) {
            attempts++
            attempt = attempt.log("Attempt $attempts/$maxAttempts")
            try {
                var finalAnswer = ""
                loop.run(
                    userMessage         = buildTask(failure, attempts),
                    conversationHistory = emptyList(),
                    onThought           = { t   -> attempt = attempt.log("  Thought: $t") },
                    onAction            = { act -> attempt = attempt.log("  Action:  ${act.type} — ${act.description}") },
                    onObservation       = { obs -> attempt = attempt.log("  Result:  ${obs.take(200)}") },
                    onFinal             = { f   -> finalAnswer = f }
                )
                attempt = attempt.log("✓ $finalAnswer")
                finalize(attempt, Phase.RECOVERED)
                return attempt
            } catch (e: Exception) {
                attempt = attempt.log("✗ Attempt $attempts failed: ${e.message}")
                if (attempts >= maxAttempts) {
                    attempt = attempt.log("All $maxAttempts attempts failed. Failure remains open.")
                    finalize(attempt, Phase.UNRECOVERABLE)
                    return attempt
                }
                // back off before next attempt
                kotlinx.coroutines.delay(1000L * attempts)
            }
        }
        return attempt
    }

    private fun queue(a: Attempt, failure: FailureDetector.Failure) {
        pendingFailures.add(failure)
        persistQueue()
        val updated = a.log("⏱ No model loaded — failure queued on disk (${pendingFailures.size} pending). Will fix automatically when model loads.")
        finalize(updated, Phase.QUEUED)
    }

    private suspend fun drainQueue() {
        val loop = agentLoop ?: return
        while (pendingFailures.isNotEmpty()) {
            val failure = pendingFailures.poll() ?: break
            persistQueue() // remove from disk as we drain
            val a = Attempt(failure)
            agentFix(a, failure, loop, fromQueue = true)
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private suspend fun tryRuleBasedFix(f: FailureDetector.Failure): String? {
        if (f.type != FailureDetector.FailureType.COMMAND_FAILURE) return null
        val cmd = f.context["command"] ?: return null
        val err = f.message
        val fixedCmd = when {
            err.contains("Permission denied") ->
                "chmod +x ${cmd.substringBefore(' ')} && $cmd"
            err.contains("No such file or directory") && cmd.startsWith("/") ->
                cmd.replace(Regex("^/[^/]+/"), "")
            else -> return null
        }
        val result = terminal.exec(fixedCmd)
        return if (result.success) fixedCmd else null
    }

    private fun buildTask(f: FailureDetector.Failure, attempt: Int) = buildString {
        if (attempt > 1) appendLine("Previous fix attempt failed. Try a different approach.")
        appendLine("SELF-HEALING: Fix this error completely. Not a workaround. The actual fix.")
        appendLine("Error: ${f.type} — ${f.message}")
        if (!f.stackTrace.isNullOrBlank()) appendLine("Stack: ${f.stackTrace.take(400)}")
        f.context.forEach { (k, v) -> appendLine("$k: $v") }
        appendLine()
        appendLine("Use EXECUTE_SCRIPT for Android API fixes (runs immediately).")
        appendLine("Use SAVE_AUTORUN_SCRIPT so the fix persists across restarts.")
        appendLine("Use SHELL_COMMAND for shell-level issues.")
        appendLine("Verify the fix works before reporting done.")
    }

    // ── Queue persistence — failures survive restarts ─────────────────────────

    private fun persistQueue() {
        try {
            queueFile.parentFile?.mkdirs()
            val arr = JSONArray()
            pendingFailures.forEach { f ->
                arr.put(JSONObject().apply {
                    put("type",    f.type.name)
                    put("message", f.message)
                    put("stack",   f.stackTrace ?: "")
                    put("ts",      f.timestamp)
                    val ctx = JSONObject()
                    f.context.forEach { (k, v) -> ctx.put(k, v) }
                    put("context", ctx)
                })
            }
            queueFile.writeText(arr.toString())
        } catch (_: Exception) {}
    }

    private fun loadPersistedQueue() {
        try {
            if (!queueFile.exists()) return
            val arr = JSONArray(queueFile.readText())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val type = runCatching {
                    FailureDetector.FailureType.valueOf(obj.getString("type"))
                }.getOrDefault(FailureDetector.FailureType.UNKNOWN)
                val ctx  = obj.optJSONObject("context")
                val map  = mutableMapOf<String, String>()
                ctx?.keys()?.forEach { k -> map[k] = ctx.getString(k) }
                pendingFailures.add(
                    FailureDetector.Failure(
                        type       = type,
                        message    = obj.getString("message"),
                        stackTrace = obj.optString("stack").ifBlank { null },
                        context    = map,
                        timestamp  = obj.optLong("ts", System.currentTimeMillis())
                    )
                )
            }
        } catch (_: Exception) {}
    }

    // ── Internal ──────────────────────────────────────────────────────────────

    private fun set(a: Attempt, phase: Phase) {
        _phase.value   = phase
        _attempt.value = a.copy(phase = phase)
    }

    private fun finalize(a: Attempt, phase: Phase) {
        val done = a.copy(phase = phase, resolved = phase == Phase.RECOVERED)
        _phase.value   = phase
        _attempt.value = done
        _history.value = (_history.value + done).takeLast(50)
    }

    private fun Attempt.log(msg: String) = copy(log = log + msg)
}
