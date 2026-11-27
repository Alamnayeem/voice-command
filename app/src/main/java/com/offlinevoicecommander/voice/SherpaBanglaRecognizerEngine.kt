package com.offlinevoicecommander.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Offline streaming Bangla ASR using Sherpa-ONNX (Zipformer2 transducer).
 * Runs Alpha Cephei's vosk-model-small-streaming-bn (Apache-2.0) completely on-device.
 */
class SherpaBanglaRecognizerEngine {

    private var loadedModelDir: String? = null
    private var recognizer: OnlineRecognizer? = null

    @Synchronized
    fun ensureModelLoaded(modelDir: File): Boolean {
        val path = modelDir.absolutePath
        if (recognizer != null && loadedModelDir == path) {
            return true
        }
        releaseModel()

        val encoder = findFile(modelDir, "am-onnx/encoder.onnx", "encoder.onnx") ?: return false
        val decoder = findFile(modelDir, "am-onnx/decoder.onnx", "decoder.onnx") ?: return false
        val joiner = findFile(modelDir, "am-onnx/joiner.onnx", "joiner.onnx") ?: return false
        val tokens = findFile(modelDir, "lang/tokens.txt", "tokens.txt") ?: return false

        return try {
            val transducerConfig = OnlineTransducerModelConfig(
                encoder = encoder.absolutePath,
                decoder = decoder.absolutePath,
                joiner = joiner.absolutePath
            )
            val modelConfig = OnlineModelConfig(
                transducer = transducerConfig,
                tokens = tokens.absolutePath,
                numThreads = 2,
                provider = "cpu",
                modelType = "zipformer2"
            )
            val recognizerConfig = OnlineRecognizerConfig(
                modelConfig = modelConfig
            )
            recognizer = OnlineRecognizer(assetManager = null, config = recognizerConfig)
            loadedModelDir = path
            true
        } catch (_: Throwable) {
            recognizer = null
            loadedModelDir = null
            false
        }
    }

    fun isModelLoaded(modelDir: File): Boolean {
        return recognizer != null && loadedModelDir == modelDir.absolutePath
    }

    @SuppressLint("MissingPermission")
    suspend fun listenLoop(
        wakePhrase: String?,
        stopAfterSingleUtterance: Boolean,
        maxDurationMs: Long?,
        suppressRecognition: () -> Boolean = { false },
        onPartial: (String) -> Unit,
        onPhraseDetected: suspend (String) -> Boolean
    ) = withContext(Dispatchers.IO) {
        val activeRecognizer = recognizer
            ?: throw IllegalStateException("Sherpa-ONNX Bangla model is not loaded.")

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

        val stream = activeRecognizer.createStream()
        val readBuffer = ShortArray(1600)
        val floatBuffer = FloatArray(readBuffer.size)
        val startTime = System.currentTimeMillis()
        var lastPartial = ""
        var wasSuppressed = false

        try {
            audioRecord.startRecording()
            while (isActive) {
                if (maxDurationMs != null && System.currentTimeMillis() - startTime >= maxDurationMs) {
                    val text = activeRecognizer.getResult(stream).text.trim()
                    if (text.isNotBlank()) {
                        onPhraseDetected(text)
                    }
                    break
                }

                val count = audioRecord.read(readBuffer, 0, readBuffer.size)
                if (count <= 0) continue

                if (suppressRecognition()) {
                    if (!wasSuppressed) {
                        wasSuppressed = true
                        activeRecognizer.reset(stream)
                        lastPartial = ""
                    }
                    continue
                } else if (wasSuppressed) {
                    wasSuppressed = false
                }

                for (i in 0 until count) {
                    floatBuffer[i] = readBuffer[i] / 32768.0f
                }
                val chunk = if (count == floatBuffer.size) floatBuffer else floatBuffer.copyOf(count)
                stream.acceptWaveform(chunk, sampleRate)

                while (activeRecognizer.isReady(stream)) {
                    activeRecognizer.decode(stream)
                }

                val currentText = activeRecognizer.getResult(stream).text.trim()
                if (currentText.isNotBlank() && currentText != lastPartial) {
                    lastPartial = currentText
                    onPartial(currentText)

                    if (!wakePhrase.isNullOrBlank()) {
                        val lower = currentText.lowercase()
                        if (lower.contains(wakePhrase.lowercase()) ||
                            currentText.contains("হ্যালো ফোন") ||
                            currentText.contains("হ্যালো")
                        ) {
                            activeRecognizer.reset(stream)
                            lastPartial = ""
                            if (onPhraseDetected(currentText)) {
                                break
                            }
                        }
                    }
                }

                if (activeRecognizer.isEndpoint(stream)) {
                    val finalText = activeRecognizer.getResult(stream).text.trim()
                    activeRecognizer.reset(stream)
                    lastPartial = ""
                    if (finalText.isNotBlank()) {
                        val shouldStop = onPhraseDetected(finalText)
                        if (shouldStop || stopAfterSingleUtterance) {
                            break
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
            runCatching { stream.release() }
        }
    }

    @Synchronized
    fun releaseModel() {
        runCatching { recognizer?.release() }
        recognizer = null
        loadedModelDir = null
    }

    private fun findFile(root: File, vararg candidates: String): File? {
        for (rel in candidates) {
            val f = File(root, rel)
            if (f.exists() && f.isFile && f.length() > 0) return f
        }
        return null
    }
}
