package com.offlinevoicecommander.voice

enum class ListeningMode(val storageKey: String, val displayName: String) {
    PUSH_TO_TALK("push_to_talk", "Push to Talk Only"),
    WAKE_WORD("wake_word", "Wake Word Only"),
    BOTH("both", "Both Modes");

    companion object {
        fun fromKey(key: String?): ListeningMode {
            return entries.firstOrNull { it.storageKey == key } ?: BOTH
        }
    }
}
