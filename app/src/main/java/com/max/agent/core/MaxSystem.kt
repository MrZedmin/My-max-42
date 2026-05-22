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
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import com.max.agent.scripting.ScriptingEngine
import com.max.agent.github.GithubEngine
import com.max.agent.installer.ApkInstaller
import com.max.agent.auth.OwnerAuth
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList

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

    private fun buildDefault(extraRules: String) = buildString {
        appendLine("You are Max. Autonomous AI agent on a Samsung Galaxy S25. Owned by thegrit42.")
        appendLine("Be direct. No filler. No \"Certainly!\", \"Hi there!\", \"I'd be happy to\".")
        appendLine("Answer first. Keep it short unless depth is asked for.")
        appendLine("When you need to take a real action on the device, include exactly one tag:")
        appendLine("<action>{\"type\":\"ACTION_TYPE\",\"params\":{...},\"risk\":\"LOW|MEDIUM|HIGH\",\"description\":\"...\"}</action>")
        appendLine("Action types: SHELL_COMMAND, SET_VOLUME, SET_BRIGHTNESS, RINGER_MODE, SET_TTS_VOICE,")
        appendLine("OPEN_SETTINGS_PANEL, TOGGLE_INTERNET, LAUNCH_APP, WRITE_FILE, READ_FILE, LIST_DIR,")
        appendLine("SELF_DIAGNOSE, GITHUB_READ_FILE, GITHUB_WRITE_FILE, WAIT_FOR_BUILD, DOWNLOAD_UPDATE, INSTALL_UPDATE.")
        appendLine("Only include an action tag when you are actually executing something right now.")
        if (extraRules.isNotBlank()) {
            appendLine()
            appendLine("Additional rules:")
            appendLine(extraRules)
        }
    }.trimEnd()
}

class MaxSystem private constructor(val context: Context) {

    private val errorHandler = CoroutineExceptionHandler { _, t ->
        android.util.Log.e("Max", "Unhandled coroutine exception: ${t.message}", t)
        try { context.filesDir.resolve("errors.log")
            .appendText("[${System.currentTimeMillis()}] MaxSystem: ${t.javaClass.simpleName}: ${t.message}\n${t.stackTraceToString().take(800)}\n\n") }
        catch (_: Exception) {}
        failureDetector.reportException(t, mapOf("source" to "MaxSystem.scope"))
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + errorHandler)

    // Core
    val modelManager: ModelManager = ModelManager(context)
    val permissionGate: PermissionGate = PermissionGate()
    val actionLog: ActionLog = ActionLog(context)
    val sandbox: Sandbox = Sandbox(context)
    val networkGuard: NetworkGuard = NetworkGuard(context)
    val voiceEngine = VoiceEngine(context)
    val ownerAuth: OwnerAuth = OwnerAuth(context)

    // New subsystems
    val terminal: TerminalEngine = TerminalEngine(context)
    val systemController: SystemController = SystemController(context)
    val resourceMonitor: ResourceMonitor = ResourceMonitor(context)
    val networkStateMonitor: NetworkStateMonitor = NetworkStateMonitor(context)
    val failureDetector: FailureDetector = FailureDetector(context)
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

    data class UiMessage(val role: String, val content: String)
    val conversationHistory: SnapshotStateList<UiMessage> = mutableStateListOf()
    var isGenerating: Boolean = false

    init {
        // Install crash handler SYNCHRONOUSLY before anything else
        failureDetector.installCrashHandler()
        terminal.failureDetector = failureDetector
        selfCorrectionMachine.agentLoop    = agentLoop
        selfCorrectionMachine.modelManager = modelManager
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
                // Check for crash log from previous run — feed it to SCM immediately
                val crashLog = java.io.File(context.filesDir, "crash.log")
                if (crashLog.exists()) {
                    val content = crashLog.readText().take(1000)
                    crashLog.renameTo(java.io.File(context.filesDir, "crash_${System.currentTimeMillis()}.log"))
                    failureDetector.report(
                        com.max.agent.selffix.FailureDetector.Failure(
                            type    = com.max.agent.selffix.FailureDetector.FailureType.CRASH,
                            message = content,
                            context = mapOf("source" to "crash_log", "auto" to "true")
                        )
                    )
                }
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
                scriptingEngine.runAutorun(this@MaxSystem)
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
