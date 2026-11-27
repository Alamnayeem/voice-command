package com.offlinevoicecommander.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.offlinevoicecommander.utils.AppPreferences
import com.offlinevoicecommander.utils.TextNormalizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

class TtsSpeaker(
    context: Context,
    private val preferences: AppPreferences
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var isReady = false

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private var lastSpeakStartMs: Long = 0L

    override fun onInit(status: Int) {
        isReady = status == TextToSpeech.SUCCESS
        if (isReady) {
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    setSpeakingState(true)
                }

                override fun onDone(utteranceId: String?) {
                    setSpeakingState(false)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    setSpeakingState(false)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    setSpeakingState(false)
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    setSpeakingState(false)
                }
            })
        }
    }

    fun speak(text: String, forceSpeak: Boolean = false) {
        if ((!preferences.isTtsEnabled && !forceSpeak) || !isReady || text.isBlank()) return

        val engine = tts ?: return
        val locale = if (TextNormalizer.containsBanglaCharacters(text)) {
            val bd = Locale("bn", "BD")
            val result = engine.isLanguageAvailable(bd)
            if (result >= TextToSpeech.LANG_AVAILABLE) bd else Locale("bn", "IN")
        } else {
            Locale.US
        }

        lastSpeakStartMs = System.currentTimeMillis()
        setSpeakingState(true)
        engine.language = locale
        val status = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ovc_${System.currentTimeMillis()}")
        if (status != TextToSpeech.SUCCESS) {
            setSpeakingState(false)
        }
    }

    suspend fun awaitIdle(timeoutMs: Long = 3500L) {
        val start = System.currentTimeMillis()
        while (_isSpeaking.value && System.currentTimeMillis() - start < timeoutMs) {
            // Safety guard if OEM TTS engine misses onDone callback
            if (System.currentTimeMillis() - lastSpeakStartMs > timeoutMs) {
                setSpeakingState(false)
                break
            }
            delay(50L)
        }
    }

    private fun setSpeakingState(speaking: Boolean) {
        _isSpeaking.value = speaking
        ServiceStateBus.update { it.copy(isTtsSpeaking = speaking) }
    }

    fun shutdown() {
        setSpeakingState(false)
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        isReady = false
    }
}
