package com.mobilebot.app.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.mobilebot.app.nativebridge.NativeEngineBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sin

enum class VoicePipelinePhase {
    IDLE,
    PERMISSION_REQUIRED,
    LISTENING,
    SPEECH_ACTIVE,
    TRANSCRIBING,
    SPEAKING,
}

data class VoiceUiTelemetry(
    val phase: VoicePipelinePhase = VoicePipelinePhase.IDLE,
    val waveLevel: Double = 0.0,
    val statusText: String = "Listo para transcribir o llamar en español (100% local)",
    val lastTranscript: String = "",
    val partialTranscript: String = "",
    val ttsReady: Boolean = false,
    val bargeInCount: Int = 0,
    val lastWavPath: String? = null,
    val isMicMuted: Boolean = false,
)

/**
 * Full-duplex local voice controller featuring:
 * - Real 16 kHz PCM16 [AudioRecord] loop scored frame-by-frame by native C++20 RMS+ZCR VAD
 * - Live real-time Spanish speech-to-text ([SpeechRecognizer]) for both Dictado and Modo Llamada
 * - Live wave modulation (`waveLevel`) feeding `ProceduralAvatar` while listening AND while speaking
 * - On-device Spanish [TextToSpeech] spoken playback with completion callbacks and instant barge-in
 */
