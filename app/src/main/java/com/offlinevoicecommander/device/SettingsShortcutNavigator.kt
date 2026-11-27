package com.offlinevoicecommander.device

import android.content.Context
import android.content.Intent
import android.provider.Settings

class SettingsShortcutNavigator(private val context: Context) {

    fun openWifiSettings(): Boolean = launchSettings(Settings.ACTION_WIFI_SETTINGS)

    fun openBluetoothSettings(): Boolean = launchSettings(Settings.ACTION_BLUETOOTH_SETTINGS)

    fun openDisplaySettings(): Boolean = launchSettings(Settings.ACTION_DISPLAY_SETTINGS)

    fun openSoundSettings(): Boolean = launchSettings(Settings.ACTION_SOUND_SETTINGS)

    fun openBatterySettings(): Boolean {
        return launchSettings(Intent.ACTION_POWER_USAGE_SUMMARY)
            || launchSettings(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            || launchSettings(Settings.ACTION_SETTINGS)
    }

    fun openLocationSettings(): Boolean = launchSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS)

    fun openApplicationSettings(): Boolean = launchSettings(Settings.ACTION_APPLICATION_SETTINGS)

    private fun launchSettings(action: String): Boolean {
        return try {
            val intent = Intent(action).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
