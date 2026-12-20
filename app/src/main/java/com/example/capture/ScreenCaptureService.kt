package com.example.capture

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.model.CaptureFrame
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * Real foreground MediaProjection service capturing downscaled JPEG frames for the local VLM.
 */
class ScreenCaptureService : Service() {

    companion object {
        const val ACTION_START = "com.example.capture.START"
        const val ACTION_STOP = "com.example.capture.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA_INTENT = "data_intent"
        private const val CHANNEL_ID = "s3_agent_capture_channel"
        private const val NOTIFICATION_ID = 4103
        private const val MIN_CAPTURE_INTERVAL_MS = 450L

        fun start(context: Context, resultCode: Int, dataIntent: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_DATA_INTENT, dataIntent)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun encodeFrame(bitmap: Bitmap, targetWidth: Int, jpegQuality: Int, sourceLabel: String): CaptureFrame {
            val ratio = targetWidth.toFloat() / bitmap.width.coerceAtLeast(1)
            val scaledH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
            val scaled = if (bitmap.width > targetWidth) {
                Bitmap.createScaledBitmap(bitmap, targetWidth, scaledH, true)
            } else {
                bitmap
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(30, 95), out)
            val signature = buildLumaSignature(scaled)
            if (scaled !== bitmap) scaled.recycle()
            return CaptureFrame(
                jpegBytes = out.toByteArray(),
                width = if (bitmap.width > targetWidth) targetWidth else bitmap.width,
                height = if (bitmap.width > targetWidth) scaledH else bitmap.height,
                timestampMs = System.currentTimeMillis(),
                signature = signature,
                sourceLabel = sourceLabel,
            )
        }

        private fun buildLumaSignature(bitmap: Bitmap): ByteArray {
            val grid = 16
            val tiny = Bitmap.createScaledBitmap(bitmap, grid, grid, false)
            val sig = ByteArray(grid * grid)
            var idx = 0
            for (y in 0 until grid) {
                for (x in 0 until grid) {
                    val px = tiny.getPixel(x, y)
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    val luma = ((r * 299 + g * 587 + b * 114) / 1000).coerceIn(0, 255)
                    sig[idx++] = luma.toByte()
                }
            }
            tiny.recycle()
            return sig
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null
    private var lastEncodeTimeMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startForegroundWithType()
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val dataIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_DATA_INTENT)
                }
                if (resultCode == Activity.RESULT_OK && dataIntent != null) {
                    beginProjection(resultCode, dataIntent)
                } else {
                    ScreenCaptureHolder.setError("屏幕捕获授权未通过")
                    stopSelf()
                }
            }
            ACTION_STOP -> {
                stopProjection()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithType() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("WrongConstant")
    private fun beginProjection(resultCode: Int, dataIntent: Intent) {
        stopProjection()
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mgr.getMediaProjection(resultCode, dataIntent)
        if (projection == null) {
            ScreenCaptureHolder.setError("无法获取 MediaProjection 实例")
            stopSelf()
            return
        }

        handlerThread = HandlerThread("S3CaptureThread").apply { start() }
        handler = Handler(handlerThread!!.looper)

        val metrics = DisplayMetrics()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val screenW = metrics.widthPixels.coerceAtLeast(360)
        val screenH = metrics.heightPixels.coerceAtLeast(640)
        val density = metrics.densityDpi.coerceAtLeast(160)

        val captureW = ScreenCaptureHolder.targetWidth.coerceIn(360, 1080)
        val captureH = ((screenH.toFloat() / screenW.toFloat()) * captureW).toInt().coerceAtLeast(480)

        val reader = ImageReader.newInstance(captureW, captureH, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r ->
            val now = System.currentTimeMillis()
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                if (now - lastEncodeTimeMs >= MIN_CAPTURE_INTERVAL_MS) {
                    lastEncodeTimeMs = now
                    val plane = image.planes[0]
                    val buffer: ByteBuffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * image.width
                    val paddedBitmap = Bitmap.createBitmap(
                        image.width + rowPadding / pixelStride,
                        image.height,
                        Bitmap.Config.ARGB_8888,
                    )
                    paddedBitmap.copyPixelsFromBuffer(buffer)
                    val cropped = Bitmap.createBitmap(paddedBitmap, 0, 0, image.width, image.height)
                    if (cropped !== paddedBitmap) paddedBitmap.recycle()
                    val frame = encodeFrame(
                        bitmap = cropped,
                        targetWidth = ScreenCaptureHolder.targetWidth,
                        jpegQuality = ScreenCaptureHolder.jpegQuality,
                        sourceLabel = "MediaProjection",
                    )
                    cropped.recycle()
                    ScreenCaptureHolder.publishFrame(frame)
                }
            } catch (t: Throwable) {
                ScreenCaptureHolder.setError("帧编码失败: ${t.message}")
            } finally {
                image.close()
            }
        }, handler)

        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    stopProjection()
                    stopSelf()
                }
            },
            handler,
        )

        val display = projection.createVirtualDisplay(
            "S3AgentVirtualDisplay",
            captureW,
            captureH,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler,
        )

        mediaProjection = projection
        imageReader = reader
        virtualDisplay = display
        ScreenCaptureHolder.setCapturing(true)
    }

    private fun stopProjection() {
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { mediaProjection?.stop() }
        runCatching { handlerThread?.quitSafely() }
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
        handlerThread = null
        handler = null
        ScreenCaptureHolder.setCapturing(false)
    }

    override fun onDestroy() {
        stopProjection()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_capture),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_capture_desc)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_capture_title))
            .setContentText(getString(R.string.notification_capture_text))
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .build()
    }
}
