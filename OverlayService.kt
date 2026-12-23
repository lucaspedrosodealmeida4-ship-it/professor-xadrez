package com.professor.xadrez

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.util.concurrent.Executors

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var arrowView: ArrowOverlayView
    private lateinit var controlBar: LinearLayout
    private lateinit var arrowParams: WindowManager.LayoutParams

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isDrawMode = false
    private var isAnalyzing = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()

        val resultCode = intent?.getIntExtra("resultCode", -1) ?: -1
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra("data", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("data")
        }

        if (resultCode != -1 && data != null) {
            setupMediaProjection(resultCode, data)
        }

        setupOverlayViews()
        return START_STICKY
    }

    private fun setupMediaProjection(resultCode: Int, data: Intent) {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection?.stop()
        mediaProjection = manager.getMediaProjection(resultCode, data)

        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(metrics)

        imageReader?.close()
        imageReader = ImageReader.newInstance(
            metrics.widthPixels,
            metrics.heightPixels,
            PixelFormat.RGBA_8888,
            2
        )

        virtualDisplay?.release()
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "ChessCapture",
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )
    }

    private fun setupOverlayViews() {
        if (::arrowView.isInitialized) return

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        arrowView = ArrowOverlayView(this)

        val prefs = getSharedPreferences("chess_ai_prefs", MODE_PRIVATE)
        val boardRect = parseBoardArea(prefs.getString("board_area", "0,320,1080") ?: "0,320,1080")
        val flipped = prefs.getBoolean("flipped", false)
        arrowView.setBoardConfig(boardRect, flipped)

        val overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

        arrowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        )
        windowManager.addView(arrowView, arrowParams)

        controlBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.argb(235, 12, 12, 12))
            setPadding(12, 8, 12, 8)
        }

        val btnScan = Button(this).apply {
            text = "🤖 Scan"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { triggerAiScan() }
        }

        val btnDraw = Button(this).apply {
            text = "✏️"
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                isDrawMode = !isDrawMode
                text = if (isDrawMode) "🔒" else "✏️"
                arrowParams.flags = if (isDrawMode) {
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                } else {
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                }
                windowManager.updateViewLayout(arrowView, arrowParams)
            }
        }

        val btnClear = Button(this).apply {
            text = "🗑️"
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { arrowView.clearAll() }
        }

        val btnClose = Button(this).apply {
            text = "✖"
            setTextColor(Color.RED)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { stopSelf() }
        }

        controlBar.addView(btnScan)
        controlBar.addView(btnDraw)
        controlBar.addView(btnClear)
        controlBar.addView(btnClose)

        val barParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 110
        }

        windowManager.addView(controlBar, barParams)
    }

    private fun triggerAiScan() {
        if (isAnalyzing) return
        val reader = imageReader
        if (reader == null) {
            Toast.makeText(this, "Captura de tela não iniciada", Toast.LENGTH_SHORT).show()
            return
        }

        val image = reader.acquireLatestImage()
        if (image == null) {
            Toast.makeText(this, "Sem frame novo na tela ainda", Toast.LENGTH_SHORT).show()
            return
        }

        isAnalyzing = true
        arrowView.setAiArrows(null, null, "Escaneando tabuleiro...")

        val fullBitmap = imageToBitmap(image)
        image.close()

        val prefs = getSharedPreferences("chess_ai_prefs", MODE_PRIVATE)
        val apiKey = prefs.getString("api_key", "") ?: ""
        val area = parseBoardArea(prefs.getString("board_area", "0,320,1080") ?: "0,320,1080")
        val flipped = prefs.getBoolean("flipped", false)
        val teacherMode = prefs.getBoolean("teacher_mode", true)

        val cropped = cropBoard(fullBitmap, area)
        fullBitmap.recycle()

        executor.execute {
            val result = ChessVisionClient.analyzeBoard(apiKey, cropped, flipped, teacherMode)
            cropped.recycle()

            mainHandler.post {
                isAnalyzing = false
                result.fold(
                    onSuccess = { analysis ->
                        arrowView.setBoardConfig(area, flipped)
                        val label = if (teacherMode && analysis.explanation.isNotBlank()) {
                            "${analysis.bestMove.uppercase()}: ${analysis.explanation}"
                        } else {
                            "Lance: ${analysis.bestMove.uppercase()}"
                        }
                        arrowView.setAiArrows(analysis.bestMove, analysis.threatMove, label)
                    },
                    onFailure = { err ->
                        arrowView.setAiArrows(null, null, "Erro: ${err.message ?: "falha"}")
                    }
                )
            }
        }
    }

    private fun imageToBitmap(image: android.media.Image): Bitmap {
        val plane = image.planes[0]
        val width = image.width
        val height = image.height
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width

        val bitmap = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(plane.buffer)
        return Bitmap.createBitmap(bitmap, 0, 0, width, height)
    }

    private fun cropBoard(source: Bitmap, rect: RectF): Bitmap {
        val left = rect.left.toInt().coerceIn(0, (source.width - 1).coerceAtLeast(0))
        val top = rect.top.toInt().coerceIn(0, (source.height - 1).coerceAtLeast(0))
        val w = rect.width().toInt().coerceIn(1, (source.width - left).coerceAtLeast(1))
        val h = rect.height().toInt().coerceIn(1, (source.height - top).coerceAtLeast(1))
        return Bitmap.createBitmap(source, left, top, w, h)
    }

    private fun parseBoardArea(raw: String): RectF {
        val parts = raw.split(",").mapNotNull { it.trim().toFloatOrNull() }
        if (parts.size == 3) {
            return RectF(parts[0], parts[1], parts[0] + parts[2], parts[1] + parts[2])
        }
        return RectF(0f, 320f, 1080f, 1400f)
    }

    private fun startForegroundNotification() {
        val channelId = "chess_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Professor de Xadrez AI",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Professor de Xadrez AI ativo")
            .setContentText("Toque em Scan para ler o tabuleiro e desenhar setas.")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()

        startForeground(1, notification)
    }

    override fun onDestroy() {
        super.onDestroy()
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        executor.shutdownNow()
        if (::arrowView.isInitialized) windowManager.removeView(arrowView)
        if (::controlBar.isInitialized) windowManager.removeView(controlBar)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
