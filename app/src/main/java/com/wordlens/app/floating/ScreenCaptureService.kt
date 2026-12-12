package com.wordlens.app.floating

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
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import java.io.File
import java.io.FileOutputStream

/** 抓一帧屏幕，存成 PNG，然后交给主 App 走正常的识别流程 */
class ScreenCaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "code"
        const val EXTRA_RESULT_DATA = "data"
        private const val CHANNEL_ID = "screen_capture"
        private const val NOTIF_ID = 0x5C0
    }

    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var done = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        if (code == 0 || data == null) {
            stopSelf(); return START_NOT_STICKY
        }

        // Android 14 起必须带 mediaProjection 类型进入前台，否则拿不到投影
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }

        val mpm = getSystemService(MediaProjectionManager::class.java)
        projection = runCatching { mpm.getMediaProjection(code, data) }.getOrNull()
        if (projection == null) {
            finishWith(null); return START_NOT_STICKY
        }

        // Android 14 起注册回调是必须的，否则停止时会抛异常
        runCatching {
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { /* 用户从通知栏停了，忽略 */ }
            }, Handler(mainLooper))
        }

        // 等系统授权框退场再抓，否则截到的就是那个对话框本身
        Handler(mainLooper).postDelayed({ runCatching { capture() } }, 900)
        return START_NOT_STICKY
    }

    private fun capture() {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        val dpi = metrics.densityDpi

        thread = HandlerThread("cap").also { it.start() }
        val handler = Handler(thread!!.looper)
        val ir = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = ir
        ir.setOnImageAvailableListener({ r ->
            if (done) return@setOnImageAvailableListener
            done = true
            val bmp = runCatching { r.acquireLatestImage() }.getOrNull()?.let { img ->
                try {
                    val plane = img.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * w
                    // 行尾有 padding，宽度要补足再裁
                    val raw = Bitmap.createBitmap(
                        w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888
                    )
                    raw.copyPixelsFromBuffer(buffer)
                    val cropped = Bitmap.createBitmap(raw, 0, 0, w, h)
                    if (cropped !== raw) raw.recycle()
                    cropped
                } finally {
                    runCatching { img.close() }
                }
            }
            finishWith(bmp)
        }, handler)

        runCatching {
            projection?.createVirtualDisplay(
                "wordlens-capture", w, h, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                ir.surface, null, handler
            )
        }.onFailure { finishWith(null) }

        // 万一没回调，3 秒后强制收尾，别让通知栏一直挂着
        handler.postDelayed({ if (!done) { done = true; finishWith(null) } }, 3000)
    }

    private fun finishWith(bmp: Bitmap?) {
        if (bmp == null) {
            cleanUp()
            stopSelf()
            return
        }
        val file = File(cacheDir, "capture").apply { mkdirs() }
            .let { File(it, "screen-${System.currentTimeMillis()}.png") }
        val ok = runCatching {
            FileOutputStream(file).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
            file.length() > 1024
        }.getOrDefault(false)
        bmp.recycle()
        cleanUp()

        if (ok) {
            // 交给主 App：已有的「分享图片进来」那条路直接复用
            val ctx = applicationContext
            val uri = androidx.core.content.FileProvider.getUriForFile(
                ctx, "${ctx.packageName}.fileprovider", file
            )
            val intent = Intent(ctx, com.wordlens.app.MainActivity::class.java).apply {
                action = Intent.ACTION_SEND
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { startActivity(intent) }
        }
        stopSelf()
    }

    private fun cleanUp() {
        runCatching { reader?.close() }
        reader = null
        runCatching { projection?.stop() }
        projection = null
        runCatching { thread?.quitSafely() }
        thread = null
    }

    override fun onDestroy() {
        cleanUp()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "截图查词", NotificationManager.IMPORTANCE_LOW)
            )
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("正在截屏")
            .setContentText("马上就好")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()
    }
}
