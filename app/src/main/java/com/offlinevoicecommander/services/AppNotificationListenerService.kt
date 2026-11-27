package com.offlinevoicecommander.services

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.offlinevoicecommander.OfflineVoiceCommanderApp
import com.offlinevoicecommander.voice.PipelineState
import com.offlinevoicecommander.voice.ServiceStateBus
import com.offlinevoicecommander.voice.TtsSpeaker
import java.util.concurrent.ConcurrentHashMap

class AppNotificationListenerService : NotificationListenerService() {

    private var ttsSpeaker: TtsSpeaker? = null
    private val recentSignatures = ConcurrentHashMap<String, Long>()

    override fun onCreate() {
        super.onCreate()
        val app = application as OfflineVoiceCommanderApp
        ttsSpeaker = TtsSpeaker(this, app.preferences)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotification = sbn ?: return
        val app = application as OfflineVoiceCommanderApp
        val prefs = app.preferences

        // Disabled by default unless explicitly enabled by user
        if (!prefs.isNotificationReaderEnabled || prefs.isNotificationReaderPaused) return

        val pkg = statusBarNotification.packageName ?: return
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return

        // Avoid interrupting active microphone capture
        val pipelineState = ServiceStateBus.state.value.pipelineState
        if (pipelineState == PipelineState.PTT_LISTENING ||
            pipelineState == PipelineState.WAKE_COMMAND_LISTENING
        ) {
            return
        }

        val allowedPackages = prefs.allowedNotificationPackages
        if (allowedPackages.isNotEmpty() && !allowedPackages.contains(pkg)) {
            return
        }

        val notification = statusBarNotification.notification ?: return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()

        if (title.isEmpty() && text.isEmpty()) return

        // Duplicate prevention within 15 seconds
        val now = System.currentTimeMillis()
        val signature = "$pkg|$title|$text"
        val previousTime = recentSignatures[signature]
        if (previousTime != null && (now - previousTime) < DUPLICATE_WINDOW_MS) {
            return
        }
        recentSignatures[signature] = now
        pruneOldSignatures(now)

        val appLabel = resolveAppLabel(pkg)
        val announcement = if (prefs.isNotificationPrivacyMode) {
            "New notification from $appLabel."
        } else {
            val body = listOf(title, text).filter { it.isNotEmpty() }.joinToString(": ")
            "Notification from $appLabel. $body"
        }

        ttsSpeaker?.speak(announcement, forceSpeak = true)
    }

    private fun resolveAppLabel(packageName: String): String {
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
    }

    private fun pruneOldSignatures(now: Long) {
        val iterator = recentSignatures.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value > DUPLICATE_WINDOW_MS * 2) {
                iterator.remove()
            }
        }
    }

    override fun onDestroy() {
        ttsSpeaker?.shutdown()
        ttsSpeaker = null
        super.onDestroy()
    }

    companion object {
        private const val DUPLICATE_WINDOW_MS = 15_000L
    }
}
