package com.offlinevoicecommander.voice

import android.content.Context
import android.net.Uri
import com.offlinevoicecommander.utils.AppPreferences
import com.offlinevoicecommander.utils.Constants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class ModelDownloadResult(
    val success: Boolean,
    val message: String,
    val sha256: String? = null
)

class VoskModelManager(
    private val context: Context,
    private val preferences: AppPreferences
) {
    private val modelsRootDir: File = File(context.filesDir, "vosk_models").apply { mkdirs() }

    fun getEnglishModelDir(): File = File(modelsRootDir, Constants.EN_MODEL_ID)

    fun isEnglishModelReady(): Boolean = isValidKaldiModelDir(getEnglishModelDir())

    fun getBanglaModelStatus(): BanglaModelStatus {
        val customPath = preferences.customBanglaModelPath
        if (!customPath.isNullOrBlank() && isValidKaldiModelDir(File(customPath))) {
            return BanglaModelStatus.CUSTOM_KALDI_READY
        }
        return BanglaModelStatus.UNAVAILABLE_ON_KALDI
    }

    fun getActiveModelDir(language: SpeechLanguage): File? {
        return when (language) {
            SpeechLanguage.ENGLISH -> {
                val dir = getEnglishModelDir()
                if (isValidKaldiModelDir(dir)) dir else null
            }
            SpeechLanguage.BANGLA -> {
                val customPath = preferences.customBanglaModelPath ?: return null
                val dir = File(customPath)
                if (isValidKaldiModelDir(dir)) dir else null
            }
        }
    }

    fun isValidKaldiModelDir(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false
        val mfccConf = File(dir, "conf/mfcc.conf")
        val amFinal = File(dir, "am/final.mdl")
        val rootFinal = File(dir, "final.mdl")
        return mfccConf.exists() && (amFinal.exists() || rootFinal.exists())
    }

    suspend fun downloadEnglishModel(onProgress: (Int) -> Unit): ModelDownloadResult =
        withContext(Dispatchers.IO) {
            val tempZip = File(context.cacheDir, "${Constants.EN_MODEL_ID}.zip")
            try {
                val url = URL(Constants.EN_MODEL_URL)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                }
                conn.connect()
                if (conn.responseCode !in 200..299) {
                    return@withContext ModelDownloadResult(
                        success = false,
                        message = "Download failed with HTTP ${conn.responseCode}"
                    )
                }

                val totalBytes = conn.contentLengthLong
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(tempZip).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                                onProgress(pct)
                            }
                        }
                    }
                }

                val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
                val targetDir = getEnglishModelDir()
                if (targetDir.exists()) targetDir.deleteRecursively()

                tempZip.inputStream().use { zipStream ->
                    extractZipSafely(zipStream, modelsRootDir)
                }

                if (!isEnglishModelReady()) {
                    return@withContext ModelDownloadResult(
                        success = false,
                        message = "Downloaded archive did not contain a valid Kaldi Vosk English model."
                    )
                }

                ModelDownloadResult(
                    success = true,
                    message = "English model installed (${Constants.EN_MODEL_ID}, ${Constants.EN_MODEL_LICENSE}).",
                    sha256 = sha256
                )
            } catch (e: Exception) {
                ModelDownloadResult(
                    success = false,
                    message = "Model download error: ${e.message ?: "Unknown network error"}"
                )
            } finally {
                if (tempZip.exists()) tempZip.delete()
            }
        }

    suspend fun importModelZip(uri: Uri, targetLanguage: SpeechLanguage): ModelDownloadResult =
        withContext(Dispatchers.IO) {
            val importFolderName = when (targetLanguage) {
                SpeechLanguage.ENGLISH -> Constants.EN_MODEL_ID
                SpeechLanguage.BANGLA -> "custom-kaldi-bn"
            }
            val stagingDir = File(modelsRootDir, "staging_$importFolderName").apply {
                if (exists()) deleteRecursively()
                mkdirs()
            }
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext ModelDownloadResult(false, "Unable to open selected ZIP file.")

                inputStream.use { stream ->
                    extractZipSafely(stream, stagingDir)
                }

                val resolvedModelRoot = findKaldiRootInside(stagingDir)
                    ?: return@withContext ModelDownloadResult(
                        false,
                        "Selected ZIP is not a compatible Kaldi Vosk model (missing conf/mfcc.conf and final.mdl). Note: Zipformer2 ONNX models (like vosk-model-small-streaming-bn) are not supported by Kaldi vosk-android."
                    )

                val finalDir = File(modelsRootDir, importFolderName)
                if (finalDir.exists()) finalDir.deleteRecursively()
                resolvedModelRoot.copyRecursively(finalDir, overwrite = true)
                stagingDir.deleteRecursively()

                if (targetLanguage == SpeechLanguage.BANGLA) {
                    preferences.customBanglaModelPath = finalDir.absolutePath
                }

                ModelDownloadResult(
                    success = true,
                    message = "Imported ${targetLanguage.displayName} Kaldi model successfully."
                )
            } catch (e: Exception) {
                stagingDir.deleteRecursively()
                ModelDownloadResult(false, "Import failed: ${e.message}")
            }
        }

    fun deleteEnglishModel() {
        val dir = getEnglishModelDir()
        if (dir.exists()) dir.deleteRecursively()
    }

    private fun findKaldiRootInside(dir: File): File? {
        if (isValidKaldiModelDir(dir)) return dir
        val children = dir.listFiles()?.filter { it.isDirectory } ?: return null
        for (child in children) {
            if (isValidKaldiModelDir(child)) return child
        }
        return null
    }

    private fun extractZipSafely(inputStream: InputStream, destinationDir: File) {
        val destCanonical = destinationDir.canonicalPath
        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry = zis.nextEntry
            val buffer = ByteArray(16 * 1024)
            while (entry != null) {
                val outFile = File(destinationDir, entry.name)
                val outCanonical = outFile.canonicalPath
                if (!outCanonical.startsWith(destCanonical + File.separator) && outCanonical != destCanonical) {
                    throw SecurityException("Blocked unsafe ZIP entry path: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        var count: Int
                        while (zis.read(buffer).also { count = it } != -1) {
                            fos.write(buffer, 0, count)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }
}
