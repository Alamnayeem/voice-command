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
    @Suppress("unused") private val preferences: AppPreferences
) {
    private val voskRootDir: File = File(context.filesDir, "vosk_models").apply { mkdirs() }
    private val sherpaRootDir: File = File(context.filesDir, "sherpa_models").apply { mkdirs() }

    fun getEnglishModelDir(): File = File(voskRootDir, Constants.EN_MODEL_ID)

    fun getBanglaModelDir(): File = File(sherpaRootDir, Constants.BN_MODEL_ID)

    fun isEnglishModelReady(): Boolean = isValidKaldiModelDir(getEnglishModelDir())

    fun isBanglaModelReady(): Boolean = isValidSherpaOnnxDir(getBanglaModelDir())

    fun getBanglaModelStatus(): BanglaModelStatus {
        return if (isBanglaModelReady()) {
            BanglaModelStatus.SHERPA_ONNX_READY
        } else {
            BanglaModelStatus.NOT_INSTALLED
        }
    }

    fun getActiveModelDir(language: SpeechLanguage): File? {
        return when (language) {
            SpeechLanguage.ENGLISH -> getEnglishModelDir().takeIf { isValidKaldiModelDir(it) }
            SpeechLanguage.BANGLA -> getBanglaModelDir().takeIf { isValidSherpaOnnxDir(it) }
        }
    }

    fun isValidKaldiModelDir(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false
        val mfccConf = File(dir, "conf/mfcc.conf")
        val amFinal = File(dir, "am/final.mdl")
        val rootFinal = File(dir, "final.mdl")
        return mfccConf.exists() && (amFinal.exists() || rootFinal.exists())
    }

    fun isValidSherpaOnnxDir(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false
        val encoder = findExisting(dir, "am-onnx/encoder.onnx", "encoder.onnx")
        val decoder = findExisting(dir, "am-onnx/decoder.onnx", "decoder.onnx")
        val joiner = findExisting(dir, "am-onnx/joiner.onnx", "joiner.onnx")
        val tokens = findExisting(dir, "lang/tokens.txt", "tokens.txt")
        return encoder != null && decoder != null && joiner != null && tokens != null
    }

    suspend fun downloadEnglishModel(onProgress: (Int) -> Unit): ModelDownloadResult =
        withContext(Dispatchers.IO) {
            val tempZip = File(context.cacheDir, "${Constants.EN_MODEL_ID}.zip")
            try {
                val sha256 = downloadFileWithProgress(Constants.EN_MODEL_URL, tempZip, onProgress)
                val targetDir = getEnglishModelDir()
                if (targetDir.exists()) targetDir.deleteRecursively()

                tempZip.inputStream().use { zipStream ->
                    extractZipSafely(zipStream, voskRootDir)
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
                    message = "English model download error: ${e.message ?: "Network error"}"
                )
            } finally {
                if (tempZip.exists()) tempZip.delete()
            }
        }

    suspend fun downloadBanglaSherpaModel(onProgress: (Int) -> Unit): ModelDownloadResult =
        withContext(Dispatchers.IO) {
            val stagingDir = File(sherpaRootDir, "staging_${Constants.BN_MODEL_ID}").apply {
                if (exists()) deleteRecursively()
                mkdirs()
            }
            try {
                val filesToDownload = listOf(
                    Triple(Constants.BN_TOKENS_URL, "lang/tokens.txt", 2),
                    Triple(Constants.BN_JOINER_URL, "am-onnx/joiner.onnx", 5),
                    Triple(Constants.BN_DECODER_URL, "am-onnx/decoder.onnx", 10),
                    Triple(Constants.BN_ENCODER_URL, "am-onnx/encoder.onnx", 100)
                )

                var basePct = 0
                for ((url, relPath, endPct) in filesToDownload) {
                    val outFile = File(stagingDir, relPath)
                    outFile.parentFile?.mkdirs()
                    downloadFileWithProgress(url, outFile) { filePct ->
                        val totalPct = basePct + (((endPct - basePct) * filePct) / 100)
                        onProgress(totalPct.coerceIn(0, 100))
                    }
                    basePct = endPct
                }

                if (!isValidSherpaOnnxDir(stagingDir)) {
                    return@withContext ModelDownloadResult(
                        success = false,
                        message = "Bangla ONNX files failed validation after download."
                    )
                }

                val targetDir = getBanglaModelDir()
                if (targetDir.exists()) targetDir.deleteRecursively()
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()

                ModelDownloadResult(
                    success = true,
                    message = "Bangla Sherpa-ONNX model installed (${Constants.BN_MODEL_ID}, ${Constants.BN_MODEL_LICENSE})."
                )
            } catch (e: Exception) {
                stagingDir.deleteRecursively()
                ModelDownloadResult(
                    success = false,
                    message = "Bangla model download error: ${e.message ?: "Network error"}"
                )
            }
        }

    suspend fun importModelZip(uri: Uri, targetLanguage: SpeechLanguage): ModelDownloadResult =
        withContext(Dispatchers.IO) {
            val root = if (targetLanguage == SpeechLanguage.ENGLISH) voskRootDir else sherpaRootDir
            val folderName = if (targetLanguage == SpeechLanguage.ENGLISH) {
                Constants.EN_MODEL_ID
            } else {
                Constants.BN_MODEL_ID
            }
            val stagingDir = File(root, "staging_$folderName").apply {
                if (exists()) deleteRecursively()
                mkdirs()
            }

            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext ModelDownloadResult(false, "Unable to open selected ZIP file.")

                inputStream.use { stream ->
                    extractZipSafely(stream, stagingDir)
                }

                val resolvedModelRoot = if (targetLanguage == SpeechLanguage.ENGLISH) {
                    findRootMatching(stagingDir) { isValidKaldiModelDir(it) }
                } else {
                    findRootMatching(stagingDir) { isValidSherpaOnnxDir(it) }
                }

                if (resolvedModelRoot == null) {
                    val expected = if (targetLanguage == SpeechLanguage.ENGLISH) {
                        "Kaldi Vosk files (conf/mfcc.conf & final.mdl)"
                    } else {
                        "Sherpa-ONNX Zipformer2 files (encoder.onnx, decoder.onnx, joiner.onnx, tokens.txt)"
                    }
                    return@withContext ModelDownloadResult(
                        false,
                        "Selected ZIP does not contain valid $expected."
                    )
                }

                val finalDir = File(root, folderName)
                if (finalDir.exists()) finalDir.deleteRecursively()
                resolvedModelRoot.copyRecursively(finalDir, overwrite = true)
                stagingDir.deleteRecursively()

                ModelDownloadResult(
                    success = true,
                    message = "Imported ${targetLanguage.displayName} offline model successfully."
                )
            } catch (e: Exception) {
                stagingDir.deleteRecursively()
                ModelDownloadResult(false, "Import failed: ${e.message}")
            }
        }

    private fun downloadFileWithProgress(
        urlStr: String,
        outputFile: File,
        onProgress: (Int) -> Unit
    ): String {
        val url = URL(urlStr)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 45000
            instanceFollowRedirects = true
        }
        conn.connect()
        if (conn.responseCode !in 200..299) {
            throw IllegalStateException("HTTP ${conn.responseCode} while fetching $urlStr")
        }

        val totalBytes = conn.contentLengthLong
        val digest = MessageDigest.getInstance("SHA-256")
        var downloaded = 0L

        conn.inputStream.use { input ->
            FileOutputStream(outputFile).use { output ->
                val buffer = ByteArray(16 * 1024)
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    downloaded += read
                    if (totalBytes > 0) {
                        onProgress(((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100))
                    }
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun findExisting(root: File, vararg candidates: String): File? {
        for (rel in candidates) {
            val f = File(root, rel)
            if (f.exists() && f.isFile && f.length() > 0) return f
        }
        return null
    }

    private fun findRootMatching(dir: File, predicate: (File) -> Boolean): File? {
        if (predicate(dir)) return dir
        val children = dir.listFiles()?.filter { it.isDirectory } ?: return null
        for (child in children) {
            if (predicate(child)) return child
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
