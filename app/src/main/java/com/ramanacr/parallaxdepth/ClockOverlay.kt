package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.format.DateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/** A horizontal strip of the screen holding clock pixels; [top] and [height] are fractions of the screen height. */
class ClockBand(val bitmap: Bitmap, val top: Float, val height: Float)

/** The clock split in two: [back] goes behind the subject, [front] in front of it. */
class ClockFrame(val back: ClockBand?, val front: ClockBand?)

/**
 * Draws the time and date as the Studio describes them ([ClockSpec]).
 *
 * Two passes: a layout pass works out every piece of text, its transform and
 * the screen area it covers (with room for strokes, shadows and glows); a
 * draw pass then paints only that strip, separately for the parts behind and
 * in front of the subject. Uploading a strip instead of the whole screen keeps
 * per-second formats cheap.
 */
class ClockOverlay(private val context: Context) {

    /** Average colour of the picture behind a screen rectangle (fractions), or null if unknown. */
    fun interface Backdrop {
        fun color(left: Float, top: Float, right: Float, bottom: Float): Int?
    }

    private val flip = FlipClockDrawer()
    private val bounds = Rect()

    /** True while a split-flap card is moving: the renderer then redraws every frame. */
    fun isAnimating(nowMs: Long) = flip.isAnimating(nowMs)

    /** How often the clock needs redrawing, in ms. */
    fun tickMs(spec: ClockSpec) = if (spec.kind == ClockKind.DIGITAL && spec.format.seconds) 1_000L else 60_000L

    fun render(width: Int, height: Int, spec: ClockSpec, time: TimeOptions, nowMs: Long, backdrop: Backdrop?): ClockFrame {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val is24 = when (time.hourMode) {
            1 -> false
            2 -> true
            else -> DateFormat.is24HourFormat(context)
        }
        val hh = TimeText.hours(cal.get(Calendar.HOUR_OF_DAY), is24, time.leadingZero)
        val mm = TimeText.twoDigits(cal.get(Calendar.MINUTE))
        val ss = TimeText.twoDigits(cal.get(Calendar.SECOND))
        val amPm = if (is24) "" else if (cal.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"

        if (spec.kind == ClockKind.SPLIT_FLAP) {
            if (!spec.visible) return ClockFrame(null, null)
            return renderFlip(width, height, spec, hh.padStart(2, '0') + mm, amPm, cal, nowMs)
        }

        val ops = ArrayList<DrawOp>()
        val k = width / 1080f // pixel values in the spec are for a 1080 px wide screen
        if (spec.visible) layoutTime(ops, width, height, k, spec, TimeText.lines(spec.format, hh, mm, ss), backdrop)
        if (spec.dateVisible) layoutDate(ops, width, height, k, spec, cal, backdrop)
        return ClockFrame(
            paintLayer(ops.filter { !it.front }, width, height),
            paintLayer(ops.filter { it.front }, width, height),
        )
    }

    // --- Layout ---------------------------------------------------------------------

    /** One piece of text to paint: where it lands on screen, and how to draw it. */
    private class DrawOp(val front: Boolean, val screenBounds: RectF, val draw: (Canvas) -> Unit)

    private fun layoutTime(
        ops: MutableList<DrawOp>, w: Int, h: Int, k: Float, spec: ClockSpec,
        lines: List<List<TimeToken>>, backdrop: Backdrop?,
    ) {
        val base = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = FontCatalog.typeface(context, spec.font)
            letterSpacing = spec.letterSpacing
            textSize = 100f
        }
        // Size so a digit's height is spec.size of the screen height.
        base.getTextBounds("8", 0, 1, bounds)
        base.textSize = 100f * (spec.size * h) / bounds.height().coerceAtLeast(1)
        base.getTextBounds("8", 0, 1, bounds)
        val capH = bounds.height().toFloat()
        val lineGap = capH * (0.12f + spec.lineSpacing - 1f)
        val fm = base.fontMetrics

        val lineWidths = lines.map { line -> line.sumOf { base.measureText(it.text).toDouble() }.toFloat() }
        val blockW = lineWidths.maxOrNull() ?: 0f
        val blockH = capH * lines.size + lineGap * (lines.size - 1)
        val cx = spec.x * w
        val cy = spec.y * h

        // Colours: from the picture behind the time when Auto.
        val bg = backdrop?.color(
            frac(cx - blockW / 2, w), frac(cy - blockH / 2, h), frac(cx + blockW / 2, w), frac(cy + blockH / 2, h),
        )
        val bright = bg != null && luma(bg) > BRIGHT
        var primary = if (spec.autoColor) (if (bright) DARK_TEXT else Color.WHITE) else spec.color
        var secondary = spec.secondaryColor ?: primary
        var alpha = spec.opacity
        if (spec.atmosphere && bg != null) {
            val haze = scale(bg, spec.atmosphereLuma)
            primary = mix(primary, haze, spec.atmosphereAmount)
            secondary = mix(secondary, haze, spec.atmosphereAmount)
            alpha *= spec.atmosphereOpacity
        }
        val edgeColor = scale(bg ?: Color.GRAY, spec.edgeLuma)
        val shader = if (spec.gradient) gradient(spec, blockW, blockH, primary, secondary) else null

        // Local (block-centred) -> screen.
        val toScreen = transform(spec, blockW, blockH).apply { postTranslate(cx, cy) }
        val pad = effectPadding(spec, k, base.textSize)

        lines.forEachIndexed { i, line ->
            val baseline = -blockH / 2f + capH * (i + 1) + lineGap * i
            var x = -lineWidths[i] / 2f
            for (t in line) {
                val tokenW = base.measureText(t.text)
                val local = RectF(x - pad, baseline + fm.ascent - pad, x + tokenW + pad, baseline + fm.descent + pad)
                val screen = RectF(local).also { toScreen.mapRect(it) }
                val fill = if (t.role == TimeRole.HOURS || t.role == TimeRole.SEPARATOR) primary else secondary
                val tx = x
                ops += DrawOp(TimeText.inFront(spec.layering, t.role), screen) { canvas ->
                    canvas.concat(toScreen)
                    drawToken(canvas, t, tx, baseline, base, spec, k, fill, shader, alpha, edgeColor, spec.autoColor && bg != null)
                }
                x += tokenW
            }
        }
    }

