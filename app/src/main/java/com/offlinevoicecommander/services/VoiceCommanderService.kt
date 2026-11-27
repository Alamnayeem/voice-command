package com.offlinevoicecommander.services

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.offlinevoicecommander.OfflineVoiceCommanderApp
import com.offlinevoicecommander.R
import com.offlinevoicecommander.automation.AutomationEngine
import com.offlinevoicecommander.commands.ActionExecutor
import com.offlinevoicecommander.commands.CommandProcessor
import com.offlinevoicecommander.device.DeviceInfoProvider
import com.offlinevoicecommander.device.DeviceMediaController
import com.offlinevoicecommander.device.FlashlightController
import com.offlinevoicecommander.device.InstalledAppManager
import com.offlinevoicecommander.device.SettingsShortcutNavigator
import com.offlinevoicecommander.ui.MainActivity
import com.offlinevoicecommander.utils.Constants
import com.offlinevoicecommander.voice.AudioPipelineCoordinator
import com.offlinevoicecommander.voice.ListeningMode
import com.offlinevoicecommander.voice.PipelineState
import com.offlinevoicecommander.voice.ServiceStateBus
import com.offlinevoicecommander.voice.TtsSpeaker
import com.offlinevoicecommander.voice.VoiceFeedbackHelper
import com.offlinevoicecommander.voice.VoskModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class VoiceCommanderService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var app: OfflineVoiceCommanderApp
    private lateinit var flashlightController: FlashlightController
    private lateinit var ttsSpeaker: TtsSpeaker
    private lateinit var feedbackHelper: VoiceFeedbackHelper
    private lateinit var modelManager: VoskModelManager
    private lateinit var commandProcessor: CommandProcessor
    private lateinit var pipelineCoordinator: AudioPipelineCoordinator

    override fun onCreate() {
        super.onCreate()
        app = application as OfflineVoiceCommanderApp
        flashlightController = FlashlightController(this)
        ttsSpeaker = TtsSpeaker(this, app.preferences)
        feedbackHelper = VoiceFeedbackHelper(this, app.preferences)
        modelManager = VoskModelManager(this, app.preferences)

        val appManager = InstalledAppManager(this)
        val deviceInfoProvider = DeviceInfoProvider(this)
        val settingsNavigator = SettingsShortcutNavigator(this)
        val mediaController = DeviceMediaController(this)
        val actionExecutor = ActionExecutor(
            appManager = appManager,
            flashlightController = flashlightController,
            deviceInfoProvider = deviceInfoProvider,
            settingsNavigator = settingsNavigator,
            mediaController = mediaController
        )
        val automationEngine = AutomationEngine(
            ruleDao = app.database.automationRuleDao(),
            executionDao = app.database.automationExecutionDao(),
            actionExecutor = actionExecutor
        )

        var stopRequestedFlag = false

        commandProcessor = CommandProcessor(
            preferences = app.preferences,
            customCommandDao = app.database.customCommandDao(),
            historyDao = app.database.commandHistoryDao(),
            automationEngine = automationEngine,
            actionExecutor = actionExecutor,
            ttsSpeaker = ttsSpeaker,
            feedbackHelper = feedbackHelper,
            onStopListeningRequested = {
                stopRequestedFlag = true
                pipelineCoordinator.pauseAll()
            }
        )

        pipelineCoordinator = AudioPipelineCoordinator(
            context = this,
            scope = serviceScope,
            preferences = app.preferences,
            modelManager = modelManager,
            voskEngine = app.voskEngine,
            sherpaBanglaEngine = app.sherpaBanglaEngine,
            ttsSpeaker = ttsSpeaker,
            feedbackHelper = feedbackHelper,
            onCommandRecognized = { spokenText, modeLabel ->
                stopRequestedFlag = false
                commandProcessor.processCommand(spokenText, modeLabel)
                stopRequestedFlag
            }
        )

        ServiceStateBus.update {
            it.copy(
                serviceRunning = true,
                englishModelReady = modelManager.isEnglishModelReady(),
                banglaModelStatus = modelManager.getBanglaModelStatus(),
                listeningMode = app.preferences.listeningMode,
                language = app.preferences.selectedLanguage,
                wakePhrase = app.preferences.wakePhrase
            )
        }

        startForegroundWithMicrophoneType(buildNotification("Ready"))

        serviceScope.launch {
            ServiceStateBus.state.collectLatest { snapshot ->
                val nm = getSystemService(NotificationManager::class.java)
                val suffix = if (snapshot.continuousFollowUp) " • Follow-up" else ""
                nm.notify(
                    Constants.NOTIFICATION_ID_SERVICE,
                    buildNotification("${snapshot.pipelineState.label}$suffix • ${snapshot.language.displayName}")
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        pipelineCoordinator.refreshModelStatus()
        when (intent?.action) {
            Constants.ACTION_START_PTT -> pipelineCoordinator.startPushToTalk()
            Constants.ACTION_STOP_PTT -> pipelineCoordinator.stopPushToTalk()
            Constants.ACTION_START_WAKE_WORD -> pipelineCoordinator.startWakeWordLoop()
            Constants.ACTION_PAUSE_LISTENING -> pipelineCoordinator.pauseAll()
            Constants.ACTION_RESUME_LISTENING -> pipelineCoordinator.resumeFromPause()
            Constants.ACTION_REFRESH_MODE -> {
                val mode = app.preferences.listeningMode
                if (mode == ListeningMode.PUSH_TO_TALK) {
                    pipelineCoordinator.pauseAll()
                } else {
                    pipelineCoordinator.startWakeWordLoop()
                }
            }
            Constants.ACTION_STOP_SERVICE -> {
                stopServiceCleanly()
            }
            else -> {
                val mode = app.preferences.listeningMode
                if (mode == ListeningMode.WAKE_WORD || mode == ListeningMode.BOTH) {
                    pipelineCoordinator.startWakeWordLoop()
                }
            }
        }
        return START_STICKY
    }

    private fun stopServiceCleanly() {
        serviceScope.launch {
            pipelineCoordinator.stopAllAndRelease()
            ServiceStateBus.update {
                it.copy(
                    serviceRunning = false,
                    pipelineState = PipelineState.IDLE,
                    partialTranscript = "",
                    continuousFollowUp = false
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun startForegroundWithMicrophoneType(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                Constants.NOTIFICATION_ID_SERVICE,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(Constants.NOTIFICATION_ID_SERVICE, notification)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pttIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, VoiceCommanderService::class.java).setAction(Constants.ACTION_START_PTT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, VoiceCommanderService::class.java).setAction(Constants.ACTION_PAUSE_LISTENING),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            4,
            Intent(this, VoiceCommanderService::class.java).setAction(Constants.ACTION_STOP_SERVICE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, Constants.CHANNEL_VOICE_SERVICE)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Offline Voice Commander")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Talk", pttIntent)
            .addAction(0, "Pause", pauseIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    override fun onDestroy() {
        ServiceStateBus.update {
            it.copy(
                serviceRunning = false,
                pipelineState = PipelineState.IDLE,
                partialTranscript = "",
                continuousFollowUp = false
            )
        }
        flashlightController.release()
        ttsSpeaker.shutdown()
        feedbackHelper.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, VoiceCommanderService::class.java).setAction(action)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
