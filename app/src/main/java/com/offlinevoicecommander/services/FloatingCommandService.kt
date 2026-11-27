package com.offlinevoicecommander.services

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.offlinevoicecommander.OfflineVoiceCommanderApp
import com.offlinevoicecommander.R
import com.offlinevoicecommander.permissions.PermissionHelper
import com.offlinevoicecommander.ui.MainActivity
import com.offlinevoicecommander.utils.Constants
import com.offlinevoicecommander.voice.PipelineState
import com.offlinevoicecommander.voice.ServiceStateBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingCommandService : Service() {

    private val overlayScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var windowManager: WindowManager
    private lateinit var app: OfflineVoiceCommanderApp
    private var floatingView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var hidePillRunnable: Runnable? = null
    private var lastShownSpoken = ""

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
        val livePill = view.findViewById<LinearLayout>(R.id.floatingLivePill)
        val tvLiveText = view.findViewById<TextView>(R.id.tvFloatingLiveText)
        val tvActionText = view.findViewById<TextView>(R.id.tvFloatingActionText)
        val menuPanel = view.findViewById<LinearLayout>(R.id.floatingMenuPanel)
        val btnPtt = view.findViewById<Button>(R.id.btnFloatPtt)
        val btnOpenApp = view.findViewById<Button>(R.id.btnFloatOpenApp)
        val btnHide = view.findViewById<Button>(R.id.btnFloatHide)

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        var startX = 0
        var startY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false
        var longPressTriggered = false

        val longPressCallback = Runnable {
            if (!isDragging) {
                longPressTriggered = true
                menuPanel.visibility = if (menuPanel.visibility == View.VISIBLE) {
                    View.GONE
                } else {
                    View.VISIBLE
                }
            }
        }

        micOrb.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    longPressTriggered = false
                    mainHandler.postDelayed(longPressCallback, longPressTimeout)
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        isDragging = true
                        mainHandler.removeCallbacks(longPressCallback)
                        params.x = startX + dx
                        params.y = startY + dy
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(longPressCallback)
                    if (isDragging) {
                        app.preferences.floatingX = params.x
                        app.preferences.floatingY = params.y
                    } else if (!longPressTriggered) {
                        // One-tap toggles listening immediately!
                        menuPanel.visibility = View.GONE
                        val state = ServiceStateBus.state.value.pipelineState
                        if (state == PipelineState.PTT_LISTENING ||
                            state == PipelineState.WAKE_COMMAND_LISTENING
                        ) {
                            VoiceCommanderService.sendAction(this, Constants.ACTION_STOP_PTT)
                        } else {
                            VoiceCommanderService.sendAction(this, Constants.ACTION_START_PTT)
                        }
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressCallback)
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

        overlayScope.launch {
            ServiceStateBus.state.collectLatest { snapshot ->
                val isListening = snapshot.pipelineState == PipelineState.PTT_LISTENING ||
                    snapshot.pipelineState == PipelineState.WAKE_COMMAND_LISTENING

                val orbTint = when (snapshot.pipelineState) {
                    PipelineState.PTT_LISTENING,
                    PipelineState.WAKE_COMMAND_LISTENING -> R.color.mic_listening
                    PipelineState.WAKE_WORD_ACTIVE -> R.color.mic_wake
                    PipelineState.PAUSED -> R.color.mic_paused
                    PipelineState.IDLE -> R.color.mic_idle
                }
                micOrb.backgroundTintList = ContextCompat.getColorStateList(this@FloatingCommandService, orbTint)

                if (isListening) {
                    cancelDelayedPillHide()
                    livePill.visibility = View.VISIBLE
                    tvLiveText.text = when {
                        snapshot.partialTranscript.isNotBlank() -> "\"${snapshot.partialTranscript}\""
                        snapshot.continuousFollowUp -> "Speak next command..."
                        else -> "Listening..."
                    }
                    tvActionText.text = if (snapshot.lastResponse.isNotBlank() && snapshot.continuousFollowUp) {
                        snapshot.lastResponse
                    } else {
                        snapshot.language.displayName
                    }
                } else if (snapshot.lastSpokenText.isNotBlank() && snapshot.lastSpokenText != lastShownSpoken) {
                    lastShownSpoken = snapshot.lastSpokenText
                    livePill.visibility = View.VISIBLE
                    tvLiveText.text = "\"${snapshot.lastSpokenText}\""
                    tvActionText.text = snapshot.lastResponse
                    schedulePillHide(livePill)
                } else if (snapshot.autoScrollActive) {
                    cancelDelayedPillHide()
                    livePill.visibility = View.VISIBLE
                    tvLiveText.text = "Auto Scrolling..."
                    tvActionText.text = "Tap mic or say থেমে যাও"
                }
            }
        }
    }

    private fun schedulePillHide(livePill: View) {
        cancelDelayedPillHide()
        val r = Runnable {
            if (!ServiceStateBus.state.value.autoScrollActive) {
                livePill.visibility = View.GONE
            }
        }
        hidePillRunnable = r
        mainHandler.postDelayed(r, 3400L)
    }

    private fun cancelDelayedPillHide() {
        hidePillRunnable?.let { mainHandler.removeCallbacks(it) }
        hidePillRunnable = null
    }

    override fun onDestroy() {
        cancelDelayedPillHide()
        mainHandler.removeCallbacksAndMessages(null)
        overlayScope.cancel()
        floatingView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        floatingView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
