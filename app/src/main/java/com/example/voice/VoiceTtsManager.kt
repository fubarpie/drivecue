package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.example.data.model.DriveCueSettings
import com.example.data.model.TtsEngineInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

sealed class ListenResult {
    data class Heard(val candidates: List<String>) : ListenResult()
    data class Error(val message: String, val isUnavailable: Boolean = false) : ListenResult()
}

/**
 * Manages the user's selected system Text-to-Speech engine with audio ducking
 * and local SpeechRecognizer voice input. Shuts down cleanly when idle to
 * avoid keeping audio resources open.
 */
class VoiceTtsManager(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var activeEnginePackage: String = ""
    private var isTtsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var isSessionAudioHeld = false
    private val audioManager: AudioManager? = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    suspend fun getInstalledTtsEngines(): List<TtsEngineInfo> = withContext(Dispatchers.Main) {
        withTimeoutOrNull(4000L) {
            suspendCancellableCoroutine { cont ->
                var probe: TextToSpeech? = null
                try {
                    probe = TextToSpeech(context.applicationContext) { _ ->
                        val engines = runCatching {
                            probe?.engines?.map {
                                TtsEngineInfo(packageName = it.name, label = it.label.ifBlank { it.name })
                            }.orEmpty()
                        }.getOrDefault(emptyList())
                        runCatching { probe?.shutdown() }
                        if (cont.isActive) cont.resume(engines.sortedBy { it.label.lowercase() })
                    }
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(emptyList())
                    return@suspendCancellableCoroutine
                }
                cont.invokeOnCancellation { runCatching { probe?.shutdown() } }
            }
        }.orEmpty()
    }

    /**
     * Requests exclusive transient audio focus and pauses any currently active media player
     * for the duration of the voice selection process, so background music or podcasts stay
     * silent while DriveCue speaks, listens, and waits for a choice.
     */
    fun beginSessionAudioHold(enabled: Boolean = true) {
        if (!enabled) return
        if (!isSessionAudioHeld) {
            val wasActive = runCatching { audioManager?.isMusicActive == true }.getOrDefault(false)
            requestExclusiveTransientAudioFocus()
            if (wasActive) {
                dispatchMediaPauseKey()
            }
            isSessionAudioHeld = true
        }
    }

    /**
     * Releases the session-wide audio focus hold right before the user's chosen media app starts
     * playing (or when the selection session is cancelled).
     */
    fun releaseSessionAudioHold() {
        isSessionAudioHeld = false
        abandonAudioFocus()
    }

    private suspend fun ensureTts(enginePackage: String): Boolean = withContext(Dispatchers.Main) {
        if (isTtsReady && tts != null && activeEnginePackage == enginePackage) {
            return@withContext true
        }
        runCatching { tts?.shutdown() }
        tts = null
        isTtsReady = false

        val ok = withTimeoutOrNull(6000L) {
            suspendCancellableCoroutine { cont ->
                val listener = TextToSpeech.OnInitListener { status ->
                    val ready = status == TextToSpeech.SUCCESS
                    isTtsReady = ready
                    activeEnginePackage = enginePackage
                    if (ready) {
                        runCatching {
                            val attributes = AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                            tts?.setAudioAttributes(attributes)
                        }
                        runCatching { tts?.language = Locale.getDefault() }
                    }
                    if (cont.isActive) cont.resume(ready)
                }
                try {
                    tts = if (enginePackage.isNotBlank()) {
                        runCatching {
                            TextToSpeech(context.applicationContext, listener, enginePackage)
                        }.getOrElse {
                            TextToSpeech(context.applicationContext, listener)
                        }
                    } else {
                        TextToSpeech(context.applicationContext, listener)
                    }
                } catch (_: Exception) {
                    isTtsReady = false
                    if (cont.isActive) cont.resume(false)
                    return@suspendCancellableCoroutine
                }
                cont.invokeOnCancellation {
                    if (!isTtsReady) runCatching { tts?.shutdown() }
                }
            }
        } ?: false

        ok
    }

    suspend fun speak(text: String, settings: DriveCueSettings): Boolean {
        val ready = ensureTts(settings.ttsEnginePackage)
        if (!ready || tts == null) return false

        val acquiredLocally = if (settings.duckAudioDuringSpeech && !isSessionAudioHeld) {
            val wasActive = runCatching { audioManager?.isMusicActive == true }.getOrDefault(false)
            requestExclusiveTransientAudioFocus()
            if (wasActive) dispatchMediaPauseKey()
            true
        } else {
            false
        }

        return try {
            withContext(Dispatchers.Main) {
                val engine = tts ?: return@withContext false
                runCatching { engine.setSpeechRate(settings.ttsSpeechRate) }
                runCatching { engine.setPitch(settings.ttsPitch) }

                val utteranceId = "drivecue_${UUID.randomUUID()}"
                withTimeoutOrNull(25_000L) {
                    suspendCancellableCoroutine { cont ->
                        runCatching {
                            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                                override fun onStart(id: String?) {}
                                override fun onDone(id: String?) {
                                    if (id == utteranceId && cont.isActive) cont.resume(true)
                                }

                                @Deprecated("Deprecated in Java")
                                override fun onError(id: String?) {
                                    if (id == utteranceId && cont.isActive) cont.resume(false)
                                }

                                override fun onError(id: String?, errorCode: Int) {
                                    if (id == utteranceId && cont.isActive) cont.resume(false)
                                }
                            })
                        }
                        cont.invokeOnCancellation {
                            runCatching { engine.stop() }
                        }
                        val params = Bundle().apply {
                            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                        }
                        val result = runCatching {
                            engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                        }.getOrDefault(TextToSpeech.ERROR)
                        if (result != TextToSpeech.SUCCESS && cont.isActive) {
                            cont.resume(false)
                        }
                    }
                } ?: false
            }
        } finally {
            if (acquiredLocally && !isSessionAudioHeld) {
                abandonAudioFocus()
            }
        }
    }

    private suspend fun playListenChime() {
        val tone = runCatching {
            ToneGenerator(AudioManager.STREAM_MUSIC, 38)
        }.getOrNull() ?: return
        try {
            runCatching { tone.startTone(ToneGenerator.TONE_PROP_BEEP, 95) }
            // Keep ToneGenerator alive for the duration of the beep to avoid native teardown races
            delay(130L)
        } finally {
            runCatching { tone.release() }
        }
    }

    suspend fun listenOnce(
        settings: DriveCueSettings,
        playCue: Boolean = true,
        onPartial: (String) -> Unit = {}
    ): ListenResult = withContext(Dispatchers.Main) {
        val hasMicPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPermission) {
            return@withContext ListenResult.Error(
                message = "Microphone permission needed. Allow Microphone in Setup or tap a button.",
                isUnavailable = true
            )
        }

        val recognitionAvailable = runCatching {
            SpeechRecognizer.isRecognitionAvailable(context)
        }.getOrDefault(false)
        if (!recognitionAvailable) {
            return@withContext ListenResult.Error(
                message = "No speech recognizer available on this device. Use the cockpit buttons.",
                isUnavailable = true
            )
        }

        stopListening()

        // Let the tail of TTS / car Bluetooth echo settle so the mic doesn't trigger false no-match
        delay(280L)
        if (playCue) {
            playListenChime()
            delay(40L)
        }

        val result = withTimeoutOrNull((settings.listenTimeoutSeconds + 2) * 1000L) {
            suspendCancellableCoroutine { cont ->
                val recognizer = try {
                    SpeechRecognizer.createSpeechRecognizer(context)
                } catch (_: Exception) {
                    if (cont.isActive) {
                        cont.resume(
                            ListenResult.Error(
                                message = "Voice input unavailable right now. Use the cockpit buttons.",
                                isUnavailable = true
                            )
                        )
                    }
                    return@suspendCancellableCoroutine
                }
                speechRecognizer = recognizer

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        val fatal = error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that."
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission needed."
                            SpeechRecognizer.ERROR_AUDIO -> "Audio input unavailable."
                            SpeechRecognizer.ERROR_NETWORK,
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Offline speech pack unavailable."
                            else -> "Voice input paused."
                        }
                        runCatching { recognizer.destroy() }
                        if (speechRecognizer === recognizer) speechRecognizer = null
                        if (cont.isActive) cont.resume(ListenResult.Error(msg, isUnavailable = fatal))
                    }

                    override fun onResults(results: Bundle?) {
                        val matches = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            .orEmpty()
                        runCatching { recognizer.destroy() }
                        if (speechRecognizer === recognizer) speechRecognizer = null
                        if (cont.isActive) {
                            if (matches.isNotEmpty()) {
                                cont.resume(ListenResult.Heard(matches))
                            } else {
                                cont.resume(ListenResult.Error("Didn't catch that."))
                            }
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val text = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                        if (!text.isNullOrBlank()) onPartial(text)
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    putExtra(
                        RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                        1400L
                    )
                    if (settings.preferOfflineSpeech) {
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    }
                }

                cont.invokeOnCancellation {
                    runCatching {
                        recognizer.cancel()
                        recognizer.destroy()
                    }
                    if (speechRecognizer === recognizer) speechRecognizer = null
                }

                try {
                    recognizer.startListening(intent)
                } catch (_: Exception) {
                    runCatching { recognizer.destroy() }
                    if (cont.isActive) {
                        cont.resume(
                            ListenResult.Error(
                                "Voice input unavailable.",
                                isUnavailable = true
                            )
                        )
                    }
                }
            }
        }

        result ?: ListenResult.Error("Listening timed out.")
    }

    fun stopAll() {
        runCatching { tts?.stop() }
        stopListening()
        releaseSessionAudioHold()
    }

    fun stopListening() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    fun release() {
        stopAll()
        runCatching { tts?.shutdown() }
        tts = null
        isTtsReady = false
    }

    private fun requestExclusiveTransientAudioFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                // Abandon any prior request first so the OS re-notifies active players cleanly.
                audioFocusRequest?.let { manager.abandonAudioFocusRequest(it) }
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setWillPauseWhenDucked(true)
                    .build()
                audioFocusRequest = req
                manager.requestAudioFocus(req)
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                manager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
                )
            }
        }
    }

    private fun dispatchMediaPauseKey() {
        val manager = audioManager ?: return
        runCatching {
            val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)
            val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE)
            manager.dispatchMediaKeyEvent(down)
            manager.dispatchMediaKeyEvent(up)
        }
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { runCatching { manager.abandonAudioFocusRequest(it) } }
            audioFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { manager.abandonAudioFocus(null) }
        }
    }
}
