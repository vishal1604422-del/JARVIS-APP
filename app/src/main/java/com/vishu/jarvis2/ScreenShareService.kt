package com.vishu.jarvis2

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
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/** User-started, visible screen sharing. Frames stay in memory and are sent only with an explicit AI task. */
class ScreenShareService : Service() {
    companion object {
        const val ACTION_START = "com.vishu.jarvis2.SCREEN_START"
        const val ACTION_STOP = "com.vishu.jarvis2.SCREEN_STOP"
        const val EXTRA_RESULT = "resultCode"
        const val EXTRA_DATA = "projectionData"
        @Volatile var active = false
        @Volatile var latestJpeg: ByteArray? = null
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, ScreenShareService::class.java).setAction(ACTION_STOP)) }
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private val closed = AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopCapture(); stopSelf(); return START_NOT_STICKY }
        if (active) return START_NOT_STICKY
        val code = intent?.getIntExtra(EXTRA_RESULT, 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java) else intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (code == 0 || data == null) { stopSelf(); return START_NOT_STICKY }
        if (Build.VERSION.SDK_INT >= 29) startForeground(41, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(41, notification())
        try {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mgr.getMediaProjection(code, data)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION") (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val w = metrics.widthPixels.coerceAtMost(1440)
            val scale = w.toFloat() / metrics.widthPixels
            val h = (metrics.heightPixels * scale).toInt().coerceAtLeast(1)
            thread = HandlerThread("JarvisScreenCapture").also { it.start() }
            handler = Handler(thread!!.looper)
            reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
            reader!!.setOnImageAvailableListener({ r -> capture(r.acquireLatestImage()) }, handler)
            // Android 14+ requires the callback to be registered before creating the virtual display.
            projection!!.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopCapture(); stopSelf() }
            }, handler)
            display = projection!!.createVirtualDisplay("JARVIS-screen-share", w, h, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, handler)
            active = true
        } catch (e: Exception) { stopCapture(); stopSelf() }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("jarvis_screen_share", "JARVIS screen sharing", NotificationManager.IMPORTANCE_LOW))
        val open = android.app.PendingIntent.getActivity(this, 41, Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, "jarvis_screen_share")
            .setContentTitle("JARVIS screen sharing is ON")
            .setContentText("Your screen is being shared with JARVIS. Tap to manage.")
            .setSmallIcon(R.drawable.ic_launcher).setContentIntent(open).setOngoing(true).build()
    }

    private fun capture(image: Image?) {
        if (image == null) return
        image.use { img ->
            // Never capture known private or protected app screens.
            if (JarvisService.i?.isPrivateScreen() != false) { latestJpeg = null; return }
            try {
                val p = img.planes[0]; val pixel = p.pixelStride; val row = p.rowStride
                val paddedWidth = row / pixel
                val raw = Bitmap.createBitmap(paddedWidth, img.height, Bitmap.Config.ARGB_8888)
                raw.copyPixelsFromBuffer(p.buffer)
                val cropped = Bitmap.createBitmap(raw, 0, 0, img.width, img.height)
                val out = ByteArrayOutputStream()
                cropped.compress(Bitmap.CompressFormat.JPEG, 62, out)
                latestJpeg = out.toByteArray()
                if (cropped !== raw) cropped.recycle()
                raw.recycle()
            } catch (_: Exception) { latestJpeg = null }
        }
    }

    private fun stopCapture() {
        if (!closed.compareAndSet(false, true)) return
        active = false; latestJpeg = null
        try { display?.release() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        display = null; reader = null; projection = null
        thread?.quitSafely(); thread = null; handler = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() { stopCapture(); closed.set(false); super.onDestroy() }
}
