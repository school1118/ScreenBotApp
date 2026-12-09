package com.example.screenbot

import android.app.*
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.IBinder
import androidx.core.app.NotificationCompat
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread

class ScreenCaptureService : Service() {
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    
    // ==========================================
    // توکن و آیدی چت خود را اینجا وارد کنید
    private val BOT_TOKEN = "9103921151:AAHfujTJSJG-biSaXcEdSUVy_48jHddoxSk"
    private val CHAT_ID = "6064529683"
    // ==========================================

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = intent?.getParcelableExtra<Intent>("data")

        // اگر مجوز وجود نداشت (مثلاً بعد از بوت)، سرویس را متوقف کن و پیام بده
        if (resultCode == Activity.RESULT_CANCELED || data == null) {
            val channelId = "screenbot_channel"
            val channel = NotificationChannel(channelId, "ScreenBot", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

            val notification = NotificationCompat.Builder(this, channelId)
                .setContentTitle("ScreenBot نیاز به مجوز دارد")
                .setContentText("لطفاً برنامه را یک بار باز کنید و روی 'شروع کنید' بزنید.")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .build()
            
            startForeground(2, notification)
            stopSelf()
            return START_NOT_STICKY
        }

        val channelId = "screenbot_channel"
        val channel = NotificationChannel(channelId, "ScreenBot", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("ScreenBot فعال است")
            .setContentText("در حال گوش دادن به دستورات تلگرام...")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
        
        startForeground(1, notification)

        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mgr.getMediaProjection(resultCode, data)

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "ScreenCapture", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )

        listenToTelegram()

        // تغییر به REDELIVER برای ماندگاری بیشتر
        return START_REDELIVER_INTENT
    }

    private fun listenToTelegram() {
        val client = OkHttpClient()
        var lastUpdateId = 0

        thread {
            while (true) {
                try {
                    val url = "https://api.telegram.org/bot$BOT_TOKEN/getUpdates?offset=$lastUpdateId&timeout=10"
                    val request = Request.Builder().url(url).build()
                    val response = client.newCall(request).execute()
                    val json = JSONObject(response.body?.string() ?: "{}")

                    if (json.has("result")) {
                        val updates = json.getJSONArray("result")
                        for (i in 0 until updates.length()) {
                            val update = updates.getJSONObject(i)
                            lastUpdateId = update.getInt("update_id") + 1

                            if (update.has("message")) {
                                val msg = update.getJSONObject("message")
                                val text = msg.optString("text", "")
                                val chatId = msg.getJSONObject("chat").getLong("id")

                                if (text.contains("/shot")) {
                                    takeScreenshotAndSend(chatId, client)
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    // ارسال پیام خطا به تلگرام در صورت بروز مشکل در دریافت پیام‌ها
                    sendTextToTelegram("Error in listening: ${e.message}")
                }
                Thread.sleep(2000)
            }
        }
    }

    private fun takeScreenshotAndSend(chatId: Long, client: OkHttpClient) {
        try {
            val image = imageReader?.acquireLatestImage() ?: return
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * resources.displayMetrics.widthPixels

            val bitmap = Bitmap.createBitmap(
                resources.displayMetrics.widthPixels + rowPadding / pixelStride,
                resources.displayMetrics.heightPixels,
                Bitmap.Config.ARGB_8888
            )
            bitmap.copyPixelsFromBuffer(buffer)
            image.close()

            val croppedBitmap = Bitmap.createBitmap(bitmap, 0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
            
            val byteArrayOutputStream = ByteArrayOutputStream()
            croppedBitmap.compress(Bitmap.CompressFormat.PNG, 100, byteArrayOutputStream)
            val imageBytes = byteArrayOutputStream.toByteArray()

            val mediaType = "image/png".toMediaTypeOrNull()
            val requestBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", chatId.toString())
                .addFormDataPart("photo", "screenshot.png", imageBytes.toRequestBody(mediaType))
                .build()

            val request = Request.Builder()
                .url("https://api.telegram.org/bot$BOT_TOKEN/sendPhoto")
                .post(requestBody)
                .build()

            val response = client.newCall(request).execute()
            
            // اگر ارسال عکس با خطا مواجه شد، متن خطا را به تلگرام بفرست
            if (!response.isSuccessful) {
                sendTextToTelegram("Error sending photo: ${response.body?.string()}")
            }

        } catch (e: Exception) {
            e.printStackTrace()
            sendTextToTelegram("Error in screenshot: ${e.message}")
        }
    }

    // تابع جدید برای ارسال پیام متنی (برای نمایش خطاها)
    private fun sendTextToTelegram(text: String) {
        try {
            val client = OkHttpClient()
            val url = "https://api.telegram.org/bot$BOT_TOKEN/sendMessage"
            val requestBody = FormBody.Builder()
                .add("chat_id", CHAT_ID)
                .add("text", text)
                .build()
            val request = Request.Builder().url(url).post(requestBody).build()
            client.newCall(request).execute()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onDestroy() {
        virtualDisplay?.release()
        mediaProjection?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
