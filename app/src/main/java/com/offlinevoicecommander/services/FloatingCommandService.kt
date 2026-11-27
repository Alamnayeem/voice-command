package com.offlinevoicecommander.services

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import com.offlinevoicecommander.OfflineVoiceCommanderApp
import com.offlinevoicecommander.R
import com.offlinevoicecommander.permissions.PermissionHelper
import com.offlinevoicecommander.ui.MainActivity
import com.offlinevoicecommander.utils.Constants
import kotlin.math.abs

class FloatingCommandService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var app: OfflineVoiceCommanderApp
    private var floatingView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        app = application as OfflineVoiceCommanderApp
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        if (!PermissionHelper.hasOverlayPermission(this)) {
            app.preferences.isFloatingButtonEnabled = false
            stopSelf()
            return
        }

        attachOverlayView()
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun attachOverlayView() {
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_floating_command, null)
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = app.preferences.floatingX
            y = app.preferences.floatingY
        }

        val micOrb = view.findViewById<ImageView>(R.id.floatingMicOrb)
        val menuPanel = view.findViewById<LinearLayout>(R.id.floatingMenuPanel)
        val btnPtt = view.findViewById<Button>(R.id.btnFloatPtt)
        val btnOpenApp = view.findViewById<Button>(R.id.btnFloatOpenApp)
        val btnHide = view.findViewById<Button>(R.id.btnFloatHide)

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        micOrb.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        isDragging = true
                        params.x = startX + dx
                        params.y = startY + dy
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        app.preferences.floatingX = params.x
                        app.preferences.floatingY = params.y
                    } else {
                        menuPanel.visibility = if (menuPanel.visibility == View.VISIBLE) {
                            View.GONE
                        } else {
                            View.VISIBLE
                        }
                    }
                    true
                }

                else -> false
            }
        }

        btnPtt.setOnClickListener {
            menuPanel.visibility = View.GONE
            VoiceCommanderService.sendAction(this, Constants.ACTION_START_PTT)
        }

        btnOpenApp.setOnClickListener {
            menuPanel.visibility = View.GONE
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(openIntent)
        }

        btnHide.setOnClickListener {
            app.preferences.isFloatingButtonEnabled = false
            stopSelf()
        }

        floatingView = view
        layoutParams = params
        windowManager.addView(view, params)
    }

    override fun onDestroy() {
        floatingView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        floatingView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
