package com.offlinevoicecommander.commands

import com.offlinevoicecommander.device.DeviceInfoProvider
import com.offlinevoicecommander.device.FlashlightController
import com.offlinevoicecommander.device.InstalledAppManager
import com.offlinevoicecommander.device.SettingsShortcutNavigator

class ActionExecutor(
    private val appManager: InstalledAppManager,
    private val flashlightController: FlashlightController,
    private val deviceInfoProvider: DeviceInfoProvider,
    private val settingsNavigator: SettingsShortcutNavigator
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
                val res = flashlightController.setFlashlight(true)
                res.fold(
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
                val res = flashlightController.setFlashlight(false)
                res.fold(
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
                val res = flashlightController.toggleFlashlight()
                res.fold(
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

    private fun openSettingsResult(launched: Boolean, title: String, successMsg: String): CommandResult {
        return if (launched) {
            CommandResult(true, title, successMsg)
        } else {
            CommandResult(false, "$title Failed", "Unable to open $title on this device.")
        }
    }
}
