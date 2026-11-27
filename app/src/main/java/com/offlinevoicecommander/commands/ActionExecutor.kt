package com.offlinevoicecommander.commands

import com.offlinevoicecommander.device.DeviceInfoProvider
import com.offlinevoicecommander.device.DeviceMediaController
import com.offlinevoicecommander.device.FlashlightController
import com.offlinevoicecommander.device.InstalledAppManager
import com.offlinevoicecommander.device.SettingsShortcutNavigator
import com.offlinevoicecommander.services.VoiceAccessibilityService

class ActionExecutor(
    private val appManager: InstalledAppManager,
    private val flashlightController: FlashlightController,
    private val deviceInfoProvider: DeviceInfoProvider,
    private val settingsNavigator: SettingsShortcutNavigator,
    private val mediaController: DeviceMediaController
) {
    fun execute(actionType: CommandActionType, payload: String, bangla: Boolean): CommandResult {
        return when (actionType) {
            CommandActionType.OPEN_APP -> {
                val app = appManager.getLaunchableApps(includeIcons = false)
                    .firstOrNull { it.packageName == payload }
                    ?: appManager.findBestMatch(payload)

                if (app != null && appManager.launchApp(app.packageName)) {
                    val msg = if (bangla) "${app.appName} খোলা হচ্ছে।" else "Opening ${app.appName}."
                    CommandResult(true, "Open App: ${app.appName}", msg)
                } else {
                    val msg = if (bangla) "অ্যাপটি পাওয়া যায়নি: $payload" else "Could not find installed app: $payload"
                    CommandResult(false, "Open App Failed", msg)
                }
            }

            CommandActionType.FLASHLIGHT_ON -> {
                flashlightController.setFlashlight(true).fold(
                    onSuccess = {
                        val msg = if (bangla) "টর্চ চালু করা হয়েছে।" else "Flashlight turned on."
                        CommandResult(true, "Flashlight ON", msg)
                    },
                    onFailure = { err ->
                        CommandResult(false, "Flashlight Error", err.message ?: "Flashlight unavailable.")
                    }
                )
            }

            CommandActionType.FLASHLIGHT_OFF -> {
                flashlightController.setFlashlight(false).fold(
                    onSuccess = {
                        val msg = if (bangla) "টর্চ বন্ধ করা হয়েছে।" else "Flashlight turned off."
                        CommandResult(true, "Flashlight OFF", msg)
                    },
                    onFailure = { err ->
                        CommandResult(false, "Flashlight Error", err.message ?: "Flashlight unavailable.")
                    }
                )
            }

            CommandActionType.TOGGLE_FLASHLIGHT -> {
                flashlightController.toggleFlashlight().fold(
                    onSuccess = { on ->
                        val msg = if (bangla) {
                            if (on) "টর্চ চালু করা হয়েছে।" else "টর্চ বন্ধ করা হয়েছে।"
                        } else {
                            if (on) "Flashlight turned on." else "Flashlight turned off."
                        }
                        CommandResult(true, if (on) "Flashlight ON" else "Flashlight OFF", msg)
                    },
                    onFailure = { err ->
                        CommandResult(false, "Flashlight Error", err.message ?: "Flashlight unavailable.")
                    }
                )
            }

            CommandActionType.BATTERY_STATUS -> {
                CommandResult(true, "Battery Status", deviceInfoProvider.buildSpokenBatterySummary(bangla))
            }

            CommandActionType.DEVICE_INFO -> {
                CommandResult(true, "Device Information", deviceInfoProvider.buildSpokenDeviceSummary(bangla))
            }

            CommandActionType.SCROLL_DOWN -> runAccessibility(bangla, "Scroll Down", "নিচে স্ক্রল করা হয়েছে।", "Scrolling down.") {
                it.scrollDown()
            }

            CommandActionType.SCROLL_UP -> runAccessibility(bangla, "Scroll Up", "উপরে স্ক্রল করা হয়েছে।", "Scrolling up.") {
                it.scrollUp()
            }

            CommandActionType.AUTO_SCROLL_START -> runAccessibility(
                bangla,
                "Auto Scroll",
                "অটো স্ক্রল শুরু হয়েছে। থামাতে বলুন থেমে যাও।",
                "Auto scroll started. Say stop scrolling to pause."
            ) {
                it.startAutoScroll(down = true)
            }

            CommandActionType.AUTO_SCROLL_STOP -> {
                val service = VoiceAccessibilityService.instance
                if (service == null) {
                    CommandResult(
                        false,
                        "Accessibility Disabled",
                        if (bangla) "স্ক্রিন কন্ট্রোল ব্যবহার করতে Settings থেকে Accessibility চালু করুন।"
                        else "Enable Accessibility Service in Settings first."
                    )
                } else {
                    service.stopAutoScroll()
                    CommandResult(
                        true,
                        "Auto Scroll Stopped",
                        if (bangla) "অটো স্ক্রল বন্ধ করা হয়েছে।" else "Auto scroll stopped."
                    )
                }
            }

            CommandActionType.SWIPE_LEFT -> runAccessibility(bangla, "Swipe Left", "বামে সোয়াইপ করা হয়েছে।", "Swiping left.") {
                it.swipeLeft()
            }

            CommandActionType.SWIPE_RIGHT -> runAccessibility(bangla, "Swipe Right", "ডানে সোয়াইপ করা হয়েছে।", "Swiping right.") {
                it.swipeRight()
            }

            CommandActionType.NAVIGATE_BACK -> runAccessibility(bangla, "Back", "পিছনে যাওয়া হয়েছে।", "Going back.") {
                it.goBack()
            }

            CommandActionType.NAVIGATE_HOME -> runAccessibility(bangla, "Home Screen", "হোম স্ক্রিনে যাওয়া হয়েছে।", "Going home.") {
                it.goHome()
            }

            CommandActionType.NAVIGATE_RECENTS -> runAccessibility(bangla, "Recent Apps", "রিসেন্ট অ্যাপ খোলা হয়েছে।", "Opening recent apps.") {
                it.openRecents()
            }

            CommandActionType.OPEN_NOTIFICATIONS -> runAccessibility(bangla, "Notifications", "নোটিফিকেশন খোলা হয়েছে।", "Opening notifications.") {
                it.openNotifications()
            }

            CommandActionType.TAKE_SCREENSHOT -> runAccessibility(bangla, "Screenshot", "স্ক্রিনশট নেওয়া হয়েছে।", "Taking screenshot.") {
                it.takeScreenshotAction()
            }

            CommandActionType.LOCK_SCREEN -> runAccessibility(bangla, "Lock Screen", "স্ক্রিন লক করা হয়েছে।", "Locking screen.") {
                it.lockScreenAction()
            }

            CommandActionType.CLICK_ON_SCREEN_TEXT -> {
                val service = VoiceAccessibilityService.instance
                if (service == null) {
                    val msg = if (bangla) {
                        "স্ক্রিন কন্ট্রোল ব্যবহার করতে Settings থেকে Accessibility চালু করুন।"
                    } else {
                        "Enable Accessibility Service in Settings to tap screen items by voice."
                    }
                    CommandResult(false, "Accessibility Disabled", msg)
                } else if (service.clickByText(payload)) {
                    val msg = if (bangla) "$payload চাপ দেওয়া হয়েছে।" else "Tapped $payload."
                    CommandResult(true, "Tap: $payload", msg)
                } else {
                    val msg = if (bangla) "স্ক্রিনে '$payload' পাওয়া যায়নি।" else "Could not find '$payload' on screen."
                    CommandResult(false, "Tap Not Found", msg)
                }
            }

            CommandActionType.VOLUME_UP -> {
                mediaController.volumeUp()
                val msg = if (bangla) "ভলিউম বাড়ানো হয়েছে।" else "Volume increased."
                CommandResult(true, "Volume Up", msg)
            }

            CommandActionType.VOLUME_DOWN -> {
                mediaController.volumeDown()
                val msg = if (bangla) "ভলিউম কমানো হয়েছে।" else "Volume decreased."
                CommandResult(true, "Volume Down", msg)
            }

            CommandActionType.VOLUME_MUTE -> {
                mediaController.toggleMute()
                val msg = if (bangla) "সাউন্ড মিউট টগল করা হয়েছে।" else "Toggled mute."
                CommandResult(true, "Volume Mute", msg)
            }

            CommandActionType.MEDIA_PLAY_PAUSE -> {
                mediaController.playPauseMedia()
                val msg = if (bangla) "মিডিয়া প্লে/পজ করা হয়েছে।" else "Toggled media playback."
                CommandResult(true, "Media Play/Pause", msg)
            }

            CommandActionType.MEDIA_NEXT -> {
                mediaController.nextTrack()
                val msg = if (bangla) "পরের মিডিয়াতে যাওয়া হয়েছে।" else "Skipped to next track."
                CommandResult(true, "Media Next", msg)
            }

            CommandActionType.OPEN_WIFI_SETTINGS -> openSettingsResult(
                settingsNavigator.openWifiSettings(),
                "Wi-Fi Settings",
                if (bangla) "ওয়াই-ফাই সেটিংস খোলা হচ্ছে।" else "Opening Wi-Fi settings."
            )

            CommandActionType.OPEN_BLUETOOTH_SETTINGS -> openSettingsResult(
                settingsNavigator.openBluetoothSettings(),
                "Bluetooth Settings",
                if (bangla) "ব্লুটুথ সেটিংস খোলা হচ্ছে।" else "Opening Bluetooth settings."
            )

            CommandActionType.OPEN_DISPLAY_SETTINGS -> openSettingsResult(
                settingsNavigator.openDisplaySettings(),
                "Display Settings",
                if (bangla) "ডিসপ্লে সেটিংস খোলা হচ্ছে।" else "Opening display settings."
            )

            CommandActionType.OPEN_SOUND_SETTINGS -> openSettingsResult(
                settingsNavigator.openSoundSettings(),
                "Sound Settings",
                if (bangla) "সাউন্ড সেটিংস খোলা হচ্ছে।" else "Opening sound settings."
            )

            CommandActionType.OPEN_BATTERY_SETTINGS -> openSettingsResult(
                settingsNavigator.openBatterySettings(),
                "Battery Settings",
                if (bangla) "ব্যাটারি সেটিংস খোলা হচ্ছে।" else "Opening battery settings."
            )

            CommandActionType.OPEN_LOCATION_SETTINGS -> openSettingsResult(
                settingsNavigator.openLocationSettings(),
                "Location Settings",
                if (bangla) "লোকেশন সেটিংস খোলা হচ্ছে।" else "Opening location settings."
            )

            CommandActionType.OPEN_APP_SETTINGS -> openSettingsResult(
                settingsNavigator.openApplicationSettings(),
                "Application Settings",
                if (bangla) "অ্যাপ্লিকেশন সেটিংস খোলা হচ্ছে।" else "Opening application settings."
            )

            CommandActionType.SPEAK_CUSTOM_TEXT -> {
                val text = payload.ifBlank {
                    if (bangla) "কাস্টম কমান্ড কার্যকর হয়েছে।" else "Custom command executed."
                }
                CommandResult(true, "Custom Speech", text)
            }
        }
    }

    private inline fun runAccessibility(
        bangla: Boolean,
        title: String,
        bnSuccess: String,
        enSuccess: String,
        block: (VoiceAccessibilityService) -> Boolean
    ): CommandResult {
        val service = VoiceAccessibilityService.instance
        if (service == null) {
            val msg = if (bangla) {
                "স্ক্রল ও স্ক্রিন কন্ট্রোল করতে Settings -> Accessibility চালু করুন।"
            } else {
                "Please enable Accessibility control in Settings to scroll or navigate apps."
            }
            return CommandResult(false, "Accessibility Disabled", msg)
        }
        val ok = block(service)
        return if (ok) {
            CommandResult(true, title, if (bangla) bnSuccess else enSuccess)
        } else {
            val failMsg = if (bangla) "$title করা যায়নি।" else "Could not perform $title right now."
            CommandResult(false, "$title Failed", failMsg)
        }
    }

    private fun openSettingsResult(launched: Boolean, title: String, successMsg: String): CommandResult {
        return if (launched) {
            CommandResult(true, title, successMsg)
        } else {
            CommandResult(false, "$title Failed", "Unable to open $title on this device.")
        }
    }
}
