package com.max.agent.terminal

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class TerminalEngine(private val context: Context) {

    var failureDetector: com.max.agent.selffix.FailureDetector? = null

    data class CommandResult(
        val command: String,
        val stdout: String,
        val stderr: String,
        val exitCode: Int,
        val durationMs: Long
    ) {
        val success: Boolean get() = exitCode == 0
        val output: String get() = buildString {
            if (stdout.isNotBlank()) append(stdout)
            if (stderr.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append(stderr)
            }
        }
    }

    data class HistoryEntry(
        val id: Long = System.currentTimeMillis(),
        val command: String,
        val output: String,
        val exitCode: Int,
        val isError: Boolean
    )

    
    private val errorHandler = CoroutineExceptionHandler { _, t ->
        android.util.Log.e("Max", "Unhandled: ${t.message}", t)
        try { context.filesDir.resolve("errors.log")
            .appendText("[${System.currentTimeMillis()}] ${t.javaClass.simpleName}: ${t.message}
${t.stackTraceToString().take(800)}

") }
        catch (_: Exception) {}
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errorHandler)
    private val mutex = Mutex()

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning

    private val workDir = context.filesDir.absolutePath

    suspend fun exec(command: String, timeoutMs: Long = 30_000L): CommandResult {
        return mutex.withLock {
            _isRunning.value = true
            val start = System.currentTimeMillis()
            try {
                withTimeout(timeoutMs) {
                    withContext(Dispatchers.IO) {
                        val process = ProcessBuilder("/system/bin/sh", "-c", command)
                            .directory(context.filesDir)
                            .redirectErrorStream(false)
                            .start()

                        var stdout = ""
                        var stderr = ""
                        val tOut = Thread { stdout = process.inputStream.bufferedReader().readText() }
                        val tErr = Thread { stderr = process.errorStream.bufferedReader().readText() }
                        tOut.start(); tErr.start()
                        process.waitFor()
                        tOut.join();  tErr.join()

                        val result = CommandResult(
                            command    = command,
                            stdout     = stdout.trim(),
                            stderr     = stderr.trim(),
                            exitCode   = process.exitValue(),
                            durationMs = System.currentTimeMillis() - start
                        )
                        appendHistory(result)
                        if (!result.success) failureDetector?.reportCommand(command, result.exitCode, result.stderr)
                        result
                    }
                }
            } catch (e: Exception) {
                val result = CommandResult(
                    command = command,
                    stdout = "",
                    stderr = e.message ?: "Timeout or error",
                    exitCode = -1,
                    durationMs = System.currentTimeMillis() - start
                )
                appendHistory(result)
                result
            } finally {
                _isRunning.value = false
            }
        }
    }

    suspend fun execScript(commands: List<String>): List<CommandResult> =
        commands.map { exec(it) }

    fun execAsync(command: String, onResult: (CommandResult) -> Unit = {}) {
        scope.launch { onResult(exec(command)) }
    }

    fun diagnoseSelf(): String = buildString {
        appendLine("=== Max Self-Diagnostic ===")
        appendLine("Files dir: ${context.filesDir}")
        appendLine("Cache dir: ${context.cacheDir}")
        appendLine("Models dir: ${context.filesDir}/models")
        val modelsDir = java.io.File(context.filesDir, "models")
        if (modelsDir.exists()) {
            modelsDir.listFiles()?.forEach { appendLine("  model: ${it.name} (${it.length() / 1_048_576}MB)") }
        } else {
            appendLine("  (no models directory)")
        }
    }

    private fun appendHistory(result: CommandResult) {
        val entry = HistoryEntry(
            command = result.command,
            output = result.output,
            exitCode = result.exitCode,
            isError = !result.success
        )
        _history.value = (_history.value + entry).takeLast(500)
    }

    fun clearHistory() { _history.value = emptyList() }
}