    private fun layoutDate(
        ops: MutableList<DrawOp>, w: Int, h: Int, k: Float, spec: ClockSpec, cal: Calendar, backdrop: Backdrop?,
    ) {
        var text = DateFormat.format(spec.dateStyle.pattern, cal).toString()
        if (spec.dateAllCaps) text = text.uppercase(Locale.getDefault())

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = FontCatalog.typeface(context, spec.dateFont)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.06f
            textSize = 100f
        }
        paint.getTextBounds("H", 0, 1, bounds)
        paint.textSize = 100f * (spec.dateSize * h) / bounds.height().coerceAtLeast(1)
        val textW = paint.measureText(text)
        val capH = spec.dateSize * h
        val cx = spec.dateX * w
        val cy = spec.dateY * h

        val bg = backdrop?.color(frac(cx - textW / 2, w), frac(cy - capH, h), frac(cx + textW / 2, w), frac(cy + capH, h))
        val color = if (spec.dateAutoColor) (if (bg != null && luma(bg) > BRIGHT) DARK_TEXT else Color.WHITE) else spec.dateColor
        paint.color = color
        paint.alpha = (spec.opacity * 255).toInt().coerceIn(0, 255)
        when {
            spec.shadow -> paint.setShadowLayer(
                max(spec.shadowBlur * k * 0.5f, 0.5f), spec.shadowX * k * 0.5f, spec.shadowY * k * 0.5f,
                withAlpha(spec.shadowColor, spec.shadowOpacity),
            )
            spec.dateAutoColor && bg != null -> paint.setShadowLayer(paint.textSize * 0.08f, 0f, 0f, glowFor(color))
        }

