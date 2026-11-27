package com.offlinevoicecommander.device

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.util.Locale

data class BatteryStatusInfo(
    val percentage: Int,
    val isCharging: Boolean,
    val chargeSource: String
)

data class DeviceDetails(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val availableStorageGb: Double,
    val totalStorageGb: Double,
    val battery: BatteryStatusInfo
)

class DeviceInfoProvider(private val context: Context) {

    fun getBatteryStatus(): BatteryStatusInfo {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt() else -1

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: -1
        val source = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Charger"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> if (isCharging) "Charging" else "Discharging"
        }

        return BatteryStatusInfo(
            percentage = pct,
            isCharging = isCharging,
            chargeSource = source
        )
    }

    fun getDeviceDetails(): DeviceDetails {
        val statFs = StatFs(Environment.getDataDirectory().path)
        val availBytes = statFs.availableBytes
        val totalBytes = statFs.totalBytes
        val bytesPerGb = 1024.0 * 1024.0 * 1024.0

        val manufacturer = Build.MANUFACTURER.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString()
        }

        return DeviceDetails(
            manufacturer = manufacturer,
            model = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE ?: "11",
            sdkInt = Build.VERSION.SDK_INT,
            availableStorageGb = availBytes / bytesPerGb,
            totalStorageGb = totalBytes / bytesPerGb,
            battery = getBatteryStatus()
        )
    }

    fun buildSpokenBatterySummary(bangla: Boolean): String {
        val b = getBatteryStatus()
        if (b.percentage < 0) {
            return if (bangla) "ব্যাটারির তথ্য পাওয়া যায়নি।" else "Battery information is unavailable."
        }
        return if (bangla) {
            val state = if (b.isCharging) "চার্জ হচ্ছে (${b.chargeSource})" else "চার্জ হচ্ছে না"
            "ব্যাটারি ${b.percentage} শতাংশ, এবং বর্তমানে $state।"
        } else {
            val state = if (b.isCharging) "charging via ${b.chargeSource}" else "not charging"
            "Battery is at ${b.percentage} percent and is currently $state."
        }
    }

    fun buildSpokenDeviceSummary(bangla: Boolean): String {
        val d = getDeviceDetails()
        val availFormatted = String.format(Locale.US, "%.1f", d.availableStorageGb)
        val totalFormatted = String.format(Locale.US, "%.1f", d.totalStorageGb)
        return if (bangla) {
            "ডিভাইস ${d.manufacturer} ${d.model}, অ্যান্ড্রয়েড ${d.androidVersion}, ব্যাটারি ${d.battery.percentage} শতাংশ, এবং খালি স্টোরেজ $availFormatted গিগাবাইট।"
        } else {
            "Device is ${d.manufacturer} ${d.model}, running Android ${d.androidVersion}. Battery is ${d.battery.percentage} percent, with $availFormatted gigabytes available out of $totalFormatted gigabytes."
        }
    }
}
