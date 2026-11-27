package com.offlinevoicecommander.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

class VoskRecognizerEngine {

    private var loadedModelPath: String? = null
    private var voskModel: Model? = null

    @Synchronized
    fun ensureModelLoaded(modelDir: File): Boolean {
        val targetPath = modelDir.absolutePath
        if (voskModel != null && loadedModelPath == targetPath) {
            return true
        }
        releaseModel()
        return try {
            voskModel = Model(targetPath)
            loadedModelPath = targetPath
            true
        } catch (_: Exception) {
            voskModel = null
            loadedModelPath = null
            false
        }
    }

    fun isModelLoaded(modelDir: File): Boolean {
        return voskModel != null && loadedModelPath == modelDir.absolutePath
    }

    /**
     * Captures audio exclusively via AudioRecord until either:
     * - coroutine is cancelled,
     * - a final utterance is detected (when stopAfterSingleUtterance = true),
     * - or the wake phrase is spotted (when grammarPhrase != null).
     * While suppressRecognition() returns true (e.g. during TTS playback), audio frames
     * are drained safely without feeding the recognizer to prevent self-triggering echoes.
     */
    @SuppressLint("MissingPermission")
    suspend fun listenLoop(
        grammarPhrase: String?,
        stopAfterSingleUtterance: Boolean,
        maxDurationMs: Long?,
        suppressRecognition: () -> Boolean = { false },
        onPartial: (String) -> Unit,
        onPhraseDetected: suspend (String) -> Boolean
    ) = withContext(Dispatchers.IO) {
        val model = voskModel ?: throw IllegalStateException("Vosk model is not loaded.")

        val sampleRate = 16000
        val minBufferBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBufferBytes * 2
        )

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            throw IllegalStateException("AudioRecord failed to initialize. Another app may own the microphone.")
        }

        val recognizer = if (!grammarPhrase.isNullOrBlank()) {
            val grammarJson = JSONArray(listOf(grammarPhrase.lowercase().trim(), "[unk]")).toString()
            Recognizer(model, sampleRate.toFloat(), grammarJson)
        } else {
            Recognizer(model, sampleRate.toFloat())
        }

        val readBuffer = ShortArray(1600)
        val startTime = System.currentTimeMillis()
        var wasSuppressed = false

        try {
            audioRecord.startRecording()
            while (isActive) {
                if (maxDurationMs != null && System.currentTimeMillis() - startTime >= maxDurationMs) {
                    val finalText = extractText(recognizer.finalResult, "text")
                    if (finalText.isNotBlank()) {
                        onPhraseDetected(finalText)
                    }
                    break
                }

                val readCount = audioRecord.read(readBuffer, 0, readBuffer.size)
                if (readCount <= 0) continue

                if (suppressRecognition()) {
                    if (!wasSuppressed) {
                        wasSuppressed = true
                        runCatching { recognizer.reset() }
                    }
                    continue
                } else if (wasSuppressed) {
                    wasSuppressed = false
                }

                val utteranceCompleted = recognizer.acceptWaveForm(readBuffer, readCount)
                if (utteranceCompleted) {
                    val text = extractText(recognizer.result, "text")
                    if (text.isNotBlank()) {
                        val shouldStop = onPhraseDetected(text)
                        if (shouldStop || stopAfterSingleUtterance) {
                            break
                        }
                    }
                } else {
                    val partial = extractText(recognizer.partialResult, "partial")
                    if (partial.isNotBlank()) {
                        onPartial(partial)
                        if (!grammarPhrase.isNullOrBlank() &&
                            partial.lowercase().contains(grammarPhrase.lowercase().trim())
                        ) {
                            val shouldStop = onPhraseDetected(partial)
                            if (shouldStop) {
                                break
                            }
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            runCatching {
                if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop()
                }
            }
            runCatching { audioRecord.release() }
            runCatching { recognizer.close() }
        }
    }

    private fun extractText(jsonStr: String?, key: String): String {
        if (jsonStr.isNullOrBlank()) return ""
        return try {
            JSONObject(jsonStr).optString(key, "").trim()
        } catch (_: Exception) {
            ""
        }
    }

    @Synchronized
    fun releaseModel() {
        runCatching { voskModel?.close() }
        voskModel = null
        loadedModelPath = null
    }
}
