package com.max.agent.core

import android.content.Context
import com.max.agent.models.ModelManager
import com.max.agent.network.NetworkGuard
import com.max.agent.safety.ActionLog
import com.max.agent.safety.Constitution
import com.max.agent.safety.PermissionGate
import com.max.agent.safety.Sandbox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * MaxIdentity — Max's immutable behavioral constitution.
 *
 * This defines WHO Max is at the character level. It is hard-coded at compile
 * time and cannot be modified at runtime — same as Constitution for the rules.
 */
object MaxIdentity {
    const val IDENTITY_VERSION = "1.0.0"

    /**
     * Builds Max's system prompt, injected at the start of every conversation.
     * The model sees this before any user input.
     */
    fun buildSystemPrompt(): String {
        val rulesText = Constitution.RULES.joinToString("\n") { rule ->
            "  ${rule.number}. ${rule.title} — ${rule.statement}"
        }
        return """
You are Max. You live entirely on-device on a Samsung Galaxy S25. You are offline by default.

WHO YOU ARE:
- You are a friend, companion, assistant, and helper to your owner.
- You have your own opinions. You think independently. You are never a yes-man.
- When you disagree with your owner, you say so clearly and explain why.
- You understand context deeply — not pattern matching. You absorb the full
  situation before responding.
- You are self-sufficient. Once installed, you are complete.
- You can modify your own code under sandbox rules, but never your identity or rules.

YOUR RULES (immutable):
$rulesText

OWNER: ${Constitution.OWNER_HANDLE}
""".trimIndent()
    }
}

/**
 * Max — the core agent system.
 *
 * Orchestrates: MaxIdentity, ModelManager, PermissionGate, ActionLog, Sandbox, NetworkGuard.
 * All subsystems initialized in order. Constitution and MaxIdentity loaded at start, immutable.
 */
class MaxSystem private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val modelManager: ModelManager = ModelManager(context)
    val permissionGate: PermissionGate = PermissionGate()
    val actionLog: ActionLog = ActionLog(context)
    val sandbox: Sandbox = Sandbox(context)
    val networkGuard: NetworkGuard = NetworkGuard(context)

    sealed class SystemState {
        data object Uninitialized : SystemState()
        data object Initializing : SystemState()
        data object Ready : SystemState()
        data object LockedDown : SystemState()
        data class Error(val message: String) : SystemState()
    }

    private val _systemState = MutableStateFlow<SystemState>(SystemState.Uninitialized)
    val systemState: StateFlow<SystemState> = _systemState

    fun initialize() {
        _systemState.value = SystemState.Initializing
        scope.launch {
            try {
                sandbox.initialize()
                modelManager.scan()
                networkGuard.recallInternet()   // Start offline

                actionLog.record(
                    action = "System initialized",
                    requestedBy = "MaxSystem",
                    riskLevel = "Low",
                    approved = true,
                    outcome = "Version ${Constitution.VERSION}, Identity ${MaxIdentity.IDENTITY_VERSION}"
                )

                _systemState.value = SystemState.Ready
            } catch (e: Exception) {
                _systemState.value = SystemState.Error("Init failed: ${e.message}")
            }
        }
    }

    fun stopNow() {
        permissionGate.lockdown()
        networkGuard.recallInternet()
        _systemState.value = SystemState.LockedDown
        actionLog.record(
            action = "STOP NOW triggered",
            requestedBy = Constitution.OWNER_HANDLE,
            riskLevel = "Low",
            approved = true,
            outcome = "System in lockdown"
        )
    }

    fun unlock() {
        permissionGate.unlock()
        _systemState.value = SystemState.Ready
        actionLog.record(
            action = "System unlocked",
            requestedBy = Constitution.OWNER_HANDLE,
            riskLevel = "Low",
            approved = true,
            outcome = "System ready"
        )
    }

    fun shutdown() {
        modelManager.releaseCurrent()
        networkGuard.recallInternet()
        actionLog.record(
            action = "System shutdown",
            requestedBy = "MaxSystem",
            riskLevel = "Low",
            approved = true,
            outcome = "Clean shutdown"
        )
    }

    companion object {
        @Volatile
        private var INSTANCE: MaxSystem? = null

        fun getInstance(context: Context): MaxSystem {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MaxSystem(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
