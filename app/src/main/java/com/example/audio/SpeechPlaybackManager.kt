package com.example.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

private const val TAG = "SpeechPlayback"

class SpeechPlaybackManager(context: Context) {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ready: Boolean = false
    private var pendingUtterance: Triple<String, String, Float>? = null

    private val _speakingId = MutableStateFlow<String?>(null)
    val speakingId: StateFlow<String?> = _speakingId.asStateFlow()

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val russian = Locale.Builder().setLanguage("ru").setRegion("RU").build()
                val langResult = tts?.setLanguage(russian)
                if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Log.w(TAG, "Russian TTS voice not installed; falling back to default locale")
                    tts?.language = Locale.getDefault()
                }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _speakingId.value = utteranceId
                    }

                    override fun onDone(utteranceId: String?) {
                        if (_speakingId.value == utteranceId) {
                            _speakingId.value = null
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (_speakingId.value == utteranceId) {
                            _speakingId.value = null
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        Log.w(TAG, "TTS utterance error code=$errorCode for id=$utteranceId")
                        if (_speakingId.value == utteranceId) {
                            _speakingId.value = null
                        }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        if (_speakingId.value == utteranceId) {
                            _speakingId.value = null
                        }
                    }
                })
                ready = true
                pendingUtterance?.let { (id, text, rate) ->
                    pendingUtterance = null
                    speakInternal(id, text, rate)
                }
            } else {
                Log.e(TAG, "TextToSpeech initialization failed with status=$status")
            }
        }
    }

    fun toggleSpeak(id: String, text: String, speechRate: Float = 1.0f) {
        if (_speakingId.value == id) {
            stop()
            return
        }
        if (!ready) {
            pendingUtterance = Triple(id, text, speechRate)
            _speakingId.value = id
            return
        }
        speakInternal(id, text, speechRate)
    }

    private fun speakInternal(id: String, text: String, speechRate: Float) {
        val engine = tts ?: return
        engine.setSpeechRate(speechRate.coerceIn(0.6f, 1.5f))
        _speakingId.value = id
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        if (result == TextToSpeech.ERROR) {
            Log.e(TAG, "TTS speak returned ERROR for id=$id")
            _speakingId.value = null
        }
    }

    fun stop() {
        pendingUtterance = null
        tts?.stop()
        _speakingId.value = null
    }

    fun shutdown() {
        pendingUtterance = null
        _speakingId.value = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }
}
