package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.engine.LiveScreenMirrorBus
import com.example.engine.MissionStateBus
import com.example.engine.MissionStatus

private const val TAG = "LiveScreenCaptureSvc"

/**
 * Zero-Lag Android 14-16 MediaProjection Foreground Service.
 * - Captures crisp 3x-downscaled frames (~360x800 on Moto G57 Power 1080x2400) for ultra-fast AI vision & minimal RAM/GPU load
 * - Dynamically adapts frame rate: ~650ms during active missions/watch, ~1250ms while idle
 * - Zero main-thread work: decodes strictly on dedicated background HandlerThread
 */
class LiveScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var lastFramePublishMs = 0L
    private var reusablePaddedBitmap: Bitmap? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        captureThread = HandlerThread("MayaLiveVisionThread").apply { start() }
        captureHandler = Handler(captureThread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_CAPTURE) {
            stopProjectionAndSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            MissionStateBus.log("VISION", "Live screen capture cancelled or missing permission token", isError = true)
            stopSelf()
            return START_NOT_STICKY
        }

        startAsMediaProjectionForeground()
        startMediaProjection(resultCode, resultData)
        return START_NOT_STICKY
    }

    private fun startAsMediaProjectionForeground() {
        val channelId = "maya_live_vision_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "M.A.Y.A. Live Screen Vision",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val openApp = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("M.A.Y.A. Live Screen Vision Active")
            .setContentText("Seeing your screen live for real-time explanation and autonomous hand control.")
            .setOngoing(true)
            .setContentIntent(openApp)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                CAPTURE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(CAPTURE_NOTIFICATION_ID, notification)
        }
    }

    private fun startMediaProjection(resultCode: Int, data: Intent) {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mpm.getMediaProjection(resultCode, data)
            if (projection == null) {
                MissionStateBus.log("VISION", "MediaProjection token rejected by OS", isError = true)
                stopProjectionAndSelf()
                return
            }

            // MANDATORY on Android 14+ (API 34+): register callback BEFORE createVirtualDisplay
            projection.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        Log.d(TAG, "MediaProjection stopped by system/user")
                        stopProjectionAndSelf()
                    }
                },
                captureHandler
            )

            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val dm = resources.displayMetrics
            val realW: Int
            val realH: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.currentWindowMetrics.bounds
                realW = bounds.width()
                realH = bounds.height()
            } else {
                realW = dm.widthPixels
                realH = dm.heightPixels
            }

            // Crisp 3x downscale (1080x2400 -> 360x800): 2.25x faster GPU/RAM & ideal for Gemini Vision!
            val captureW = (realW / 3).coerceIn(320, 480)
            val captureH = (realH * captureW / realW.coerceAtLeast(1)).coerceIn(560, 960)
            val captureDpi = (dm.densityDpi / 3).coerceAtLeast(120)

            val reader = ImageReader.newInstance(captureW, captureH, PixelFormat.RGBA_8888, 2)
            reader.setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    val now = System.currentTimeMillis()
                    val activeMission = MissionStateBus.missionState.value.status.let { st ->
                        st != MissionStatus.IDLE && st != MissionStatus.COMPLETED &&
                            st != MissionStatus.ABORTED && st != MissionStatus.ERROR
                    }
                    val minIntervalMs = if (activeMission || LiveScreenMirrorBus.liveWatchModeActive.value) {
                        600L
                    } else {
                        1250L
                    }
                    if (now - lastFramePublishMs < minIntervalMs) return@setOnImageAvailableListener
                    lastFramePublishMs = now

                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * captureW
                    val paddedWidth = captureW + rowPadding / pixelStride

                    var scratch = reusablePaddedBitmap
                    if (scratch == null || scratch.isRecycled || scratch.width != paddedWidth || scratch.height != captureH) {
                        scratch?.takeIf { !it.isRecycled }?.recycle()
                        scratch = Bitmap.createBitmap(paddedWidth, captureH, Bitmap.Config.ARGB_8888)
                        reusablePaddedBitmap = scratch
                    }
                    scratch.copyPixelsFromBuffer(buffer)
                    val finalBmp = Bitmap.createBitmap(scratch, 0, 0, captureW, captureH)
                    LiveScreenMirrorBus.publishFrame(finalBmp)
                } catch (e: Exception) {
                    Log.w(TAG, "Frame decode error: ${e.message}")
                } finally {
                    image.close()
                }
            }, captureHandler)

            val display = projection.createVirtualDisplay(
                "MayaLiveVisionDisplay",
                captureW,
                captureH,
                captureDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                captureHandler
            )

            mediaProjection = projection
            imageReader = reader
            virtualDisplay = display
            LiveScreenMirrorBus.setMirroringActive(true, "${captureW}×${captureH} Fast")
            MissionStateBus.log("VISION", "Live MediaProjection Screen Vision ONLINE (${captureW}×${captureH})")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start MediaProjection", e)
            MissionStateBus.log("VISION", "Live screen capture error: ${e.localizedMessage}", isError = true)
            stopProjectionAndSelf()
        }
    }

    private fun stopProjectionAndSelf() {
        LiveScreenMirrorBus.setMirroringActive(false)
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        reusablePaddedBitmap?.takeIf { !it.isRecycled }?.recycle()
        reusablePaddedBitmap = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        LiveScreenMirrorBus.setMirroringActive(false)
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { mediaProjection?.stop() }
        reusablePaddedBitmap?.takeIf { !it.isRecycled }?.recycle()
        reusablePaddedBitmap = null
        captureThread?.quitSafely()
        super.onDestroy()
    }

    companion object {
        private const val CAPTURE_NOTIFICATION_ID = 4112
        const val ACTION_STOP_CAPTURE = "com.example.action.STOP_LIVE_CAPTURE"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, LiveScreenCaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LiveScreenCaptureService::class.java).apply {
                action = ACTION_STOP_CAPTURE
            }
            context.startService(intent)
        }
    }
}