        val toScreen = Matrix().apply { postRotate(spec.dateRotation); postTranslate(cx, cy) }
        val pad = capH * 0.6f + (if (spec.shadow) (abs(spec.shadowX) + abs(spec.shadowY) + spec.shadowBlur) * k else 0f)
        val local = RectF(-textW / 2 - pad, -capH - pad, textW / 2 + pad, capH + pad)
        val screen = RectF(local).also { toScreen.mapRect(it) }
        ops += DrawOp(spec.layering == Layering.ON_TOP, screen) { canvas ->
            canvas.concat(toScreen)
            canvas.drawText(text, 0f, capH / 2f, paint)
        }
    }

    // --- Draw -----------------------------------------------------------------------

    /** Paints the ops into one strip just tall enough to hold them, or null if there are none. */
    private fun paintLayer(ops: List<DrawOp>, w: Int, h: Int): ClockBand? {
        if (ops.isEmpty()) return null
        val union = RectF(ops[0].screenBounds)
        for (op in ops) union.union(op.screenBounds)
        if (union.right < 0 || union.left > w || union.bottom < 0 || union.top > h) return null // all off screen
        val top = floor(union.top).toInt().coerceIn(0, h - 1)
        val bottom = ceil(union.bottom).toInt().coerceIn(top + 1, h)

        val bitmap = Bitmap.createBitmap(w, bottom - top, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (op in ops) {
            canvas.save()
            canvas.translate(0f, -top.toFloat())
            op.draw(canvas)
            canvas.restore()
        }
        return ClockBand(bitmap, top / h.toFloat(), (bottom - top) / h.toFloat())
    }

    private fun drawToken(
        canvas: Canvas, t: TimeToken, x: Float, y: Float, base: Paint, spec: ClockSpec, k: Float,
        fill: Int, shader: Shader?, alpha: Float, edgeColor: Int, contrastGlow: Boolean,
    ) {
        val a = (alpha * 255).toInt().coerceIn(0, 255)

        // 1. Edge stroke coloured from the picture, behind the fill.
        if (spec.edge && spec.edgeWidth > 0f) {
            val p = Paint(base).apply {
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeWidth = spec.edgeWidth * k * 2f // half of it shows outside the fill
                color = edgeColor
                this.alpha = a
                if (spec.edgeGlow > 0f) setShadowLayer(spec.edgeGlow * k * 2f, 0f, 0f, edgeColor)
            }
            canvas.drawText(t.text, x, y, p)
        }

        // 2. Fill, unless "stroke only" applies to this part.
        val targeted = spec.stroke && when (spec.strokeTarget) {
            StrokeTarget.ALL -> true
            StrokeTarget.HOURS -> t.role == TimeRole.HOURS
            StrokeTarget.MINUTES -> t.role == TimeRole.MINUTES || t.role == TimeRole.SECONDS
        }
        if (!targeted || spec.fillAndStroke) {
            val p = Paint(base).apply {
                style = Paint.Style.FILL
                color = fill
                this.shader = shader
                this.alpha = a
                when {
                    spec.shadow -> setShadowLayer(
                        max(spec.shadowBlur * k, 0.5f), spec.shadowX * k, spec.shadowY * k,
                        withAlpha(spec.shadowColor, spec.shadowOpacity),
                    )
                    // Auto colours get a soft glow in the opposite tone, for busy pictures.
                    contrastGlow -> setShadowLayer(textSize * 0.05f, 0f, textSize * 0.01f, glowFor(fill))
                }
            }
            canvas.drawText(t.text, x, y, p)
        }

        // 3. Stroke on top.
        if (targeted && spec.strokeWidth > 0f) {
            val p = Paint(base).apply {
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeWidth = spec.strokeWidth * k
                color = spec.strokeColor
                this.alpha = a
            }
            canvas.drawText(t.text, x, y, p)
        }
    }

    /** Extra room around text for strokes, glows and shadows, in pixels. */
    private fun effectPadding(spec: ClockSpec, k: Float, textSize: Float): Float {
        var pad = textSize * 0.12f // auto glow and font overshoot
        if (spec.edge) pad += (spec.edgeWidth * 2f + spec.edgeGlow * 4f) * k
        if (spec.stroke) pad += spec.strokeWidth * k
        if (spec.shadow) pad += (abs(spec.shadowX) + abs(spec.shadowY) + spec.shadowBlur * 2f) * k
        return pad
    }

    /** Edge skews (as a 4-corner map), stretch, skew, rotation — around the block centre. */
    private fun transform(spec: ClockSpec, blockW: Float, blockH: Float): Matrix {
        val m = Matrix()
        if (spec.bottomSkew != 0f || spec.leftSkew != 0f) {
            val hw = blockW / 2f
            val hh = blockH / 2f
            val bs = spec.bottomSkew * blockW
            val ls = spec.leftSkew * blockH
            val src = floatArrayOf(-hw, -hh, hw, -hh, hw, hh, -hw, hh)
            val dst = floatArrayOf(-hw, -hh + ls, hw, -hh, hw + bs, hh, -hw + bs, hh + ls)
            m.setPolyToPoly(src, 0, dst, 0, 4)
        }
        m.postScale(1f, spec.stretch)
        m.postSkew(spec.skewX, spec.skewY)
        m.postRotate(spec.rotation)
        return m
    }

    private fun gradient(spec: ClockSpec, blockW: Float, blockH: Float, from: Int, to: Int): Shader {
        val a = Math.toRadians(spec.gradientAngle.toDouble())
        val dx = cos(a).toFloat()
        val dy = sin(a).toFloat()
        val half = max(blockW, blockH) / 2f * spec.gradientScale
        val shift = spec.gradientOffset * half
        return LinearGradient(
            -dx * half + dx * shift, -dy * half + dy * shift,
            dx * half + dx * shift, dy * half + dy * shift,
            from, to, Shader.TileMode.CLAMP,
        )
    }

    // --- Split-flap -----------------------------------------------------------------

    private fun renderFlip(
        width: Int, height: Int, spec: ClockSpec, digits: String, amPm: String, cal: Calendar, nowMs: Long,
    ): ClockFrame {
        val weekday = DateFormat.format("EEE d MMM", cal).toString().uppercase(Locale.getDefault())
        flip.update(digits, nowMs)

        val scale = (spec.size / 0.16f).coerceIn(0.4f, 2f)
        val boardHeight = flip.measureHeight(width * scale)
        // Centred on spec.y, never running off the top.
        val bottom = (height * spec.y + boardHeight / 2f).coerceAtLeast(boardHeight + height * 0.03f)
        val top = (bottom - boardHeight - height * 0.01f).coerceAtLeast(0f)
        val bandBottom = (bottom + height * 0.005f).coerceAtMost(height.toFloat())
        val band = Bitmap.createBitmap(width, (bandBottom - top).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(band)
        canvas.translate(0f, -top)
        flip.draw(canvas, width, scale, spec.x, bottom, weekday, amPm, nowMs)
        val result = ClockBand(band, top / height, band.height.toFloat() / height)
        return if (spec.layering == Layering.ON_TOP) ClockFrame(null, result) else ClockFrame(result, null)
    }

    // --- Colour helpers -------------------------------------------------------------

    private fun frac(v: Float, size: Int) = (v / size).coerceIn(0f, 1f)

    private fun luma(c: Int) = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)

    private fun mix(a: Int, b: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) * (1 - u) + Color.red(b) * u).toInt(),
            (Color.green(a) * (1 - u) + Color.green(b) * u).toInt(),
            (Color.blue(a) * (1 - u) + Color.blue(b) * u).toInt(),
        )
    }

    /** Brighten (>1) or darken (<1) a colour. */
    private fun scale(c: Int, f: Float) = Color.rgb(
        (Color.red(c) * f).toInt().coerceIn(0, 255),
        (Color.green(c) * f).toInt().coerceIn(0, 255),
        (Color.blue(c) * f).toInt().coerceIn(0, 255),
    )

    private fun withAlpha(c: Int, a: Float) =
        Color.argb((a * 255).toInt().coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

    private fun glowFor(text: Int) =
        if (luma(text) > 140f) Color.argb(150, 0, 0, 0) else Color.argb(130, 255, 255, 255)

    private companion object {
        /** Mean luminance (0..255) above which the picture counts as bright. */
        const val BRIGHT = 150f
        val DARK_TEXT = Color.rgb(20, 20, 20)
    }
}
