package com.offlinevoicecommander.voice

import android.content.Context
import com.offlinevoicecommander.permissions.PermissionHelper
import com.offlinevoicecommander.utils.AppPreferences
import com.offlinevoicecommander.utils.Constants
import com.offlinevoicecommander.utils.TextNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Guarantees single-owner microphone arbitration across Wake Word, Push to Talk, and Both Modes,
 * routing English to Kaldi Vosk and Bangla to Sherpa-ONNX Zipformer2, with TTS echo protection
 * and Continuous Command Mode.
 */
class AudioPipelineCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val preferences: AppPreferences,
    private val modelManager: VoskModelManager,
    private val voskEngine: VoskRecognizerEngine,
    private val sherpaBanglaEngine: SherpaBanglaRecognizerEngine,
    private val ttsSpeaker: TtsSpeaker,
    private val feedbackHelper: VoiceFeedbackHelper,
    private val onCommandRecognized: suspend (spokenText: String, modeLabel: String) -> Boolean
) {
    private val pipelineMutex = Mutex()
    private var activeJob: Job? = null

    fun refreshModelStatus() {
        val activeLang = preferences.selectedLanguage
        val activeDir = modelManager.getActiveModelDir(activeLang)
        val isWarm = activeDir != null && when (activeLang) {
            SpeechLanguage.ENGLISH -> voskEngine.isModelLoaded(activeDir)
            SpeechLanguage.BANGLA -> sherpaBanglaEngine.isModelLoaded(activeDir)
        }
        ServiceStateBus.update {
            it.copy(
                englishModelReady = modelManager.isEnglishModelReady(),
                banglaModelStatus = modelManager.getBanglaModelStatus(),
                listeningMode = preferences.listeningMode,
                language = activeLang,
                wakePhrase = preferences.wakePhrase,
                modelWarmLoaded = isWarm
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
    }

    private suspend fun stopAllInternal(targetState: PipelineState) {
        pipelineMutex.withLock {
            activeJob?.cancelAndJoin()
            activeJob = null
            ServiceStateBus.update {
                it.copy(
                    pipelineState = targetState,
                    partialTranscript = "",
                    continuousFollowUp = false
                )
            }
        }
    }

    private fun prepareEngineForLanguage(language: SpeechLanguage): Boolean {
        if (!PermissionHelper.hasRecordAudio(context)) {
            ServiceStateBus.update {
                it.copy(
                    pipelineState = PipelineState.IDLE,
                    lastError = "Microphone permission (RECORD_AUDIO) is required."
                )
            }
            return false
        }

        val modelDir = modelManager.getActiveModelDir(language)
        if (modelDir == null) {
            val msg = if (language == SpeechLanguage.BANGLA) {
                "Offline Bangla model (${Constants.BN_MODEL_ID}) is not downloaded yet. Open Settings -> Speech Models to download."
            } else {
                "Offline English speech model (${Constants.EN_MODEL_ID}) is not downloaded yet. Open Settings -> Speech Models to download."
            }
            ServiceStateBus.update {
                it.copy(
                    pipelineState = PipelineState.IDLE,
                    lastError = msg
                )
            }
            return false
        }

        val loaded = when (language) {
            SpeechLanguage.ENGLISH -> voskEngine.ensureModelLoaded(modelDir)
            SpeechLanguage.BANGLA -> sherpaBanglaEngine.ensureModelLoaded(modelDir)
        }

        if (!loaded) {
            ServiceStateBus.update {
                it.copy(
                    pipelineState = PipelineState.IDLE,
                    modelWarmLoaded = false,
                    lastError = "Failed to load ${language.displayName} offline speech engine."
                )
            }
            return false
        }
        ServiceStateBus.update { it.copy(modelWarmLoaded = true) }
        return true
    }

    private suspend fun launchExclusiveWakeWord() {
        pipelineMutex.withLock {
            activeJob?.cancelAndJoin()
            activeJob = null

            val language = preferences.selectedLanguage
            if (!prepareEngineForLanguage(language)) return

            val wakePhrase = preferences.wakePhrase
            ServiceStateBus.update {
                it.copy(
                    pipelineState = PipelineState.WAKE_WORD_ACTIVE,
                    listeningMode = preferences.listeningMode,
                    language = language,
                    wakePhrase = wakePhrase,
                    partialTranscript = "",
                    continuousFollowUp = false,
                    lastError = null
                )
            }

            activeJob = scope.launch {
                try {
                    // Wait for any active TTS response to finish before opening wake-word mic
                    ttsSpeaker.awaitIdle(3000L)
                    delay(180L)

                    var wakeTriggered = false
                    val suppressCheck = { ttsSpeaker.isSpeaking.value || ServiceStateBus.state.value.isTtsSpeaking }

                    if (language == SpeechLanguage.ENGLISH) {
                        voskEngine.listenLoop(
                            grammarPhrase = wakePhrase,
                            stopAfterSingleUtterance = false,
                            maxDurationMs = null,
                            suppressRecognition = suppressCheck,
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
                    } else {
                        sherpaBanglaEngine.listenLoop(
                            wakePhrase = wakePhrase,
                            stopAfterSingleUtterance = false,
                            maxDurationMs = null,
                            suppressRecognition = suppressCheck,
                            onPartial = { partial ->
                                ServiceStateBus.update { it.copy(partialTranscript = partial) }
                            },
                            onPhraseDetected = { phrase ->
                                val lower = phrase.lowercase()
                                if (lower.contains(wakePhrase.lowercase()) ||
                                    phrase.contains("হ্যালো ফোন") ||
                                    phrase.contains("হ্যালো")
                                ) {
                                    wakeTriggered = true
                                    true
                                } else {
                                    false
                                }
                            }
                        )
                    }
                    if (wakeTriggered) {
                        feedbackHelper.onWakeWordDetected()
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

            val language = preferences.selectedLanguage
            if (!prepareEngineForLanguage(language)) return

            val stateLabel = if (triggeredByWakeWord) {
                PipelineState.WAKE_COMMAND_LISTENING
            } else {
                PipelineState.PTT_LISTENING
            }

            ServiceStateBus.update {
                it.copy(
                    pipelineState = stateLabel,
                    language = language,
                    partialTranscript = "",
                    continuousFollowUp = false,
                    lastError = null
                )
            }

            feedbackHelper.onMicStarted()

            activeJob = scope.launch {
                var cancelledExternally = false
                try {
                    var turn = 0
                    val maxContinuousTurns = if (preferences.isContinuousCommandMode) 10 else 1
                    val suppressCheck = { ttsSpeaker.isSpeaking.value || ServiceStateBus.state.value.isTtsSpeaking }

                    while (isActive && turn < maxContinuousTurns) {
                        val isFollowUp = turn > 0
                        if (isFollowUp) {
                            // TTS Echo Protection: wait until spoken feedback finishes + acoustic tail
                            ttsSpeaker.awaitIdle(3500L)
                            delay(260L)
                            if (!isActive ||
                                !ServiceStateBus.state.value.serviceRunning ||
                                ServiceStateBus.state.value.pipelineState == PipelineState.PAUSED
                            ) {
                                break
                            }
                            ServiceStateBus.update {
                                it.copy(
                                    pipelineState = stateLabel,
                                    partialTranscript = "",
                                    continuousFollowUp = true
                                )
                            }
                        }

                        var capturedText = ""
                        val windowMs = if (isFollowUp) 5500L else 9000L

                        if (language == SpeechLanguage.ENGLISH) {
                            voskEngine.listenLoop(
                                grammarPhrase = null,
                                stopAfterSingleUtterance = true,
                                maxDurationMs = windowMs,
                                suppressRecognition = suppressCheck,
                                onPartial = { partial ->
                                    ServiceStateBus.update { it.copy(partialTranscript = partial) }
                                },
                                onPhraseDetected = { text ->
                                    capturedText = text
                                    true
                                }
                            )
                        } else {
                            sherpaBanglaEngine.listenLoop(
                                wakePhrase = null,
                                stopAfterSingleUtterance = true,
                                maxDurationMs = windowMs,
                                suppressRecognition = suppressCheck,
                                onPartial = { partial ->
                                    ServiceStateBus.update { it.copy(partialTranscript = partial) }
                                },
                                onPhraseDetected = { text ->
                                    capturedText = text
                                    true
                                }
                            )
                        }

                        if (capturedText.isBlank()) {
                            break
                        }

                        val modeLabel = when {
                            isFollowUp -> "Continuous"
                            triggeredByWakeWord -> "Wake Word"
                            else -> "Push to Talk"
                        }
                        val stopRequested = onCommandRecognized(capturedText, modeLabel)
                        if (stopRequested || !preferences.isContinuousCommandMode) {
                            break
                        }
                        turn++
                    }
                } catch (ce: CancellationException) {
                    cancelledExternally = true
                    throw ce
                } catch (e: Exception) {
                    ServiceStateBus.update {
                        it.copy(lastError = e.message ?: "Voice recognition failed.")
                    }
                } finally {
                    ServiceStateBus.update { it.copy(continuousFollowUp = false) }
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
