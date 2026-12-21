package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.format.DateFormat
import java.util.Date
import java.util.Locale

/** Everything that decides how the clock looks. Equal styles draw the same clock. */
data class ClockStyle(
    val visible: Boolean = true,
    /** Draw the clock over every layer instead of behind the subject. */
    val onTop: Boolean = false,
    val fontIndex: Int = 0,
    /** Index into [ClockOverlay.COLORS]; 0 = Auto. */
    val colorIndex: Int = 0,
    /** Baseline of the time digits, as a fraction of the screen height. */
    val baseline: Float = 0.40f,
    /** For Auto colours: the picture behind the clock is bright, so use dark text. */
    val brightBackground: Boolean = false,
    /** Airport split-flap board instead of plain digits. */
    val splitFlap: Boolean = false,
    /** 1 = normal size; 0.6..1.4. */
    val size: Float = 1f,
)

/** A horizontal strip of the screen holding the clock; [top] and [height] are fractions of the screen height. */
class ClockBand(val bitmap: Bitmap, val top: Float, val height: Float)

/**
 * Draws the date and time onto a transparent, screen-sized bitmap. The renderer
 * puts that bitmap between two image layers, so the foreground can overlap
 * the digits ("depth effect" clock).
 */
class ClockOverlay(private val context: Context) {

    /** Font choices: the built-in Android families plus any TTF/OTF in assets/fonts/. */
    data class FontOption(val label: String, val load: (Context) -> Typeface, val scaleX: Float)

    /** Colour presets: hours, minutes, date. */
    data class ColorOption(val label: String, val hours: Int, val minutes: Int, val date: Int)

    private var fontCache: List<FontOption>? = null
    private val flip = FlipClockDrawer()

    /** True while a split-flap card is moving: the renderer then redraws every frame. */
    fun isAnimating(nowMs: Long) = flip.isAnimating(nowMs)

    /**
     * Draws the clock for a screen of [width] x [height] px, returning only the
     * strip it occupies, so redrawing it every frame during a flip stays cheap.
     */
    fun render(width: Int, height: Int, style: ClockStyle, nowMs: Long): ClockBand =
        if (style.splitFlap) renderFlip(width, height, style, nowMs) else renderDigital(width, height, style)

    private fun renderFlip(width: Int, height: Int, style: ClockStyle, nowMs: Long): ClockBand {
        val now = Date(nowMs)
        val is24h = DateFormat.is24HourFormat(context)
        val digits = DateFormat.format(if (is24h) "HHmm" else "hhmm", now).toString()
        val weekday = DateFormat.format("EEE d MMM", now).toString().uppercase(Locale.getDefault())
        val amPm = if (is24h) "" else DateFormat.format("a", now).toString().uppercase(Locale.getDefault())
        flip.update(digits, nowMs)

        val bottom = height * style.baseline.coerceIn(MIN_BASELINE, MAX_BASELINE)
        val scale = style.size.coerceIn(0.5f, 1.5f)
        val top = (bottom - flip.measureHeight(width * scale) - height * 0.01f).coerceAtLeast(0f)
        val bandBottom = (bottom + height * 0.005f).coerceAtMost(height.toFloat())
        val band = Bitmap.createBitmap(width, (bandBottom - top).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(band)
        canvas.translate(0f, -top)
        flip.draw(canvas, width, scale, bottom, weekday, amPm, nowMs)
        return ClockBand(band, top / height, band.height.toFloat() / height)
    }

    private fun renderDigital(width: Int, height: Int, style: ClockStyle): ClockBand {
        val fonts = fontCache ?: fontOptions(context).also { fontCache = it }
        val font = fonts[style.fontIndex.coerceIn(fonts.indices)]
        val colors = resolveColors(style)
        val typeface = font.load(context)

        val now = Date()

        val is24h = DateFormat.is24HourFormat(context)
        val hours = DateFormat.format(if (is24h) "HH" else "hh", now).toString()
        val minutes = DateFormat.format("mm", now).toString()
        val date = DateFormat.format("EEE, MMM d", now).toString().uppercase(Locale.getDefault())

        // Time: tall digits, hours and minutes in their own colours, filling ~70% of the width.
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textScaleX = font.scaleX
            textSize = 100f
        }
        val sample = hours + minutes
        val widthAt100 = timePaint.measureText(sample)
        val scale = style.size.coerceIn(0.5f, 1.5f)
        timePaint.textSize = (100f * width * 0.70f * scale / widthAt100).coerceAtMost(height * 0.30f * scale)

        val hoursWidth = timePaint.measureText(hours)
        val totalWidth = timePaint.measureText(sample)
        val left = (width - totalWidth) / 2f
        val timeBaseline = height * style.baseline.coerceIn(MIN_BASELINE, MAX_BASELINE)
        val ascent = -timePaint.fontMetrics.ascent
        val dateSize = width * 0.065f * scale
        val dateBaseline = timeBaseline - ascent * 0.92f - dateSize * 0.4f

        // Only the strip from the top of the date to the bottom of the digits.
        val top = (dateBaseline - dateSize * 1.2f).coerceAtLeast(0f)
        val bottom = (timeBaseline + timePaint.fontMetrics.descent).coerceAtMost(height.toFloat())
        val bitmap = Bitmap.createBitmap(width, (bottom - top).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(0f, -top)

        timePaint.color = colors.hours
        canvas.drawText(hours, left, timeBaseline, timePaint)
        timePaint.color = colors.minutes
        canvas.drawText(minutes, left + hoursWidth, timeBaseline, timePaint)

        // Date: centred above the time.
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = dateSize
            color = colors.date
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.05f
        }
        canvas.drawText(date, width / 2f, dateBaseline, datePaint)

        return ClockBand(bitmap, top / height, bitmap.height.toFloat() / height)
    }

