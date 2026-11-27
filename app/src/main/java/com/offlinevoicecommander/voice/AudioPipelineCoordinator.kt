package com.offlinevoicecommander.voice

import android.content.Context
import com.offlinevoicecommander.permissions.PermissionHelper
import com.offlinevoicecommander.utils.AppPreferences
import com.offlinevoicecommander.utils.TextNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Guarantees single-owner microphone arbitration across Wake Word, Push to Talk, and Both Modes.
 */
class AudioPipelineCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val preferences: AppPreferences,
    private val modelManager: VoskModelManager,
    private val recognizerEngine: VoskRecognizerEngine,
    private val onCommandRecognized: suspend (spokenText: String, modeLabel: String) -> Unit
) {
    private val pipelineMutex = Mutex()
    private var activeJob: Job? = null

    fun refreshModelStatus() {
        ServiceStateBus.update {
            it.copy(
                englishModelReady = modelManager.isEnglishModelReady(),
                banglaModelStatus = modelManager.getBanglaModelStatus(),
                listeningMode = preferences.listeningMode,
                language = preferences.selectedLanguage,
                wakePhrase = preferences.wakePhrase
            )
        }
    }

    fun startWakeWordLoop() {
        scope.launch {
            val mode = preferences.listeningMode
            if (mode == ListeningMode.PUSH_TO_TALK) {
                stopAllInternal(PipelineState.IDLE)
                return@launch
            }
            launchExclusiveWakeWord()
        }
    }

    fun startPushToTalk() {
        scope.launch {
            val mode = preferences.listeningMode
            if (mode == ListeningMode.WAKE_WORD) {
                ServiceStateBus.update {
                    it.copy(lastError = "Push to Talk is disabled in Wake Word Only mode. Switch to Push to Talk or Both Modes in Settings.")
                }
                return@launch
            }
            launchExclusiveCommandSession(triggeredByWakeWord = false)
        }
    }

    fun stopPushToTalk() {
        scope.launch {
            val returnToWake = preferences.listeningMode == ListeningMode.BOTH
            stopAllInternal(if (returnToWake) PipelineState.WAKE_WORD_ACTIVE else PipelineState.IDLE)
            if (returnToWake) {
                launchExclusiveWakeWord()
            }
        }
    }

    fun pauseAll() {
        scope.launch {
            stopAllInternal(PipelineState.PAUSED)
        }
    }

    fun resumeFromPause() {
        scope.launch {
            val mode = preferences.listeningMode
            if (mode == ListeningMode.WAKE_WORD || mode == ListeningMode.BOTH) {
                launchExclusiveWakeWord()
            } else {
                stopAllInternal(PipelineState.IDLE)
            }
        }
    }

    suspend fun stopAllAndRelease() {
        stopAllInternal(PipelineState.IDLE)
        recognizerEngine.releaseModel()
    }

    private suspend fun stopAllInternal(targetState: PipelineState) {
        pipelineMutex.withLock {
            activeJob?.cancelAndJoin()
            activeJob = null
            ServiceStateBus.update {
                it.copy(
                    pipelineState = targetState,
                    partialTranscript = ""
                )
            }
        }
    }

    private suspend fun prepareModelForActiveLanguage(): Boolean {
        if (!PermissionHelper.hasRecordAudio(context)) {
            ServiceStateBus.update {
                it.copy(
                    pipelineState = PipelineState.IDLE,
                    lastError = "Microphone permission (RECORD_AUDIO) is required."
                )
            }
            return false
        }

        val language = preferences.selectedLanguage
        val modelDir = modelManager.getActiveModelDir(language)
        if (modelDir == null) {
            val msg = if (language == SpeechLanguage.BANGLA) {
                "No Kaldi-compatible Bangla Vosk model installed. Alpha Cephei's Bangla model uses Zipformer2 ONNX; English Vosk will NOT be used for Bangla. Switch to English for live offline ASR or import a Kaldi Bangla model."
            } else {
                "Offline English speech model (${com.offlinevoicecommander.utils.Constants.EN_MODEL_ID}) is not downloaded yet. Open Settings -> Speech Models to download."
            }
            ServiceStateBus.update {
                it.copy(
                    pipelineState = PipelineState.IDLE,
                    lastError = msg
                )
            }
            return false
        }

        if (!recognizerEngine.ensureModelLoaded(modelDir)) {
            ServiceStateBus.update {
                it.copy(
                    pipelineState = PipelineState.IDLE,
                    lastError = "Failed to load offline speech model from ${modelDir.name}."
                )
            }
            return false
        }
        return true
    }

    private suspend fun launchExclusiveWakeWord() {
        pipelineMutex.withLock {
            activeJob?.cancelAndJoin()
            activeJob = null

            if (!prepareModelForActiveLanguage()) return

            val wakePhrase = preferences.wakePhrase
            ServiceStateBus.update {
                it.copy(
                    pipelineState = PipelineState.WAKE_WORD_ACTIVE,
                    listeningMode = preferences.listeningMode,
                    language = preferences.selectedLanguage,
                    wakePhrase = wakePhrase,
                    partialTranscript = "",
                    lastError = null
                )
            }

            activeJob = scope.launch {
                try {
                    var wakeTriggered = false
                    recognizerEngine.listenLoop(
                        grammarPhrase = wakePhrase,
                        stopAfterSingleUtterance = false,
                        maxDurationMs = null,
                        onPartial = { partial ->
                            ServiceStateBus.update { it.copy(partialTranscript = partial) }
                        },
                        onPhraseDetected = { phrase ->
                            val norm = TextNormalizer.normalize(phrase)
                            val target = TextNormalizer.normalize(wakePhrase)
                            if (norm.contains(target)) {
                                wakeTriggered = true
                                true
                            } else {
                                false
                            }
                        }
                    )
                    if (wakeTriggered) {
                        launchExclusiveCommandSession(triggeredByWakeWord = true)
                    }
                } catch (_: CancellationException) {
                    // Normal preemption by Push to Talk or Pause
                } catch (e: Exception) {
                    ServiceStateBus.update {
                        it.copy(
                            pipelineState = PipelineState.IDLE,
                            lastError = e.message ?: "Wake word listener stopped unexpectedly."
                        )
                    }
                }
            }
        }
    }

    private suspend fun launchExclusiveCommandSession(triggeredByWakeWord: Boolean) {
        pipelineMutex.withLock {
            activeJob?.cancelAndJoin()
            activeJob = null

            if (!prepareModelForActiveLanguage()) return

            val stateLabel = if (triggeredByWakeWord) {
                PipelineState.WAKE_COMMAND_LISTENING
            } else {
                PipelineState.PTT_LISTENING
            }

            ServiceStateBus.update {
                it.copy(
                    pipelineState = stateLabel,
                    partialTranscript = "",
                    lastError = null
                )
            }

            activeJob = scope.launch {
                var cancelledExternally = false
                try {
                    var capturedText = ""
                    recognizerEngine.listenLoop(
                        grammarPhrase = null,
                        stopAfterSingleUtterance = true,
                        maxDurationMs = 9000L,
                        onPartial = { partial ->
                            ServiceStateBus.update { it.copy(partialTranscript = partial) }
                        },
                        onPhraseDetected = { text ->
                            capturedText = text
                            true
                        }
                    )
                    if (capturedText.isNotBlank()) {
                        onCommandRecognized(
                            capturedText,
                            if (triggeredByWakeWord) "Wake Word" else "Push to Talk"
                        )
                    }
                } catch (ce: CancellationException) {
                    cancelledExternally = true
                    throw ce
                } catch (e: Exception) {
                    ServiceStateBus.update {
                        it.copy(lastError = e.message ?: "Voice recognition failed.")
                    }
                } finally {
                    if (!cancelledExternally) {
                        val mode = preferences.listeningMode
                        val shouldResumeWake = mode == ListeningMode.WAKE_WORD || mode == ListeningMode.BOTH
                        if (shouldResumeWake && ServiceStateBus.state.value.serviceRunning &&
                            ServiceStateBus.state.value.pipelineState != PipelineState.PAUSED
                        ) {
                            scope.launch { launchExclusiveWakeWord() }
                        } else {
                            ServiceStateBus.update {
                                it.copy(
                                    pipelineState = PipelineState.IDLE,
                                    partialTranscript = ""
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
