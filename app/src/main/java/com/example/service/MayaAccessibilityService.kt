package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.engine.AccessibilityUiNode
import com.example.engine.HandCursorState
import com.example.engine.LiveScreenMirrorBus
import com.example.engine.MissionStateBus
import com.example.engine.MissionStatus
import com.example.engine.ScreenSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.random.Random

private const val TAG = "MayaAccessibilitySvc"

/**
 * Native Android Autonomous Human-Hand Engine.
 * - Multi-window UI tree extraction (ignores M.A.Y.A.'s own Floating HUD overlay!)
 * - Exact physical display metrics for pixel-accurate normalized (0..1000) taps & swipes
 * - Instant frame capture via LiveScreenMirrorBus (MediaProjection) with rate-limit-safe takeScreenshot() fallback
 * - Natural curved Bezier dispatchGesture() human-like taps, swipes & long-presses
 * - Global Volume-Down hardware kill-switch (<30ms abort)
 */
class MayaAccessibilityService : AccessibilityService() {

    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private var lastHandX: Float = 540f
    private var lastHandY: Float = 1400f
    private var lastTakeScreenshotMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        MissionStateBus.setAccessibilityConnected(true)
        Log.d(TAG, "M.A.Y.A. Accessibility Hand Engine connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (pkg != "com.android.systemui" && pkg != "android") {
                MissionStateBus.setForegroundPackage(pkg)
            }
        }
    }

    override fun onInterrupt() {
        MissionStateBus.log("ACCESSIBILITY", "Accessibility service interrupted by system")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN) {
            val status = MissionStateBus.missionState.value.status
            val activeMission = status != MissionStatus.IDLE &&
                status != MissionStatus.COMPLETED &&
                status != MissionStatus.ABORTED &&
                status != MissionStatus.ERROR
            if (activeMission || LiveScreenMirrorBus.liveWatchModeActive.value) {
                MissionStateBus.triggerInstantAbort("Hardware Volume-Down Key")
                return true
            }
        }
        return super.onKeyEvent(event)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        MissionStateBus.setAccessibilityConnected(false)
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    fun getRealScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        }
    }

    /**
     * Extracts the live UI hierarchy of the ACTUAL foreground target application
     * (explicitly skipping M.A.Y.A.'s own overlay windows so Floating HUD never blinds vision).
     */
    fun captureUiSnapshot(): ScreenSnapshot {
        val targetRoot = findTargetApplicationRoot()
        val pkg = targetRoot?.packageName?.toString() ?: MissionStateBus.foregroundPackage.value
        val collected = mutableListOf<AccessibilityUiNode>()

        if (targetRoot != null) {
            val (sw, sh) = getRealScreenSize()
            val screenRect = Rect(0, 0, sw, sh)
            traverseNodes(targetRoot, screenRect, collected, maxNodes = 95, depth = 0, maxDepth = 22)
        }

        val hash = collected.joinToString("|") {
            "${it.bestLabel}:${it.bounds.centerX()},${it.bounds.centerY()}:${it.isChecked}"
        }.hashCode()

        return ScreenSnapshot(
            packageName = pkg,
            nodes = collected,
            treeHash = hash
        )
    }

    private fun findTargetApplicationRoot(): AccessibilityNodeInfo? {
        // 1. Prefer the active TYPE_APPLICATION window belonging to an external app
        val allWindows = runCatching { windows }.getOrNull().orEmpty()
        val externalAppWindow = allWindows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
            .firstOrNull { w ->
                val p = w.root?.packageName?.toString()
                !p.isNullOrBlank() && p != packageName && p != "com.android.systemui"
            }
        if (externalAppWindow?.root != null) {
            return externalAppWindow.root
        }

        // 2. Otherwise inspect any active TYPE_APPLICATION window (e.g. if user is inside M.A.Y.A.)
        val anyAppWindow = allWindows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
            .firstOrNull { it.root != null }
        if (anyAppWindow?.root != null) {
            return anyAppWindow.root
        }

        return rootInActiveWindow
    }

    private fun traverseNodes(
        node: AccessibilityNodeInfo,
        screenRect: Rect,
        out: MutableList<AccessibilityUiNode>,
        maxNodes: Int,
        depth: Int,
        maxDepth: Int
    ) {
        if (out.size >= maxNodes || depth > maxDepth) return
        val rect = Rect()
        node.getBoundsInScreen(rect)

        val visibleOnScreen = rect.width() > 6 && rect.height() > 6 && Rect.intersects(screenRect, rect)
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val viewId = node.viewIdResourceName.orEmpty()
        val cls = node.className?.toString().orEmpty()

        val meaningful = visibleOnScreen && (
            node.isClickable ||
                node.isEditable ||
                node.isScrollable ||
                node.isCheckable ||
                text.isNotBlank() ||
                desc.isNotBlank()
            )

        if (meaningful) {
            out.add(
                AccessibilityUiNode(
                    index = out.size + 1,
                    text = text.take(80),
                    contentDesc = desc.take(80),
                    viewId = viewId,
                    className = cls,
                    bounds = rect,
                    isClickable = node.isClickable,
                    isEditable = node.isEditable,
                    isScrollable = node.isScrollable,
                    isChecked = node.isChecked
                )
            )
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= maxNodes) break
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            traverseNodes(child, screenRect, out, maxNodes, depth + 1, maxDepth)
        }
    }

    /**
     * Converts normalized 0..1000 AI visual coordinates to exact Moto G57 Power physical pixels
     * and dispatches a human-like curved tap.
     */
    suspend fun tapNormalized(
        xNorm: Float,
        yNorm: Float,
        label: String,
        tapDurationMs: Long = 90L
    ): Boolean {
        val (sw, sh) = getRealScreenSize()
        val px = (xNorm.coerceIn(5f, 995f) / 1000f) * sw
        val py = (yNorm.coerceIn(5f, 995f) / 1000f) * sh
        return tapHumanLike(px, py, label, tapDurationMs)
    }

    suspend fun swipeNormalized(
        x1Norm: Float,
        y1Norm: Float,
        x2Norm: Float,
        y2Norm: Float,
        label: String,
        durationMs: Long = 350L
    ): Boolean {
        val (sw, sh) = getRealScreenSize()
        return swipeHumanLike(
            startX = (x1Norm.coerceIn(10f, 990f) / 1000f) * sw,
            startY = (y1Norm.coerceIn(10f, 990f) / 1000f) * sh,
            endX = (x2Norm.coerceIn(10f, 990f) / 1000f) * sw,
            endY = (y2Norm.coerceIn(10f, 990f) / 1000f) * sh,
            label = label,
            durationMs = durationMs
        )
    }

    suspend fun tapHumanLike(
        x: Float,
        y: Float,
        label: String,
        tapDurationMs: Long = 90L
    ): Boolean {
        val (sw, sh) = getRealScreenSize()
        val safeX = x.coerceIn(10f, (sw - 10).toFloat())
        val safeY = y.coerceIn(10f, (sh - 10).toFloat())

        MissionStateBus.setHandCursor(
            HandCursorState(
                visible = true,
                startX = lastHandX,
                startY = lastHandY,
                targetX = safeX,
                targetY = safeY,
                actionLabel = label,
                isSwiping = false,
                pulseTimestampMs = System.currentTimeMillis()
            )
        )
        delay(85L)

        val jitterX = Random.nextFloat() * 3f - 1.5f
        val jitterY = Random.nextFloat() * 3f - 1.5f
        val path = Path().apply {
            moveTo(safeX, safeY)
            lineTo(safeX + jitterX, safeY + jitterY)
        }

        val stroke = GestureDescription.StrokeDescription(path, 0L, tapDurationMs.coerceIn(55L, 200L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val ok = dispatchGestureSuspending(gesture)

        lastHandX = safeX
        lastHandY = safeY
        return ok
    }

    suspend fun longPressHumanLike(x: Float, y: Float, label: String): Boolean {
        return tapHumanLike(x, y, label, tapDurationMs = 580L)
    }

    suspend fun swipeHumanLike(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        label: String,
        durationMs: Long = 340L
    ): Boolean {
        val (sw, sh) = getRealScreenSize()
        val sx = startX.coerceIn(12f, (sw - 12).toFloat())
        val sy = startY.coerceIn(12f, (sh - 12).toFloat())
        val ex = endX.coerceIn(12f, (sw - 12).toFloat())
        val ey = endY.coerceIn(12f, (sh - 12).toFloat())

        MissionStateBus.setHandCursor(
            HandCursorState(
                visible = true,
                startX = sx,
                startY = sy,
                targetX = ex,
                targetY = ey,
                actionLabel = label,
                isSwiping = true,
                pulseTimestampMs = System.currentTimeMillis()
            )
        )
        delay(80L)

        val ctrlX = (sx + ex) / 2f + if (abs(sy - ey) > abs(sx - ex)) 28f else 0f
        val ctrlY = (sy + ey) / 2f + if (abs(sx - ex) >= abs(sy - ey)) -24f else 0f

        val path = Path().apply {
            moveTo(sx, sy)
            quadTo(ctrlX, ctrlY, ex, ey)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(180L, 700L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val ok = dispatchGestureSuspending(gesture)

        lastHandX = ex
        lastHandY = ey
        return ok
    }

    suspend fun scrollScreen(forward: Boolean): Boolean {
        val (sw, sh) = getRealScreenSize()
        val cx = sw * 0.5f
        val startY = if (forward) sh * 0.74f else sh * 0.28f
        val endY = if (forward) sh * 0.26f else sh * 0.76f
        return swipeHumanLike(
            startX = cx,
            startY = startY,
            endX = cx,
            endY = endY,
            label = if (forward) "Scrolling Down" else "Scrolling Up",
            durationMs = 350L
        )
    }

    suspend fun typeTextSmart(text: String): Boolean = withContext(Dispatchers.Main) {
        val root = findTargetApplicationRoot() ?: return@withContext false
        val target = findFocusedOrEditableNode(root) ?: return@withContext false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return@withContext true
        }

        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val previousClip = cm.primaryClip
        return@withContext try {
            cm.setPrimaryClip(ClipData.newPlainText("maya_input", text))
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            delay(80L)
            val pasted = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            delay(120L)
            if (previousClip != null) {
                runCatching { cm.setPrimaryClip(previousClip) }
            }
            pasted
        } catch (e: Exception) {
            Log.e(TAG, "Clipboard paste fallback failed", e)
            false
        }
    }

    fun clickNodeSemanticByBounds(targetRect: Rect): Boolean {
        val root = findTargetApplicationRoot() ?: return false
        val matched = findNodeByBounds(root, targetRect) ?: return false
        var cur: AccessibilityNodeInfo? = matched
        while (cur != null) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            cur = cur.parent
        }
        return false
    }

    /**
     * Captures the live screen instantly:
     * 1. Priority #1: Zero-latency live MediaProjection buffer (LiveScreenMirrorBus)
     * 2. Priority #2: Android 11+ AccessibilityService.takeScreenshot() with 1150ms rate-limit guard
     */
    suspend fun captureScreenBitmap(): Bitmap? {
        // 1. Instant MediaProjection live stream frame
        LiveScreenMirrorBus.getFreshFrameCopy()?.let { return it }

        // 2. Fallback to Android 11+ Accessibility takeScreenshot with rate-limit respect
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null

        val elapsed = System.currentTimeMillis() - lastTakeScreenshotMs
        if (elapsed in 0..1150L) {
            delay(1160L - elapsed)
        }
        lastTakeScreenshotMs = System.currentTimeMillis()

        val deferred = CompletableDeferred<Bitmap?>()
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                screenshotExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hwBuffer = screenshot.hardwareBuffer
                        val colorSpace = screenshot.colorSpace
                        val bitmap = runCatching {
                            Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                                ?.copy(Bitmap.Config.ARGB_8888, false)
                        }.getOrNull()
                        hwBuffer.close()
                        deferred.complete(bitmap)
                    }

                    override fun onFailure(errorCode: Int) {
                        Log.w(TAG, "takeScreenshot failed with code $errorCode")
                        deferred.complete(null)
                    }
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "takeScreenshot threw exception", e)
            deferred.complete(null)
        }
        return withTimeoutOrNull(2500L) { deferred.await() }
    }

    private suspend fun dispatchGestureSuspending(gesture: GestureDescription): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    deferred.complete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    deferred.complete(false)
                }
            },
            null
        )
        if (!dispatched) return false
        return withTimeoutOrNull(2500L) { deferred.await() } ?: false
    }

    private fun findFocusedOrEditableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { return it }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (cur.isEditable) return cur
            for (i in 0 until cur.childCount) {
                cur.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findNodeByBounds(root: AccessibilityNodeInfo, target: Rect, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 22) return null
        val rect = Rect()
        root.getBoundsInScreen(rect)
        if (rect == target) return root
        val count = root.childCount
        for (i in 0 until count) {
            val child = runCatching { root.getChild(i) }.getOrNull() ?: continue
            findNodeByBounds(child, target, depth + 1)?.let { return it }
        }
        return null
    }

    companion object {
        @Volatile
        var instance: MayaAccessibilityService? = null
            private set
    }
}
