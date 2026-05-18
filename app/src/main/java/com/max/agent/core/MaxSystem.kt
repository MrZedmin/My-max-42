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
 * Max — the core agent system.
 *
 * Orchestrates: ModelManager, PermissionGate, ActionLog, Sandbox, NetworkGuard.
 * All subsystems initialized in order. Constitution loaded at start, immutable.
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
                networkGuard.disableInternet()

                actionLog.record(
                    action = "System initialized",
                    requestedBy = "MaxSystem",
                    riskLevel = "Low",
                    approved = true,
                    outcome = "Version ${Constitution.VERSION}"
                )

                _systemState.value = SystemState.Ready
            } catch (e: Exception) {
                _systemState.value = SystemState.Error("Init failed: ${e.message}")
            }
        }
    }

    fun stopNow() {
        permissionGate.lockdown()
        networkGuard.disableInternet()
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
        networkGuard.disableInternet()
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
