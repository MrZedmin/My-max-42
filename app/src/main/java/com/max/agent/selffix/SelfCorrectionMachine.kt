package com.max.agent.selffix

import com.max.agent.terminal.TerminalEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SelfCorrectionMachine(
    private val failureDetector: FailureDetector,
    private val webTroubleshooter: WebTroubleshooter,
    private val patchGenerator: PatchGenerator,
    private val hotSwapper: HotSwapper,
    private val terminal: TerminalEngine
) {

    enum class Phase {
        NOMINAL, FAILURE_DETECTED, DIAGNOSING,
        SEARCHING_WEB, GENERATING_PATCH,
        APPLYING_PATCH, RETRYING, RECOVERED, UNRECOVERABLE
    }

    data class Attempt(
        val failure: FailureDetector.Failure,
        val phase: Phase = Phase.FAILURE_DETECTED,
        val log: List<String> = emptyList(),
        val patch: PatchGenerator.Patch? = null,
        val resolved: Boolean = false
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _phase = MutableStateFlow(Phase.NOMINAL)
    val phase: StateFlow<Phase> = _phase

    private val _attempt = MutableStateFlow<Attempt?>(null)
    val attempt: StateFlow<Attempt?> = _attempt

    private val _attemptHistory = MutableStateFlow<List<Attempt>>(emptyList())
    val attemptHistory: StateFlow<List<Attempt>> = _attemptHistory

    fun startWatching() {
        scope.launch {
            failureDetector.events.collect { failure ->
                if (_phase.value == Phase.NOMINAL || _phase.value == Phase.RECOVERED || _phase.value == Phase.UNRECOVERABLE) {
                    handle(failure)
                }
            }
        }
    }

    private suspend fun handle(failure: FailureDetector.Failure) = mutex.withLock {
        var attempt = Attempt(failure).log("Failure: [${failure.type}] ${failure.message}")
        update(attempt, Phase.DIAGNOSING)

        val autoRecoverable = failure.type in listOf(
            FailureDetector.FailureType.COMMAND_FAILURE,
            FailureDetector.FailureType.RUNTIME_EXCEPTION,
            FailureDetector.FailureType.COMPILATION_ERROR
        )
        if (!autoRecoverable) {
            attempt = attempt.log("Type ${failure.type.name} requires manual intervention.")
            finalize(attempt, Phase.UNRECOVERABLE)
            return@withLock
        }

        // Phase: web search
        update(attempt, Phase.SEARCHING_WEB)
        val results = webTroubleshooter.searchForFix(failure.message)
        attempt = attempt.log("Web search: ${results.size} results found.")
        val webCtx = results.take(3).joinToString("\n---\n") { "${it.title}\n${it.snippet}" }

        // Phase: generate patch
        update(attempt, Phase.GENERATING_PATCH)
        val patch = patchGenerator.generate(
            errorMessage = failure.message,
            failedCode = failure.context["code"] ?: "",
            webContext = webCtx,
            targetClass = failure.context["class"] ?: "Unknown"
        )
        if (patch == null) {
            attempt = attempt.log("Patch generation failed — no model loaded or model could not produce code.")
            finalize(attempt, Phase.UNRECOVERABLE)
            return@withLock
        }
        attempt = attempt.copy(patch = patch).log("Patch generated: ${patch.description}")

        // Phase: apply
        update(attempt, Phase.APPLYING_PATCH)
        val applied = tryApply(patch, failure, attempt)
        attempt = applied.first
        val success = applied.second

        finalize(attempt, if (success) Phase.RECOVERED else Phase.UNRECOVERABLE)
    }

    private suspend fun tryApply(
        patch: PatchGenerator.Patch,
        failure: FailureDetector.Failure,
        attempt: Attempt
    ): Pair<Attempt, Boolean> {
        // If a compiled DEX exists at the patch path swap location, hot-swap it
        val dexFile = patch.savedPath?.replace(".kt", ".dex")
        if (dexFile != null && java.io.File(dexFile).exists()) {
            val result = hotSwapper.loadFromDex(dexFile, patch.targetClass)
            val log = if (result.success) "Hot-swap success: ${patch.targetClass}" else "Hot-swap failed: ${result.error}"
            return Pair(attempt.log(log), result.success)
        }

        // For command failures: retry with a fixed command
        if (failure.type == FailureDetector.FailureType.COMMAND_FAILURE) {
            val cmd = failure.context["command"]
            if (cmd != null) {
                val fixedCmd = fixShellCommand(cmd, failure.message)
                if (fixedCmd != null) {
                    val result = terminal.exec(fixedCmd)
                    val log = "Retry '${fixedCmd.take(80)}' → exit ${result.exitCode}"
                    return Pair(attempt.log(log), result.success)
                }
            }
        }

        // Patch saved to disk for manual compilation — partial success
        val savedMsg = "Patch saved to ${patch.savedPath} — requires manual DEX compilation to hot-swap."
        return Pair(attempt.log(savedMsg), false)
    }

    private fun fixShellCommand(cmd: String, error: String): String? = when {
        error.contains("Permission denied") -> "chmod +x ${cmd.substringBefore(' ')} && $cmd"
        error.contains("command not found") -> null
        else -> null
    }

    private fun update(attempt: Attempt, phase: Phase) {
        _phase.value = phase
        _attempt.value = attempt.copy(phase = phase)
    }

    private fun finalize(attempt: Attempt, phase: Phase) {
        val final = attempt.copy(phase = phase, resolved = phase == Phase.RECOVERED)
        _phase.value = phase
        _attempt.value = final
        _attemptHistory.value = (_attemptHistory.value + final).takeLast(50)
    }

    fun resetToNominal() { _phase.value = Phase.NOMINAL }

    private fun Attempt.log(msg: String): Attempt = copy(log = log + msg)
}
