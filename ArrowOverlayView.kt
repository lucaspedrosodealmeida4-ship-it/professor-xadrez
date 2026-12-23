package com.professor.xadrez

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class ArrowOverlayView(context: Context) : View(context) {

    data class UciArrow(val uci: String, val color: Int)
    data class ManualArrow(val sx: Float, val sy: Float, val ex: Float, val ey: Float, val color: Int)

    private val uciArrows = mutableListOf<UciArrow>()
    private val manualArrows = mutableListOf<ManualArrow>()

    private var boardRect = RectF(0f, 320f, 1080f, 1400f)
    private var isFlipped = false
    private var currentColor = Color.argb(225, 46, 204, 113)
    private var statusText = ""

    private var startX = 0f
    private var startY = 0f
    private var endX = 0f
    private var endY = 0f
    private var isDrawing = false

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 18f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 34f
        setShadowLayer(8f, 0f, 2f, Color.BLACK)
    }

    fun setBoardConfig(rect: RectF, flipped: Boolean) {
        boardRect = rect
        isFlipped = flipped
        invalidate()
    }

    fun setAiArrows(bestMove: String?, threatMove: String?, status: String) {
        uciArrows.clear()
        if (!threatMove.isNullOrBlank() && threatMove.length >= 4) {
            uciArrows.add(UciArrow(threatMove, Color.argb(215, 231, 76, 60)))
        }
        if (!bestMove.isNullOrBlank() && bestMove.length >= 4) {
            uciArrows.add(UciArrow(bestMove, Color.argb(235, 46, 204, 113)))
        }
        statusText = status
        invalidate()
    }

    fun clearAll() {
        uciArrows.clear()
        manualArrows.clear()
        statusText = ""
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x; startY = event.y; endX = event.x; endY = event.y
                isDrawing = true; invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                endX = event.x; endY = event.y; invalidate(); return true
            }
            MotionEvent.ACTION_UP -> {
                if (isDrawing) {
                    val dx = endX - startX; val dy = endY - startY
                    if (dx * dx + dy * dy > 400f) {
                        manualArrows.add(ManualArrow(startX, startY, endX, endY, currentColor))
                    }
                    isDrawing = false; invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        for (arrow in uciArrows) {
            val coords = uciToCenterCoords(arrow.uci) ?: continue
            drawArrow(canvas, coords.first.first, coords.first.second, coords.second.first, coords.second.second, arrow.color)
        }

        for (m in manualArrows) {
            drawArrow(canvas, m.sx, m.sy, m.ex, m.ey, m.color)
        }

        if (isDrawing) {
            drawArrow(canvas, startX, startY, endX, endY, currentColor)
        }

        if (statusText.isNotBlank()) {
            val yPos = (boardRect.bottom + 56f).coerceAtMost(height - 40f)
            canvas.drawText(statusText, 32f, yPos, textPaint)
        }
    }

    private fun uciToCenterCoords(uci: String): Pair<Pair<Float, Float>, Pair<Float, Float>>? {
        if (uci.length < 4) return null
        val fromFile = uci[0] - 'a'
        val fromRank = uci[1] - '1'
        val toFile = uci[2] - 'a'
        val toRank = uci[3] - '1'
        if (fromFile !in 0..7 || fromRank !in 0..7 || toFile !in 0..7 || toRank !in 0..7) return null

        val sqW = boardRect.width() / 8f
        val sqH = boardRect.height() / 8f

        fun squareCenter(file: Int, rank: Int): Pair<Float, Float> {
            val col = if (isFlipped) 7 - file else file
            val row = if (isFlipped) rank else 7 - rank
            return Pair(boardRect.left + (col + 0.5f) * sqW, boardRect.top + (row + 0.5f) * sqH)
        }

        return Pair(squareCenter(fromFile, fromRank), squareCenter(toFile, toRank))
    }

    private fun drawArrow(canvas: Canvas, sx: Float, sy: Float, ex: Float, ey: Float, color: Int) {
        linePaint.color = color
        headPaint.color = color

        val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
        val headLength = 46f
        val lineEndX = ex - (headLength * 0.6f * cos(angle)).toFloat()
        val lineEndY = ey - (headLength * 0.6f * sin(angle)).toFloat()

        canvas.drawLine(sx, sy, lineEndX, lineEndY, linePaint)

        val path = Path().apply {
            moveTo(ex, ey)
            lineTo(
                ex - headLength * cos(angle - Math.PI / 6).toFloat(),
                ey - headLength * sin(angle - Math.PI / 6).toFloat()
            )
            lineTo(
                ex - headLength * cos(angle + Math.PI / 6).toFloat(),
                ey - headLength * sin(angle + Math.PI / 6).toFloat()
            )
            close()
        }
        canvas.drawPath(path, headPaint)
    }
}
