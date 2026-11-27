package com.offlinevoicecommander

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.offlinevoicecommander.database.AppDatabase
import com.offlinevoicecommander.utils.AppPreferences
import com.offlinevoicecommander.utils.Constants

class OfflineVoiceCommanderApp : Application() {

    lateinit var preferences: AppPreferences
        private set

    lateinit var database: AppDatabase
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        database = AppDatabase.getInstance(this)
        createNotificationChannels()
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
