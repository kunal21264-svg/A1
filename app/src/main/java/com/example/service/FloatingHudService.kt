package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.MayaPreferences
import com.example.engine.AutonomousMissionState
import com.example.engine.DestructiveGatePrompt
import com.example.engine.HandCursorState
import com.example.engine.HighlightTone
import com.example.engine.LiveScreenMirrorBus
import com.example.engine.MissionStateBus
import com.example.engine.MissionStatus
import com.example.engine.OverlayHighlight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Android 14-16 Special-Use Foreground Service hosting:
 * 1. Click-Through 120Hz Holographic Targeting & Animated Human-Hand Cursor Overlay
 * 2. Draggable Translucent Arc-Reactor Mini HUD (MIC, LIVE Watch, SEE, ACT Mission Prompt, STOP, APP)
 * 3. Inline Destructive-Only Gate Confirmation Overlay & Quick Overlay Command Box
 */
class FloatingHudService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var preferences: MayaPreferences

    private var highlightCanvasView: StarkHologramOverlayView? = null
    private var miniHudContainer: LinearLayout? = null
    private var miniHudParams: WindowManager.LayoutParams? = null
    private var expandedStrip: LinearLayout? = null
    private var gateOverlayCard: LinearLayout? = null
    private var commandInputCard: LinearLayout? = null
    private var statusPillText: TextView? = null
    private var liveWatchChip: TextView? = null
    private var isExpanded = false
    private var isPinned = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        preferences = MayaPreferences(this)
        startAsForeground()

        if (Settings.canDrawOverlays(this)) {
            attachClickThroughOverlay()
            attachDraggableMiniHud()
            observeStateStreams()
            MissionStateBus.setFloatingHudRunning(true)
            MissionStateBus.log("HUD", "Floating Arc-Reactor HUD & Click-Through Target Layer ONLINE")
        } else {
            MissionStateBus.log("HUD", "Overlay permission missing; grant 'Display over other apps'", isError = true)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_HUD) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        MissionStateBus.setFloatingHudRunning(false)
        serviceScope.cancel()
        removeViewSafe(highlightCanvasView)
        removeViewSafe(miniHudContainer)
        removeViewSafe(gateOverlayCard)
        removeViewSafe(commandInputCard)
        super.onDestroy()
    }

    private fun startAsForeground() {
        val channelId = "maya_stark_hud_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                getString(R.string.hud_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.hud_notification_title))
            .setContentText(getString(R.string.hud_notification_text))
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                HUD_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(HUD_NOTIFICATION_ID, notification)
        }
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun attachClickThroughOverlay() {
        val view = StarkHologramOverlayView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        highlightCanvasView = view
        windowManager.addView(view, params)
    }

    private fun attachDraggableMiniHud() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(6), dp(9), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60D1422"))
                cornerRadius = dp(28).toFloat()
                setStroke(dp(1), Color.parseColor("#22D3EE"))
            }
        }

        val orbButton = TextView(this).apply {
            text = "◎"
            setTextColor(Color.parseColor("#22D3EE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            width = dp(40)
            height = dp(40)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#0A2A36"))
                setStroke(dp(2), Color.parseColor("#22D3EE"))
            }
        }

        val statusText = TextView(this).apply {
            text = "M.A.Y.A."
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(7), 0, dp(4), 0)
        }
        statusPillText = statusText

        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }

        val talkBtn = buildHudChip("MIC", "#22D3EE", "#0A2A36") {
            MissionStateBus.onHudVoiceToggleRequested?.invoke()
        }
        val liveBtn = buildHudChip("LIVE", "#34D399", "#0A2E22") {
            MissionStateBus.onHudLiveWatchToggleRequested?.invoke()
        }
        liveWatchChip = liveBtn

        val explainBtn = buildHudChip("SEE", "#22D3EE", "#0A2A36") {
            MissionStateBus.onHudExplainScreenRequested?.invoke()
        }
        val actBtn = buildHudChip("ACT", "#F59E0B", "#332308") {
            toggleQuickCommandBox()
        }
        val stopBtn = buildHudChip("STOP", "#F87171", "#3B1218") {
            MissionStateBus.triggerInstantAbort("Floating HUD Stop")
        }
        val openBtn = buildHudChip("APP", "#94A3B8", "#131C2E") {
            val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }

        strip.addView(talkBtn)
        strip.addView(liveBtn)
        strip.addView(explainBtn)
        strip.addView(actBtn)
        strip.addView(stopBtn)
        strip.addView(openBtn)
        expandedStrip = strip

        root.addView(orbButton)
        root.addView(statusText)
        root.addView(strip)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(110)
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        val dragListener = View.OnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (!isPinned && (abs(dx) > 6 || abs(dy) > 6)) {
                        moved = true
                        params.x = initialX + dx
                        params.y = initialY + dy
                        runCatching { windowManager.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        isExpanded = !isExpanded
                        strip.visibility = if (isExpanded) View.VISIBLE else View.GONE
                    }
                    true
                }
                else -> false
            }
        }
        orbButton.setOnTouchListener(dragListener)
        statusText.setOnTouchListener(dragListener)

        miniHudContainer = root
        miniHudParams = params
        windowManager.addView(root, params)
    }

    /**
     * Inline Floating Mission Prompt right over any app (WhatsApp, Telegram, YouTube, Chrome)
     * so you can command the Human Hand on the live screen without leaving your current app.
     */
    private fun toggleQuickCommandBox() {
        if (commandInputCard != null) {
            removeViewSafe(commandInputCard)
            commandInputCard = null
            return
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F50D1422"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(2), Color.parseColor("#F59E0B"))
            }
        }

        val header = TextView(this).apply {
            text = "LIVE SCREEN HAND COMMAND"
            setTextColor(Color.parseColor("#F59E0B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        val input = EditText(this).apply {
            hint = "e.g. Mute all chats / Tap search & type news"
            setTextColor(Color.parseColor("#F1F5F9"))
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val closeBtn = Button(this).apply {
            text = "CLOSE"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1F2D45"))
            setOnClickListener {
                removeViewSafe(commandInputCard)
                commandInputCard = null
            }
        }
        val goBtn = Button(this).apply {
            text = "EXECUTE"
            setTextColor(Color.parseColor("#060911"))
            setBackgroundColor(Color.parseColor("#22D3EE"))
            setOnClickListener {
                val goal = input.text?.toString()?.trim().orEmpty()
                removeViewSafe(commandInputCard)
                commandInputCard = null
                if (goal.isNotBlank()) {
                    MissionStateBus.onHudDirectMissionRequested?.invoke(goal)
                }
            }
        }
        btnRow.addView(closeBtn)
        btnRow.addView(goBtn)

        card.addView(header)
        card.addView(input)
        card.addView(btnRow)

        val params = WindowManager.LayoutParams(
            dp(316),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(185)
        }
        commandInputCard = card
        windowManager.addView(card, params)
    }

    private fun buildHudChip(label: String, strokeHex: String, fillHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.parseColor(strokeHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(fillHex))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(5)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun observeStateStreams() {
        serviceScope.launch {
            preferences.settingsFlow
                .map { it.hudPinned to it.hudOpacity.coerceIn(0.35f, 1.0f) }
                .distinctUntilChanged()
                .collectLatest { (pinned, opacity) ->
                    isPinned = pinned
                    miniHudParams?.let { params ->
                        if (params.alpha != opacity) {
                            params.alpha = opacity
                            miniHudContainer?.let { view ->
                                runCatching { windowManager.updateViewLayout(view, params) }
                            }
                        }
                    }
                    highlightCanvasView?.hudOpacity = opacity
                    highlightCanvasView?.invalidate()
                }
        }

        serviceScope.launch {
            LiveScreenMirrorBus.liveWatchModeActive.collectLatest { watching ->
                liveWatchChip?.text = if (watching) "LIVE●" else "LIVE"
                if (watching && MissionStateBus.missionState.value.status == MissionStatus.IDLE) {
                    statusPillText?.text = "WATCHING"
                } else if (!watching && MissionStateBus.missionState.value.status == MissionStatus.IDLE) {
                    statusPillText?.text = "M.A.Y.A."
                }
            }
        }

        serviceScope.launch {
            MissionStateBus.highlights.collectLatest { boxes ->
                highlightCanvasView?.highlights = boxes
                highlightCanvasView?.invalidate()
            }
        }

        serviceScope.launch {
            MissionStateBus.handCursor.collectLatest { cursor ->
                highlightCanvasView?.handCursor = cursor
                highlightCanvasView?.invalidate()
            }
        }

        serviceScope.launch {
            MissionStateBus.missionState.collectLatest { state ->
                highlightCanvasView?.missionState = state
                highlightCanvasView?.invalidate()
                statusPillText?.text = when (state.status) {
                    MissionStatus.IDLE -> if (LiveScreenMirrorBus.liveWatchModeActive.value) "WATCHING" else "M.A.Y.A."
                    MissionStatus.AWAITING_DESTRUCTIVE_GATE -> "GATE!"
                    MissionStatus.COMPLETED -> "DONE"
                    MissionStatus.ABORTED -> "HALTED"
                    MissionStatus.ERROR -> "FAULT"
                    else -> "STEP ${state.currentStep}/${state.maxSteps}"
                }
                updateDestructiveGateCard(state.destructiveGate)
            }
        }
    }

    private fun updateDestructiveGateCard(gate: DestructiveGatePrompt?) {
        removeViewSafe(gateOverlayCard)
        gateOverlayCard = null
        if (gate == null) return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F50D1422"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(2), Color.parseColor("#F87171"))
            }
        }

        val title = TextView(this).apply {
            text = "DESTRUCTIVE ACTION GATE"
            setTextColor(Color.parseColor("#F87171"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val body = TextView(this).apply {
            text = "${gate.actionDescription}\nTarget: ${gate.targetLabel}\n${gate.reason}"
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(6), 0, dp(12))
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val rejectBtn = Button(this).apply {
            text = "ABORT"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#991B1B"))
            setOnClickListener { MissionStateBus.submitGateDecision(false) }
        }
        val approveBtn = Button(this).apply {
            text = "CONFIRM"
            setTextColor(Color.parseColor("#060911"))
            setBackgroundColor(Color.parseColor("#F59E0B"))
            setOnClickListener { MissionStateBus.submitGateDecision(true) }
        }
        btnRow.addView(rejectBtn)
        btnRow.addView(approveBtn)

        card.addView(title)
        card.addView(body)
        card.addView(btnRow)

        val params = WindowManager.LayoutParams(
            dp(310),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }
        gateOverlayCard = card
        windowManager.addView(card, params)
    }

    private fun removeViewSafe(view: View?) {
        if (view != null) {
            runCatching { windowManager.removeView(view) }
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        private const val HUD_NOTIFICATION_ID = 4109
        const val ACTION_STOP_HUD = "com.example.action.STOP_FLOATING_HUD"

        fun start(context: Context) {
            val intent = Intent(context, FloatingHudService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingHudService::class.java).apply {
                action = ACTION_STOP_HUD
            }
            context.startService(intent)
        }
    }
}

private class StarkHologramOverlayView(context: Context) : View(context) {

    var highlights: List<OverlayHighlight> = emptyList()
    var handCursor: HandCursorState = HandCursorState()
    var missionState: AutonomousMissionState = AutonomousMissionState()
    var hudOpacity: Float = 0.88f

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 32f
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = Color.parseColor("#22D3EE")
        pathEffect = DashPathEffect(floatArrayOf(16f, 12f), 0f)
    }

    private val handOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.parseColor("#22D3EE")
    }

    private val handCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F59E0B")
    }

    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DD060911")
    }

    private val bannerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6060911")
    }

    private val bannerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#22D3EE")
    }

    private val colorCyan = Color.parseColor("#22D3EE")
    private val colorEmerald = Color.parseColor("#34D399")
    private val colorGold = Color.parseColor("#F59E0B")
    private val colorCrimson = Color.parseColor("#F87171")

    private val reusableRect = RectF()
    private val reusableBadgeRect = RectF()
    private val reusableBannerRect = RectF()
    private val reusableTrailPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val alphaScale = (hudOpacity * 255).toInt().coerceIn(90, 255)

        for (box in highlights) {
            val colorInt = when (box.tone) {
                HighlightTone.CYAN -> colorCyan
                HighlightTone.EMERALD -> colorEmerald
                HighlightTone.GOLD -> colorGold
                HighlightTone.CRIMSON -> colorCrimson
            }
            bracketPaint.color = colorInt
            bracketPaint.alpha = alphaScale
            fillPaint.color = colorInt
            fillPaint.alpha = (alphaScale * 0.14f).toInt()

            reusableRect.set(box.left, box.top, box.right, box.bottom)
            canvas.drawRoundRect(reusableRect, 12f, 12f, fillPaint)

            val corner = minOf(34f, reusableRect.width() * 0.28f, reusableRect.height() * 0.32f).coerceAtLeast(14f)
            canvas.drawLine(reusableRect.left, reusableRect.top + corner, reusableRect.left, reusableRect.top, bracketPaint)
            canvas.drawLine(reusableRect.left, reusableRect.top, reusableRect.left + corner, reusableRect.top, bracketPaint)
            canvas.drawLine(reusableRect.right - corner, reusableRect.top, reusableRect.right, reusableRect.top, bracketPaint)
            canvas.drawLine(reusableRect.right, reusableRect.top, reusableRect.right, reusableRect.top + corner, bracketPaint)
            canvas.drawLine(reusableRect.left, reusableRect.bottom - corner, reusableRect.left, reusableRect.bottom, bracketPaint)
            canvas.drawLine(reusableRect.left, reusableRect.bottom, reusableRect.left + corner, reusableRect.bottom, bracketPaint)
            canvas.drawLine(reusableRect.right - corner, reusableRect.bottom, reusableRect.right, reusableRect.bottom, bracketPaint)
            canvas.drawLine(reusableRect.right, reusableRect.bottom, reusableRect.right, reusableRect.bottom - corner, bracketPaint)

            if (box.label.isNotBlank()) {
                val textW = labelPaint.measureText(box.label)
                reusableBadgeRect.set(
                    reusableRect.left,
                    (reusableRect.top - 48f).coerceAtLeast(60f),
                    reusableRect.left + textW + 28f,
                    (reusableRect.top - 6f).coerceAtLeast(102f)
                )
                canvas.drawRoundRect(reusableBadgeRect, 10f, 10f, badgeBgPaint)
                labelPaint.color = colorInt
                canvas.drawText(box.label, reusableBadgeRect.left + 14f, reusableBadgeRect.bottom - 12f, labelPaint)
            }
        }

        if (handCursor.visible) {
            reusableTrailPath.reset()
            reusableTrailPath.moveTo(handCursor.startX, handCursor.startY)
            reusableTrailPath.quadTo(
                (handCursor.startX + handCursor.targetX) / 2f + 26f,
                (handCursor.startY + handCursor.targetY) / 2f - 26f,
                handCursor.targetX,
                handCursor.targetY
            )
            trailPaint.alpha = (alphaScale * 0.85f).toInt()
            canvas.drawPath(reusableTrailPath, trailPaint)

            handOuterPaint.alpha = alphaScale
            canvas.drawCircle(handCursor.targetX, handCursor.targetY, 44f, handOuterPaint)
            handOuterPaint.alpha = (alphaScale * 0.45f).toInt()
            canvas.drawCircle(handCursor.targetX, handCursor.targetY, 68f, handOuterPaint)
            canvas.drawCircle(handCursor.targetX, handCursor.targetY, 16f, handCorePaint)

            if (handCursor.actionLabel.isNotBlank()) {
                labelPaint.color = colorCyan
                canvas.drawText(
                    handCursor.actionLabel,
                    (handCursor.targetX + 54f).coerceAtMost(width - 260f),
                    (handCursor.targetY + 12f).coerceAtLeast(120f),
                    labelPaint
                )
            }
        }

        val active = missionState.status != MissionStatus.IDLE &&
            missionState.status != MissionStatus.COMPLETED &&
            missionState.status != MissionStatus.ABORTED &&
            missionState.status != MissionStatus.ERROR

        if (active) {
            bannerBgPaint.alpha = alphaScale
            bannerBorderPaint.alpha = alphaScale
            reusableBannerRect.set(44f, 108f, width - 44f, 186f)
            canvas.drawRoundRect(reusableBannerRect, 20f, 20f, bannerBgPaint)
            canvas.drawRoundRect(reusableBannerRect, 20f, 20f, bannerBorderPaint)
            labelPaint.color = colorGold
            val text = "STEP ${missionState.currentStep}/${missionState.maxSteps} · ${missionState.statusBanner.take(44)} · VOL-DOWN STOP"
            canvas.drawText(text, reusableBannerRect.left + 22f, reusableBannerRect.centerY() + 10f, labelPaint)
        }
    }
}
