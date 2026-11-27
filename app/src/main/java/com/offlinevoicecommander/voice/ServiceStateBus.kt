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
    UNAVAILABLE_ON_KALDI(
        "No official Kaldi Bangla model for vosk-android. Alpha Cephei's Bangla model (vosk-model-small-streaming-bn, Apache-2.0) uses Zipformer2 ONNX (sherpa-onnx). Bangla commands & TTS work; live Bangla ASR requires importing a Kaldi-format Bangla model or adding sherpa-onnx."
    ),
    CUSTOM_KALDI_READY("Custom local Kaldi Bangla model loaded")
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
    val banglaModelStatus: BanglaModelStatus = BanglaModelStatus.UNAVAILABLE_ON_KALDI
)

object ServiceStateBus {
    private val _state = MutableStateFlow(VoiceServiceSnapshot())
    val state: StateFlow<VoiceServiceSnapshot> = _state.asStateFlow()

    fun update(transform: (VoiceServiceSnapshot) -> VoiceServiceSnapshot) {
        _state.update(transform)
    }
}
