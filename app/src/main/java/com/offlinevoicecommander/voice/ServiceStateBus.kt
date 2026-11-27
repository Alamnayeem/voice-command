package com.offlinevoicecommander.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class PipelineState(val label: String) {
    IDLE("Idle"),
    WAKE_WORD_ACTIVE("Wake Word Ready"),
    PTT_LISTENING("Listening (Push to Talk)"),
    WAKE_COMMAND_LISTENING("Listening (Wake Command)"),
    PAUSED("Paused")
}

enum class BanglaModelStatus(val summary: String) {
    NOT_INSTALLED(
        "Bangla Offline Model (vosk-model-small-streaming-bn, Apache-2.0 via Sherpa-ONNX): Not downloaded yet (~90 MB)."
    ),
    SHERPA_ONNX_READY(
        "Bangla Offline Model (vosk-model-small-streaming-bn, Sherpa-ONNX Zipformer2): INSTALLED & OFFLINE READY"
    )
}

data class VoiceServiceSnapshot(
    val serviceRunning: Boolean = false,
    val pipelineState: PipelineState = PipelineState.IDLE,
    val listeningMode: ListeningMode = ListeningMode.BOTH,
    val language: SpeechLanguage = SpeechLanguage.ENGLISH,
    val wakePhrase: String = "hello phone",
    val partialTranscript: String = "",
    val lastSpokenText: String = "",
    val lastResponse: String = "",
    val lastError: String? = null,
    val englishModelReady: Boolean = false,
    val banglaModelStatus: BanglaModelStatus = BanglaModelStatus.NOT_INSTALLED,
    val isTtsSpeaking: Boolean = false,
    val continuousFollowUp: Boolean = false,
    val modelWarmLoaded: Boolean = false,
    val autoScrollActive: Boolean = false
)

object ServiceStateBus {
    private val _state = MutableStateFlow(VoiceServiceSnapshot())
    val state: StateFlow<VoiceServiceSnapshot> = _state.asStateFlow()

    fun update(transform: (VoiceServiceSnapshot) -> VoiceServiceSnapshot) {
        _state.update(transform)
    }
}
