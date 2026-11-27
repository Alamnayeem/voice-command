package com.offlinevoicecommander.voice

enum class SpeechLanguage(val code: String, val displayName: String) {
    ENGLISH("en-US", "English (en-US)"),
    BANGLA("bn-BD", "Bangla (bn-BD)");

    companion object {
        fun fromCode(code: String?): SpeechLanguage {
            return entries.firstOrNull { it.code == code } ?: ENGLISH
        }
    }
}