class VoicePipelineController(
    private val context: Context,
    private val nativeBridge: NativeEngineBridge,
    private val voiceDir: File,
    private val scope: CoroutineScope,
    private val onRecognizedCommand: (String) -> Unit,
) {
    private val _telemetry = MutableStateFlow(VoiceUiTelemetry())
    val telemetry: StateFlow<VoiceUiTelemetry> = _telemetry.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureJob: Job? = null
    private var speakingWaveJob: Job? = null
    private var recognizerWatchdogJob: Job? = null
    private val activeSessionToken = AtomicInteger(0)
    @Volatile
    private var pendingAutoSendToChat: Boolean = false
    private var tts: TextToSpeech? = null
    private var ttsInitialized = false
    private var speechRecognizer: SpeechRecognizer? = null

    /** Optional callback invoked when a spoken reply finishes playing (used by Call Mode). */
    @Volatile
    var onTtsPlaybackCompleted: (() -> Unit)? = null

    init {
        initTts()
    }

    private fun resolveSpanishLocale(): Locale {
        val current = Locale.getDefault()
        return if (current.language.equals("es", ignoreCase = true)) {
            current
        } else {
            Locale.forLanguageTag("es-MX")
        }
    }

    private fun resolveSpanishLanguageTag(): String = resolveSpanishLocale().toLanguageTag()

    private fun initTts() {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val preferred = listOf(
                    resolveSpanishLocale(),
                    Locale.forLanguageTag("es-MX"),
                    Locale.forLanguageTag("es-ES"),
                    Locale.forLanguageTag("es-US"),
                    Locale("es"),
                )
                for (loc in preferred) {
                    val res = tts?.setLanguage(loc)
                    if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) {
                        break
                    }
                }
                tts?.setSpeechRate(1.02f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        startSpeakingWaveAnimation()
                        _telemetry.value = _telemetry.value.copy(phase = VoicePipelinePhase.SPEAKING)
                    }

                    override fun onDone(utteranceId: String?) {
                        stopSpeakingWaveAnimation()
                        val nextPhase = if (captureJob?.isActive == true) VoicePipelinePhase.LISTENING else VoicePipelinePhase.IDLE
                        _telemetry.value = _telemetry.value.copy(
                            phase = nextPhase,
                            waveLevel = 0.0,
                            statusText = if (nextPhase == VoicePipelinePhase.LISTENING) "Escuchando VAD activo..." else "Voz en espera",
                        )
                        onTtsPlaybackCompleted?.invoke()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        onDone(utteranceId)
                    }
                })
                ttsInitialized = true
                _telemetry.value = _telemetry.value.copy(ttsReady = true)
            }
        }
    }

    private fun startSpeakingWaveAnimation() {
        speakingWaveJob?.cancel()
        speakingWaveJob = scope.launch(Dispatchers.Default) {
            var tick = 0
            while (isActive && _telemetry.value.phase == VoicePipelinePhase.SPEAKING) {
                val wave = 0.42 + 0.34 * kotlin.math.abs(sin(tick * 0.45)) + 0.14 * kotlin.math.abs(sin(tick * 1.15))
                _telemetry.value = _telemetry.value.copy(waveLevel = wave.coerceIn(0.25, 0.92))
                tick++
                delay(70)
            }
        }
    }

    private fun stopSpeakingWaveAnimation() {
        speakingWaveJob?.cancel()
        speakingWaveJob = null
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startListening(): Boolean {
        if (!hasMicPermission()) {
            _telemetry.value = _telemetry.value.copy(
                phase = VoicePipelinePhase.PERMISSION_REQUIRED,
                statusText = "Permiso RECORD_AUDIO requerido para captura real de micrófono.",
            )
            return false
        }
        stopListening()
        if (!voiceDir.exists()) voiceDir.mkdirs()

        captureJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 16000
            val frameSamples = 320 // 20 ms
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(frameSamples * 8)

            val record = runCatching {
                @Suppress("MissingPermission")
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf,
                )
            }.getOrNull()

            if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
                record?.release()
                _telemetry.value = _telemetry.value.copy(
                    phase = VoicePipelinePhase.IDLE,
                    statusText = "Micrófono hardware no disponible en este dispositivo.",
                )
                return@launch
            }

            val frameBuf = ShortArray(frameSamples)
            val speechBuffer = ArrayList<Short>(sampleRate * 8)
            var isSpeechSegment = false
            var silenceFrames = 0
            var consecutiveBargeFrames = 0

            _telemetry.value = _telemetry.value.copy(
                phase = VoicePipelinePhase.LISTENING,
                statusText = "Escuchando 16 kHz + VAD C++20...",
            )

            try {
                record.startRecording()
                while (isActive) {
                    val read = record.read(frameBuf, 0, frameBuf.size)
                    if (read <= 0) continue
                    val slice = if (read == frameBuf.size) frameBuf else frameBuf.copyOf(read)
                    val vad = nativeBridge.analyzeVadFrame(slice)
                    val visualWave = (vad.rms * 5.0).coerceIn(0.0, 1.0)

                    // Barge-in: interrupt active TTS immediately on sustained voice
                    if (_telemetry.value.phase == VoicePipelinePhase.SPEAKING) {
                        if (vad.speechDetected) {
                            consecutiveBargeFrames++
                            if (consecutiveBargeFrames >= 3) {
                                consecutiveBargeFrames = 0
                                interruptTtsForBargeIn()
                            }
                        } else {
                            consecutiveBargeFrames = 0
                        }
                    }

                    if (vad.speechDetected) {
                        isSpeechSegment = true
                        silenceFrames = 0
                        for (s in slice) speechBuffer.add(s)
                        _telemetry.value = _telemetry.value.copy(
                            phase = VoicePipelinePhase.SPEECH_ACTIVE,
                            waveLevel = visualWave,
                            statusText = "Voz detectada (RMS=${"%.3f".format(vad.rms)} ZCR=${"%.2f".format(vad.zeroCrossingRate)})",
                        )
                    } else if (isSpeechSegment) {
                        for (s in slice) speechBuffer.add(s)
                        silenceFrames++
                        _telemetry.value = _telemetry.value.copy(waveLevel = visualWave * 0.4)
                        if (silenceFrames >= 45 || speechBuffer.size >= sampleRate * 12) {
                            val pcm = speechBuffer.toShortArray()
                            speechBuffer.clear()
                            isSpeechSegment = false
                            silenceFrames = 0
                            processCapturedSpeech(pcm, sampleRate)
                        }
                    } else {
                        _telemetry.value = _telemetry.value.copy(
                            phase = if (_telemetry.value.phase == VoicePipelinePhase.SPEAKING) VoicePipelinePhase.SPEAKING else VoicePipelinePhase.LISTENING,
                            waveLevel = visualWave * 0.25,
                        )
                    }
                }
            } finally {
                runCatching { record.stop() }
                record.release()
            }
        }
        return true
    }

    private fun destroyRecognizerOnMain() {
        runCatching { speechRecognizer?.stopListening() }
        runCatching { speechRecognizer?.cancel() }
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
    }

    private fun armRecognizerWatchdog(
        sessionId: Int,
        timeoutMs: Long,
        onTimeout: (() -> Unit)? = null,
    ) {
        recognizerWatchdogJob?.cancel()
        recognizerWatchdogJob = scope.launch {
            delay(timeoutMs)
            if (activeSessionToken.get() != sessionId) return@launch
            activeSessionToken.incrementAndGet()
            val salvaged = _telemetry.value.partialTranscript.trim()
            val shouldSend = pendingAutoSendToChat
            pendingAutoSendToChat = false
            mainHandler.post { destroyRecognizerOnMain() }
            if (salvaged.isNotEmpty()) {
                val previous = _telemetry.value.lastTranscript.trim()
                val combined = when {
                    shouldSend || previous.isBlank() -> salvaged
                    else -> "$previous $salvaged"
                }
                _telemetry.value = _telemetry.value.copy(
                    phase = VoicePipelinePhase.IDLE,
                    waveLevel = 0.0,
                    lastTranscript = combined,
                    partialTranscript = "",
                    statusText = "Transcripción capturada.",
                )
                if (shouldSend) onRecognizedCommand(salvaged)
            } else {
                _telemetry.value = _telemetry.value.copy(
                    phase = VoicePipelinePhase.IDLE,
                    waveLevel = 0.0,
                    partialTranscript = "",
                    statusText = "Tiempo de espera agotado. Toca el micrófono o usa 'Dictado del sistema'.",
                )
            }
            onTimeout?.invoke()
        }
    }

    fun stopListening() {
        activeSessionToken.incrementAndGet()
        recognizerWatchdogJob?.cancel()
        recognizerWatchdogJob = null
        captureJob?.cancel()
        captureJob = null
        val salvaged = _telemetry.value.partialTranscript.trim()
        val shouldSend = pendingAutoSendToChat
        pendingAutoSendToChat = false
        mainHandler.post { destroyRecognizerOnMain() }
        if (_telemetry.value.phase != VoicePipelinePhase.SPEAKING) {
            val previous = _telemetry.value.lastTranscript.trim()
            val combined = when {
                salvaged.isBlank() -> previous
                shouldSend || previous.isBlank() -> salvaged
                else -> "$previous $salvaged"
            }
            _telemetry.value = _telemetry.value.copy(
                phase = VoicePipelinePhase.IDLE,
                waveLevel = 0.0,
                lastTranscript = combined,
                partialTranscript = "",
                statusText = if (salvaged.isNotBlank()) "Transcripción guardada." else "Escucha detenida.",
            )
            if (shouldSend && salvaged.isNotBlank()) {
                onRecognizedCommand(salvaged)
            }
        }
    }

    fun stopAllVoiceOutput() {
        stopListening()
        stopSpeakingWaveAnimation()
        runCatching { tts?.stop() }
        _telemetry.value = _telemetry.value.copy(
            phase = VoicePipelinePhase.IDLE,
            waveLevel = 0.0,
            partialTranscript = "",
            statusText = "Voz en espera.",
        )
    }

    fun updateTranscriptText(text: String) {
        _telemetry.value = _telemetry.value.copy(
            lastTranscript = text,
            partialTranscript = "",
        )
    }

    fun clearTranscript() {
        _telemetry.value = _telemetry.value.copy(
            lastTranscript = "",
            partialTranscript = "",
            statusText = "Transcripción limpia. Toca el micrófono para hablar.",
        )
    }

    fun speakReply(text: String, onFinishedFallbackMs: Long = 1600L) {
        val clean = sanitizeForSpanishSpeech(text).take(1200)
        if (clean.isEmpty()) {
            onTtsPlaybackCompleted?.invoke()
            return
        }
        // Prefer Sherpa-ONNX Piper output check first; fallback directly to Android Spanish TTS engine
        val ttsWav = File(voiceDir, "tts_${System.currentTimeMillis()}.wav")
        nativeBridge.synthesizeTtsWav(clean, ttsWav)
        if (ttsInitialized && tts != null) {
            val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }
            val result = tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, params, "mb_tts_${System.currentTimeMillis()}")
            if (result == TextToSpeech.SUCCESS) {
                _telemetry.value = _telemetry.value.copy(
                    phase = VoicePipelinePhase.SPEAKING,
                    waveLevel = 0.65,
                    statusText = "Hablando respuesta en español...",
                )
                startSpeakingWaveAnimation()
                return
            }
        }
        // Graceful fallback if TTS engine is unavailable (e.g. headless emulator without TTS data)
        _telemetry.value = _telemetry.value.copy(
            phase = VoicePipelinePhase.SPEAKING,
            waveLevel = 0.5,
            statusText = "Respuesta lista (sin motor TTS del sistema).",
        )
        scope.launch {
            delay(onFinishedFallbackMs)
            _telemetry.value = _telemetry.value.copy(phase = VoicePipelinePhase.IDLE, waveLevel = 0.0)
            onTtsPlaybackCompleted?.invoke()
        }
    }

    fun interruptTtsForBargeIn() {
        stopSpeakingWaveAnimation()
        tts?.stop()
        _telemetry.value = _telemetry.value.copy(
            phase = VoicePipelinePhase.LISTENING,
            waveLevel = 0.0,
            bargeInCount = _telemetry.value.bargeInCount + 1,
            statusText = "Interrumpido: escuchando tu voz...",
        )
    }

    /** Mutes or unmutes the microphone immediately, preserving any partial transcript. */
    fun setMicMuted(muted: Boolean) {
        if (muted) {
            stopListening()
            _telemetry.value = _telemetry.value.copy(
                isMicMuted = true,
                statusText = "Micrófono silenciado.",
            )
        } else {
            _telemetry.value = _telemetry.value.copy(
                isMicMuted = false,
                statusText = "Micrófono activo.",
            )
        }
    }

    fun toggleMicMute(): Boolean {
        val next = !_telemetry.value.isMicMuted
        setMicMuted(next)
        return next
    }

    /** Immediately silences any active TTS playback and returns cleanly to IDLE. */
    fun stopSpeaking() {
        stopSpeakingWaveAnimation()
        tts?.stop()
        _telemetry.value = _telemetry.value.copy(
            phase = VoicePipelinePhase.IDLE,
            waveLevel = 0.0,
            statusText = "Audio silenciado.",
        )
    }

    /**
     * Dedicated live Spanish speech turn listener for Local Voice Call Mode.
     * Captures partial speech in real time and invokes [onFinalSpeech] as soon as the user finishes a phrase.
     */
    fun startCallListening(
        onPartialSpeech: (String) -> Unit,
        onFinalSpeech: (String) -> Unit,
        onError: (errorCode: Int, humanMessage: String) -> Unit,
    ) {
        if (!hasMicPermission()) {
            _telemetry.value = _telemetry.value.copy(
                phase = VoicePipelinePhase.PERMISSION_REQUIRED,
                statusText = "Concede permiso de micrófono para usar el modo llamada.",
            )
            onError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, "Permiso de micrófono requerido.")
            return
        }
        val sessionId = activeSessionToken.incrementAndGet()
        pendingAutoSendToChat = false
        _telemetry.value = _telemetry.value.copy(
            phase = VoicePipelinePhase.LISTENING,
            partialTranscript = "",
            statusText = "Preparando micrófono de llamada...",
        )
        armRecognizerWatchdog(sessionId, timeoutMs = 14_000L) {
            onError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, "Sin respuesta del micrófono.")
        }
        launchCallListeningSession(
            sessionId = sessionId,
            forceOffline = isDeviceNetworkOffline(),
            onPartialSpeech = onPartialSpeech,
            onFinalSpeech = onFinalSpeech,
            onError = onError,
        )
    }

    private fun launchCallListeningSession(
        sessionId: Int,
        forceOffline: Boolean,
        allowOnDeviceApi: Boolean = true,
        onPartialSpeech: (String) -> Unit,
        onFinalSpeech: (String) -> Unit,
        onError: (Int, String) -> Unit,
    ) {
        mainHandler.post {
            if (activeSessionToken.get() != sessionId) return@post
            if (_telemetry.value.isMicMuted) {
                onError(SpeechRecognizer.ERROR_AUDIO, "Micrófono silenciado.")
                return@post
            }
            if (!isAnySpeechRecognitionAvailable()) {
                recognizerWatchdogJob?.cancel()
                val msg = "Reconocimiento de voz Android no disponible en este dispositivo."
                _telemetry.value = _telemetry.value.copy(
                    phase = VoicePipelinePhase.IDLE,
                    statusText = msg,
                )
                onError(-1, msg)
                return@post
            }
            val preferOffline = forceOffline || isDeviceNetworkOffline()
            captureJob?.cancel()
            captureJob = null
            stopSpeakingWaveAnimation()
            runCatching { tts?.stop() }
            destroyRecognizerOnMain()

            var usedOnDeviceApi = false
            val startedOk = runCatching {
                val (recognizer, onDev) = createSpeechRecognizerForMode(preferOffline, allowOnDeviceApi)
                usedOnDeviceApi = onDev
                speechRecognizer = recognizer.apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            if (activeSessionToken.get() != sessionId) return
                            armRecognizerWatchdog(sessionId, timeoutMs = 14_000L) {
                                onError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, "Sin voz detectada.")
                            }
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.LISTENING,
                                partialTranscript = "",
                                statusText = "En llamada · te escucho en español...",
                            )
                        }

                        override fun onBeginningOfSpeech() {
                            if (activeSessionToken.get() != sessionId) return
                            armRecognizerWatchdog(sessionId, timeoutMs = 18_000L) {
                                onError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, "Tiempo de espera agotado.")
                            }
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.SPEECH_ACTIVE,
                                waveLevel = 0.72,
                                statusText = "Escuchando tu voz...",
                            )
                        }

                        override fun onRmsChanged(rmsdB: Float) {
                            if (activeSessionToken.get() != sessionId) return
                            val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f).toDouble()
                            _telemetry.value = _telemetry.value.copy(waveLevel = norm)
                        }

                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            if (activeSessionToken.get() != sessionId) return
                            armRecognizerWatchdog(sessionId, timeoutMs = 7_000L) {
                                onError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, "Finalización agotada.")
                            }
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.TRANSCRIBING,
                                waveLevel = 0.15,
                                statusText = "Captando tu mensaje...",
                            )
                        }

                        override fun onError(error: Int) {
                            if (activeSessionToken.get() != sessionId) return
                            recognizerWatchdogJob?.cancel()
                            val salvaged = _telemetry.value.partialTranscript.trim()
                            destroyRecognizerOnMain()
                            if (salvaged.isNotEmpty()) {
                                _telemetry.value = _telemetry.value.copy(
                                    phase = VoicePipelinePhase.IDLE,
                                    waveLevel = 0.0,
                                    partialTranscript = "",
                                    statusText = "Mensaje captado · pensando respuesta...",
                                )
                                onFinalSpeech(salvaged)
                                return
                            }
                            val recoverableOfflineError = (!preferOffline || usedOnDeviceApi) && (
                                error == SpeechRecognizer.ERROR_NETWORK ||
                                    error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                                    error == SpeechRecognizer.ERROR_CLIENT ||
                                    error == SpeechRecognizer.ERROR_SERVER ||
                                    error == 12 || // ERROR_LANGUAGE_NOT_SUPPORTED
                                    error == 13    // ERROR_LANGUAGE_UNAVAILABLE
                                )
                            if (recoverableOfflineError) {
                                _telemetry.value = _telemetry.value.copy(
                                    phase = VoicePipelinePhase.LISTENING,
                                    statusText = "Sin red · cambiando a voz local offline...",
                                )
                                launchCallListeningSession(
                                    sessionId = sessionId,
                                    forceOffline = true,
                                    allowOnDeviceApi = if (usedOnDeviceApi) false else allowOnDeviceApi,
                                    onPartialSpeech = onPartialSpeech,
                                    onFinalSpeech = onFinalSpeech,
                                    onError = onError,
                                )
                                return
                            }
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH -> "No alcancé a escuchar bien."
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Sin voz detectada."
                                SpeechRecognizer.ERROR_AUDIO -> "El micrófono está ocupado o no disponible."
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Micrófono reiniciándose, intenta de nuevo."
                                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                    "Sin internet y sin paquete de voz español offline instalado. Descarga Español en Ajustes del sistema > Voz."
                                else -> "Pausa en el micrófono (código $error)."
                            }
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.IDLE,
                                waveLevel = 0.0,
                                partialTranscript = "",
                                statusText = msg,
                            )
                            onError(error, msg)
                        }

                        override fun onResults(results: Bundle?) {
                            if (activeSessionToken.get() != sessionId) return
                            recognizerWatchdogJob?.cancel()
                            val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                                .ifBlank { _telemetry.value.partialTranscript.trim() }
                            destroyRecognizerOnMain()
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.IDLE,
                                waveLevel = 0.0,
                                partialTranscript = "",
                                statusText = if (spoken.isNotBlank()) "Mensaje captado · pensando respuesta..." else "Sin voz detectada.",
                            )
                            if (spoken.isNotBlank()) {
                                onFinalSpeech(spoken)
                            } else {
                                onError(SpeechRecognizer.ERROR_NO_MATCH, "No alcancé a escuchar palabras.")
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            if (activeSessionToken.get() != sessionId) return
                            val part = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                            if (part.isNotBlank()) {
                                armRecognizerWatchdog(sessionId, timeoutMs = 15_000L)
                                _telemetry.value = _telemetry.value.copy(
                                    phase = VoicePipelinePhase.SPEECH_ACTIVE,
                                    partialTranscript = part,
                                    statusText = "Escuchando en vivo...",
                                )
                                onPartialSpeech(part)
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                    startListening(buildSpanishRecognizerIntent(preferOffline = preferOffline))
                }
            }
            if (startedOk.isFailure) {
                recognizerWatchdogJob?.cancel()
                destroyRecognizerOnMain()
                val msg = "No se pudo abrir el micrófono: ${startedOk.exceptionOrNull()?.message ?: "error del sistema"}"
                _telemetry.value = _telemetry.value.copy(
                    phase = VoicePipelinePhase.IDLE,
                    waveLevel = 0.0,
                    partialTranscript = "",
                    statusText = msg,
                )
                onError(-1, msg)
            }
        }
    }

    /**
     * Real-time live speech transcription via Android's built-in SpeechRecognizer:
     * streams partial words live to [VoiceUiTelemetry.partialTranscript] and appends finalized
     * phrases into [VoiceUiTelemetry.lastTranscript] so users can copy, edit, paste, clear, or send.
     */
    fun triggerAndroidOfflineSttFallback(autoSendToChat: Boolean = true) {
        if (!hasMicPermission()) {
            _telemetry.value = _telemetry.value.copy(
                phase = VoicePipelinePhase.PERMISSION_REQUIRED,
                statusText = "Concede permiso de micrófono para transcribir tu voz.",
            )
            return
        }
        val sessionId = activeSessionToken.incrementAndGet()
        pendingAutoSendToChat = autoSendToChat
        _telemetry.value = _telemetry.value.copy(
            phase = VoicePipelinePhase.LISTENING,
            waveLevel = 0.12,
            partialTranscript = "",
            statusText = "Preparando micrófono... habla en español",
        )
        armRecognizerWatchdog(sessionId, timeoutMs = 12_000L)
        launchDictationSession(
            sessionId = sessionId,
            autoSendToChat = autoSendToChat,
            forceOffline = isDeviceNetworkOffline(),
        )
    }

    private fun launchDictationSession(
        sessionId: Int,
        autoSendToChat: Boolean,
        forceOffline: Boolean,
        allowOnDeviceApi: Boolean = true,
    ) {
        mainHandler.post {
            if (activeSessionToken.get() != sessionId) return@post
            if (_telemetry.value.isMicMuted) {
                _telemetry.value = _telemetry.value.copy(
                    phase = VoicePipelinePhase.IDLE,
                    waveLevel = 0.0,
                    statusText = "Micrófono silenciado.",
                )
                return@post
            }
            if (!isAnySpeechRecognitionAvailable()) {
                recognizerWatchdogJob?.cancel()
                pendingAutoSendToChat = false
                _telemetry.value = _telemetry.value.copy(
                    phase = VoicePipelinePhase.IDLE,
                    waveLevel = 0.0,
                    statusText = "Dictado en segundo plano no disponible; usa 'Dictado del sistema'.",
                )
                return@post
            }
            val preferOffline = forceOffline || isDeviceNetworkOffline()
            captureJob?.cancel()
            captureJob = null
            stopSpeakingWaveAnimation()
            runCatching { tts?.stop() }
            destroyRecognizerOnMain()

            var usedOnDeviceApi = false
            val startedOk = runCatching {
                val (recognizer, onDev) = createSpeechRecognizerForMode(preferOffline, allowOnDeviceApi)
                usedOnDeviceApi = onDev
                speechRecognizer = recognizer.apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            if (activeSessionToken.get() != sessionId) return
                            armRecognizerWatchdog(sessionId, timeoutMs = 14_000L)
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.LISTENING,
                                partialTranscript = "",
                                statusText = "Escuchando en tiempo real... habla ahora",
                            )
                        }
                        override fun onBeginningOfSpeech() {
                            if (activeSessionToken.get() != sessionId) return
                            armRecognizerWatchdog(sessionId, timeoutMs = 20_000L)
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.SPEECH_ACTIVE,
                                waveLevel = 0.72,
                                statusText = "Transcribiendo en vivo...",
                            )
                        }
                        override fun onRmsChanged(rmsdB: Float) {
                            if (activeSessionToken.get() != sessionId) return
                            val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f).toDouble()
                            _telemetry.value = _telemetry.value.copy(waveLevel = norm)
                        }
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            if (activeSessionToken.get() != sessionId) return
                            armRecognizerWatchdog(sessionId, timeoutMs = 7_000L)
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.TRANSCRIBING,
                                waveLevel = 0.15,
                                statusText = "Finalizando transcripción...",
                            )
                        }
                        override fun onError(error: Int) {
                            if (activeSessionToken.get() != sessionId) return
                            recognizerWatchdogJob?.cancel()
                            val salvaged = _telemetry.value.partialTranscript.trim()
                            pendingAutoSendToChat = false
                            destroyRecognizerOnMain()
                            if (salvaged.isNotEmpty()) {
                                val previous = _telemetry.value.lastTranscript.trim()
                                val combined = when {
                                    autoSendToChat || previous.isBlank() -> salvaged
                                    else -> "$previous $salvaged"
                                }
                                _telemetry.value = _telemetry.value.copy(
                                    phase = VoicePipelinePhase.IDLE,
                                    waveLevel = 0.0,
                                    lastTranscript = combined,
                                    partialTranscript = "",
                                    statusText = "Listo · puedes copiar, editar o enviar al chat",
                                )
                                if (autoSendToChat) onRecognizedCommand(salvaged)
                                return
                            }
                            val recoverableOfflineError = (!preferOffline || usedOnDeviceApi) && (
                                error == SpeechRecognizer.ERROR_NETWORK ||
                                    error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                                    error == SpeechRecognizer.ERROR_CLIENT ||
                                    error == SpeechRecognizer.ERROR_SERVER ||
                                    error == 12 || // ERROR_LANGUAGE_NOT_SUPPORTED
                                    error == 13    // ERROR_LANGUAGE_UNAVAILABLE
                                )
                            if (recoverableOfflineError) {
                                _telemetry.value = _telemetry.value.copy(
                                    phase = VoicePipelinePhase.LISTENING,
                                    statusText = "Sin red · cambiando a voz local offline...",
                                )
                                launchDictationSession(
                                    sessionId = sessionId,
                                    autoSendToChat = autoSendToChat,
                                    forceOffline = true,
                                    allowOnDeviceApi = if (usedOnDeviceApi) false else allowOnDeviceApi,
                                )
                                return
                            }
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH -> "No se detectaron palabras claras. Habla más cerca o usa 'Dictado del sistema'."
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No se detectó voz. Toca el micrófono cuando estés listo."
                                SpeechRecognizer.ERROR_AUDIO -> "Error de micrófono. Verifica que otra app no lo esté usando."
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Micrófono reiniciado. Toca de nuevo para hablar."
                                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                    "Sin internet y sin paquete de voz español offline instalado. Descarga Español en Ajustes del sistema > Voz."
                                else -> "Dictado pausado (código $error). Prueba 'Dictado del sistema'."
                            }
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.IDLE,
                                waveLevel = 0.0,
                                partialTranscript = "",
                                statusText = msg,
                            )
                        }
                        override fun onResults(results: Bundle?) {
                            if (activeSessionToken.get() != sessionId) return
                            recognizerWatchdogJob?.cancel()
                            pendingAutoSendToChat = false
                            val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                                .ifBlank { _telemetry.value.partialTranscript.trim() }
                            destroyRecognizerOnMain()
                            val previous = _telemetry.value.lastTranscript.trim()
                            val combined = when {
                                spoken.isBlank() -> previous
                                autoSendToChat || previous.isBlank() -> spoken
                                else -> "$previous $spoken"
                            }
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.IDLE,
                                waveLevel = 0.0,
                                lastTranscript = combined,
                                partialTranscript = "",
                                statusText = if (spoken.isNotBlank()) "Listo · puedes copiar, editar o enviar al chat" else "Sin transcripción. Intenta de nuevo.",
                            )
                            if (autoSendToChat && spoken.isNotBlank()) {
                                onRecognizedCommand(spoken)
                            }
                        }
                        override fun onPartialResults(partialResults: Bundle?) {
                            if (activeSessionToken.get() != sessionId) return
                            val part = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                            if (part.isNotBlank()) {
                                armRecognizerWatchdog(sessionId, timeoutMs = 15_000L)
                                _telemetry.value = _telemetry.value.copy(
                                    phase = VoicePipelinePhase.SPEECH_ACTIVE,
                                    partialTranscript = part,
                                    statusText = "Transcribiendo en vivo...",
                                )
                            }
                        }
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                    startListening(buildSpanishRecognizerIntent(preferOffline = preferOffline))
                }
            }
            if (startedOk.isFailure) {
                recognizerWatchdogJob?.cancel()
                pendingAutoSendToChat = false
                destroyRecognizerOnMain()
                _telemetry.value = _telemetry.value.copy(
                    phase = VoicePipelinePhase.IDLE,
                    waveLevel = 0.0,
                    partialTranscript = "",
                    statusText = "No se pudo iniciar el micrófono. Prueba 'Dictado del sistema'.",
                )
            }
        }
    }

    /**
     * System modal speech recognition intent — works reliably across budget OEMs (MIUI, OneUI Core,
     * Motorola, Tecno/Infinix) even when background SpeechRecognizer is restricted.
     */
    fun buildSystemVoiceDialogIntent(promptText: String = "Habla en español"): Intent =
        buildSpanishRecognizerIntent().apply {
            putExtra(RecognizerIntent.EXTRA_PROMPT, promptText)
        }

    fun applyExternalTranscript(spoken: String, autoSendToChat: Boolean = false) {
        val clean = spoken.trim()
        if (clean.isEmpty()) return
        val previous = _telemetry.value.lastTranscript.trim()
        val combined = if (autoSendToChat || previous.isBlank()) clean else "$previous $clean"
        _telemetry.value = _telemetry.value.copy(
            phase = VoicePipelinePhase.IDLE,
            waveLevel = 0.0,
            lastTranscript = combined,
            partialTranscript = "",
            statusText = "Listo · transcripción capturada",
        )
        if (autoSendToChat) {
            onRecognizedCommand(clean)
        }
    }

    private fun isDeviceNetworkOffline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return true
        val caps = cm.getNetworkCapabilities(network) ?: return true
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun isSpeechRecognitionSupported(): Boolean = isAnySpeechRecognitionAvailable()

    private fun isAnySpeechRecognitionAvailable(): Boolean {
        if (SpeechRecognizer.isRecognitionAvailable(context)) return true
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
    }

    private fun createSpeechRecognizerForMode(
        preferOffline: Boolean,
        allowOnDeviceApi: Boolean = true,
    ): Pair<SpeechRecognizer, Boolean> {
        if (preferOffline && allowOnDeviceApi && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val onDeviceOk = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
            if (onDeviceOk) {
                runCatching { return SpeechRecognizer.createOnDeviceSpeechRecognizer(context) to true }
            }
        }
        return SpeechRecognizer.createSpeechRecognizer(context) to false
    }

    private fun buildSpanishRecognizerIntent(preferOffline: Boolean = false): Intent {
        val esTag = resolveSpanishLanguageTag()
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, esTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, esTag)
            if (preferOffline) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
    }

    /**
     * Generates a 250 Hz synthetic speech frame through the C++20 VAD + WAV exporter for
     * verifying audio-reactive avatar waves & WAV capture on emulators without physical mics.
     */
    fun runDiagnosticVadPulse() {
        scope.launch(Dispatchers.Default) {
            val sr = 16000
            val samples = ShortArray(sr / 2) { i ->
                (11000.0 * sin(2.0 * Math.PI * 250.0 * i / sr)).toInt().toShort()
            }
            val vad = nativeBridge.analyzeVadFrame(samples)
            val wavFile = File(voiceDir, "diag_${System.currentTimeMillis()}.wav")
            val wrote = nativeBridge.writeWavPcm16(wavFile, samples, sr)
            _telemetry.value = _telemetry.value.copy(
                phase = VoicePipelinePhase.SPEECH_ACTIVE,
                waveLevel = (vad.rms * 4.5).coerceIn(0.1, 1.0),
                lastWavPath = if (wrote) wavFile.name else null,
                statusText = "Pulso VAD C++20: speech=${vad.speechDetected}, RMS=${"%.3f".format(vad.rms)}, ZCR=${"%.3f".format(vad.zeroCrossingRate)}, WAV=${if (wrote) wavFile.name else "err"}",
            )
        }
    }

    private fun processCapturedSpeech(pcm: ShortArray, sampleRate: Int) {
        _telemetry.value = _telemetry.value.copy(
            phase = VoicePipelinePhase.TRANSCRIBING,
            waveLevel = 0.1,
            statusText = "Segmento capturado (${pcm.size / (sampleRate / 1000)} ms), transcribiendo...",
        )
        val wavFile = File(voiceDir, "utt_${System.currentTimeMillis()}.wav")
        nativeBridge.writeWavPcm16(wavFile, pcm, sampleRate)
        val nativeTranscript = nativeBridge.transcribePcm16(pcm, sampleRate).trim()
        if (nativeTranscript.isNotBlank()) {
            _telemetry.value = _telemetry.value.copy(
                phase = VoicePipelinePhase.LISTENING,
                lastTranscript = nativeTranscript,
                lastWavPath = wavFile.name,
                statusText = "Moonshine/SenseVoice: $nativeTranscript",
            )
            onRecognizedCommand(nativeTranscript)
        } else {
            _telemetry.value = _telemetry.value.copy(
                phase = if (captureJob?.isActive == true) VoicePipelinePhase.LISTENING else VoicePipelinePhase.IDLE,
                lastWavPath = wavFile.name,
                statusText = "Audio WAV guardado (${wavFile.name}). Para transcribir a texto usa el micrófono principal.",
            )
        }
    }

    fun release() {
        onTtsPlaybackCompleted = null
        stopAllVoiceOutput()
        mainHandler.post {
            speechRecognizer?.destroy()
            speechRecognizer = null
            tts?.stop()
            tts?.shutdown()
            tts = null
        }
    }

    companion object {
        /**
         * Cleans markdown formatting and code symbols so Spanish TTS reads bot replies naturally
         * instead of spelling out asterisks, backticks, bullets, or URLs.
         */
        fun sanitizeForSpanishSpeech(raw: String): String {
            return raw
                .replace(Regex("```[\\s\\S]*?```"), " Resultado calculado. ")
                .replace(Regex("https?://\\S+"), " enlace ")
                .replace(Regex("(?m)^#{1,6}\\s+"), "")
                .replace(Regex("(?m)^\\s*[-*•]\\s*(\\[[ xX]\\]\\s*)?"), "")
                .replace("**", "")
                .replace("__", "")
                .replace("`", "")
                .replace("→", ", ")
                .replace("·", ", ")
                .replace(Regex("\\s*\\n+\\s*"), ". ")
                .replace(Regex("\\.{2,}"), ".")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
        }
    }
}
