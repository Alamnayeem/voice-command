package com.offlinevoicecommander.utils

object Constants {
    const val CHANNEL_VOICE_SERVICE = "voice_commander_service_channel"
    const val NOTIFICATION_ID_SERVICE = 1001

    const val DEFAULT_WAKE_PHRASE = "hello phone"

    // Verified official Kaldi Vosk English model
    const val EN_MODEL_ID = "vosk-model-small-en-us-0.15"
    const val EN_MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    const val EN_MODEL_LICENSE = "Apache-2.0"
    const val EN_MODEL_APPROX_MB = 40

    // Verified Alpha Cephei Bangla model metadata (Zipformer2 ONNX - NOT Kaldi vosk-android compatible)
    const val BN_HF_MODEL_REPO = "https://huggingface.co/alphacep/vosk-model-small-streaming-bn"
    const val BN_MODEL_LICENSE = "Apache-2.0"

    // Foreground service actions
    const val ACTION_START_WAKE_WORD = "com.offlinevoicecommander.action.START_WAKE_WORD"
    const val ACTION_START_PTT = "com.offlinevoicecommander.action.START_PTT"
    const val ACTION_STOP_PTT = "com.offlinevoicecommander.action.STOP_PTT"
    const val ACTION_PAUSE_LISTENING = "com.offlinevoicecommander.action.PAUSE"
    const val ACTION_RESUME_LISTENING = "com.offlinevoicecommander.action.RESUME"
    const val ACTION_STOP_SERVICE = "com.offlinevoicecommander.action.STOP_SERVICE"
    const val ACTION_REFRESH_MODE = "com.offlinevoicecommander.action.REFRESH_MODE"
}
