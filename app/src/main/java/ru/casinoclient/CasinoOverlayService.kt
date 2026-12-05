package ru.casinoclient

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.util.Locale

class CasinoOverlayService : Service() {
    companion object {
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_PROJECTION_DATA = "projection_data"
        private const val CHANNEL_ID = "casino_capture"
        private const val NOTIFICATION_ID = 4127
    }

    private lateinit var windowManager: WindowManager
    private lateinit var overlayParams: LayoutParams
    private lateinit var header: TextView
    private lateinit var resultView: TextView
    private lateinit var statsView: TextView
    private var overlay: LinearLayout? = null
    private var moving = false
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var tess: TessBaseAPI? = null
    private var lastEventKey = ""
    private var lastEventAt = 0L
    private var lastOcrAt = 0L
    private var dragStartX = 0
    private var dragStartY = 0
    private var initialX = 0
    private var initialY = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        showOverlay()
        if (projection == null && intent != null) {
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            @Suppress("DEPRECATION")
            val data = intent.getParcelableExtra<Intent>(EXTRA_PROJECTION_DATA)
            if (data != null) {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projection = manager.getMediaProjection(resultCode, data)
                projection?.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() { stopSelf() }
                }, Handler(mainLooper))
                createCapturePipeline()
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Casino Client", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Casino Client работает")
                .setContentText("Распознавание игрового результата включено")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentIntent(open)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Casino Client работает")
                .setContentText("Распознавание игрового результата включено")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentIntent(open)
                .build()
        }
    }

    private fun showOverlay() {
        if (overlay != null || !android.provider.Settings.canDrawOverlays(this)) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val prefs = getSharedPreferences("hud", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 9, 12, 9)
            setBackgroundColor(0xE91A2028.toInt())
        }
        header = TextView(this).apply {
            text = "CASINO HUD  •  распознавание"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(4, 3, 4, 8)
        }
        resultView = TextView(this).apply {
            text = "Ожидание результата…"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
        }
        statsView = TextView(this).apply {
            text = statsText()
            setTextColor(0xFFD8E0EA.toInt())
            textSize = 11f
            setPadding(0, 4, 0, 5)
        }
        val moveButton = Button(this).apply {
            text = "Переместить"
            textSize = 10f
            setOnClickListener {
                moving = !moving
                text = if (moving) "Зафиксировать" else "Переместить"
                header.text = if (moving) "РЕЖИМ ПЕРЕМЕЩЕНИЯ — тяните за заголовок" else "CASINO HUD  •  распознавание"
            }
        }
        root.addView(header)
        root.addView(resultView)
        root.addView(statsView)
        root.addView(moveButton)
        header.setOnTouchListener { _, event ->
            if (!moving) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = event.rawX.toInt()
                    dragStartY = event.rawY.toInt()
                    initialX = overlayParams.x
                    initialY = overlayParams.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    overlayParams.x = initialX + event.rawX.toInt() - dragStartX
                    overlayParams.y = initialY + event.rawY.toInt() - dragStartY
                    windowManager.updateViewLayout(root, overlayParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    prefs.edit().putInt("x", overlayParams.x).putInt("y", overlayParams.y).apply()
                    true
                }
                else -> true
            }
        }
        overlayParams = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) LayoutParams.TYPE_APPLICATION_OVERLAY else LayoutParams.TYPE_PHONE,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", 18)
            y = prefs.getInt("y", 140)
        }
        windowManager.addView(root, overlayParams)
        overlay = root
    }

    private fun createCapturePipeline() {
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels.coerceAtLeast(1)
        val height = metrics.heightPixels.coerceAtLeast(1)
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        worker = HandlerThread("CasinoOCR").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        initTesseract()
        imageReader?.setOnImageAvailableListener({ reader ->
            val now = System.currentTimeMillis()
            if (now - lastOcrAt < 1200L) {
                reader.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            lastOcrAt = now
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            val bitmap = try { imageToBitmap(image) } finally { image.close() }
            if (bitmap != null) {
                val text = try {
                    tess?.setImage(bitmap)
                    tess?.utF8Text ?: ""
                } catch (_: Exception) { "" }
                bitmap.recycle()
                processRecognizedText(text)
            }
        }, workerHandler)
        virtualDisplay = projection?.createVirtualDisplay(
            "CasinoClientCapture", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, workerHandler
        )
    }

    private fun imageToBitmap(image: android.media.Image): Bitmap? {
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowPadding = plane.rowStride - pixelStride * image.width
            val paddedWidth = image.width + rowPadding / pixelStride
            val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            buffer.rewind()
            padded.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            padded.recycle()
            cropped
        } catch (_: Exception) { null }
    }

    private fun initTesseract() {
        try {
            val dataDir = File(filesDir, "tesseract")
            val tessDir = File(dataDir, "tessdata")
            tessDir.mkdirs()
            listOf("rus", "eng").forEach { lang ->
                val out = File(tessDir, "$lang.traineddata")
                if (!out.exists()) assets.open("tessdata/$lang.traineddata").use { input ->
                    out.outputStream().use { output -> input.copyTo(output) }
                }
            }
            tess = TessBaseAPI().also { it.init(dataDir.absolutePath, "rus+eng") }
        } catch (e: Exception) {
            updateResult("Ошибка загрузки OCR", e.message ?: "Нет языковых данных")
        }
    }

    private fun processRecognizedText(raw: String) {
        if (raw.isBlank()) return
        val lower = raw.replace('\n', ' ').replace(Regex("\\s+"), " ").lowercase(Locale("ru"))
        val markers = listOf("ничья", "поздравляем", "выигрыш", "вы выиграли", "к сожалению", "проигрыш", "вы проиграли")
        val marker = markers.map { it to lower.lastIndexOf(it) }.filter { it.second >= 0 }.maxByOrNull { it.second }?.first ?: return
        val type = when (marker) {
            "ничья" -> "DRAW"
            "поздравляем", "выигрыш", "вы выиграли" -> "WIN"
            else -> "LOSS"
        }
        val numbers = Regex("вам\\s+выпало\\s+число\\s*(\\d+).*?противнику\\s*(\\d+)", RegexOption.IGNORE_CASE).find(lower)
        val mine = numbers?.groupValues?.getOrNull(1)
        val opponent = numbers?.groupValues?.getOrNull(2)
        val amountMatch = Regex("(?:куш\\s*:?|проиграли)\\s*(\\d+(?:[.,]\\d+)?)\\s*\\$?", RegexOption.IGNORE_CASE).find(lower)
        val amount = amountMatch?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull() ?: 0.0
        val key = "$type|$mine|$opponent|$amount"
        val now = System.currentTimeMillis()
        if (key == lastEventKey && now - lastEventAt < 9000L) return
        lastEventKey = key
        lastEventAt = now
        val prefs = getSharedPreferences("casino_stats", MODE_PRIVATE)
        val wins = prefs.getInt("wins", 0) + if (type == "WIN") 1 else 0
        val losses = prefs.getInt("losses", 0) + if (type == "LOSS") 1 else 0
        val draws = prefs.getInt("draws", 0) + if (type == "DRAW") 1 else 0
        val net = prefs.getFloat("net", 0f) + when (type) {
            "WIN" -> amount.toFloat()
            "LOSS" -> -amount.toFloat()
            else -> 0f
        }
        prefs.edit().putInt("wins", wins).putInt("losses", losses).putInt("draws", draws).putFloat("net", net).apply()
        val title = when (type) { "WIN" -> "ПОБЕДА"; "LOSS" -> "ПОРАЖЕНИЕ"; else -> "НИЧЬЯ" }
        val color = when (type) { "WIN" -> 0xFF72E58C.toInt(); "LOSS" -> 0xFFFF7777.toInt(); else -> 0xFF72E58C.toInt() }
        val detail = buildString {
            if (mine != null && opponent != null) append("Ваше число: $mine  •  Противник: $opponent\n")
            if (amount > 0) append("${amount.toLong()} игровой валюты")
            else append("Сумма не распознана")
        }
        updateResult(title, detail, color)
    }

    private fun statsText(): String {
        val p = getSharedPreferences("casino_stats", MODE_PRIVATE)
        val net = p.getFloat("net", 0f)
        val sign = if (net > 0) "+" else ""
        return "Побед: ${p.getInt("wins", 0)}  Поражений: ${p.getInt("losses", 0)}  Ничьих: ${p.getInt("draws", 0)}\nБаланс: $sign${net.toLong()} игровой валюты"
    }

    private fun updateResult(title: String, detail: String, color: Int = Color.WHITE) {
        if (!::resultView.isInitialized) return
        resultView.post {
            resultView.text = "$title\n$detail"
            resultView.setTextColor(color)
            statsView.text = statsText()
        }
    }

    override fun onDestroy() {
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        try { tess?.end() } catch (_: Exception) {}
        worker?.quitSafely()
        if (overlay != null) {
            try { windowManager.removeView(overlay) } catch (_: Exception) {}
            overlay = null
        }
        super.onDestroy()
    }
}
