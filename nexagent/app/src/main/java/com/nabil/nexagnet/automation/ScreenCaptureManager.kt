package com.nabil.nexagnet.automation

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import androidx.core.app.NotificationCompat
import com.nabil.nexagnet.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream

data class CapturedScreenFrame(
    val width: Int,
    val height: Int,
    val jpegBase64: String,
    val meanLuminance: Float,
    val capturedAt: Long = System.currentTimeMillis()
)

object ScreenCaptureBridge {
    private val _hasConsentGrant = MutableStateFlow(false)
    val hasConsentGrant: StateFlow<Boolean> = _hasConsentGrant.asStateFlow()

    private val _lastCapturedFrame = MutableStateFlow<CapturedScreenFrame?>(null)
    val lastCapturedFrame: StateFlow<CapturedScreenFrame?> = _lastCapturedFrame.asStateFlow()

    internal var resultCode: Int? = null
    internal var resultData: Intent? = null
    internal var pendingConsentDeferred: CompletableDeferred<Boolean>? = null
    internal var pendingCaptureDeferred: CompletableDeferred<CapturedScreenFrame?>? = null

    fun setGrant(code: Int, data: Intent?) {
        resultCode = code
        resultData = data
        _hasConsentGrant.value = (code == Activity.RESULT_OK && data != null)
    }

    fun clearGrant() {
        resultCode = null
        resultData = null
        _hasConsentGrant.value = false
    }

    fun updateFrame(frame: CapturedScreenFrame) {
        _lastCapturedFrame.value = frame
    }
}

class ScreenCaptureConsentActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(mgr.createScreenCaptureIntent(), REQ_MEDIA_PROJECTION)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_MEDIA_PROJECTION) {
            if (resultCode == RESULT_OK && data != null) {
                ScreenCaptureBridge.setGrant(resultCode, data)
                ScreenCaptureBridge.pendingConsentDeferred?.complete(true)
            } else {
                ScreenCaptureBridge.clearGrant()
                ScreenCaptureBridge.pendingConsentDeferred?.complete(false)
            }
            ScreenCaptureBridge.pendingConsentDeferred = null
        }
        finish()
    }

    companion object {
        private const val REQ_MEDIA_PROJECTION = 4409
    }
}

/**
 * Single-frame MediaProjection foreground service.
 * Never performs hidden continuous recording — captures one frame on explicit user/agent request and stops immediately.
 */
class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val code = ScreenCaptureBridge.resultCode
        val data = ScreenCaptureBridge.resultData
        if (code != Activity.RESULT_OK || data == null) {
            ScreenCaptureBridge.pendingCaptureDeferred?.complete(null)
            stopSelf()
            return START_NOT_STICKY
        }

        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mgr.getMediaProjection(code, data)
        if (mediaProjection == null) {
            ScreenCaptureBridge.clearGrant()
            ScreenCaptureBridge.pendingCaptureDeferred?.complete(null)
            stopSelf()
            return START_NOT_STICKY
        }

        val metrics = resources.displayMetrics
        val width = (metrics.widthPixels / 2).coerceAtLeast(360)
        val height = (metrics.heightPixels / 2).coerceAtLeast(640)
        val density = metrics.densityDpi

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "NexAgentSingleFrame",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )

        Handler(Looper.getMainLooper()).postDelayed({
            captureSingleFrameAndStop(width, height)
        }, 250L)

        return START_NOT_STICKY
    }

    private fun captureSingleFrameAndStop(width: Int, height: Int) {
        var frame: CapturedScreenFrame? = null
        runCatching {
            val image = imageReader?.acquireLatestImage()
            if (image != null) {
                try {
                    val planes = image.planes
                    val buffer = planes[0].buffer
                    val pixelStride = planes[0].pixelStride
                    val rowStride = planes[0].rowStride
                    val rowPadding = rowStride - pixelStride * width
                    val rawBitmap = Bitmap.createBitmap(
                        width + rowPadding / pixelStride,
                        height,
                        Bitmap.Config.ARGB_8888
                    )
                    rawBitmap.copyPixelsFromBuffer(buffer)
                    val cropped = Bitmap.createBitmap(rawBitmap, 0, 0, width, height)
                    rawBitmap.recycle()

                    val baos = ByteArrayOutputStream()
                    cropped.compress(Bitmap.CompressFormat.JPEG, 75, baos)
                    val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                    val lum = estimateLuminance(cropped)
                    cropped.recycle()

                    frame = CapturedScreenFrame(
                        width = width,
                        height = height,
                        jpegBase64 = b64,
                        meanLuminance = lum
                    )
                } finally {
                    image.close()
                }
            }
        }
        frame?.let { ScreenCaptureBridge.updateFrame(it) }
        ScreenCaptureBridge.pendingCaptureDeferred?.complete(frame)
        ScreenCaptureBridge.pendingCaptureDeferred = null
        releaseResources()
        stopSelf()
    }

    private fun estimateLuminance(bitmap: Bitmap): Float {
        var total = 0.0
        var count = 0
        val stepX = (bitmap.width / 16).coerceAtLeast(1)
        val stepY = (bitmap.height / 16).coerceAtLeast(1)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val p = bitmap.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                total += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                count++
                x += stepX
            }
            y += stepY
        }
        return if (count > 0) (total / count).toFloat() else 0f
    }

    private fun releaseResources() {
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { mediaProjection?.stop() }
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
    }

    override fun onDestroy() {
        releaseResources()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "NexAgent Screen Vision",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("NexAgent Vision")
            .setContentText("Capturing single screen frame with your consent...")
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "nexagent_screen_capture"
        private const val NOTIFICATION_ID = 4102
    }
}

class ScreenCaptureManager(private val context: Context) {

    suspend fun requestConsentIfNeeded(): Boolean {
        if (ScreenCaptureBridge.hasConsentGrant.value) return true
        val deferred = CompletableDeferred<Boolean>()
        ScreenCaptureBridge.pendingConsentDeferred = deferred
        val intent = Intent(context, ScreenCaptureConsentActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return withTimeoutOrNull(30_000L) { deferred.await() } ?: false
    }

    suspend fun captureSingleFrame(): CapturedScreenFrame? {
        if (!ScreenCaptureBridge.hasConsentGrant.value) return null
        val deferred = CompletableDeferred<CapturedScreenFrame?>()
        ScreenCaptureBridge.pendingCaptureDeferred = deferred
        val intent = Intent(context, ScreenCaptureService::class.java)
        context.startForegroundService(intent)
        return withTimeoutOrNull(8_000L) { deferred.await() }
    }
}
