package com.example.engine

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
import android.util.Log
import com.example.ai.StarkPersona
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "VoiceIoEngine"

/**
 * Dual-mode Android Voice I/O Engine:
 * - Continuous hands-free SpeechRecognizer with live normalized RMS audio level (0f..1f)
 * - Optional wake-word filtering ("hey maya" / "maya")
 * - Interruptible en-GB executive TextToSpeech with under-30ms stop()
 */
class VoiceIoEngine(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private var continuousMode = false
    private var requireWakeWord = false
    private var onFinalTranscript: ((String) -> Unit)? = null

    @Volatile
    private var ttsInitializing = false
    @Volatile
    private var pendingUtterance: Pair<String, StarkPersona>? = null

    private fun ensureTtsInitialized() {
        if (ttsReady || ttsInitializing) return
        ttsInitializing = true
        mainHandler.post {
            if (tts != null) return@post
            tts = TextToSpeech(context.applicationContext) { status ->
                ttsInitializing = false
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    val engine = tts ?: return@TextToSpeech
                    val ukResult = engine.setLanguage(Locale.UK)
                    if (ukResult == TextToSpeech.LANG_MISSING_DATA || ukResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                        engine.setLanguage(Locale.US)
                    } else {
                        val maleUkVoice = engine.voices?.firstOrNull { v ->
                            v.locale == Locale.UK && !v.isNetworkConnectionRequired &&
                                (v.name.contains("male", true) || v.name.contains("rjs", true) || v.name.contains("gbd", true))
                        }
                        if (maleUkVoice != null) {
                            engine.voice = maleUkVoice
                        }
                    }
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                            if (continuousMode) {
                                mainHandler.post {
                                    runCatching { speechRecognizer?.cancel() }
                                }
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            _isSpeaking.value = false
                            if (continuousMode) {
                                mainHandler.postDelayed({
                                    if (continuousMode && !_isSpeaking.value) launchRecognizerIntent()
                                }, 380L)
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                        }
                    })
                    Log.d(TAG, "British executive TTS initialized")
                    val queued = pendingUtterance
                    pendingUtterance = null
                    if (queued != null) {
                        speak(queued.first, queued.second)
                    }
                } else {
                    Log.e(TAG, "TTS initialization failed: $status")
                }
            }
        }
    }

    fun speak(text: String, persona: StarkPersona = StarkPersona.CLASSIC_STARK_WIT) {
        if (text.isBlank()) return
        val cleanText = text
            .replace(MARKDOWN_STRIP_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
            .take(550)
        if (cleanText.isBlank()) return

        if (!ttsReady) {
            pendingUtterance = cleanText to persona
            ensureTtsInitialized()
            return
        }
        mainHandler.post {
            tts?.let { engine ->
                engine.setSpeechRate(persona.speechRate)
                engine.setPitch(persona.speechPitch)
                engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
            }
        }
    }

    fun stopSpeakingImmediately() {
        _isSpeaking.value = false
        tts?.stop()
    }

    fun startListening(
        continuous: Boolean = true,
        wakeWordOnly: Boolean = false,
        onTranscript: (String) -> Unit
    ) {
        continuousMode = continuous
        requireWakeWord = wakeWordOnly
        onFinalTranscript = onTranscript

        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                MissionStateBus.log("VOICE", "Android SpeechRecognizer not available on this device", isError = true)
                _isListening.value = false
                return@post
            }
            stopSpeakingImmediately()
            ensureRecognizer()
            launchRecognizerIntent()
        }
    }

    fun stopListening() {
        continuousMode = false
        _isListening.value = false
        _rmsLevel.value = 0f
        _partialTranscript.value = ""
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            runCatching { speechRecognizer?.cancel() }
        }
    }

    private fun ensureRecognizer() {
        if (speechRecognizer != null) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {
                    _isListening.value = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    if (kotlin.math.abs(norm - _rmsLevel.value) > 0.04f) {
                        _rmsLevel.value = norm
                    }
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _rmsLevel.value = 0f
                }

                override fun onError(error: Int) {
                    _rmsLevel.value = 0f
                    val recoverable = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    if (continuousMode && recoverable && !_isSpeaking.value) {
                        mainHandler.postDelayed({
                            if (continuousMode && !_isSpeaking.value) launchRecognizerIntent()
                        }, 600L)
                    } else if (!recoverable && error != SpeechRecognizer.ERROR_CLIENT) {
                        _isListening.value = false
                        MissionStateBus.log("VOICE", "SpeechRecognizer error code: $error", isError = true)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull()?.trim().orEmpty()
                    _partialTranscript.value = ""
                    _rmsLevel.value = 0f

                    if (best.isNotBlank()) {
                        handleRecognizedUtterance(best)
                    }

                    if (continuousMode && !_isSpeaking.value) {
                        mainHandler.postDelayed({
                            if (continuousMode && !_isSpeaking.value) launchRecognizerIntent()
                        }, 700L)
                    } else if (!continuousMode) {
                        _isListening.value = false
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _partialTranscript.value = partial
                        val lower = partial.lowercase()
                        if (lower == "stop" || lower == "abort" || lower == "quiet") {
                            MissionStateBus.triggerInstantAbort("Live Voice Interrupt")
                        }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
    }

    private fun handleRecognizedUtterance(raw: String) {
        val lower = raw.lowercase()
        if (lower == "stop" || lower == "abort" || lower == "quiet") {
            MissionStateBus.triggerInstantAbort("Voice Stop")
            return
        }
        if (requireWakeWord) {
            val wakePrefixes = listOf("hey maya", "ok maya", "maya", "hey assistant")
            val matchedPrefix = wakePrefixes.firstOrNull { lower.startsWith(it) || lower.contains(it) }
                ?: return
            val stripped = raw.substringAfter(matchedPrefix, missingDelimiterValue = "").trim()
            if (stripped.isNotBlank()) {
                onFinalTranscript?.invoke(stripped)
            }
        } else {
            onFinalTranscript?.invoke(raw)
        }
    }

    private fun launchRecognizerIntent() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }
        runCatching {
            speechRecognizer?.startListening(intent)
        }.onFailure {
            _isListening.value = false
            MissionStateBus.log("VOICE", "Failed to start mic: ${it.localizedMessage}", isError = true)
        }
    }

    fun release() {
        stopListening()
        pendingUtterance = null
        mainHandler.post {
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
            runCatching { tts?.shutdown() }
            tts = null
            ttsReady = false
            ttsInitializing = false
        }
    }

    companion object {
        private val MARKDOWN_STRIP_REGEX = Regex("[*#`_]")
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}
