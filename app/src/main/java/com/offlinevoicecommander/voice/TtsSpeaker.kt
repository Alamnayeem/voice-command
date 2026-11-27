package com.offlinevoicecommander.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import com.offlinevoicecommander.utils.AppPreferences
import com.offlinevoicecommander.utils.TextNormalizer
import java.util.Locale

class TtsSpeaker(
    context: Context,
    private val preferences: AppPreferences
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var isReady = false

    override fun onInit(status: Int) {
        isReady = status == TextToSpeech.SUCCESS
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

        engine.language = locale
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ovc_${System.currentTimeMillis()}")
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        isReady = false
    }
}
