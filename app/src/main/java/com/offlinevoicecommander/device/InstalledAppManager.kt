package com.offlinevoicecommander.device

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.offlinevoicecommander.utils.TextNormalizer

class InstalledAppManager(private val context: Context) {

    private val packageManager: PackageManager = context.packageManager

    fun getLaunchableApps(includeIcons: Boolean = true): List<InstalledAppInfo> {
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = packageManager.queryIntentActivities(mainIntent, 0)
        val seenPackages = HashSet<String>()
        val apps = mutableListOf<InstalledAppInfo>()

        for (info in resolveInfos) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || !seenPackages.add(pkg)) continue
            val label = info.loadLabel(packageManager)?.toString()?.trim().orEmpty()
            if (label.isEmpty()) continue
            val icon = if (includeIcons) {
                runCatching { info.loadIcon(packageManager) }.getOrNull()
            } else {
                null
            }
            apps.add(InstalledAppInfo(appName = label, packageName = pkg, icon = icon))
        }
        return apps.sortedBy { it.appName.lowercase() }
    }

    fun searchApps(query: String): List<InstalledAppInfo> {
        val all = getLaunchableApps(includeIcons = true)
        val norm = TextNormalizer.normalize(query)
        if (norm.isEmpty()) return all
        val expanded = TextNormalizer.expandBanglaAppAlias(norm)
        return all.filter { app ->
            val appLower = app.appName.lowercase()
            val pkgLower = app.packageName.lowercase()
            expanded.any { candidate ->
                appLower.contains(candidate) || pkgLower.contains(candidate)
            }
        }
    }

    fun findBestMatch(query: String): InstalledAppInfo? {
        val all = getLaunchableApps(includeIcons = false)
        val candidates = TextNormalizer.expandBanglaAppAlias(query)
        var bestApp: InstalledAppInfo? = null
        var bestScore = 0.0

        for (app in all) {
            for (term in candidates) {
                if (term.isBlank()) continue
                val appLower = TextNormalizer.normalize(app.appName)
                val score = when {
                    appLower == term -> 1.0
                    appLower.contains(term) -> 0.92
                    else -> TextNormalizer.similarityScore(term, appLower)
                }
                if (score > bestScore) {
                    bestScore = score
                    bestApp = app
                }
            }
        }
        return if (bestScore >= 0.65) bestApp else null
    }

    fun launchApp(packageName: String): Boolean {
        return try {
            val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
