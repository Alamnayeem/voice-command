package com.offlinevoicecommander.commands

enum class CommandActionType(val label: String) {
    OPEN_APP("Open App"),
    FLASHLIGHT_ON("Turn On Flashlight"),
    FLASHLIGHT_OFF("Turn Off Flashlight"),
    TOGGLE_FLASHLIGHT("Toggle Flashlight"),
    BATTERY_STATUS("Speak Battery Status"),
    DEVICE_INFO("Speak Device Information"),
    OPEN_WIFI_SETTINGS("Open Wi-Fi Settings"),
    OPEN_BLUETOOTH_SETTINGS("Open Bluetooth Settings"),
    OPEN_DISPLAY_SETTINGS("Open Display Settings"),
    OPEN_SOUND_SETTINGS("Open Sound Settings"),
    OPEN_BATTERY_SETTINGS("Open Battery Settings"),
    OPEN_LOCATION_SETTINGS("Open Location Settings"),
    OPEN_APP_SETTINGS("Open Application Settings"),
    SPEAK_CUSTOM_TEXT("Speak Custom Text");

    companion object {
        fun fromName(name: String?): CommandActionType {
            return entries.firstOrNull { it.name == name } ?: SPEAK_CUSTOM_TEXT
        }
    }
}
