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

    fun render(width: Int, height: Int, fontIndex: Int, colorIndex: Int): Bitmap {
        val fonts = fontOptions(context)
        val font = fonts[fontIndex.coerceIn(fonts.indices)]
        val colors = COLORS[colorIndex.coerceIn(COLORS.indices)]
        val typeface = font.load(context)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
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
        timePaint.textSize = (100f * width * 0.70f / widthAt100).coerceAtMost(height * 0.30f)

        val hoursWidth = timePaint.measureText(hours)
        val totalWidth = timePaint.measureText(sample)
        val left = (width - totalWidth) / 2f
        val timeBaseline = height * 0.40f

        timePaint.color = colors.hours
        canvas.drawText(hours, left, timeBaseline, timePaint)
        timePaint.color = colors.minutes
        canvas.drawText(minutes, left + hoursWidth, timeBaseline, timePaint)

        // Date: centred above the time.
        val ascent = -timePaint.fontMetrics.ascent
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = width * 0.065f
            color = colors.date
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.05f
        }
        canvas.drawText(date, width / 2f, timeBaseline - ascent * 0.92f - datePaint.textSize * 0.4f, datePaint)

        return bitmap
    }

    companion object {
        val COLORS = listOf(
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
