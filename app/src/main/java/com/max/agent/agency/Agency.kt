package com.max.agent.agency

import android.content.Context
import android.media.AudioManager
import com.max.agent.network.NetworkGuard
import com.max.agent.safety.ActionLog
import com.max.agent.safety.Constitution.RiskLevel
import com.max.agent.safety.PermissionGate
import com.max.agent.selffix.FailureDetector
import com.max.agent.system.SystemController
import com.max.agent.terminal.TerminalEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

class Agency(
    private val context: Context,
    private val terminal: TerminalEngine,
    private val systemController: SystemController,
    private val networkGuard: NetworkGuard,
    private val permissionGate: PermissionGate,
    private val actionLog: ActionLog,
    private val failureDetector: FailureDetector
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    enum class ActionType {
        SHELL_COMMAND,
        SET_VOLUME,
        SET_BRIGHTNESS,
        OPEN_SETTINGS_PANEL,
        TOGGLE_INTERNET,
        GET_SYSTEM_STATE,
        LAUNCH_APP,
        RINGER_MODE,
        NONE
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

    /**
     * Parse an action tag from LLM output.
     * Format: <action>{"type":"SHELL_COMMAND","params":{"cmd":"ls"},"risk":"LOW","description":"List files"}</action>
     */
    fun parseAction(llmOutput: String): Action? {
        val start = llmOutput.indexOf("<action>")
        val end = llmOutput.indexOf("</action>")
        if (start == -1 || end == -1 || end <= start) return null
        return runCatching {
            val json = JSONObject(llmOutput.substring(start + 8, end).trim())
            val type = ActionType.entries.find { it.name == json.optString("type") } ?: return null
            val paramsObj = json.optJSONObject("params") ?: JSONObject()
            val params = paramsObj.keys().asSequence().associateWith { paramsObj.getString(it) }
            Action(
                type = type,
                params = params,
                riskLevel = riskFromString(json.optString("risk", "medium")),
                description = json.optString("description", "Max action: $type")
            )
        }.getOrNull()
    }

    private fun riskFromString(s: String): RiskLevel = when (s.lowercase()) {
        "high" -> RiskLevel.High
        "medium" -> RiskLevel.Medium
        else -> RiskLevel.Low
    }

    fun queueAction(action: Action) {
        if (permissionGate.isLockedDown()) return
        if (action.riskLevel is RiskLevel.Medium || action.riskLevel is RiskLevel.High) {
            _pendingAction.value = action
        } else {
            scope.launch { execute(action) }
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
        actionLog.record(
            action = action.description,
            requestedBy = "Max",
            riskLevel = action.riskLevel.label,
            approved = false,
            outcome = "Denied by owner"
        )
    }

    private suspend fun execute(action: Action): ActionResult {
        val result = runCatching {
            when (action.type) {
                ActionType.SHELL_COMMAND -> {
                    val cmd = action.params["cmd"] ?: error("Missing cmd")
                    val r = terminal.exec(cmd)
                    ActionResult(action, r.success, r.output, if (!r.success) r.stderr else null)
                }
                ActionType.SET_VOLUME -> {
                    val stream = when (action.params["stream"]?.lowercase()) {
                        "ring" -> AudioManager.STREAM_RING
                        "alarm" -> AudioManager.STREAM_ALARM
                        "notification" -> AudioManager.STREAM_NOTIFICATION
                        else -> AudioManager.STREAM_MUSIC
                    }
                    val pct = action.params["level"]?.toIntOrNull() ?: 50
                    systemController.setVolumePct(stream, pct)
                    ActionResult(action, true, "Volume set to $pct%")
                }
                ActionType.SET_BRIGHTNESS -> {
                    val pct = action.params["percent"]?.toIntOrNull() ?: 50
                    systemController.setBrightnessPct(pct)
                    ActionResult(action, true, "Brightness set to $pct%")
                }
                ActionType.OPEN_SETTINGS_PANEL -> {
                    when (action.params["panel"]?.lowercase()) {
                        "wifi" -> systemController.openWifiPanel()
                        "bluetooth" -> systemController.openBluetoothPanel()
                        "internet" -> systemController.openInternetPanel()
                        "hotspot" -> systemController.openHotspotSettings()
                        "battery" -> systemController.openBatterySaverSettings()
                        "nfc" -> systemController.openNfcSettings()
                        "write_settings" -> systemController.openWriteSettingsPage()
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
                        "silent" -> systemController.setRingerSilent()
                        "vibrate" -> systemController.setRingerVibrate()
                        else -> systemController.setRingerNormal()
                    }
                    ActionResult(action, true, "Ringer set to ${action.params["mode"]}")
                }
                ActionType.NONE -> ActionResult(action, true, "No-op")
            }
        }.getOrElse { e ->
            failureDetector.reportException(e, mapOf("action" to action.type.name))
            ActionResult(action, false, "", e.message)
        }

        actionLog.record(
            action = action.description,
            requestedBy = "Max",
            riskLevel = action.riskLevel.label,
            approved = true,
            outcome = if (result.success) result.output.take(200) else "FAILED: ${result.error}"
        )
        _lastResult.value = result
        return result
    }
}
