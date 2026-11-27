package com.offlinevoicecommander.utils

import android.content.Context
import android.content.SharedPreferences
import com.offlinevoicecommander.voice.ListeningMode
import com.offlinevoicecommander.voice.SpeechLanguage

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("ovc_prefs", Context.MODE_PRIVATE)

    var listeningMode: ListeningMode
        get() = ListeningMode.fromKey(prefs.getString(KEY_LISTENING_MODE, ListeningMode.BOTH.storageKey))
        set(value) = prefs.edit().putString(KEY_LISTENING_MODE, value.storageKey).apply()

    var selectedLanguage: SpeechLanguage
        get() = SpeechLanguage.fromCode(prefs.getString(KEY_LANGUAGE, SpeechLanguage.ENGLISH.code))
        set(value) = prefs.edit().putString(KEY_LANGUAGE, value.code).apply()

    var wakePhrase: String
        get() = prefs.getString(KEY_WAKE_PHRASE, Constants.DEFAULT_WAKE_PHRASE)
            ?.trim()
            ?.ifEmpty { Constants.DEFAULT_WAKE_PHRASE }
            ?: Constants.DEFAULT_WAKE_PHRASE
        set(value) = prefs.edit().putString(KEY_WAKE_PHRASE, value.trim().lowercase()).apply()

    var isTtsEnabled: Boolean
        get() = prefs.getBoolean(KEY_TTS_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_TTS_ENABLED, value).apply()

    var isFloatingButtonEnabled: Boolean
        get() = prefs.getBoolean(KEY_FLOATING_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_FLOATING_ENABLED, value).apply()

    // Notification reader MUST default to disabled
    var isNotificationReaderEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATION_READER_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFICATION_READER_ENABLED, value).apply()

    var isNotificationReaderPaused: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATION_READER_PAUSED, false)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFICATION_READER_PAUSED, value).apply()

    var isNotificationPrivacyMode: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATION_PRIVACY_MODE, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFICATION_PRIVACY_MODE, value).apply()

    var allowedNotificationPackages: Set<String>
        get() = prefs.getStringSet(KEY_ALLOWED_NOTIF_PACKAGES, emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_ALLOWED_NOTIF_PACKAGES, value.toSet()).apply()

    var floatingX: Int
        get() = prefs.getInt(KEY_FLOATING_X, 40)
        set(value) = prefs.edit().putInt(KEY_FLOATING_X, value).apply()

    var floatingY: Int
        get() = prefs.getInt(KEY_FLOATING_Y, 320)
        set(value) = prefs.edit().putInt(KEY_FLOATING_Y, value).apply()

    var customBanglaModelPath: String?
        get() = prefs.getString(KEY_CUSTOM_BN_MODEL_PATH, null)
        set(value) = prefs.edit().putString(KEY_CUSTOM_BN_MODEL_PATH, value).apply()

    var isContinuousCommandMode: Boolean
        get() = prefs.getBoolean(KEY_CONTINUOUS_COMMAND_MODE, true)
        set(value) = prefs.edit().putBoolean(KEY_CONTINUOUS_COMMAND_MODE, value).apply()

    var isFeedbackSoundEnabled: Boolean
        get() = prefs.getBoolean(KEY_FEEDBACK_SOUND_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_FEEDBACK_SOUND_ENABLED, value).apply()

    companion object {
        private const val KEY_LISTENING_MODE = "listening_mode"
        private const val KEY_LANGUAGE = "speech_language"
        private const val KEY_WAKE_PHRASE = "wake_phrase"
        private const val KEY_TTS_ENABLED = "tts_enabled"
        private const val KEY_FLOATING_ENABLED = "floating_enabled"
        private const val KEY_NOTIFICATION_READER_ENABLED = "notification_reader_enabled"
        private const val KEY_NOTIFICATION_READER_PAUSED = "notification_reader_paused"
        private const val KEY_NOTIFICATION_PRIVACY_MODE = "notification_privacy_mode"
        private const val KEY_ALLOWED_NOTIF_PACKAGES = "allowed_notif_packages"
        private const val KEY_FLOATING_X = "floating_x"
        private const val KEY_FLOATING_Y = "floating_y"
        private const val KEY_CUSTOM_BN_MODEL_PATH = "custom_bn_model_path"
        private const val KEY_CONTINUOUS_COMMAND_MODE = "continuous_command_mode"
        private const val KEY_FEEDBACK_SOUND_ENABLED = "feedback_sound_enabled"
    }
}
