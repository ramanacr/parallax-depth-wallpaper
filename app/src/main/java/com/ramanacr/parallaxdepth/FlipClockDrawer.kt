package com.ramanacr.parallaxdepth

import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.max

/**
 * Airport-style split-flap clock: four cards (HH MM). When a digit changes,
 * the old top half folds down over the seam, then the new bottom half falls
 * into place (about 300 ms per card, right-most card first).
 */
class FlipClockDrawer {

    private val shown = CharArray(4) { ' ' }   // digit each card is showing or flipping to
    private val from = CharArray(4) { ' ' }    // digit it is flipping from
    private val startMs = LongArray(4)         // 0 = not flipping

    private val camera = Camera()
    private val matrix = Matrix()
    private val digitBounds = Rect()

    private val boardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BOARD }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val seamPaint = Paint().apply { color = Color.BLACK }
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PIN }
    private val shadePaint = Paint()
    private val digitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        color = DIGIT
        textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        color = AIRPORT_YELLOW
        letterSpacing = 0.12f
    }

    /** Feeds the current time's digits; starts flips for those that changed. */
    fun update(digits: String, nowMs: Long) {
        for (i in 0 until 4) {
            val d = digits[i]
            when {
                shown[i] == ' ' -> { shown[i] = d; from[i] = d; startMs[i] = 0 }
                d != shown[i] -> {
                    from[i] = visibleDigit(i, nowMs)
                    shown[i] = d
                    startMs[i] = nowMs + (3 - i) * STAGGER_MS
                }
            }
        }
    }

    fun isAnimating(nowMs: Long): Boolean =
        startMs.any { it != 0L && nowMs < it + FLIP_MS }

    /** Height of the whole clock (date line + board) for a given width, in px. */
    fun measureHeight(width: Float): Float {
        val card = cardSize(width)
        return card.second + width * (BOARD_PAD * 2 + LABEL_ROW)
    }

    /**
     * Draws the clock with the bottom of the board at [bottom].
     * [weekday] and [amPm] are drawn in airport yellow; [amPm] may be empty.
     */
    fun draw(canvas: Canvas, canvasWidth: Int, scale: Float, centerX: Float, bottom: Float, weekday: String, amPm: String, nowMs: Long) {
        val width = canvasWidth * scale // layout unit: the clock's own width
        val (cardW, cardH) = cardSize(width)
        val gap = width * CARD_GAP
        val pairGap = width * PAIR_GAP
        val pad = width * BOARD_PAD
        val rowWidth = cardW * 4 + gap * 2 + pairGap
        // Centred at centerX, kept fully on screen (board padding included).
        val left = (canvasWidth * centerX - rowWidth / 2f)
            .coerceIn(pad, (canvasWidth - rowWidth - pad).coerceAtLeast(pad))
        val cardTop = bottom - pad - cardH

        // Board, with a header row for the date: everything sits on near-black,
        // so it stays readable on any photo.
        val board = RectF(left - pad, cardTop - pad - width * LABEL_ROW, left + rowWidth + pad, bottom)
        canvas.drawRoundRect(board, pad, pad, boardPaint)

        // Weekday / date top left, AM/PM top right, in airport yellow.
        labelPaint.textSize = width * LABEL_SIZE
        val labelBaseline = board.top + pad * 0.6f + width * LABEL_SIZE
        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(weekday, left, labelBaseline, labelPaint)
        if (amPm.isNotEmpty()) {
            labelPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(amPm, left + rowWidth, labelBaseline, labelPaint)
        }

        digitPaint.textSize = cardH * 0.80f
        digitPaint.getTextBounds("8", 0, 1, digitBounds)

        var x = left
        for (i in 0 until 4) {
            drawCard(canvas, i, RectF(x, cardTop, x + cardW, cardTop + cardH), nowMs)
            x += cardW + if (i == 1) pairGap else gap
        }
    }

    private fun drawCard(canvas: Canvas, i: Int, card: RectF, nowMs: Long) {
        val seam = card.centerY()
        val start = startMs[i]
        val t = if (start == 0L) 1f else ((nowMs - start).toFloat() / FLIP_MS).coerceIn(0f, 1f)
        if (t >= 1f) startMs[i] = 0L
        val new = shown[i]
        val old = if (t >= 1f) new else from[i]

        if (t <= 0f || t >= 1f) {
            // Settled (or waiting for its staggered start).
            val d = if (t <= 0f) old else new
            drawHalf(canvas, card, d, top = true, shade = 0f)
            drawHalf(canvas, card, d, top = false, shade = 0f)
        } else {
            // Under the moving flap: new top half, old bottom half.
            drawHalf(canvas, card, new, top = true, shade = 0f)
            if (t < 0.5f) {
                val p = t / 0.5f
                // The falling flap casts a growing shadow on the bottom half.
                drawHalf(canvas, card, old, top = false, shade = 0.35f * p)
                drawRotatedHalf(canvas, card, seam, old, top = true, angle = -90f * p, shade = 0.45f * p)
            } else {
                val p = (t - 0.5f) / 0.5f
                drawHalf(canvas, card, old, top = false, shade = 0.35f * (1f - p))
                drawRotatedHalf(canvas, card, seam, new, top = false, angle = 90f * (1f - p), shade = 0.45f * (1f - p))
            }
        }

        // Seam gap and hinge pins.
        val seamH = max(2f, card.height() * SEAM)
        canvas.drawRect(card.left, seam - seamH / 2, card.right, seam + seamH / 2, seamPaint)
        val pinW = card.width() * 0.06f
        val pinH = seamH * 2.2f
        canvas.drawRoundRect(RectF(card.left - pinW * 0.4f, seam - pinH / 2, card.left + pinW * 0.6f, seam + pinH / 2), pinW / 3, pinW / 3, pinPaint)
        canvas.drawRoundRect(RectF(card.right - pinW * 0.6f, seam - pinH / 2, card.right + pinW * 0.4f, seam + pinH / 2), pinW / 3, pinW / 3, pinPaint)
    }

    private fun drawRotatedHalf(canvas: Canvas, card: RectF, seam: Float, digit: Char, top: Boolean, angle: Float, shade: Float) {
        if (abs(angle) >= 89.5f) return // edge-on: invisible
        canvas.save()
        camera.save()
        // Keep perspective gentle on big cards (Camera units are 1/72 inch).
        camera.setLocation(0f, 0f, -max(8f, card.height() * 6f / 72f))
        camera.rotateX(angle)
        camera.getMatrix(matrix)
        camera.restore()
        matrix.preTranslate(-card.centerX(), -seam)
        matrix.postTranslate(card.centerX(), seam)
        canvas.concat(matrix)
        drawHalf(canvas, card, digit, top, shade)
        canvas.restore()
    }

    private fun drawHalf(canvas: Canvas, card: RectF, digit: Char, top: Boolean, shade: Float) {
        val seam = card.centerY()
        val radius = card.width() * 0.08f
        canvas.save()
        if (top) canvas.clipRect(card.left, card.top, card.right, seam)
        else canvas.clipRect(card.left, seam, card.right, card.bottom)

        cardPaint.color = if (top) CARD_TOP else CARD_BOTTOM
        canvas.drawRoundRect(card, radius, radius, cardPaint)
        canvas.drawText(digit.toString(), card.centerX(), seam - digitBounds.exactCenterY(), digitPaint)
        if (shade > 0f) {
            shadePaint.color = Color.argb((shade * 255).toInt(), 0, 0, 0)
            canvas.drawRect(card, shadePaint)
        }
        canvas.restore()
    }

    private fun visibleDigit(i: Int, nowMs: Long): Char {
        val s = startMs[i]
        if (s == 0L) return shown[i]
        // Mid-flip: once past halfway the new digit is mostly showing.
        return if (nowMs - s > FLIP_MS / 2) shown[i] else from[i]
    }

    private fun cardSize(width: Float): Pair<Float, Float> {
        val w = width * CARD_WIDTH
        return w to w * CARD_ASPECT
    }

    private companion object {
        const val FLIP_MS = 300L
        const val STAGGER_MS = 70L

        // Layout, as fractions of the width.
        const val CARD_WIDTH = 0.17f
        const val CARD_ASPECT = 1.45f
        const val CARD_GAP = 0.012f
        const val PAIR_GAP = 0.045f
        const val BOARD_PAD = 0.025f
        const val LABEL_SIZE = 0.05f
        const val LABEL_ROW = 0.075f // header row height, of the width
        const val SEAM = 0.022f // of card height, ≈ 2–3 dp

        val BOARD = Color.rgb(12, 12, 12)
        val CARD_TOP = Color.rgb(48, 48, 48)
        val CARD_BOTTOM = Color.rgb(38, 38, 38)
        val PIN = Color.rgb(90, 90, 90)
        val DIGIT = Color.rgb(238, 235, 224)
        val AIRPORT_YELLOW = Color.rgb(255, 200, 0)
    }
}
