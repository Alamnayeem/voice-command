package com.offlinevoicecommander.ui

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.offlinevoicecommander.OfflineVoiceCommanderApp
import com.offlinevoicecommander.R
import com.offlinevoicecommander.automation.AutomationEngine
import com.offlinevoicecommander.commands.ActionExecutor
import com.offlinevoicecommander.commands.CommandProcessor
import com.offlinevoicecommander.databinding.FragmentHomeBinding
import com.offlinevoicecommander.device.DeviceInfoProvider
import com.offlinevoicecommander.device.DeviceMediaController
import com.offlinevoicecommander.device.FlashlightController
import com.offlinevoicecommander.device.InstalledAppManager
import com.offlinevoicecommander.device.SettingsShortcutNavigator
import com.offlinevoicecommander.permissions.PermissionHelper
import com.offlinevoicecommander.services.VoiceCommanderService
import com.offlinevoicecommander.ui.adapters.HistoryAdapter
import com.offlinevoicecommander.utils.Constants
import com.offlinevoicecommander.voice.ListeningMode
import com.offlinevoicecommander.voice.PipelineState
import com.offlinevoicecommander.voice.ServiceStateBus
import com.offlinevoicecommander.voice.SpeechLanguage
import com.offlinevoicecommander.voice.TtsSpeaker
import com.offlinevoicecommander.voice.VoskModelManager
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var app: OfflineVoiceCommanderApp
    private lateinit var flashlightController: FlashlightController
    private lateinit var deviceInfoProvider: DeviceInfoProvider
    private lateinit var ttsSpeaker: TtsSpeaker
    private lateinit var modelManager: VoskModelManager
    private lateinit var localCommandProcessor: CommandProcessor
    private val recentAdapter = HistoryAdapter()

    private var pulseAnimator: ObjectAnimator? = null
    private var pendingStartAfterPermission = false

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.RECORD_AUDIO] == true ||
            PermissionHelper.hasRecordAudio(requireContext())
        if (granted && pendingStartAfterPermission) {
            pendingStartAfterPermission = false
            startListeningSmoothly()
        } else if (!granted) {
            pendingStartAfterPermission = false
            Toast.makeText(
                requireContext(),
                "Microphone permission is required for voice commands.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateBatteryCard()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        app = requireActivity().application as OfflineVoiceCommanderApp
        flashlightController = FlashlightController(ctx)
        deviceInfoProvider = DeviceInfoProvider(ctx)
        ttsSpeaker = TtsSpeaker(ctx, app.preferences)
        modelManager = VoskModelManager(ctx, app.preferences)

        val actionExecutor = ActionExecutor(
            appManager = InstalledAppManager(ctx),
            flashlightController = flashlightController,
            deviceInfoProvider = deviceInfoProvider,
            settingsNavigator = SettingsShortcutNavigator(ctx),
            mediaController = DeviceMediaController(ctx)
        )
        val automationEngine = AutomationEngine(
            ruleDao = app.database.automationRuleDao(),
            executionDao = app.database.automationExecutionDao(),
            actionExecutor = actionExecutor
        )
        localCommandProcessor = CommandProcessor(
            preferences = app.preferences,
            customCommandDao = app.database.customCommandDao(),
            historyDao = app.database.commandHistoryDao(),
            automationEngine = automationEngine,
            actionExecutor = actionExecutor,
            ttsSpeaker = ttsSpeaker,
            onStopListeningRequested = {
                VoiceCommanderService.sendAction(ctx, Constants.ACTION_PAUSE_LISTENING)
            }
        )

        binding.recyclerRecentCommands.apply {
            layoutManager = LinearLayoutManager(ctx)
            adapter = recentAdapter
        }

        setupClickListeners()
        observeState()
        updateBatteryCard()
    }

    override fun onStart() {
        super.onStart()
        requireContext().registerReceiver(
            batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
    }

    override fun onStop() {
        super.onStop()
        runCatching { requireContext().unregisterReceiver(batteryReceiver) }
    }

    private fun setupClickListeners() {
        binding.btnMainMic.setOnClickListener {
            val currentState = ServiceStateBus.state.value.pipelineState
            if (currentState == PipelineState.PTT_LISTENING ||
                currentState == PipelineState.WAKE_COMMAND_LISTENING
            ) {
                VoiceCommanderService.sendAction(requireContext(), Constants.ACTION_STOP_PTT)
            } else {
                startListeningSmoothly()
            }
        }

        binding.btnStartService.setOnClickListener {
            startListeningSmoothly()
        }

        binding.btnPauseService.setOnClickListener {
            if (ServiceStateBus.state.value.pipelineState == PipelineState.PAUSED) {
                VoiceCommanderService.sendAction(requireContext(), Constants.ACTION_RESUME_LISTENING)
            } else {
                VoiceCommanderService.sendAction(requireContext(), Constants.ACTION_PAUSE_LISTENING)
            }
        }

        binding.btnStopService.setOnClickListener {
            if (ServiceStateBus.state.value.serviceRunning) {
                VoiceCommanderService.sendAction(requireContext(), Constants.ACTION_STOP_SERVICE)
            }
        }

        binding.btnLangEn.setOnClickListener { setLanguage(SpeechLanguage.ENGLISH) }
        binding.btnLangBn.setOnClickListener { setLanguage(SpeechLanguage.BANGLA) }

        binding.btnQuickFlash.setOnClickListener {
            flashlightController.toggleFlashlight().onFailure { err ->
                Toast.makeText(requireContext(), err.message, Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnToggleFloating.setOnClickListener {
            val enable = !app.preferences.isFloatingButtonEnabled
            (requireActivity() as MainActivity).toggleFloatingService(enable)
            updateLanguageAndFloatingButtons()
        }

        binding.etTestCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                runTypedCommand()
                true
            } else {
                false
            }
        }

        binding.btnRunTestCommand.setOnClickListener {
            runTypedCommand()
        }

        binding.btnQuickCmdTorch.setOnClickListener { executeQuickText("Turn on flashlight") }
        binding.btnQuickCmdBattery.setOnClickListener { executeQuickText("Battery status") }
        binding.btnQuickCmdWifi.setOnClickListener { executeQuickText("Open Wi-Fi settings") }

        binding.btnSpeakBattery.setOnClickListener {
            val isBangla = app.preferences.selectedLanguage == SpeechLanguage.BANGLA
            val summary = deviceInfoProvider.buildSpokenBatterySummary(isBangla)
            ttsSpeaker.speak(summary, forceSpeak = true)
            Toast.makeText(requireContext(), summary, Toast.LENGTH_SHORT).show()
        }
    }

    private fun startListeningSmoothly() {
        val ctx = requireContext()
        if (!PermissionHelper.hasRecordAudio(ctx)) {
            pendingStartAfterPermission = true
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            micPermissionLauncher.launch(perms.toTypedArray())
            return
        }

        val lang = app.preferences.selectedLanguage
        if (modelManager.getActiveModelDir(lang) == null) {
            if (lang == SpeechLanguage.ENGLISH) {
                promptDownloadModelAndStart(SpeechLanguage.ENGLISH)
            } else {
                promptDownloadModelAndStart(SpeechLanguage.BANGLA)
            }
            return
        }

        val mode = app.preferences.listeningMode
        val action = if (mode == ListeningMode.WAKE_WORD) {
            Constants.ACTION_START_WAKE_WORD
        } else {
            // In Push-to-Talk and Both Modes, tapping Start begins listening immediately
            // and Both Modes automatically transitions back to Wake Word after your command.
            Constants.ACTION_START_PTT
        }
        VoiceCommanderService.sendAction(ctx, action)
    }

    private fun promptDownloadModelAndStart(language: SpeechLanguage) {
        val isBangla = language == SpeechLanguage.BANGLA
        val title = if (isBangla) {
            "Download Offline Bangla Model"
        } else {
            "Download Offline English Model"
        }
        val msg = if (isBangla) {
            "To recognize Bangla speech offline using Sherpa-ONNX, download Alpha Cephei's vosk-model-small-streaming-bn (~90 MB, Apache-2.0) once?"
        } else {
            "To recognize English speech offline using Vosk, download vosk-model-small-en-us-0.15 (~40 MB, Apache-2.0) once?"
        }

        AlertDialog.Builder(requireContext())
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("Download & Start") { _, _ ->
                binding.tvTranscript.text = "Downloading offline ${language.displayName} model..."
                binding.tvActionFeedback.text = "Action: Preparing speech model (0%)"
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = if (isBangla) {
                        modelManager.downloadBanglaSherpaModel { pct ->
                            if (_binding != null) {
                                binding.root.post {
                                    if (_binding != null) {
                                        binding.tvActionFeedback.text = "Action: Downloading Bangla model ($pct%)"
                                    }
                                }
                            }
                        }
                    } else {
                        modelManager.downloadEnglishModel { pct ->
                            if (_binding != null) {
                                binding.root.post {
                                    if (_binding != null) {
                                        binding.tvActionFeedback.text = "Action: Downloading English model ($pct%)"
                                    }
                                }
                            }
                        }
                    }
                    if (_binding == null) return@launch
                    ServiceStateBus.update {
                        it.copy(
                            englishModelReady = modelManager.isEnglishModelReady(),
                            banglaModelStatus = modelManager.getBanglaModelStatus()
                        )
                    }
                    if (res.success) {
                        app.preloadSelectedModelAsync(language)
                        Toast.makeText(requireContext(), "Model ready! Listening now...", Toast.LENGTH_SHORT).show()
                        startListeningSmoothly()
                    } else {
                        Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun runTypedCommand() {
        val text = binding.etTestCommand.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        binding.etTestCommand.setText("")
        executeQuickText(text)
    }

    private fun executeQuickText(text: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            localCommandProcessor.processCommand(text, "Quick Command")
            updateBatteryCard()
        }
    }

    private fun setLanguage(language: SpeechLanguage) {
        app.preferences.selectedLanguage = language
        app.preloadSelectedModelAsync(language)
        ServiceStateBus.update { it.copy(language = language) }
        if (ServiceStateBus.state.value.serviceRunning) {
            VoiceCommanderService.sendAction(requireContext(), Constants.ACTION_REFRESH_MODE)
        }
        updateLanguageAndFloatingButtons()
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    ServiceStateBus.state.collectLatest { snapshot ->
                        binding.tvModeBadge.text = "Mode: ${snapshot.listeningMode.displayName}"
                        val statusExtra = when {
                            snapshot.autoScrollActive -> " • Auto-Scrolling"
                            snapshot.continuousFollowUp -> " • Follow-up"
                            snapshot.modelWarmLoaded -> " • Instant Ready"
                            else -> ""
                        }
                        binding.tvListeningStatus.text = "Status: ${snapshot.pipelineState.label}$statusExtra"

                        val wakeText = when {
                            snapshot.listeningMode == ListeningMode.PUSH_TO_TALK ->
                                "Wake Word: Disabled in Push-to-Talk Only mode"
                            snapshot.pipelineState == PipelineState.WAKE_WORD_ACTIVE ->
                                "Wake Word: \"${snapshot.wakePhrase}\" (Listening)"
                            snapshot.pipelineState == PipelineState.PAUSED ->
                                "Wake Word: \"${snapshot.wakePhrase}\" (Paused)"
                            else ->
                                "Wake Word: \"${snapshot.wakePhrase}\" (Standby — tap Start)"
                        }
                        binding.tvWakeStatus.text = wakeText

                        val isActivelyListening =
                            snapshot.pipelineState == PipelineState.PTT_LISTENING ||
                                snapshot.pipelineState == PipelineState.WAKE_COMMAND_LISTENING

                        binding.tvTranscript.text = when {
                            snapshot.partialTranscript.isNotBlank() ->
                                "\"${snapshot.partialTranscript}\""
                            snapshot.continuousFollowUp ->
                                "Listening for next command... (no wake word needed)"
                            isActivelyListening ->
                                "Listening... speak your command now"
                            snapshot.lastSpokenText.isNotBlank() ->
                                "\"${snapshot.lastSpokenText}\""
                            else ->
                                "Press Start or tap the microphone and speak..."
                        }

                        binding.tvActionFeedback.text = when {
                            snapshot.autoScrollActive ->
                                "Action: Auto-scrolling screen (say থেমে যাও / stop scrolling)"
                            isActivelyListening && snapshot.partialTranscript.isNotBlank() ->
                                "Action: Processing speech..."
                            snapshot.lastResponse.isNotBlank() ->
                                "Action: ${snapshot.lastResponse}"
                            else ->
                                "Action: Waiting for command"
                        }

                        if (!snapshot.lastError.isNullOrBlank()) {
                            binding.tvServiceError.visibility = View.VISIBLE
                            binding.tvServiceError.text = snapshot.lastError
                        } else {
                            binding.tvServiceError.visibility = View.GONE
                        }

                        binding.btnPauseService.text =
                            if (snapshot.pipelineState == PipelineState.PAUSED) "Resume" else "Pause"

                        val micBgColor = when (snapshot.pipelineState) {
                            PipelineState.PTT_LISTENING,
                            PipelineState.WAKE_COMMAND_LISTENING -> R.color.mic_listening
                            PipelineState.WAKE_WORD_ACTIVE -> R.color.mic_wake
                            PipelineState.PAUSED -> R.color.mic_paused
                            PipelineState.IDLE -> R.color.mic_idle
                        }
                        binding.btnMainMic.backgroundTintList =
                            ContextCompat.getColorStateList(requireContext(), micBgColor)

                        updateMicPulse(isActivelyListening)
                        updateLanguageAndFloatingButtons()
                    }
                }

                launch {
                    app.database.commandHistoryDao().observeRecent(5).collectLatest { items ->
                        recentAdapter.submitList(items)
                        binding.tvEmptyRecent.visibility =
                            if (items.isEmpty()) View.VISIBLE else View.GONE
                    }
                }
            }
        }
    }

    private fun updateMicPulse(active: Boolean) {
        if (active) {
            if (pulseAnimator == null) {
                pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(
                    binding.btnMainMic,
                    PropertyValuesHolder.ofFloat(View.SCALE_X, 1.0f, 1.09f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.0f, 1.09f)
                ).apply {
                    duration = 650
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.REVERSE
                    start()
                }
            }
        } else {
            pulseAnimator?.cancel()
            pulseAnimator = null
            binding.btnMainMic.scaleX = 1.0f
            binding.btnMainMic.scaleY = 1.0f
        }
    }

    private fun updateLanguageAndFloatingButtons() {
        val lang = app.preferences.selectedLanguage
        val activeColor = ContextCompat.getColor(requireContext(), R.color.accent_cyan)
        val mutedColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)

        binding.btnLangEn.setTextColor(if (lang == SpeechLanguage.ENGLISH) activeColor else mutedColor)
        binding.btnLangBn.setTextColor(if (lang == SpeechLanguage.BANGLA) activeColor else mutedColor)

        binding.btnToggleFloating.text =
            if (app.preferences.isFloatingButtonEnabled) "Hide Float" else "Float Mic"
    }

    private fun updateBatteryCard() {
        val b = deviceInfoProvider.getBatteryStatus()
        binding.tvBatteryPercent.text = if (b.percentage >= 0) {
            "Battery: ${b.percentage}%"
        } else {
            "Battery: Unavailable"
        }
        binding.tvBatteryStatus.text = if (b.isCharging) {
            "Charging (${b.chargeSource})"
        } else {
            "Not Charging"
        }
    }

    override fun onDestroyView() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        flashlightController.release()
        ttsSpeaker.shutdown()
        _binding = null
        super.onDestroyView()
    }
}
