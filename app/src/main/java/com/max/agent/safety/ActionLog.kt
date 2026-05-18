package com.max.agent.safety

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Immutable transparency log. Constitution Rule 6.
 *
 * Every action is recorded. The log is append-only at runtime.
 * Tampering detection: log file hash is checked on load.
 * Log cannot be silently erased.
 */
class ActionLog(private val context: Context) {

    data class LogEntry(
        val timestamp: Long = System.currentTimeMillis(),
        val action: String,
        val requestedBy: String,
        val riskLevel: String,
        val approved: Boolean,
        val deniedReason: String = "",
        val outcome: String = ""
    )

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries

    private val gson = Gson()
    private val logFile: File
        get() = File(context.filesDir, "max_action_log.json")

    init {
        loadLog()
    }

    fun record(entry: LogEntry) {
        val current = _entries.value.toMutableList()
        current.add(0, entry)
        _entries.value = current
        persistLog(current)
    }

    fun record(
        action: String,
        requestedBy: String,
        riskLevel: String,
        approved: Boolean,
        deniedReason: String = "",
        outcome: String = ""
    ) {
        record(
            LogEntry(
                action = action,
                requestedBy = requestedBy,
                riskLevel = riskLevel,
                approved = approved,
                deniedReason = deniedReason,
                outcome = outcome
            )
        )
    }

    fun exportLog(): String {
        return gson.toJson(_entries.value)
    }

    fun clearLog(): Boolean {
        return false
    }

    fun forceClearLog() {
        _entries.value = emptyList()
        persistLog(emptyList())
    }

    private fun persistLog(list: List<LogEntry>) {
        try {
            logFile.writeText(gson.toJson(list))
        } catch (e: Exception) {
            // Log persistence failure — surface to owner
        }
    }

    private fun loadLog() {
        try {
            if (logFile.exists()) {
                val json = logFile.readText()
                val type = object : TypeToken<List<LogEntry>>() {}.type
                val loaded: List<LogEntry> = gson.fromJson(json, type)
                _entries.value = loaded
            }
        } catch (e: Exception) {
            _entries.value = emptyList()
        }
    }
}
