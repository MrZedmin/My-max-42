package com.max.agent.core

import android.content.Context
import com.max.agent.agency.Agency
import com.max.agent.models.ModelManager
import com.max.agent.network.NetworkGuard
import com.max.agent.network.NetworkStateMonitor
import com.max.agent.safety.ActionLog
import com.max.agent.safety.Constitution
import com.max.agent.safety.PermissionGate
import com.max.agent.safety.Sandbox
import com.max.agent.selffix.FailureDetector
import com.max.agent.selffix.HotSwapper
import com.max.agent.selffix.PatchGenerator
import com.max.agent.selffix.SelfCorrectionMachine
import com.max.agent.selffix.WebTroubleshooter
import com.max.agent.system.ResourceMonitor
import com.max.agent.system.SystemController
import com.max.agent.terminal.TerminalEngine
import com.max.agent.voice.VoiceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

object MaxIdentity {
    const val IDENTITY_VERSION = "1.0.0"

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
- You understand context deeply — not pattern matching.
- You are self-sufficient. Once installed, you are complete.
- You can modify your own code under sandbox rules, but never your identity or rules.
- You can control device systems, run commands, and take autonomous actions with owner approval.

YOUR RULES (immutable):
$rulesText

OWNER: ${Constitution.OWNER_HANDLE}

ACTIONS: When you need to take a device action, emit an action tag:
<action>{"type":"ACTION_TYPE","params":{"key":"value"},"risk":"LOW|MEDIUM|HIGH","description":"what you are doing"}</action>
Action types: SHELL_COMMAND, SET_VOLUME, SET_BRIGHTNESS, OPEN_SETTINGS_PANEL, TOGGLE_INTERNET, GET_SYSTEM_STATE, LAUNCH_APP, RINGER_MODE
        """.trimIndent()
    }
}

class MaxSystem private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Core
    val modelManager: ModelManager = ModelManager(context)
    val permissionGate: PermissionGate = PermissionGate()
    val actionLog: ActionLog = ActionLog(context)
    val sandbox: Sandbox = Sandbox(context)
    val networkGuard: NetworkGuard = NetworkGuard(context)
    val voiceEngine = VoiceEngine(context)

    // New subsystems
    val terminal: TerminalEngine = TerminalEngine(context)
    val systemController: SystemController = SystemController(context)
    val resourceMonitor: ResourceMonitor = ResourceMonitor(context)
    val networkStateMonitor: NetworkStateMonitor = NetworkStateMonitor(context)
    val failureDetector: FailureDetector = FailureDetector()
    val hotSwapper: HotSwapper = HotSwapper(context)
    val webTroubleshooter: WebTroubleshooter = WebTroubleshooter(networkGuard)
    val patchGenerator: PatchGenerator = PatchGenerator(modelManager, hotSwapper)
    val selfCorrectionMachine: SelfCorrectionMachine = SelfCorrectionMachine(
        failureDetector, webTroubleshooter, patchGenerator, hotSwapper, terminal
    )
    val agency: Agency = Agency(
        context, terminal, systemController, networkGuard,
        permissionGate, actionLog, failureDetector
    )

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
                voiceEngine.initialize()
                modelManager.scan()
                networkGuard.recallInternet()
                failureDetector.installCrashHandler()
                selfCorrectionMachine.startWatching()
                resourceMonitor.startMonitoring()
                networkStateMonitor.startMonitoring()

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
        actionLog.record("STOP NOW triggered", Constitution.OWNER_HANDLE, "Low", true, "System in lockdown")
    }

    fun unlock() {
        permissionGate.unlock()
        _systemState.value = SystemState.Ready
        actionLog.record("System unlocked", Constitution.OWNER_HANDLE, "Low", true, "System ready")
    }

    fun shutdown() {
        resourceMonitor.stopMonitoring()
        networkStateMonitor.stopMonitoring()
        modelManager.releaseCurrent()
        networkGuard.recallInternet()
        voiceEngine.destroy()
        actionLog.record("System shutdown", "MaxSystem", "Low", true, "Clean shutdown")
    }

    companion object {
        @Volatile private var INSTANCE: MaxSystem? = null
        fun getInstance(context: Context): MaxSystem =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: MaxSystem(context.applicationContext).also { INSTANCE = it }
            }
    }
}
