package com.offlinevoicecommander.commands

import com.offlinevoicecommander.automation.AutomationEngine
import com.offlinevoicecommander.database.CommandHistoryDao
import com.offlinevoicecommander.database.CommandHistoryEntity
import com.offlinevoicecommander.database.CustomCommandDao
import com.offlinevoicecommander.services.VoiceAccessibilityService
import com.offlinevoicecommander.utils.AppPreferences
import com.offlinevoicecommander.utils.TextNormalizer
import com.offlinevoicecommander.voice.ServiceStateBus
import com.offlinevoicecommander.voice.SpeechLanguage
import com.offlinevoicecommander.voice.TtsSpeaker
import com.offlinevoicecommander.voice.VoiceFeedbackHelper
import kotlinx.coroutines.delay

class CommandProcessor(
    private val preferences: AppPreferences,
    private val customCommandDao: CustomCommandDao,
    private val historyDao: CommandHistoryDao,
    private val automationEngine: AutomationEngine,
    private val actionExecutor: ActionExecutor,
    private val ttsSpeaker: TtsSpeaker,
    private val feedbackHelper: VoiceFeedbackHelper? = null,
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

        if (result.success) {
            feedbackHelper?.onCommandSuccess()
        } else {
            feedbackHelper?.onCommandFailed()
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

        // 3. Compound App + Scroll / Auto-Scroll ("open facebook and scroll", "ফেসবুক খুলে স্ক্রল করো")
        val compoundTarget = extractCompoundAppAndScroll(norm)
        if (compoundTarget != null) {
            val (appName, direction, isAutoScroll) = compoundTarget
            val openRes = actionExecutor.execute(CommandActionType.OPEN_APP, appName, bangla)
            if (openRes.success) {
                delay(1400L)
                val scrollType = when {
                    isAutoScroll -> CommandActionType.AUTO_SCROLL_START
                    direction == ScrollDir.UP -> CommandActionType.SCROLL_UP
                    else -> CommandActionType.SCROLL_DOWN
                }
                val scrollRes = actionExecutor.execute(scrollType, "", bangla)
                return CommandResult(
                    success = scrollRes.success,
                    matchedAction = "${openRes.matchedAction} + ${scrollRes.matchedAction}",
                    responseText = if (scrollRes.success) {
                        "${openRes.responseText} ${scrollRes.responseText}"
                    } else {
                        "${openRes.responseText} (${scrollRes.responseText})"
                    }
                )
            }
            return openRes
        }

        // 4. Auto-Scroll stop & Stop Listening disambiguation
        if (matchesAny(
                norm,
                "stop auto scroll", "stop scrolling", "অটো স্ক্রল বন্ধ করো", "অটো স্ক্রল থামাও", "স্ক্রল থামাও"
            )
        ) {
            return actionExecutor.execute(CommandActionType.AUTO_SCROLL_STOP, "", bangla)
        }

        if (matchesAny(norm, "থেমে যাও", "থামো", "স্টপ")) {
            val a11y = VoiceAccessibilityService.instance
            if (a11y != null && a11y.isAutoScrollRunning()) {
                return actionExecutor.execute(CommandActionType.AUTO_SCROLL_STOP, "", bangla)
            }
            onStopListeningRequested()
            val msg = if (bangla) "ভয়েস শোনা বন্ধ করা হয়েছে।" else "Stopped listening."
            return CommandResult(true, "Stop Listening", msg)
        }

        if (matchesAny(
                norm,
                "stop listening", "stop commander", "stop microphone",
                "শোনা বন্ধ করো", "মাইক বন্ধ করো", "বন্ধ করো"
            )
        ) {
            onStopListeningRequested()
            val msg = if (bangla) "ভয়েস শোনা বন্ধ করা হয়েছে।" else "Stopped listening."
            return CommandResult(true, "Stop Listening", msg)
        }

        // 5. Screen Scrolling, Auto-Scroll, Swiping, Navigation & Accessibility Actions
        when {
            matchesAny(
                norm,
                "auto scroll", "start auto scroll", "scroll automatically",
                "অটো স্ক্রল", "অটো স্ক্রল করো", "নিজে নিজে স্ক্রল", "নিজে নিজে স্ক্রল করো"
            ) -> return actionExecutor.execute(CommandActionType.AUTO_SCROLL_START, "", bangla)

            matchesAny(
                norm,
                "scroll up", "swipe up", "go up", "উপরে scroll করো", "উপরে scroll",
                "উপরে স্ক্রল করো", "উপরে স্ক্রল", "উপরে যাও", "উপরে ওঠো", "উপরে দাও"
            ) -> return actionExecutor.execute(CommandActionType.SCROLL_UP, "", bangla)

            matchesAny(
                norm,
                "scroll down", "scroll more", "scroll again", "scroll", "swipe down", "next reel", "next short",
                "স্ক্রল down", "নিচে scroll করো", "নিচে scroll",
                "নিচে স্ক্রল করো", "আবার স্ক্রল করো", "আরও স্ক্রল করো", "স্ক্রল করো", "স্ক্রল",
                "নিচে নামো", "নিচে যাও", "পরের পোস্ট", "পরের রিল", "পরের শর্ট"
            ) -> return actionExecutor.execute(CommandActionType.SCROLL_DOWN, "", bangla)

            matchesAny(norm, "swipe left", "বামে যাও", "বামে সোয়াইপ", "বামে দাও") ->
                return actionExecutor.execute(CommandActionType.SWIPE_LEFT, "", bangla)

            matchesAny(norm, "swipe right", "ডানে যাও", "ডানে সোয়াইপ", "ডানে দাও") ->
                return actionExecutor.execute(CommandActionType.SWIPE_RIGHT, "", bangla)

            matchesAny(norm, "go back", "back", "back যাও", "ব্যাক যাও", "পিছনে যাও", "ব্যাক করো", "পিছনে") ->
                return actionExecutor.execute(CommandActionType.NAVIGATE_BACK, "", bangla)

            matchesAny(norm, "go home", "home screen", "হোমে যাও", "হোম স্ক্রিন", "হোম স্ক্রিনে যাও") ->
                return actionExecutor.execute(CommandActionType.NAVIGATE_HOME, "", bangla)

            matchesAny(norm, "recent apps", "recents", "রিসেন্ট অ্যাপ", "রিসেন্ট", "রিসেন্ট দেখাও") ->
                return actionExecutor.execute(CommandActionType.NAVIGATE_RECENTS, "", bangla)

            matchesAny(norm, "open notifications", "show notifications", "নোটিফিকেশন দেখাও", "নোটিফিকেশন খোলো") ->
                return actionExecutor.execute(CommandActionType.OPEN_NOTIFICATIONS, "", bangla)

            matchesAny(norm, "take screenshot", "screenshot", "screenshot নাও", "স্ক্রিনশট নাও", "স্ক্রিনশট তোলো", "স্ক্রিনশট") ->
                return actionExecutor.execute(CommandActionType.TAKE_SCREENSHOT, "", bangla)

            matchesAny(norm, "lock screen", "স্ক্রিন লক করো", "ফোন লক করো") ->
                return actionExecutor.execute(CommandActionType.LOCK_SCREEN, "", bangla)
        }

        // Direct mixed social shortcuts ("লাইক দাও", "সাবস্ক্রাইব করো", "ফলো করো")
        when {
            matchesAny(norm, "লাইক দাও", "লাইক করো", "like দাও", "like করো", "give like") ->
                return actionExecutor.execute(CommandActionType.CLICK_ON_SCREEN_TEXT, "Like", bangla)

            matchesAny(norm, "সাবস্ক্রাইব করো", "subscribe করো", "সাবস্ক্রাইব দাও") ->
                return actionExecutor.execute(CommandActionType.CLICK_ON_SCREEN_TEXT, "Subscribe", bangla)

            matchesAny(norm, "ফলো করো", "follow করো") ->
                return actionExecutor.execute(CommandActionType.CLICK_ON_SCREEN_TEXT, "Follow", bangla)
        }

        // Tap visible screen text ("click Like", "tap Search", "Like ক্লিক করো", "সার্চ চাপো")
        val clickTarget = extractClickTarget(norm)
        if (clickTarget != null) {
            return actionExecutor.execute(CommandActionType.CLICK_ON_SCREEN_TEXT, clickTarget, bangla)
        }

        // 6. Media & Volume Controls
        when {
            matchesAny(norm, "volume up", "increase volume", "ভলিউম বাড়াও", "সাউন্ড বাড়াও", "আওয়াজ বাড়াও") ->
                return actionExecutor.execute(CommandActionType.VOLUME_UP, "", bangla)

            matchesAny(norm, "volume down", "decrease volume", "ভলিউম কমাও", "সাউন্ড কমাও", "আওয়াজ কমাও") ->
                return actionExecutor.execute(CommandActionType.VOLUME_DOWN, "", bangla)

            matchesAny(norm, "mute", "unmute", "volume mute", "মিউট করো", "সাউন্ড বন্ধ") ->
                return actionExecutor.execute(CommandActionType.VOLUME_MUTE, "", bangla)

            matchesAny(norm, "play video", "pause video", "play pause", "resume", "প্লে করো", "পজ করো", "ভিডিও থামাও", "ভিডিও চালাও") ->
                return actionExecutor.execute(CommandActionType.MEDIA_PLAY_PAUSE, "", bangla)

            matchesAny(norm, "next video", "next song", "পরের ভিডিও", "পরের গান") ->
                return actionExecutor.execute(CommandActionType.MEDIA_NEXT, "", bangla)
        }

        // 7. Flashlight ON / OFF
        if (matchesAny(
                norm,
                "turn on flashlight", "flashlight on", "torch on", "turn on torch",
                "টর্চ চালু করো", "টর্চ চালু", "টর্চ অন করো", "ফ্ল্যাশলাইট চালু করো", "আলো জ্বালাও"
            )
        ) {
            return actionExecutor.execute(CommandActionType.FLASHLIGHT_ON, "", bangla)
        }

        if (matchesAny(
                norm,
                "turn off flashlight", "flashlight off", "torch off", "turn off torch",
                "টর্চ বন্ধ করো", "টর্চ বন্ধ", "ফ্ল্যাশলাইট বন্ধ করো", "আলো নেভাও"
            )
        ) {
            return actionExecutor.execute(CommandActionType.FLASHLIGHT_OFF, "", bangla)
        }

        // 8. Battery & Charging Status
        if (matchesAny(
                norm,
                "battery", "battery percentage", "battery status", "charging status", "is it charging",
                "ব্যাটারি", "ব্যাটারি কত", "চার্জ কত", "চার্জিং অবস্থা"
            )
        ) {
            return actionExecutor.execute(CommandActionType.BATTERY_STATUS, "", bangla)
        }

        // 9. Device & Storage Information
        if (matchesAny(
                norm,
                "device info", "device information", "phone info", "storage", "available storage",
                "ডিভাইস তথ্য", "ফোনের তথ্য", "স্টোরেজ কত"
            )
        ) {
            return actionExecutor.execute(CommandActionType.DEVICE_INFO, "", bangla)
        }

        // 10. Android Settings Shortcuts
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

        // 11. App Launcher ("open <app>", "launch <app>", "<app> খোলো", "<app> চালু করো", "<app> এ যাও")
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

    private enum class ScrollDir { DOWN, UP }

    private fun extractCompoundAppAndScroll(norm: String): Triple<String, ScrollDir, Boolean>? {
        val hasScroll = norm.contains("scroll") || norm.contains("স্ক্রল")
        if (!hasScroll) return null
        val isAuto = norm.contains("auto") || norm.contains("অটো") || norm.contains("নিজে নিজে")
        val dir = if (norm.contains("scroll up") || norm.contains("উপরে")) ScrollDir.UP else ScrollDir.DOWN
        val cleaned = norm
            .replace("and auto scroll", "")
            .replace("and scroll down", "")
            .replace("and scroll up", "")
            .replace("and scroll", "")
            .replace("খুলে অটো স্ক্রল করো", "")
            .replace("খুলে নিচে স্ক্রল করো", "")
            .replace("খুলে উপরে স্ক্রল করো", "")
            .replace("খুলে স্ক্রল করো", "")
            .trim()
        val appTarget = extractAppTarget(cleaned) ?: cleaned.takeIf { it.isNotEmpty() && it != norm }
        return appTarget?.let { Triple(it, dir, isAuto) }
    }

    private fun extractClickTarget(norm: String): String? {
        val enPrefixes = listOf("click ", "tap ", "press ")
        for (prefix in enPrefixes) {
            if (norm.startsWith(prefix)) {
                return norm.removePrefix(prefix).trim().takeIf { it.isNotEmpty() }
            }
        }
        val bnSuffixes = listOf(" ক্লিক করো", " চাপো", " ট্যাপ করো", " দাও")
        for (suffix in bnSuffixes) {
            if (norm.endsWith(suffix)) {
                return norm.removeSuffix(suffix).trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private fun extractAppTarget(norm: String): String? {
        val enPrefixes = listOf("open ", "launch ", "start ", "go to ")
        for (prefix in enPrefixes) {
            if (norm.startsWith(prefix)) {
                return norm.removePrefix(prefix).trim().takeIf { it.isNotEmpty() }
            }
        }
        val bnSuffixes = listOf(" খোলো", " খোলা", " চালু করো", " ওপেন করো", " এ যাও", " যাও")
        for (suffix in bnSuffixes) {
            if (norm.endsWith(suffix)) {
                return norm.removeSuffix(suffix).trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }
}
