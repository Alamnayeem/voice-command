package com.offlinevoicecommander

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.offlinevoicecommander.database.AppDatabase
import com.offlinevoicecommander.utils.AppPreferences
import com.offlinevoicecommander.utils.Constants
import com.offlinevoicecommander.voice.ServiceStateBus
import com.offlinevoicecommander.voice.SherpaBanglaRecognizerEngine
import com.offlinevoicecommander.voice.SpeechLanguage
import com.offlinevoicecommander.voice.VoskModelManager
import com.offlinevoicecommander.voice.VoskRecognizerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OfflineVoiceCommanderApp : Application() {

    lateinit var preferences: AppPreferences
        private set

    lateinit var database: AppDatabase
        private set

    val voskEngine: VoskRecognizerEngine by lazy { VoskRecognizerEngine() }
    val sherpaBanglaEngine: SherpaBanglaRecognizerEngine by lazy { SherpaBanglaRecognizerEngine() }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        database = AppDatabase.getInstance(this)
        createNotificationChannels()
        preloadSelectedModelAsync()
    }

    fun preloadSelectedModelAsync(language: SpeechLanguage = preferences.selectedLanguage) {
        appScope.launch {
            val modelManager = VoskModelManager(this@OfflineVoiceCommanderApp, preferences)
            val modelDir = modelManager.getActiveModelDir(language)
            if (modelDir == null) {
                ServiceStateBus.update { it.copy(modelWarmLoaded = false) }
                return@launch
            }
            val loaded = when (language) {
                SpeechLanguage.ENGLISH -> voskEngine.ensureModelLoaded(modelDir)
                SpeechLanguage.BANGLA -> sherpaBanglaEngine.ensureModelLoaded(modelDir)
            }
            ServiceStateBus.update {
                it.copy(
                    modelWarmLoaded = loaded,
                    englishModelReady = modelManager.isEnglishModelReady(),
                    banglaModelStatus = modelManager.getBanglaModelStatus()
                )
            }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val serviceChannel = NotificationChannel(
                Constants.CHANNEL_VOICE_SERVICE,
                "Voice Commander Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when Offline Voice Commander is actively using or ready for the microphone"
                setShowBadge(false)
            }
            manager.createNotificationChannel(serviceChannel)
        }
    }
}
