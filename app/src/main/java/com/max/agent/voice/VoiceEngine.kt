package com.max.agent.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import java.util.UUID

class VoiceEngine(private val context: Context) {

    enum class Mode { IDLE, LISTENING, SPEAKING }

    data class Config(
        val preferOffline: Boolean = true,
        val autoSpeak: Boolean = true,
        val handsFree: Boolean = false,
        val ttsSpeed: Float = 1.0f,
        val ttsPitch: Float = 1.0f
    )

    private val _mode = MutableStateFlow(Mode.IDLE)
    val mode: StateFlow<Mode> = _mode

    private val _transcript = MutableStateFlow("")
    val transcript: StateFlow<String> = _transcript

    private val _rms = MutableStateFlow(0f)
    val rms: StateFlow<Float> = _rms

    private val _config = MutableStateFlow(Config())
    val config: StateFlow<Config> = _config

    private val _ttsReady = MutableStateFlow(false)
    val ttsReady: StateFlow<Boolean> = _ttsReady

    private val _sttAvailable = MutableStateFlow(false)
    val sttAvailable: StateFlow<Boolean> = _sttAvailable

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null

    // ── Init ─────────────────────────────────────────────────────────────────

    fun initialize() {
        _sttAvailable.value = SpeechRecognizer.isRecognitionAvailable(context)
        tts = TextToSpeech(context) { status ->
            _ttsReady.value = (status == TextToSpeech.SUCCESS)
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                loadPersistedVoice()
            }
        }
    }

    // ── Config ────────────────────────────────────────────────────────────────

    fun updateConfig(update: Config.() -> Config) {
        val next = _config.value.update()
        _config.value = next
        applyTtsConfig(next)
    }

    private fun applyTtsConfig(c: Config) {
        tts?.setSpeechRate(c.ttsSpeed)
        tts?.setPitch(c.ttsPitch)
    }

    // ── STT ───────────────────────────────────────────────────────────────────

    /**
     * Start listening. Must be called from the main thread.
     * [onResult] is called with the final transcript when speech ends.
     */
    fun startListening(onResult: (String) -> Unit, onError: () -> Unit = {}) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { startListening(onResult, onError) }
            return
        }
        if (_mode.value == Mode.LISTENING) return
        if (!_sttAvailable.value) { _error.value = "Speech recognition not available on this device."; return }

        stopSpeaking()
        _transcript.value = ""
        _error.value = null

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, _config.value.preferOffline)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_500L)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).also { sr ->
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) { _mode.value = Mode.LISTENING }
                override fun onBeginningOfSpeech() {}
                override fun onEndOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) { _rms.value = rmsdB.coerceIn(-2f, 12f) }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEvent(t: Int, p: Bundle?) {}

                override fun onPartialResults(partial: Bundle?) {
                    val text = partial
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull() ?: return
                    _transcript.value = text
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim() ?: ""
                    _rms.value = 0f
                    _transcript.value = text
                    _mode.value = Mode.IDLE
                    if (text.isNotBlank()) onResult(text) else onError()
                }

                override fun onError(error: Int) {
                    _rms.value = 0f
                    _mode.value = Mode.IDLE
                    _error.value = sttErrorString(error)
                    onError()
                }
            })
            sr.startListening(intent)
        }
    }

    fun stopListening() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { stopListening() }
            return
        }
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        _mode.value = Mode.IDLE
        _transcript.value = ""
    }

    // ── TTS ───────────────────────────────────────────────────────────────────

    /**
     * Speak [text] aloud. [onDone] fires when the utterance completes.
     * Strips markdown symbols so they aren't read aloud.
     */
    fun speak(text: String, onDone: () -> Unit = {}) {
        val t = tts ?: return
        if (!_ttsReady.value) { Handler(Looper.getMainLooper()).postDelayed({ onDone() }, 50L); return }

        val clean = text
            .replace(Regex("```[\\s\\S]*?```"), "")  // strip code blocks
            .replace(Regex("[*_`#>|~]"), "")           // strip markdown symbols
            .replace(Regex("\\[(.*?)]\\(.*?\\)"), "$1") // links → label only
            .trim()

        if (clean.isBlank()) { Handler(Looper.getMainLooper()).post { onDone() }; return }

        val id = UUID.randomUUID().toString()
        _mode.value = Mode.SPEAKING

        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(u: String?) { _mode.value = Mode.SPEAKING }
            override fun onDone(u: String?)  { _mode.value = Mode.IDLE; Handler(Looper.getMainLooper()).postDelayed({ onDone() }, 400L) }
            override fun onError(u: String?) { _mode.value = Mode.IDLE; Handler(Looper.getMainLooper()).postDelayed({ onDone() }, 400L) }
        })
        t.speak(clean, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    fun stopSpeaking() {
        tts?.stop()
        _mode.value = Mode.IDLE
    }

    fun isSpeaking() = _mode.value == Mode.SPEAKING

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    fun destroy() {
        recognizer?.destroy()
        recognizer = null
        tts?.shutdown()
        tts = null
        _mode.value = Mode.IDLE
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun sttErrorString(code: Int) = when (code) {
        SpeechRecognizer.ERROR_AUDIO                  -> "Audio recording error."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "RECORD_AUDIO permission required."
        SpeechRecognizer.ERROR_NETWORK                -> "Network error — enable offline mode in voice settings."
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT        -> "Network timeout."
        SpeechRecognizer.ERROR_NO_MATCH               -> null // silence / no speech — not an error to show
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY        -> "Recognizer busy, try again."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT         -> null // silence
        else                                          -> null
    }

    fun getTts(): android.speech.tts.TextToSpeech? = tts

    fun setVoice(gender: String = "male", pitch: Float? = null, rate: Float? = null) {
        val t = tts ?: return
        val targetPitch = pitch ?: if (gender.equals("male", ignoreCase = true)) 0.65f else 1.15f
        val targetRate  = rate  ?: 0.92f
        t.setPitch(targetPitch)
        t.setSpeechRate(targetRate)
        // Try name-based match as bonus — works if engine supports it
        val offline = t.voices?.filter { !it.isNetworkConnectionRequired && it.locale.language == "en" } ?: emptyList()
        val chosen = if (gender.equals("male", ignoreCase = true))
            offline.firstOrNull { v -> v.name.contains("male", true) || v.name.contains("-m-", true) || v.name.contains("#male", true) }
        else
            offline.firstOrNull { v -> v.name.contains("female", true) || v.name.contains("-f-", true) || v.name.contains("#female", true) }
        chosen?.let { t.voice = it }
        // Persist so voice survives restart
        context.getSharedPreferences("voice_prefs", Context.MODE_PRIVATE).edit()
            .putString("gender", gender)
            .putFloat("pitch",  targetPitch)
            .putFloat("rate",   targetRate)
            .putString("voice", chosen?.name ?: "")
            .apply()
    }

    private fun loadPersistedVoice() {
        val p = context.getSharedPreferences("voice_prefs", Context.MODE_PRIVATE)
        val gender = p.getString("gender", null) ?: return
        val pitch  = p.getFloat("pitch", if (gender == "male") 0.65f else 1.15f)
        val rate   = p.getFloat("rate",  0.92f)
        tts?.setPitch(pitch)
        tts?.setSpeechRate(rate)
        val vName = p.getString("voice", null)
        if (!vName.isNullOrBlank()) tts?.voices?.find { it.name == vName }?.let { tts?.voice = it }
    }
}
