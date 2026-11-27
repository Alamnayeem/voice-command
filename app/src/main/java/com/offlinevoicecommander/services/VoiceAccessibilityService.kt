package com.offlinevoicecommander.services

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.offlinevoicecommander.utils.TextNormalizer
import com.offlinevoicecommander.voice.ServiceStateBus

class VoiceAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var autoScrollRemaining = 0
    private var autoScrollDirectionDown = true
    private var autoScrollRunning = false

    private val autoScrollRunnable = object : Runnable {
        override fun run() {
            if (!autoScrollRunning || autoScrollRemaining <= 0) {
                stopAutoScroll()
                return
            }
            if (autoScrollDirectionDown) {
                scrollDown()
            } else {
                scrollUp()
            }
            autoScrollRemaining--
            if (autoScrollRemaining > 0 && autoScrollRunning) {
                mainHandler.postDelayed(this, AUTO_SCROLL_INTERVAL_MS)
            } else {
                stopAutoScroll()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        stopAutoScroll()
    }

    override fun onDestroy() {
        stopAutoScroll()
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun startAutoScroll(down: Boolean = true): Boolean {
        stopAutoScroll()
        autoScrollDirectionDown = down
        autoScrollRemaining = MAX_AUTO_SCROLL_STEPS
        autoScrollRunning = true
        ServiceStateBus.update { it.copy(autoScrollActive = true) }
        mainHandler.post(autoScrollRunnable)
        return true
    }

    fun stopAutoScroll(): Boolean {
        val wasRunning = autoScrollRunning
        autoScrollRunning = false
        autoScrollRemaining = 0
        mainHandler.removeCallbacks(autoScrollRunnable)
        ServiceStateBus.update { it.copy(autoScrollActive = false) }
        return wasRunning
    }

    fun isAutoScrollRunning(): Boolean = autoScrollRunning

    fun scrollDown(): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels / 2f
        val startY = metrics.heightPixels * 0.74f
        val endY = metrics.heightPixels * 0.26f
        val gestureOk = performSwipe(x, startY, x, endY, 340L)
        if (!gestureOk) {
            return scrollFirstScrollableNode(forward = true)
        }
        return true
    }

    fun scrollUp(): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels / 2f
        val startY = metrics.heightPixels * 0.28f
        val endY = metrics.heightPixels * 0.76f
        val gestureOk = performSwipe(x, startY, x, endY, 340L)
        if (!gestureOk) {
            return scrollFirstScrollableNode(forward = false)
        }
        return true
    }

    fun swipeLeft(): Boolean {
        val metrics = resources.displayMetrics
        val y = metrics.heightPixels * 0.5f
        return performSwipe(metrics.widthPixels * 0.82f, y, metrics.widthPixels * 0.18f, y, 280L)
    }

    fun swipeRight(): Boolean {
        val metrics = resources.displayMetrics
        val y = metrics.heightPixels * 0.5f
        return performSwipe(metrics.widthPixels * 0.18f, y, metrics.widthPixels * 0.82f, y, 280L)
    }

    fun goBack(): Boolean {
        stopAutoScroll()
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun goHome(): Boolean {
        stopAutoScroll()
        return performGlobalAction(GLOBAL_ACTION_HOME)
    }

    fun openRecents(): Boolean {
        stopAutoScroll()
        return performGlobalAction(GLOBAL_ACTION_RECENTS)
    }

    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun takeScreenshotAction(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }
    }

    fun lockScreenAction(): Boolean {
        stopAutoScroll()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun clickByText(query: String): Boolean {
        val raw = query.trim()
        if (raw.isEmpty()) return false
        val root = rootInActiveWindow ?: return false

        val candidates = listOf(raw, TextNormalizer.mapBanglaUiLabel(raw)).distinct()
        for (candidate in candidates) {
            val matches = root.findAccessibilityNodeInfosByText(candidate) ?: continue
            for (node in matches) {
                var current: AccessibilityNodeInfo? = node
                while (current != null) {
                    if (current.isClickable && current.isEnabled) {
                        return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    }
                    current = current.parent
                }
            }
        }
        return false
    }

    private fun performSwipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun scrollFirstScrollableNode(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isScrollable) {
                val action = if (forward) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
                if (node.performAction(action)) return true
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.addLast(it) }
            }
        }
        return false
    }

    companion object {
        private const val AUTO_SCROLL_INTERVAL_MS = 1900L
        private const val MAX_AUTO_SCROLL_STEPS = 60

        @Volatile
        var instance: VoiceAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null
    }
}
