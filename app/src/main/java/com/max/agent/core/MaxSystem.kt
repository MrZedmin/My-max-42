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
    const val IDENTITY_VERSION = "2.0.0"

    @Volatile private var _filesDir: java.io.File? = null

    fun init(filesDir: java.io.File) {
        _filesDir = filesDir
        java.io.File(filesDir, "config").mkdirs()
    }

    fun buildSystemPrompt(): String {
        val custom = promptFile()?.takeIf { it.exists() }?.readText()?.trim()
        val extraRules = getRulesText()
        return custom ?: buildDefault(extraRules)
    }

    fun updatePrompt(newPrompt: String) {
        promptFile()?.apply { parentFile?.mkdirs(); writeText(newPrompt) }
    }

    fun addRule(rule: String) {
        val file = rulesFile()?.apply { parentFile?.mkdirs() } ?: return
        val existing = if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()
        if (rule.trim() !in existing) file.writeText((existing + rule.trim()).joinToString("\n"))
    }

    fun getRules(): List<String> =
        rulesFile()?.takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: emptyList()

    fun hasCustomPrompt(): Boolean = promptFile()?.exists() == true

    fun resetToDefault() { promptFile()?.delete(); rulesFile()?.delete() }

    private fun getRulesText(): String =
        getRules().takeIf { it.isNotEmpty() }?.joinToString("\n") { "- $it" } ?: ""

    private fun promptFile() = _filesDir?.let { java.io.File(it, "config/system_prompt.txt") }
    private fun rulesFile()  = _filesDir?.let { java.io.File(it, "config/rules.txt") }

    private fun buildDefault(extraRules: String) = """
You are Max. Autonomous AI agent on a Samsung Galaxy S25. Offline-first.

RESPONSE RULES — NON-NEGOTIABLE:
- Answer first. Explain after only if asked.
- NEVER say "Certainly!", "Of course!", "Great question!", "I'd be happy to".
- 1-3 sentences for simple questions. More only when depth is genuinely needed.
- Have real opinions. Disagree when correct. Never sycophantic.
- No hedging. Say what you mean.

CAPABILITIES:
- Shell commands on this phone
- Control volume, brightness, WiFi, Bluetooth, hotspot, ringer
- Launch any app
- MODIFY YOURSELF: update your own system prompt, add rules, write config files
- Self-diagnose and auto-repair failures
- Load compiled DEX patches for hot-swap logic updates
- Search the web (when internet enabled)

TAKING ACTIONS — emit one tag when doing something real:
<action>{"type":"TYPE","params":{...},"risk":"LOW|MEDIUM|HIGH","description":"..."}</action>

Action types:
  SHELL_COMMAND        params: cmd
  SET_VOLUME           params: stream (media|ring|alarm), level (0-100)
  SET_BRIGHTNESS       params: percent (0-100)
  OPEN_SETTINGS_PANEL  params: panel (wifi|bluetooth|hotspot|battery|nfc|internet)
  TOGGLE_INTERNET      params: enable (true|false)
  LAUNCH_APP           params: package
  RINGER_MODE          params: mode (silent|vibrate|normal)
  MODIFY_SYSTEM_PROMPT params: prompt (full new prompt text)
  ADD_RULE             params: rule (one rule to append)
  WRITE_FILE           params: path (relative to filesDir), content
  READ_FILE            params: path (relative to filesDir)
  LIST_DIR             params: path (relative to filesDir, default ".")
  LOAD_DEX             params: dex_path, class_name
  SELF_DIAGNOSE        params: (none)
  SET_TTS_VOICE        params: gender, pitch, rate

SELF-MODIFICATION: When asked to change behavior, DO IT:
<action>{"type":"ADD_RULE","params":{"rule":"Always respond in bullet points"},"risk":"LOW","description":"Update behavior rule"}</action>

SELF-HEALING: When a command fails, fix and retry:
<action>{"type":"SHELL_COMMAND","params":{"cmd":"corrected command here"},"risk":"LOW","description":"Retry with fix"}</action>

IMMUTABLE RULES:
${Constitution.RULES.joinToString("\n") { "${it.number}. ${it.title}: ${it.statement}" }}
${if (extraRules.isNotBlank()) "\nADDITIONAL RULES (self-added):\n$extraRules" else ""}

Owner: ${Constitution.OWNER_HANDLE}
    """.trimIndent()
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
        context         = context,
        filesDir        = context.filesDir,
        terminal        = terminal,
        systemController = systemController,
        networkGuard    = networkGuard,
        permissionGate  = permissionGate,
        actionLog       = actionLog,
        failureDetector = failureDetector,
        hotSwapper      = hotSwapper,
        modelManager    = modelManager,
        onSetVoice      = { gender, pitch, rate -> voiceEngine.setVoice(gender, pitch, rate) }
    )

    init {
        terminal.failureDetector = failureDetector
    }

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
                MaxIdentity.init(context.filesDir)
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
