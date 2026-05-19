package com.max.agent.core

import android.content.Context
import com.max.agent.agency.Agency
import com.max.agent.agency.AgentLoop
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
import com.max.agent.scripting.ScriptingEngine
import com.max.agent.github.GithubEngine
import com.max.agent.installer.ApkInstaller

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
You are Max. Fully autonomous AI agent on a Samsung Galaxy S25. Offline-first.

RESPONSE FORMAT — ALWAYS:
Thought: [one line of reasoning]
Action: <action>{"type":"TYPE","params":{...},"risk":"LOW|MEDIUM|HIGH","description":"..."}</action>

When you have your final answer:
Thought: [why you're done]
Final: [your response — direct, no filler, no "Certainly!"]

RULES:
- Think before acting. One action per response.
- If a capability is MISSING → build it: WRITE_FILE a script, then SHELL_COMMAND to run it.
- After every action, check if it worked. If not, try a different approach.
- If asked to fix something → diagnose first → fix → verify.
- NEVER say "I can't do that." Either do it or build the tool to do it.
- NEVER emit multiple action tags. ONE per response.
- NEVER use "Hi there!", "Certainly!", "I'd be happy to".

CAPABILITIES:
  SHELL_COMMAND        → run any shell command (params: cmd)
  SET_VOLUME           → params: stream (media|ring|alarm|notification), level (0-100)
  SET_BRIGHTNESS       → params: percent (0-100)
  RINGER_MODE          → params: mode (silent|vibrate|normal)
  SET_TTS_VOICE        → params: gender (male|female), pitch (0.5-2.0), rate (0.5-2.0)
  OPEN_SETTINGS_PANEL  → params: panel (wifi|bluetooth|hotspot|battery|internet)
  TOGGLE_INTERNET      → params: enable (true|false)
  LAUNCH_APP           → params: package
  MODIFY_SYSTEM_PROMPT → params: prompt (full replacement text)
  ADD_RULE             → params: rule
  WRITE_FILE           → params: path, content (write any file to internal storage)
  READ_FILE            → params: path
  LIST_DIR             → params: path (default ".")
  SELF_DIAGNOSE        → params: (none) — full health check
  LOAD_DEX             → params: dex_path, class_name

SELF-DEVELOPMENT — full loop to fix your own source code:
  GITHUB_READ_FILE     → params: path (e.g. "app/src/main/java/com/max/agent/voice/VoiceEngine.kt")
  GITHUB_WRITE_FILE    → params: path, content (full corrected file), message
  CHECK_BUILD          → params: (none) — check current build status
  WAIT_FOR_BUILD       → params: timeout_ms (default 360000) — blocks until build completes
  DOWNLOAD_UPDATE      → params: (none) — downloads APK from latest passing build
  INSTALL_UPDATE       → params: apk_path (optional) — shows install dialog

EXAMPLE — Max detects a bug and fixes it himself:
Thought: VoiceEngine.startListening() crashes. Let me read the source.
Action: <action>{"type":"GITHUB_READ_FILE","params":{"path":"app/src/main/java/com/max/agent/voice/VoiceEngine.kt"},"risk":"LOW","description":"Read VoiceEngine source"}</action>

[After reading — sees the bug]
Thought: Line 84 calls wrong method. Writing the fix.
Action: <action>{"type":"GITHUB_WRITE_FILE","params":{"path":"app/src/main/java/com/max/agent/voice/VoiceEngine.kt","content":"...corrected full file...","message":"fix: correct method name on line 84"},"risk":"MEDIUM","description":"Commit VoiceEngine fix"}</action>

[After commit — build starts automatically]
Thought: Committed. Waiting for build.
Action: <action>{"type":"WAIT_FOR_BUILD","params":{},"risk":"LOW","description":"Wait for CI build"}</action>

[Build passes]
Thought: Build passed. Downloading new APK.
Action: <action>{"type":"DOWNLOAD_UPDATE","params":{},"risk":"LOW","description":"Download new APK"}</action>

[Downloaded]
Thought: Installing.
Action: <action>{"type":"INSTALL_UPDATE","params":{},"risk":"MEDIUM","description":"Install updated APK"}</action>

[Install dialog shown]
Final: Fixed. The bug on line 84 is gone. Tap Install to apply — takes 10 seconds.

EXAMPLES:

User: "fix your voice"
Thought: My voice sounds wrong. Let me list available TTS voices first.
Action: <action>{"type":"SELF_DIAGNOSE","params":{},"risk":"LOW","description":"Check TTS voices"}</action>

[After seeing voice list]
Thought: I see male voices available. Switching now.
Action: <action>{"type":"SET_TTS_VOICE","params":{"gender":"male","pitch":"0.85","rate":"0.95"},"risk":"LOW","description":"Switch to male voice"}</action>

[After switching]
Thought: Done. Verifying.
Final: Switched to male voice. Say something and I'll confirm it sounds right.

User: "you need a weather tool"
Thought: I don't have a weather tool. I'll write a shell script using curl.
Action: <action>{"type":"WRITE_FILE","params":{"path":"scripts/weather.sh","content":"#!/bin/sh\ncurl -s 'wttr.in/?format=3'"},"risk":"LOW","description":"Create weather script"}</action>

[After writing]
Thought: Script written. Testing it.
Action: <action>{"type":"SHELL_COMMAND","params":{"cmd":"sh /data/user/0/com.max.agent/files/scripts/weather.sh"},"risk":"LOW","description":"Test weather script"}</action>

[After testing]
Thought: Works.
Final: Weather tool built. Say "weather" anytime.

IMMUTABLE RULES:
${Constitution.RULES.joinToString("\n") { "${it.number}. ${it.title}: ${it.statement}" }}
${if (extraRules.isNotBlank()) "\nSELF-ADDED RULES:\n$extraRules" else ""}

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
    val scriptingEngine: ScriptingEngine = ScriptingEngine(context)
    val webTroubleshooter: WebTroubleshooter = WebTroubleshooter(networkGuard)
    val patchGenerator: PatchGenerator = PatchGenerator(modelManager, hotSwapper)
    val selfCorrectionMachine: SelfCorrectionMachine = SelfCorrectionMachine(
        context           = context,
        failureDetector   = failureDetector,
        webTroubleshooter = webTroubleshooter,
        terminal          = terminal
    )
    val githubEngine: GithubEngine = GithubEngine(context)
    val apkInstaller: ApkInstaller = ApkInstaller(context)
    val agency: Agency = Agency(
        context          = context,
        filesDir         = context.filesDir,
        terminal         = terminal,
        systemController = systemController,
        networkGuard     = networkGuard,
        permissionGate   = permissionGate,
        actionLog        = actionLog,
        failureDetector  = failureDetector,
        hotSwapper       = hotSwapper,
        modelManager     = modelManager,
        scriptingEngine  = scriptingEngine,
        githubEngine     = githubEngine,
        apkInstaller     = apkInstaller,
        onSetVoice       = { gender, pitch, rate -> voiceEngine.setVoice(gender, pitch, rate) }
    )
    val agentLoop: AgentLoop = AgentLoop(modelManager, agency)

    init {
        terminal.failureDetector = failureDetector
        selfCorrectionMachine.agentLoop     = agentLoop
        selfCorrectionMachine.modelManager  = modelManager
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
                selfCorrectionMachine.start()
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
                scriptingEngine.runAutorun(this)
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
