package com.example.chatui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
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
import androidx.core.app.NotificationCompat
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/** One-frame, user-consented screen capture. Screenshot pixels remain on-device. */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private val finished = AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Mika - مشاهده صفحه")
            .setContentText("پردازش محلی متن صفحه")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultCode == 0 || data == null) {
            finishWithError("مجوز مشاهده صفحه دریافت نشد.")
            return START_NOT_STICKY
        }
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            captureOneFrame()
        } catch (e: Exception) {
            finishWithError("شروع تصویربرداری ناموفق بود: ${e.message ?: "خطای نامشخص"}")
        }
        return START_NOT_STICKY
    }

    private fun captureOneFrame() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels.coerceAtLeast(1)
        val height = metrics.heightPixels.coerceAtLeast(1)

        worker = HandlerThread("MikaScreenOCR").also { it.start() }
        handler = Handler(worker!!.looper)
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val mp = projection ?: throw IllegalStateException("MediaProjection آماده نیست")
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (!finished.get()) finishWithError("مجوز مشاهده صفحه متوقف شد.")
            }
        }, handler)

        reader!!.setOnImageAvailableListener({ source ->
            if (finished.get()) return@setOnImageAvailableListener
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            val bitmap = try { imageToBitmap(image) } catch (e: Exception) {
                finishWithError("تبدیل تصویر ناموفق بود: ${e.message ?: "خطای نامشخص"}")
                null
            } finally {
                image.close()
            }
            if (bitmap != null) {
                handler?.post {
                    try {
                        finishWithText(runOcr(bitmap))
                    } catch (e: Exception) {
                        finishWithError("OCR صفحه ناموفق بود: ${e.message ?: "خطای نامشخص"}")
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }, handler)

        virtualDisplay = mp.createVirtualDisplay(
            "MikaScreenOCR", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, handler
        )
        handler?.postDelayed({
            if (!finished.get()) finishWithError("در زمان مجاز تصویری از صفحه دریافت نشد؛ دوباره تلاش کنید.")
        }, 10_000L)
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val paddedWidth = plane.rowStride / plane.pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        plane.buffer.rewind()
        padded.copyPixelsFromBuffer(plane.buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return cropped
    }

    private fun runOcr(bitmap: Bitmap): String {
        val root = File(filesDir, "tesseract")
        val dataDir = File(root, "tessdata")
        if (!dataDir.exists() && !dataDir.mkdirs()) error("ساخت پوشه مدل OCR ناموفق بود")
        ensureModel(dataDir, "fas")
        ensureModel(dataDir, "eng")
        val api = TessBaseAPI()
        try {
            if (!api.init(root.absolutePath + File.separator, "fas+eng")) {
                error("مدل OCR فارسی و انگلیسی راه‌اندازی نشد")
            }
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api.setImage(bitmap)
            return api.getUTF8Text()?.trim().orEmpty()
        } finally {
            api.recycle()
        }
    }

    private fun ensureModel(directory: File, language: String) {
        val target = File(directory, "$language.traineddata")
        if (target.exists() && target.length() > 100_000L) return
        val connection = (URL(
            "https://github.com/tesseract-ocr/tessdata_fast/raw/refs/heads/main/$language.traineddata"
        ).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mika-Android-OCR")
        }
        try {
            if (connection.responseCode !in 200..299) {
                error("دریافت مدل $language با HTTP ${connection.responseCode} ناموفق بود")
            }
            val temp = File(directory, "$language.traineddata.part")
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output) }
            }
            if (temp.length() < 100_000L) {
                temp.delete()
                error("فایل مدل $language ناقص دریافت شد")
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.delete()
                error("ذخیره مدل $language ناموفق بود")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun finishWithText(text: String) {
        if (!finished.compareAndSet(false, true)) return
        val result = if (text.isBlank()) {
            "متنی در صفحه پیدا نشد. OCR محتوای تصویری و آیکون‌ها را تشخیص نمی‌دهد."
        } else text.take(12_000)
        publish(result, null)
        cleanup()
    }

    private fun finishWithError(message: String) {
        if (!finished.compareAndSet(false, true)) return
        publish(null, message)
        cleanup()
    }

    private fun publish(text: String?, error: String?) {
        sendBroadcast(Intent(ACTION_CAPTURE_RESULT).setPackage(packageName).apply {
            putExtra(EXTRA_OCR_TEXT, text)
            putExtra(EXTRA_ERROR, error)
        })
    }

    private fun cleanup() {
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { reader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        reader = null
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        worker?.quitSafely()
        worker = null
        handler = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "مشاهده صفحه", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        if (!finished.get()) {
            finished.set(true)
            try { virtualDisplay?.release() } catch (_: Exception) {}
            try { reader?.close() } catch (_: Exception) {}
            try { projection?.stop() } catch (_: Exception) {}
            worker?.quitSafely()
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_CAPTURE_RESULT = "com.example.chatui.SCREEN_CAPTURE_RESULT"
        const val EXTRA_RESULT_CODE = "screen_result_code"
        const val EXTRA_RESULT_DATA = "screen_result_data"
        const val EXTRA_OCR_TEXT = "screen_ocr_text"
        const val EXTRA_ERROR = "screen_error"
        private const val CHANNEL_ID = "mika_screen_capture"
        private const val NOTIFICATION_ID = 731
    }
}
