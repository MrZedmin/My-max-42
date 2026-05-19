package com.max.agent.agency

import android.content.Context
import android.media.AudioManager
import com.max.agent.core.MaxIdentity
import com.max.agent.models.ModelManager
import com.max.agent.network.NetworkGuard
import com.max.agent.safety.ActionLog
import com.max.agent.safety.Constitution.RiskLevel
import com.max.agent.safety.PermissionGate
import com.max.agent.selffix.FailureDetector
import com.max.agent.selffix.HotSwapper
import com.max.agent.system.SystemController
import com.max.agent.terminal.TerminalEngine
import com.max.agent.scripting.ScriptingEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.UUID

class Agency(
    private val context: Context,
    private val filesDir: File,
    private val terminal: TerminalEngine,
    private val systemController: SystemController,
    private val networkGuard: NetworkGuard,
    private val permissionGate: PermissionGate,
    private val actionLog: ActionLog,
    private val failureDetector: FailureDetector,
    private val hotSwapper: HotSwapper,
    private val modelManager: ModelManager,
    private val scriptingEngine: ScriptingEngine? = null,
    private val onSetVoice: ((String, Float, Float) -> Unit)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    enum class ActionType {
        SHELL_COMMAND, SET_VOLUME, SET_BRIGHTNESS, OPEN_SETTINGS_PANEL,
        TOGGLE_INTERNET, GET_SYSTEM_STATE, LAUNCH_APP, RINGER_MODE,
        MODIFY_SYSTEM_PROMPT, ADD_RULE, WRITE_FILE, READ_FILE,
        LIST_DIR, LOAD_DEX, SELF_DIAGNOSE, SET_TTS_VOICE,
        EXECUTE_SCRIPT, SAVE_AUTORUN_SCRIPT, NONE
    }

    data class Action(
        val id: String = UUID.randomUUID().toString(),
        val type: ActionType,
        val params: Map<String, String>,
        val riskLevel: RiskLevel,
        val description: String
    )

    data class ActionResult(
        val action: Action,
        val success: Boolean,
        val output: String,
        val error: String? = null
    )

    private val _pendingAction = MutableStateFlow<Action?>(null)
    val pendingAction: StateFlow<Action?> = _pendingAction

    private val _lastResult = MutableStateFlow<ActionResult?>(null)
    val lastResult: StateFlow<ActionResult?> = _lastResult

    fun parseAction(llmOutput: String): Action? {
        val start = llmOutput.indexOf("<action>")
        val end   = llmOutput.indexOf("</action>")
        if (start == -1 || end == -1 || end <= start) return null
        return runCatching {
            val json     = JSONObject(llmOutput.substring(start + 8, end).trim())
            val type     = ActionType.entries.find { it.name == json.optString("type") } ?: return null
            val paramsObj = json.optJSONObject("params") ?: JSONObject()
            val params   = paramsObj.keys().asSequence().associateWith { paramsObj.getString(it) }
            Action(
                type        = type,
                params      = params,
                riskLevel   = riskFromString(json.optString("risk", "low")),
                description = json.optString("description", "Max: $type")
            )
        }.getOrNull()
    }

    suspend fun executeAction(action: Action): ActionResult {
        if (permissionGate.isLockedDown()) return ActionResult(action, false, "", "System locked down")
        return if (action.riskLevel is RiskLevel.Medium || action.riskLevel is RiskLevel.High) {
            _pendingAction.value = action
            ActionResult(action, false, "", "Awaiting owner approval")
        } else {
            execute(action)
        }
    }

    fun approvePending() {
        val action = _pendingAction.value ?: return
        _pendingAction.value = null
        scope.launch { execute(action) }
    }

    fun denyPending() {
        val action = _pendingAction.value ?: return
        _pendingAction.value = null
        actionLog.record(action.description, "Max", action.riskLevel.label, false, "Denied by owner")
    }

    suspend fun execute(action: Action): ActionResult {
        val result = runCatching {
            when (action.type) {

                ActionType.SHELL_COMMAND -> {
                    val cmd = action.params["cmd"] ?: error("Missing cmd")
                    val r = terminal.exec(cmd)
                    ActionResult(action, r.success, r.output, if (!r.success) r.stderr else null)
                }

                ActionType.SET_VOLUME -> {
                    val stream = when (action.params["stream"]?.lowercase()) {
                        "ring"         -> AudioManager.STREAM_RING
                        "alarm"        -> AudioManager.STREAM_ALARM
                        "notification" -> AudioManager.STREAM_NOTIFICATION
                        else           -> AudioManager.STREAM_MUSIC
                    }
                    systemController.setVolumePct(stream, action.params["level"]?.toIntOrNull() ?: 50)
                    ActionResult(action, true, "Volume set")
                }

                ActionType.SET_BRIGHTNESS -> {
                    systemController.setBrightnessPct(action.params["percent"]?.toIntOrNull() ?: 50)
                    ActionResult(action, true, "Brightness set")
                }

                ActionType.OPEN_SETTINGS_PANEL -> {
                    when (action.params["panel"]?.lowercase()) {
                        "wifi"          -> systemController.openWifiPanel()
                        "bluetooth"     -> systemController.openBluetoothPanel()
                        "internet"      -> systemController.openInternetPanel()
                        "hotspot"       -> systemController.openHotspotSettings()
                        "battery"       -> systemController.openBatterySaverSettings()
                        "nfc"           -> systemController.openNfcSettings()
                        "write_settings"-> systemController.openWriteSettingsPage()
                    }
                    ActionResult(action, true, "Opened ${action.params["panel"]} settings")
                }

                ActionType.TOGGLE_INTERNET -> {
                    val enable = action.params["enable"]?.toBooleanStrictOrNull() ?: false
                    if (enable) networkGuard.ownerRequestInternet() else networkGuard.recallInternet()
                    ActionResult(action, true, "Internet ${if (enable) "enabled" else "disabled"}")
                }

                ActionType.GET_SYSTEM_STATE -> {
                    systemController.refreshState()
                    ActionResult(action, true, systemController.state.value.toString())
                }

                ActionType.LAUNCH_APP -> {
                    val pkg = action.params["package"] ?: error("Missing package")
                    val r = terminal.exec("am start $pkg")
                    ActionResult(action, r.success, r.output, if (!r.success) r.stderr else null)
                }

                ActionType.RINGER_MODE -> {
                    when (action.params["mode"]?.lowercase()) {
                        "silent"  -> systemController.setRingerSilent()
                        "vibrate" -> systemController.setRingerVibrate()
                        else      -> systemController.setRingerNormal()
                    }
                    ActionResult(action, true, "Ringer: ${action.params["mode"]}")
                }

                ActionType.MODIFY_SYSTEM_PROMPT -> {
                    val prompt = action.params["prompt"] ?: error("Missing prompt")
                    MaxIdentity.updatePrompt(prompt)
                    ActionResult(action, true, "System prompt updated. Takes effect on next message.")
                }

                ActionType.ADD_RULE -> {
                    val rule = action.params["rule"] ?: error("Missing rule")
                    MaxIdentity.addRule(rule)
                    ActionResult(action, true, "Rule added: $rule")
                }

                ActionType.WRITE_FILE -> {
                    val path    = action.params["path"]    ?: error("Missing path")
                    val content = action.params["content"] ?: ""
                    val file    = File(filesDir, path).apply { parentFile?.mkdirs() }
                    file.writeText(content)
                    ActionResult(action, true, "Wrote ${file.length()} bytes → ${file.absolutePath}")
                }

                ActionType.READ_FILE -> {
                    val path = action.params["path"] ?: error("Missing path")
                    val file = File(filesDir, path)
                    if (!file.exists()) error("File not found: $path")
                    ActionResult(action, true, file.readText().take(4000))
                }

                ActionType.LIST_DIR -> {
                    val path = action.params["path"] ?: "."
                    val dir  = File(filesDir, path)
                    val listing = dir.listFiles()
                        ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                        ?.joinToString("\n") { f ->
                            if (f.isDirectory) "[dir]  ${f.name}/"
                            else "       ${f.name}  (${f.length()} B)"
                        } ?: "(empty or does not exist)"
                    ActionResult(action, true, listing)
                }

                ActionType.LOAD_DEX -> {
                    val dexPath   = action.params["dex_path"]   ?: error("Missing dex_path")
                    val className = action.params["class_name"] ?: error("Missing class_name")
                    val resolved  = File(filesDir, dexPath).let { if (it.exists()) it.absolutePath else dexPath }
                    val r = hotSwapper.loadFromDex(resolved, className)
                    if (r.success) ActionResult(action, true, "Loaded class $className from $dexPath")
                    else ActionResult(action, false, "", r.error)
                }

                ActionType.SELF_DIAGNOSE -> {
                    val sb = StringBuilder()
                    val shellTest = terminal.exec("echo health_ok")
                    sb.appendLine("Shell:          ${if (shellTest.success && "health_ok" in shellTest.stdout) "✓" else "✗ ${shellTest.stderr.take(80)}"}")
                    val testFile  = File(filesDir, ".healthcheck").apply { writeText("ok") }
                    sb.appendLine("Storage:        ${if (testFile.exists()) "✓" else "✗"}")
                    testFile.delete()
                    sb.appendLine("Model loaded:   ${if (modelManager.state.value.isLoaded) "✓ ${modelManager.state.value.loadedModel?.name}" else "✗ none"}")
                    sb.appendLine("Custom prompt:  ${if (MaxIdentity.hasCustomPrompt()) "YES" else "default"}")
                    sb.appendLine("Custom rules:   ${MaxIdentity.getRules().size}")
                    sb.appendLine("Active DEX swaps: ${hotSwapper.swaps.value.count { it.active }}")
                    sb.appendLine("Saved patches:  ${hotSwapper.listPatches().size}")
                    sb.appendLine("Active network: ${networkGuard.state.value.name}")
                    ActionResult(action, true, sb.toString().trim())
                }

                ActionType.SET_TTS_VOICE -> {
                    val gender = action.params["gender"] ?: "male"
                    val pitch  = action.params["pitch"]?.toFloatOrNull()
                        ?: if (gender.lowercase() == "male") 0.8f else 1.1f
                    val rate   = action.params["rate"]?.toFloatOrNull() ?: 0.95f
                    onSetVoice?.invoke(gender, pitch, rate)
                    ActionResult(action, true, "Voice → $gender (pitch=$pitch, rate=$rate)")
                }

                ActionType.EXECUTE_SCRIPT -> {
                    val script = action.params["script"] ?: error("Missing script")
                    val r = scriptingEngine?.execute(script)
                        ?: error("ScriptingEngine not available")
                    ActionResult(action, r.success, r.output?.toString() ?: "", r.error)
                }

                ActionType.SAVE_AUTORUN_SCRIPT -> {
                    val name   = action.params["name"]   ?: error("Missing name")
                    val script = action.params["script"] ?: error("Missing script")
                    val record = scriptingEngine?.save(name, script, autorun = true)
                        ?: error("ScriptingEngine not available")
                    ActionResult(action, true, "Autorun '${record.name}' saved — runs on every startup.")
                }

                ActionType.NONE -> ActionResult(action, true, "No-op")
            }
        }.getOrElse { e ->
            failureDetector.reportException(e, mapOf("action" to action.type.name))
            ActionResult(action, false, "", e.message)
        }

        actionLog.record(
            action      = action.description,
            requestedBy = "Max",
            riskLevel   = action.riskLevel.label,
            approved    = true,
            outcome     = if (result.success) result.output.take(200) else "FAILED: ${result.error}"
        )
        _lastResult.value = result
        return result
    }

    private fun riskFromString(s: String): RiskLevel = when (s.lowercase()) {
        "high"   -> RiskLevel.High
        "medium" -> RiskLevel.Medium
        else     -> RiskLevel.Low
    }
}
