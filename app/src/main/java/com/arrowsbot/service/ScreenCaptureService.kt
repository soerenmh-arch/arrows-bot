package com.arrowsbot.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class ScreenCaptureService : Service() {

    companion object {
        const val CHANNEL_ID = "arrows_bot_capture"
        const val NOTIF_ID = 1
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"

        fun reportError(context: Context, message: String) {
            context.getSharedPreferences("arrows_bot_debug", Context.MODE_PRIVATE)
                .edit().putString("last_error", message).apply()
        }

        fun reportStatus(context: Context, message: String) {
            context.getSharedPreferences("arrows_bot_debug", Context.MODE_PRIVATE)
                .edit().putString("last_status", message).apply()
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: android.hardware.display.VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private lateinit var handlerThread: HandlerThread
    private lateinit var handler: Handler
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            reportStatus(applicationContext, "Bildschirmaufnahme wurde beendet (onStop callback)")
        }
    }

    override fun onCreate() {
        super.onCreate()
        handlerThread = HandlerThread("ScreenCaptureThread").apply { start() }
        handler = Handler(handlerThread.looper)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // WICHTIG laut Android-Doku: startForeground() zuerst, ohne jede
        // Verzögerung, als allererste Aktion — danach erst getMediaProjection().
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIF_ID, buildNotification(),
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIF_ID, buildNotification())
            }
        } catch (e: Throwable) {
            reportError(this, "startForeground: ${e.javaClass.simpleName}: ${e.message}")
            return START_NOT_STICKY
        }

        try {
            val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: return START_NOT_STICKY
            val resultData: Intent? = intent.getParcelableExtra(EXTRA_RESULT_DATA)
            if (resultData == null) {
                reportError(this, "resultData war null beim Service-Start")
                return START_NOT_STICKY
            }

            val projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = projectionManager.getMediaProjection(resultCode, resultData)
            mediaProjection?.registerCallback(projectionCallback, handler)

            startCapture()

            reportStatus(this, "Screen Capture Service laeuft, Engine wird gestartet")

            val engine = com.arrowsbot.BotEngine(applicationContext)
            com.arrowsbot.BotEngine.instance = engine
            engine.start(serviceScope)

        } catch (e: Throwable) {
            reportError(this, "ScreenCaptureService onStartCommand: ${e.javaClass.simpleName}: ${e.message}")
        }
        return START_STICKY
    }

    private fun startCapture() {
        try {
            val metrics = DisplayMetrics()
            val wm = getSystemService(WINDOW_SERVICE) as android.view.WindowManager
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)

            val width = metrics.widthPixels
            val height = metrics.heightPixels
            val density = metrics.densityDpi

            imageReader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 2)
            virtualDisplay = mediaProjection?.createVirtualDisplay(
                "ArrowsBotCapture", width, height, density,
                android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface, null, handler
            )

            imageReader?.setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val bitmap = imageToBitmap(image)
                    ScreenFrameBus.publish(bitmap)
                } finally {
                    image.close()
                }
            }, handler)
        } catch (e: Throwable) {
            reportError(this, "startCapture: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width

        val bitmap = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888
        )
        bitmap.copyPixelsFromBuffer(buffer)
        return Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height)
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Arrows Bot aktiv")
            .setContentText("Bildschirm wird analysiert…")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Arrows Bot Capture", NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        com.arrowsbot.BotEngine.instance?.stop()
        serviceScope.cancel()
        virtualDisplay?.release()
        mediaProjection?.unregisterCallback(projectionCallback)
        mediaProjection?.stop()
        imageReader?.close()
        handlerThread.quitSafely()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
