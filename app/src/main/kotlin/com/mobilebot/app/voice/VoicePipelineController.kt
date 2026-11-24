package com.mobilebot.app.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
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
    val statusText: String = "Listo para transcribir en vivo (Motor Android + VAD C++20)",
    val lastTranscript: String = "",
    val partialTranscript: String = "",
    val ttsReady: Boolean = false,
    val bargeInCount: Int = 0,
    val lastWavPath: String? = null,
)

/**
 * Full-duplex hands-free voice controller featuring:
 * - Real 16 kHz PCM16 [AudioRecord] loop scored frame-by-frame by native C++20 RMS+ZCR VAD
 * - Live wave modulation (`waveLevel`) feeding `ProceduralAvatar`
 * - Automatic speech-segment capture -> WAV export + Sherpa-ONNX / Android STT transcription
 * - On-device [TextToSpeech] spoken playback with automatic voice barge-in interruption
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
    private var tts: TextToSpeech? = null
    private var ttsInitialized = false
    private var speechRecognizer: SpeechRecognizer? = null

    init {
        initTts()
    }

    private fun initTts() {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val prefEsMx = Locale("es", "MX")
                val res = tts?.setLanguage(prefEsMx)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale("es", "ES"))
                }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _telemetry.value = _telemetry.value.copy(phase = VoicePipelinePhase.SPEAKING)
                    }

                    override fun onDone(utteranceId: String?) {
                        val nextPhase = if (captureJob?.isActive == true) VoicePipelinePhase.LISTENING else VoicePipelinePhase.IDLE
                        _telemetry.value = _telemetry.value.copy(
                            phase = nextPhase,
                            waveLevel = 0.0,
                            statusText = if (nextPhase == VoicePipelinePhase.LISTENING) "Escuchando VAD activo..." else "Voz en espera",
                        )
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
                    statusText = "Micrófono hardware no disponible en este dispositivo; usa 'Probar Tono VAD'.",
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

    fun stopListening() {
        captureJob?.cancel()
        captureJob = null
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            runCatching { speechRecognizer?.cancel() }
        }
        if (_telemetry.value.phase != VoicePipelinePhase.SPEAKING) {
            _telemetry.value = _telemetry.value.copy(
                phase = VoicePipelinePhase.IDLE,
                waveLevel = 0.0,
                partialTranscript = "",
                statusText = "Escucha detenida.",
            )
        }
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

    fun speakReply(text: String) {
        val clean = text.trim().take(1200)
        if (clean.isEmpty()) return
        // Prefer Sherpa-ONNX Piper output check first; fallback directly to Android TTS engine
        val ttsWav = File(voiceDir, "tts_${System.currentTimeMillis()}.wav")
        nativeBridge.synthesizeTtsWav(clean, ttsWav)
        if (ttsInitialized) {
            val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, params, "mb_tts_${System.currentTimeMillis()}")
            _telemetry.value = _telemetry.value.copy(
                phase = VoicePipelinePhase.SPEAKING,
                waveLevel = 0.65,
                statusText = "Hablando respuesta...",
            )
        }
    }

    fun interruptTtsForBargeIn() {
        tts?.stop()
        _telemetry.value = _telemetry.value.copy(
            phase = VoicePipelinePhase.LISTENING,
            bargeInCount = _telemetry.value.bargeInCount + 1,
            statusText = "Barge-in detectado: bot interrumpido, escuchando...",
        )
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
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _telemetry.value = _telemetry.value.copy(
                    phase = VoicePipelinePhase.IDLE,
                    statusText = "Reconocimiento de voz Android no disponible; descarga un modelo de voz offline abajo.",
                )
                return@post
            }
            captureJob?.cancel()
            captureJob = null
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _telemetry.value = _telemetry.value.copy(
                            phase = VoicePipelinePhase.LISTENING,
                            partialTranscript = "",
                            statusText = "Escuchando en tiempo real... habla ahora",
                        )
                    }
                    override fun onBeginningOfSpeech() {
                        _telemetry.value = _telemetry.value.copy(
                            phase = VoicePipelinePhase.SPEECH_ACTIVE,
                            waveLevel = 0.72,
                            statusText = "Transcribiendo en vivo...",
                        )
                    }
                    override fun onRmsChanged(rmsdB: Float) {
                        val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f).toDouble()
                        _telemetry.value = _telemetry.value.copy(waveLevel = norm)
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        _telemetry.value = _telemetry.value.copy(
                            phase = VoicePipelinePhase.TRANSCRIBING,
                            waveLevel = 0.15,
                            statusText = "Finalizando transcripción...",
                        )
                    }
                    override fun onError(error: Int) {
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "No entendí lo que dijiste. Toca el micrófono e intenta de nuevo."
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No se detectó voz. Toca el micrófono cuando estés listo."
                            SpeechRecognizer.ERROR_AUDIO -> "Error de micrófono. Verifica que otra app no lo esté usando."
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "Sin conexión para STT del sistema. Descarga un modelo de voz offline abajo."
                            else -> "Dictado pausado (código $error)."
                        }
                        _telemetry.value = _telemetry.value.copy(
                            phase = VoicePipelinePhase.IDLE,
                            waveLevel = 0.0,
                            partialTranscript = "",
                            statusText = msg,
                        )
                    }
                    override fun onResults(results: Bundle?) {
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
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
                            statusText = if (spoken.isNotBlank()) "Listo · puedes copiar, editar o enviar al chat" else "Sin transcripción.",
                        )
                        if (autoSendToChat && spoken.isNotBlank()) {
                            onRecognizedCommand(spoken)
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val part = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                        if (part.isNotBlank()) {
                            _telemetry.value = _telemetry.value.copy(
                                phase = VoicePipelinePhase.SPEECH_ACTIVE,
                                partialTranscript = part,
                                statusText = "Transcribiendo en vivo...",
                            )
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                }
                startListening(intent)
            }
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
                statusText = "WAV guardado (${wavFile.name}). Instala Moonshine/SenseVoice ONNX en Modelos o usa 'Dictado STT Android'.",
            )
        }
    }

    fun release() {
        stopListening()
        mainHandler.post {
            speechRecognizer?.destroy()
            speechRecognizer = null
            tts?.stop()
            tts?.shutdown()
            tts = null
        }
    }
}
