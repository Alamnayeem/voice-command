package com.offlinevoicecommander.commands

import com.offlinevoicecommander.automation.AutomationEngine
import com.offlinevoicecommander.database.CommandHistoryDao
import com.offlinevoicecommander.database.CommandHistoryEntity
import com.offlinevoicecommander.database.CustomCommandDao
import com.offlinevoicecommander.utils.AppPreferences
import com.offlinevoicecommander.utils.TextNormalizer
import com.offlinevoicecommander.voice.ServiceStateBus
import com.offlinevoicecommander.voice.SpeechLanguage
import com.offlinevoicecommander.voice.TtsSpeaker

class CommandProcessor(
    private val preferences: AppPreferences,
    private val customCommandDao: CustomCommandDao,
    private val historyDao: CommandHistoryDao,
    private val automationEngine: AutomationEngine,
    private val actionExecutor: ActionExecutor,
    private val ttsSpeaker: TtsSpeaker,
    private val onStopListeningRequested: () -> Unit
) {

    suspend fun processCommand(rawText: String, modeLabel: String): CommandResult {
        val norm = TextNormalizer.normalize(rawText)
        val bangla = TextNormalizer.containsBanglaCharacters(rawText) ||
            preferences.selectedLanguage == SpeechLanguage.BANGLA

        val result = evaluateCommand(rawText, norm, bangla)

        historyDao.insert(
            CommandHistoryEntity(
                spokenText = rawText.trim(),
                language = if (TextNormalizer.containsBanglaCharacters(rawText)) {
                    SpeechLanguage.BANGLA.code
                } else {
                    preferences.selectedLanguage.code
                },
                listeningMode = modeLabel,
                matchedAction = result.matchedAction,
                success = result.success,
                responseText = result.responseText
            )
        )

        ServiceStateBus.update {
            it.copy(
                lastSpokenText = rawText.trim(),
                lastResponse = result.responseText
            )
        }

        ttsSpeaker.speak(result.responseText)
        return result
    }

    private suspend fun evaluateCommand(rawText: String, norm: String, bangla: Boolean): CommandResult {
        if (norm.isBlank()) {
            val msg = if (bangla) "কোনো কমান্ড শোনা যায়নি।" else "No command detected."
            return CommandResult(false, "Empty Input", msg)
        }

        // 1. Custom Room commands (English & Bangla phrases)
        val customCommands = customCommandDao.getEnabledCommands()
        for (cmd in customCommands) {
            val en = TextNormalizer.normalize(cmd.englishPhrase)
            val bn = TextNormalizer.normalize(cmd.banglaPhrase)
            val matched = (en.isNotEmpty() && (norm == en || norm.contains(en))) ||
                (bn.isNotEmpty() && (norm == bn || norm.contains(bn)))
            if (matched) {
                val res = actionExecutor.execute(
                    CommandActionType.fromName(cmd.actionType),
                    cmd.actionPayload,
                    bangla
                )
                return res.copy(matchedAction = "Custom: ${cmd.title}")
            }
        }

        // 2. Local automation rules
        val automationResult = automationEngine.tryMatchAndExecute(rawText, bangla)
        if (automationResult != null) {
            return automationResult
        }

        // 3. Stop listening command
        if (matchesAny(
                norm,
                "stop listening", "stop commander", "stop microphone", "শোনা বন্ধ করো", "বন্ধ করো"
            )
        ) {
            onStopListeningRequested()
            val msg = if (bangla) "ভয়েস শোনা বন্ধ করা হয়েছে।" else "Stopped listening."
            return CommandResult(true, "Stop Listening", msg)
        }

        // 4. Flashlight ON / OFF
        if (matchesAny(
                norm,
                "turn on flashlight", "flashlight on", "torch on", "turn on torch",
                "টর্চ চালু করো", "টর্চ চালু", "টর্চ অন করো", "ফ্ল্যাশলাইট চালু করো"
            )
        ) {
            return actionExecutor.execute(CommandActionType.FLASHLIGHT_ON, "", bangla)
        }

        if (matchesAny(
                norm,
                "turn off flashlight", "flashlight off", "torch off", "turn off torch",
                "টর্চ বন্ধ করো", "টর্চ বন্ধ", "ফ্ল্যাশলাইট বন্ধ করো"
            )
        ) {
            return actionExecutor.execute(CommandActionType.FLASHLIGHT_OFF, "", bangla)
        }

        // 5. Battery & Charging Status
        if (matchesAny(
                norm,
                "battery", "battery percentage", "battery status", "charging status", "is it charging",
                "ব্যাটারি", "ব্যাটারি কত", "চার্জ কত", "চার্জিং অবস্থা"
            )
        ) {
            return actionExecutor.execute(CommandActionType.BATTERY_STATUS, "", bangla)
        }

        // 6. Device & Storage Information
        if (matchesAny(
                norm,
                "device info", "device information", "phone info", "storage", "available storage",
                "ডিভাইস তথ্য", "ফোনের তথ্য", "স্টোরেজ কত"
            )
        ) {
            return actionExecutor.execute(CommandActionType.DEVICE_INFO, "", bangla)
        }

        // 7. Android Settings Shortcuts
        when {
            matchesAny(norm, "wifi settings", "wi fi settings", "open wifi", "ওয়াইফাই সেটিংস", "ওয়াই-ফাই সেটিংস") ->
                return actionExecutor.execute(CommandActionType.OPEN_WIFI_SETTINGS, "", bangla)

            matchesAny(norm, "bluetooth settings", "open bluetooth", "ব্লুটুথ সেটিংস") ->
                return actionExecutor.execute(CommandActionType.OPEN_BLUETOOTH_SETTINGS, "", bangla)

            matchesAny(norm, "display settings", "screen settings", "ডিসপ্লে সেটিংস") ->
                return actionExecutor.execute(CommandActionType.OPEN_DISPLAY_SETTINGS, "", bangla)

            matchesAny(norm, "sound settings", "volume settings", "সাউন্ড সেটিংস") ->
                return actionExecutor.execute(CommandActionType.OPEN_SOUND_SETTINGS, "", bangla)

            matchesAny(norm, "battery settings", "power settings", "ব্যাটারি সেটিংস") ->
                return actionExecutor.execute(CommandActionType.OPEN_BATTERY_SETTINGS, "", bangla)

            matchesAny(norm, "location settings", "gps settings", "লোকেশন সেটিংস") ->
                return actionExecutor.execute(CommandActionType.OPEN_LOCATION_SETTINGS, "", bangla)

            matchesAny(norm, "application settings", "app settings", "apps settings", "অ্যাপ সেটিংস") ->
                return actionExecutor.execute(CommandActionType.OPEN_APP_SETTINGS, "", bangla)
        }

        // 8. App Launcher ("open <app>", "launch <app>", "<app> খোলো", "<app> চালু করো")
        val extractedAppQuery = extractAppTarget(norm)
        if (extractedAppQuery != null) {
            return actionExecutor.execute(CommandActionType.OPEN_APP, extractedAppQuery, bangla)
        }

        val fallbackMsg = if (bangla) {
            "কমান্ডটি বোঝা যায়নি: $rawText"
        } else {
            "Sorry, I did not recognize the command: $rawText"
        }
        return CommandResult(false, "Unrecognized Command", fallbackMsg)
    }

    private fun matchesAny(norm: String, vararg phrases: String): Boolean {
        return phrases.any { phrase ->
            val p = TextNormalizer.normalize(phrase)
            norm == p || norm.contains(p)
        }
    }

    private fun extractAppTarget(norm: String): String? {
        val enPrefixes = listOf("open ", "launch ", "start ")
        for (prefix in enPrefixes) {
            if (norm.startsWith(prefix)) {
                return norm.removePrefix(prefix).trim().takeIf { it.isNotEmpty() }
            }
        }
        val bnSuffixes = listOf(" খোলো", " চালু করো", " ওপেন করো")
        for (suffix in bnSuffixes) {
            if (norm.endsWith(suffix)) {
                return norm.removeSuffix(suffix).trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }
}
