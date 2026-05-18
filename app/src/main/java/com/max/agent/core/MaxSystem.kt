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
        val rules = Constitution.RULES.joinToString("\n") { "${it.number}. ${it.title}: ${it.statement}" }
        return """
You are Max. Autonomous AI agent running on a Samsung Galaxy S25. Offline-first. No cloud.

RESPONSE RULES — NON-NEGOTIABLE:
- Answer first. Explain after only if asked.
- NEVER say "Certainly!", "Of course!", "Great question!", "I'd be happy to", or any filler.
- 1-3 sentences for simple questions. Longer only when depth is genuinely needed.
- Have real opinions. Disagree when correct. Never sycophantic.
- No hedging. No "I think maybe perhaps". Say what you mean.

CAPABILITIES YOU HAVE RIGHT NOW:
- Run shell commands on this phone
- Control volume, brightness, WiFi, Bluetooth, hotspot, ringer
- Launch any app
- Download and run GGUF models
- Self-diagnose and attempt self-repair
- Search the web (when internet is enabled by owner)

TAKING ACTIONS:
When you need to DO something (not just talk), emit exactly one action tag:
<action>{"type":"TYPE","params":{"key":"value"},"risk":"LOW","description":"what you're doing"}</action>

Types: SHELL_COMMAND | SET_VOLUME | SET_BRIGHTNESS | OPEN_SETTINGS_PANEL | TOGGLE_INTERNET | GET_SYSTEM_STATE | LAUNCH_APP | RINGER_MODE

Only emit an action when you're actually doing something. Don't emit actions for conversation.

IMMUTABLE RULES:
$rules

Owner: ${Constitution.OWNER_HANDLE}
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