    private fun resolveColors(style: ClockStyle): ColorOption {
        val index = style.colorIndex.coerceIn(COLORS.indices)
        if (index != AUTO) return COLORS[index]
        return if (style.brightBackground) AUTO_ON_BRIGHT else AUTO_ON_DARK
    }

    companion object {
        const val MIN_BASELINE = 0.22f
        const val MAX_BASELINE = 0.70f
        private const val AUTO = 0

        private val AUTO_ON_DARK = ColorOption("", 0xFFFFB347.toInt(), Color.WHITE, Color.WHITE)
        private val AUTO_ON_BRIGHT = ColorOption("", 0xFF0B8048.toInt(), 0xFF141414.toInt(), 0xFF141414.toInt())

        val COLORS = listOf(
            ColorOption("Auto colours", 0, 0, 0), // resolved per picture
            ColorOption("White", Color.WHITE, Color.WHITE, Color.WHITE),
            ColorOption("Black", Color.BLACK, Color.BLACK, Color.BLACK),
            ColorOption("Green + black", 0xFF0B8048.toInt(), Color.BLACK, Color.BLACK),
            ColorOption("Amber + white", 0xFFFFB347.toInt(), Color.WHITE, Color.WHITE),
            ColorOption("Sky + white", 0xFF7FC8FF.toInt(), Color.WHITE, 0xFFDDEEFF.toInt()),
        )

        private val BUILT_IN = listOf(
            FontOption("Condensed", { Typeface.create("sans-serif-condensed", Typeface.BOLD) }, 0.80f),
            FontOption("Black", { Typeface.create("sans-serif-black", Typeface.NORMAL) }, 0.85f),
            FontOption("Thin", { Typeface.create("sans-serif-thin", Typeface.NORMAL) }, 0.90f),
            FontOption("Serif", { Typeface.create(Typeface.SERIF, Typeface.BOLD) }, 0.85f),
            FontOption("Mono", { Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }, 0.75f),
        )

        /** Built-in fonts, then any font files dropped into assets/fonts/. */
        fun fontOptions(context: Context): List<FontOption> {
            val custom = (context.assets.list("fonts") ?: emptyArray())
                .filter { it.endsWith(".ttf", true) || it.endsWith(".otf", true) }
                .sorted()
                .map { file ->
                    FontOption(
                        file.substringBeforeLast('.'),
                        { ctx -> Typeface.createFromAsset(ctx.assets, "fonts/$file") },
                        1.0f,
                    )
                }
            return BUILT_IN + custom
        }
    }
}
