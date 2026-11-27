package com.offlinevoicecommander.commands

enum class CommandActionType(val label: String) {
    OPEN_APP("Open App"),
    FLASHLIGHT_ON("Turn On Flashlight"),
    FLASHLIGHT_OFF("Turn Off Flashlight"),
    TOGGLE_FLASHLIGHT("Toggle Flashlight"),
    BATTERY_STATUS("Speak Battery Status"),
    DEVICE_INFO("Speak Device Information"),
    SCROLL_DOWN("Scroll Down (Screen)"),
    SCROLL_UP("Scroll Up (Screen)"),
    AUTO_SCROLL_START("Auto Scroll Screen"),
    AUTO_SCROLL_STOP("Stop Auto Scroll"),
    SWIPE_LEFT("Swipe Left"),
    SWIPE_RIGHT("Swipe Right"),
    NAVIGATE_BACK("Press Back"),
    NAVIGATE_HOME("Go Home Screen"),
    NAVIGATE_RECENTS("Open Recent Apps"),
    OPEN_NOTIFICATIONS("Open Notifications Panel"),
    TAKE_SCREENSHOT("Take Screenshot"),
    LOCK_SCREEN("Lock Screen"),
    CLICK_ON_SCREEN_TEXT("Tap Visible Text on Screen"),
    VOLUME_UP("Volume Up"),
    VOLUME_DOWN("Volume Down"),
    VOLUME_MUTE("Mute / Unmute Volume"),
    MEDIA_PLAY_PAUSE("Media Play / Pause"),
    MEDIA_NEXT("Media Next"),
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
