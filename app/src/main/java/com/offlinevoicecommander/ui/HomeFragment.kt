package com.offlinevoicecommander.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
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
import com.offlinevoicecommander.device.FlashlightController
import com.offlinevoicecommander.device.InstalledAppManager
import com.offlinevoicecommander.device.SettingsShortcutNavigator
import com.offlinevoicecommander.permissions.PermissionHelper
import com.offlinevoicecommander.services.FloatingCommandService
import com.offlinevoicecommander.services.VoiceCommanderService
import com.offlinevoicecommander.ui.adapters.HistoryAdapter
import com.offlinevoicecommander.utils.Constants
import com.offlinevoicecommander.voice.ListeningMode
import com.offlinevoicecommander.voice.PipelineState
import com.offlinevoicecommander.voice.ServiceStateBus
import com.offlinevoicecommander.voice.SpeechLanguage
import com.offlinevoicecommander.voice.TtsSpeaker
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var app: OfflineVoiceCommanderApp
    private lateinit var flashlightController: FlashlightController
    private lateinit var deviceInfoProvider: DeviceInfoProvider
    private lateinit var ttsSpeaker: TtsSpeaker
    private lateinit var localCommandProcessor: CommandProcessor
    private val recentAdapter = HistoryAdapter()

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

        val actionExecutor = ActionExecutor(
            appManager = InstalledAppManager(ctx),
            flashlightController = flashlightController,
            deviceInfoProvider = deviceInfoProvider,
            settingsNavigator = SettingsShortcutNavigator(ctx)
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
        val act = requireActivity() as MainActivity

        binding.btnMainMic.setOnClickListener {
            if (!PermissionHelper.hasRecordAudio(requireContext())) {
                act.requestMicAndOptionalPermissions()
                Toast.makeText(requireContext(), "Please grant Microphone permission first.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val currentState = ServiceStateBus.state.value.pipelineState
            if (currentState == PipelineState.PTT_LISTENING) {
                VoiceCommanderService.sendAction(requireContext(), Constants.ACTION_STOP_PTT)
            } else {
                VoiceCommanderService.sendAction(requireContext(), Constants.ACTION_START_PTT)
            }
        }

        binding.btnStartService.setOnClickListener {
            if (!PermissionHelper.hasRecordAudio(requireContext())) {
                act.requestMicAndOptionalPermissions()
                return@setOnClickListener
            }
            val mode = app.preferences.listeningMode
            val action = if (mode == ListeningMode.PUSH_TO_TALK) {
                Constants.ACTION_START_PTT
            } else {
                Constants.ACTION_START_WAKE_WORD
            }
            VoiceCommanderService.sendAction(requireContext(), action)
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

        binding.btnLangEn.setOnClickListener {
            setLanguage(SpeechLanguage.ENGLISH)
        }

        binding.btnLangBn.setOnClickListener {
            setLanguage(SpeechLanguage.BANGLA)
        }

        binding.btnQuickFlash.setOnClickListener {
            flashlightController.toggleFlashlight().onFailure { err ->
                Toast.makeText(requireContext(), err.message, Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnToggleFloating.setOnClickListener {
            val enable = !app.preferences.isFloatingButtonEnabled
            if (enable && !PermissionHelper.hasOverlayPermission(requireContext())) {
                Toast.makeText(
                    requireContext(),
                    "Allow 'Display over other apps' permission for floating mic.",
                    Toast.LENGTH_LONG
                ).show()
                startActivity(PermissionHelper.createOverlaySettingsIntent(requireContext()))
            } else if (enable) {
                app.preferences.isFloatingButtonEnabled = true
                requireContext().startService(Intent(requireContext(), FloatingCommandService::class.java))
            } else {
                app.preferences.isFloatingButtonEnabled = false
                requireContext().stopService(Intent(requireContext(), FloatingCommandService::class.java))
            }
            updateLanguageAndFloatingButtons()
        }

        binding.btnRunTestCommand.setOnClickListener {
            val text = binding.etTestCommand.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) return@setOnClickListener
            binding.etTestCommand.setText("")
            viewLifecycleOwner.lifecycleScope.launch {
                localCommandProcessor.processCommand(text, "Typed Command")
                updateBatteryCard()
            }
        }

        binding.btnSpeakBattery.setOnClickListener {
            val isBangla = app.preferences.selectedLanguage == SpeechLanguage.BANGLA
            val summary = deviceInfoProvider.buildSpokenBatterySummary(isBangla)
            ttsSpeaker.speak(summary, forceSpeak = true)
            Toast.makeText(requireContext(), summary, Toast.LENGTH_SHORT).show()
        }
    }

    private fun setLanguage(language: SpeechLanguage) {
        app.preferences.selectedLanguage = language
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
                        binding.tvListeningStatus.text = "Status: ${snapshot.pipelineState.label}"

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

                        binding.tvTranscript.text = when {
                            snapshot.partialTranscript.isNotBlank() ->
                                "Hearing: \"${snapshot.partialTranscript}\""
                            snapshot.lastResponse.isNotBlank() ->
                                "Last: \"${snapshot.lastSpokenText}\" → ${snapshot.lastResponse}"
                            else ->
                                "Tap microphone to speak or test a command below."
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
        flashlightController.release()
        ttsSpeaker.shutdown()
        _binding = null
        super.onDestroyView()
    }
}
