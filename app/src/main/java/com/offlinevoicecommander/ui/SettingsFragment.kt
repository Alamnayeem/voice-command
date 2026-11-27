package com.offlinevoicecommander.ui

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.offlinevoicecommander.OfflineVoiceCommanderApp
import com.offlinevoicecommander.R
import com.offlinevoicecommander.databinding.FragmentSettingsBinding
import com.offlinevoicecommander.device.DeviceInfoProvider
import com.offlinevoicecommander.device.InstalledAppManager
import com.offlinevoicecommander.device.SettingsShortcutNavigator
import com.offlinevoicecommander.permissions.PermissionHelper
import com.offlinevoicecommander.services.VoiceCommanderService
import com.offlinevoicecommander.utils.Constants
import com.offlinevoicecommander.voice.BanglaModelStatus
import com.offlinevoicecommander.voice.ListeningMode
import com.offlinevoicecommander.voice.ServiceStateBus
import com.offlinevoicecommander.voice.SpeechLanguage
import com.offlinevoicecommander.voice.VoskModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private lateinit var app: OfflineVoiceCommanderApp
    private lateinit var modelManager: VoskModelManager
    private lateinit var deviceInfoProvider: DeviceInfoProvider
    private lateinit var settingsNavigator: SettingsShortcutNavigator
    private var suppressCallbacks = false
    private var pendingImportLanguage = SpeechLanguage.ENGLISH

    private val importZipLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importModelFromUri(uri, pendingImportLanguage)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        app = requireActivity().application as OfflineVoiceCommanderApp
        modelManager = VoskModelManager(ctx, app.preferences)
        deviceInfoProvider = DeviceInfoProvider(ctx)
        settingsNavigator = SettingsShortcutNavigator(ctx)

        setupListeners()
        renderAll()
    }

    override fun onResume() {
        super.onResume()
        renderAll()
    }

    private fun setupListeners() {
        val act = requireActivity() as MainActivity

        binding.rgListeningMode.setOnCheckedChangeListener { _, checkedId ->
            if (suppressCallbacks) return@setOnCheckedChangeListener
            val mode = when (checkedId) {
                R.id.rbModePtt -> ListeningMode.PUSH_TO_TALK
                R.id.rbModeWake -> ListeningMode.WAKE_WORD
                else -> ListeningMode.BOTH
            }
            app.preferences.listeningMode = mode
            ServiceStateBus.update { it.copy(listeningMode = mode) }
            if (ServiceStateBus.state.value.serviceRunning) {
                VoiceCommanderService.sendAction(requireContext(), Constants.ACTION_REFRESH_MODE)
            }
        }

        binding.btnSaveWakePhrase.setOnClickListener {
            val phrase = binding.etWakePhrase.text?.toString()?.trim().orEmpty()
                .ifEmpty { Constants.DEFAULT_WAKE_PHRASE }
            app.preferences.wakePhrase = phrase
            binding.etWakePhrase.setText(phrase)
            ServiceStateBus.update { it.copy(wakePhrase = phrase) }
            if (ServiceStateBus.state.value.serviceRunning) {
                VoiceCommanderService.sendAction(requireContext(), Constants.ACTION_REFRESH_MODE)
            }
            Toast.makeText(requireContext(), "Wake phrase saved: \"$phrase\"", Toast.LENGTH_SHORT).show()
        }

        binding.rgLanguage.setOnCheckedChangeListener { _, checkedId ->
            if (suppressCallbacks) return@setOnCheckedChangeListener
            val lang = if (checkedId == R.id.rbLangBn) {
                SpeechLanguage.BANGLA
            } else {
                SpeechLanguage.ENGLISH
            }
            app.preferences.selectedLanguage = lang
            app.preloadSelectedModelAsync(lang)
            ServiceStateBus.update { it.copy(language = lang) }
            if (ServiceStateBus.state.value.serviceRunning) {
                VoiceCommanderService.sendAction(requireContext(), Constants.ACTION_REFRESH_MODE)
            }
        }

        binding.btnDownloadEnModel.setOnClickListener {
            startEnglishModelDownload()
        }

        binding.btnDownloadBnModel.setOnClickListener {
            startBanglaModelDownload()
        }

        binding.btnImportEnZip.setOnClickListener {
            pendingImportLanguage = SpeechLanguage.ENGLISH
            importZipLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
        }

        binding.btnImportBnZip.setOnClickListener {
            pendingImportLanguage = SpeechLanguage.BANGLA
            importZipLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
        }

        binding.switchTts.setOnCheckedChangeListener { _, isChecked ->
            if (suppressCallbacks) return@setOnCheckedChangeListener
            app.preferences.isTtsEnabled = isChecked
        }

        binding.switchContinuousMode.setOnCheckedChangeListener { _, isChecked ->
            if (suppressCallbacks) return@setOnCheckedChangeListener
            app.preferences.isContinuousCommandMode = isChecked
        }

        binding.switchFeedbackSound.setOnCheckedChangeListener { _, isChecked ->
            if (suppressCallbacks) return@setOnCheckedChangeListener
            app.preferences.isFeedbackSoundEnabled = isChecked
        }

        binding.switchFloatingButton.setOnCheckedChangeListener { _, isChecked ->
            if (suppressCallbacks) return@setOnCheckedChangeListener
            act.toggleFloatingService(isChecked)
            renderAll()
        }

        binding.switchNotifReaderEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (suppressCallbacks) return@setOnCheckedChangeListener
            if (isChecked && !PermissionHelper.hasNotificationListenerPermission(requireContext())) {
                suppressCallbacks = true
                binding.switchNotifReaderEnabled.isChecked = false
                suppressCallbacks = false
                Toast.makeText(
                    requireContext(),
                    "Grant Notification Listener access first.",
                    Toast.LENGTH_LONG
                ).show()
                startActivity(PermissionHelper.createNotificationListenerSettingsIntent())
            } else {
                app.preferences.isNotificationReaderEnabled = isChecked
            }
        }

        binding.switchNotifReaderPaused.setOnCheckedChangeListener { _, isChecked ->
            if (suppressCallbacks) return@setOnCheckedChangeListener
            app.preferences.isNotificationReaderPaused = isChecked
        }

        binding.switchNotifPrivacy.setOnCheckedChangeListener { _, isChecked ->
            if (suppressCallbacks) return@setOnCheckedChangeListener
            app.preferences.isNotificationPrivacyMode = isChecked
        }

        binding.btnSelectNotifApps.setOnClickListener {
            showNotificationAppPicker()
        }

        binding.btnGrantMicCamera.setOnClickListener {
            act.requestMicAndOptionalPermissions()
        }

        binding.btnGrantOverlay.setOnClickListener {
            startActivity(PermissionHelper.createOverlaySettingsIntent(requireContext()))
        }

        binding.btnGrantNotifListener.setOnClickListener {
            startActivity(PermissionHelper.createNotificationListenerSettingsIntent())
        }

        binding.btnBatteryOptimization.setOnClickListener {
            startActivity(PermissionHelper.createBatteryOptimizationSettingsIntent())
        }

        binding.btnGrantAccessibility.setOnClickListener {
            startActivity(PermissionHelper.createAccessibilitySettingsIntent())
        }

        binding.btnShortcutWifi.setOnClickListener { settingsNavigator.openWifiSettings() }
        binding.btnShortcutBluetooth.setOnClickListener { settingsNavigator.openBluetoothSettings() }
        binding.btnShortcutDisplay.setOnClickListener { settingsNavigator.openDisplaySettings() }
        binding.btnShortcutSound.setOnClickListener { settingsNavigator.openSoundSettings() }
        binding.btnShortcutBattery.setOnClickListener { settingsNavigator.openBatterySettings() }
        binding.btnShortcutLocation.setOnClickListener { settingsNavigator.openLocationSettings() }
        binding.btnShortcutApps.setOnClickListener { settingsNavigator.openApplicationSettings() }
    }

    private fun startEnglishModelDownload() {
        binding.btnDownloadEnModel.isEnabled = false
        binding.progressModelDownload.visibility = View.VISIBLE
        binding.progressModelDownload.progress = 0
        binding.tvEnglishModelStatus.text = "Downloading ${Constants.EN_MODEL_ID} from alphacephei.com..."

        viewLifecycleOwner.lifecycleScope.launch {
            val result = modelManager.downloadEnglishModel { pct ->
                binding.root.post {
                    if (_binding != null) {
                        binding.progressModelDownload.progress = pct
                        binding.tvEnglishModelStatus.text = "Downloading English model: $pct%"
                    }
                }
            }
            if (_binding == null) return@launch
            binding.btnDownloadEnModel.isEnabled = true
            binding.progressModelDownload.visibility = View.GONE
            ServiceStateBus.update {
                it.copy(englishModelReady = modelManager.isEnglishModelReady())
            }
            if (result.success) {
                app.preloadSelectedModelAsync(app.preferences.selectedLanguage)
            }
            renderModelStatuses()
            Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun startBanglaModelDownload() {
        binding.btnDownloadBnModel.isEnabled = false
        binding.progressModelDownload.visibility = View.VISIBLE
        binding.progressModelDownload.progress = 0
        binding.tvBanglaModelNotice.text = "Downloading ${Constants.BN_MODEL_ID} from Hugging Face..."

        viewLifecycleOwner.lifecycleScope.launch {
            val result = modelManager.downloadBanglaSherpaModel { pct ->
                binding.root.post {
                    if (_binding != null) {
                        binding.progressModelDownload.progress = pct
                        binding.tvBanglaModelNotice.text = "Downloading Bangla Sherpa-ONNX model: $pct%"
                    }
                }
            }
            if (_binding == null) return@launch
            binding.btnDownloadBnModel.isEnabled = true
            binding.progressModelDownload.visibility = View.GONE
            ServiceStateBus.update {
                it.copy(banglaModelStatus = modelManager.getBanglaModelStatus())
            }
            if (result.success) {
                app.preloadSelectedModelAsync(app.preferences.selectedLanguage)
            }
            renderModelStatuses()
            Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun importModelFromUri(uri: Uri, language: SpeechLanguage) {
        viewLifecycleOwner.lifecycleScope.launch {
            val res = modelManager.importModelZip(uri, language)
            if (_binding == null) return@launch
            ServiceStateBus.update {
                it.copy(
                    englishModelReady = modelManager.isEnglishModelReady(),
                    banglaModelStatus = modelManager.getBanglaModelStatus()
                )
            }
            if (res.success) {
                app.preloadSelectedModelAsync(app.preferences.selectedLanguage)
            }
            renderModelStatuses()
            Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun showNotificationAppPicker() {
        viewLifecycleOwner.lifecycleScope.launch {
            val apps = withContext(Dispatchers.IO) {
                InstalledAppManager(requireContext()).getLaunchableApps(includeIcons = false)
            }
            if (_binding == null) return@launch
            val names = apps.map { it.appName }.toTypedArray()
            val packages = apps.map { it.packageName }
            val currentSelected = app.preferences.allowedNotificationPackages.toMutableSet()
            val checked = BooleanArray(packages.size) { idx -> currentSelected.contains(packages[idx]) }

            AlertDialog.Builder(requireContext())
                .setTitle("Apps Allowed for Notification Reader (Empty = All)")
                .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                    if (isChecked) {
                        currentSelected.add(packages[which])
                    } else {
                        currentSelected.remove(packages[which])
                    }
                }
                .setPositiveButton("Save") { _, _ ->
                    app.preferences.allowedNotificationPackages = currentSelected
                }
                .setNeutralButton("Clear All") { _, _ ->
                    app.preferences.allowedNotificationPackages = emptySet()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun renderAll() {
        suppressCallbacks = true

        when (app.preferences.listeningMode) {
            ListeningMode.PUSH_TO_TALK -> binding.rbModePtt.isChecked = true
            ListeningMode.WAKE_WORD -> binding.rbModeWake.isChecked = true
            ListeningMode.BOTH -> binding.rbModeBoth.isChecked = true
        }
        binding.etWakePhrase.setText(app.preferences.wakePhrase)

        if (app.preferences.selectedLanguage == SpeechLanguage.BANGLA) {
            binding.rbLangBn.isChecked = true
        } else {
            binding.rbLangEn.isChecked = true
        }

        binding.switchTts.isChecked = app.preferences.isTtsEnabled
        binding.switchContinuousMode.isChecked = app.preferences.isContinuousCommandMode
        binding.switchFeedbackSound.isChecked = app.preferences.isFeedbackSoundEnabled
        binding.switchFloatingButton.isChecked =
            app.preferences.isFloatingButtonEnabled && PermissionHelper.hasOverlayPermission(requireContext())
        binding.switchNotifReaderEnabled.isChecked = app.preferences.isNotificationReaderEnabled
        binding.switchNotifReaderPaused.isChecked = app.preferences.isNotificationReaderPaused
        binding.switchNotifPrivacy.isChecked = app.preferences.isNotificationPrivacyMode

        suppressCallbacks = false

        renderModelStatuses()
        renderPermissions()
        renderDeviceInfo()
    }

    private fun renderModelStatuses() {
        val enReady = modelManager.isEnglishModelReady()
        binding.tvEnglishModelStatus.text = if (enReady) {
            "English Model (${Constants.EN_MODEL_ID}, ${Constants.EN_MODEL_LICENSE}): INSTALLED & OFFLINE READY"
        } else {
            "English Model (${Constants.EN_MODEL_ID}, ~${Constants.EN_MODEL_APPROX_MB}MB): Not installed"
        }
        binding.tvBanglaModelNotice.text = modelManager.getBanglaModelStatus().summary
    }

    private fun renderPermissions() {
        val audit = PermissionHelper.audit(requireContext())
        val postLine = if (audit.postNotificationsRequired) {
            "• POST_NOTIFICATIONS (Android 13+): ${flagText(audit.postNotificationsGranted)}\n"
        } else {
            "• POST_NOTIFICATIONS: Not required on Android ${android.os.Build.VERSION.RELEASE}\n"
        }
        binding.tvPermissionSummary.text = buildString {
            append("• RECORD_AUDIO: ${flagText(audit.recordAudioGranted)}\n")
            append("• CAMERA (Flash compatibility): ${flagText(audit.cameraGranted)}\n")
            append("• SYSTEM_ALERT_WINDOW (Overlay): ${flagText(audit.overlayGranted)}\n")
            append("• Notification Listener Access: ${flagText(audit.notificationListenerGranted)}\n")
            append("• Accessibility Screen Control (Scroll/Tap): ${flagText(audit.accessibilityGranted)}\n")
            append(postLine)
            append("• Ignoring Battery Optimizations: ${flagText(audit.ignoringBatteryOptimizations)}")
        }
    }

    private fun renderDeviceInfo() {
        val d = deviceInfoProvider.getDeviceDetails()
        val avail = String.format(Locale.US, "%.1f", d.availableStorageGb)
        val total = String.format(Locale.US, "%.1f", d.totalStorageGb)
        binding.tvDeviceInfoBlock.text = buildString {
            append("Manufacturer: ${d.manufacturer}\n")
            append("Model: ${d.model}\n")
            append("Android Version: ${d.androidVersion} (API ${d.sdkInt})\n")
            append("Battery: ${d.battery.percentage}% (${d.battery.chargeSource})\n")
            append("Internal Storage: $avail GB free / $total GB total")
        }
    }

    private fun flagText(granted: Boolean): String = if (granted) "GRANTED" else "NOT GRANTED"

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
