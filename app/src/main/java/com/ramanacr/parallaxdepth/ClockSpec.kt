package com.ramanacr.parallaxdepth

import android.graphics.Color
import org.json.JSONObject

enum class ClockKind(val label: String) { DIGITAL("Digital"), SPLIT_FLAP("Split-flap") }

enum class TimeFormat(val label: String, val separator: String, val seconds: Boolean, val stacked: Boolean = false) {
    HHMM("HHMM", "", false),
    COLON("HH:MM", ":", false),
    DOT("HH.MM", ".", false),
    SPACE("HH MM", " ", false),
    SLASH("HH/MM inline", "/", false),
    COLON_SS("HH:MM:SS", ":", true),
    SLASH_SS("HH/MM/SS inline", "/", true),
    STACKED("HH/MM stacked", "", false, stacked = true),
    STACKED_SS("HH/MM/SS stacked", "", true, stacked = true),
}

/** Which parts of the time sit in front of the subject. */
enum class Layering(val label: String) {
    STANDARD("Standard"),
    HOURS_FORWARD("Hours forward"),
    MINUTES_FORWARD("Minutes forward"),
    ON_TOP("All in front"),
}

enum class StrokeTarget(val label: String) { ALL("Default"), HOURS("HH only"), MINUTES("MM only") }

enum class DateStyle(val label: String, val pattern: String) {
    SHORT("Short date", "EEE, MMM d"),
    DAY_MONTH("Day Month", "EEE d MMM"),
    FULL("Full date", "EEEE, d MMMM"),
    MDY("MM/DD/YYYY", "MM/dd/yyyy"),
    DMY("DD.MM.YYYY", "dd.MM.yyyy"),
    ISO("YYYY-MM-DD", "yyyy-MM-dd"),
}

/**
 * Everything the Studio edits about the clock and date, saved per scene.
 * Sizes and positions are fractions of the screen; pixel values (stroke,
 * shadow…) are for a 1080 px wide screen and scaled to the real one.
 */
data class ClockSpec(
    // Basics
    val visible: Boolean = true,
    val kind: ClockKind = ClockKind.DIGITAL,
    /** Digit height, as a fraction of the screen height. */
    val size: Float = 0.16f,
    /** Centre of the time, fractions of width / height. */
    val x: Float = 0.5f,
    val y: Float = 0.30f,

    // Typography
    val format: TimeFormat = TimeFormat.HHMM,
    val layering: Layering = Layering.STANDARD,
    val font: String = FontCatalog.DEFAULT,
    val letterSpacing: Float = 0f,
    /** Line height of stacked formats: 1 = normal, less overlaps the lines, more spreads them. */
    val lineSpacing: Float = 1f,
    /** Pick light or dark from the picture behind the clock. */
    val autoColor: Boolean = true,
    val color: Int = Color.WHITE,
    /** Minutes (and seconds) colour; null = same as [color]. Also the gradient's end. */
    val secondaryColor: Int? = null,
    val gradient: Boolean = false,
    val gradientAngle: Float = 0f,
    val gradientScale: Float = 1f,
    val gradientOffset: Float = 0f,

    // Effects
    val opacity: Float = 1f,
    val atmosphere: Boolean = false,
    val atmosphereOpacity: Float = 0.9f,
    val atmosphereAmount: Float = 0.5f,
    val atmosphereLuma: Float = 1.2f,
    val edge: Boolean = false,
    val edgeWidth: Float = 6f,
    val edgeGlow: Float = 0f,
    val edgeLuma: Float = 1.6f,
    val shadow: Boolean = false,
    val shadowX: Float = 0f,
    val shadowY: Float = 6f,
    val shadowBlur: Float = 12f,
    val shadowColor: Int = Color.BLACK,
    val shadowOpacity: Float = 0.6f,
    val stroke: Boolean = false,
    val strokeWidth: Float = 4f,
    val strokeColor: Int = Color.BLACK,
    val strokeTarget: StrokeTarget = StrokeTarget.ALL,
    val fillAndStroke: Boolean = true,

    // Transform
    val rotation: Float = 0f,
    val stretch: Float = 1f,
    val skewX: Float = 0f,
    val skewY: Float = 0f,
    val bottomSkew: Float = 0f,
    val leftSkew: Float = 0f,

    // Date
    val dateVisible: Boolean = true,
    val dateStyle: DateStyle = DateStyle.SHORT,
    val dateFont: String = FontCatalog.DEFAULT,
    val dateSize: Float = 0.026f,
    val dateX: Float = 0.5f,
    val dateY: Float = 0.20f,
    val dateRotation: Float = 0f,
    val dateAutoColor: Boolean = true,
    val dateColor: Int = Color.WHITE,
    val dateAllCaps: Boolean = true,
) {
    fun toJson(): String = JSONObject().apply {
        put("visible", visible); put("kind", kind.name); put("size", size.d); put("x", x.d); put("y", y.d)
        put("format", format.name); put("layering", layering.name); put("font", font)
        put("letterSpacing", letterSpacing.d); put("lineSpacing", lineSpacing.d); put("autoColor", autoColor); put("color", color)
        if (secondaryColor != null) put("secondaryColor", secondaryColor)
        put("gradient", gradient); put("gradientAngle", gradientAngle.d)
        put("gradientScale", gradientScale.d); put("gradientOffset", gradientOffset.d)
        put("opacity", opacity.d)
        put("atmosphere", atmosphere); put("atmosphereOpacity", atmosphereOpacity.d)
        put("atmosphereAmount", atmosphereAmount.d); put("atmosphereLuma", atmosphereLuma.d)
        put("edge", edge); put("edgeWidth", edgeWidth.d); put("edgeGlow", edgeGlow.d); put("edgeLuma", edgeLuma.d)
        put("shadow", shadow); put("shadowX", shadowX.d); put("shadowY", shadowY.d)
        put("shadowBlur", shadowBlur.d); put("shadowColor", shadowColor); put("shadowOpacity", shadowOpacity.d)
        put("stroke", stroke); put("strokeWidth", strokeWidth.d); put("strokeColor", strokeColor)
        put("strokeTarget", strokeTarget.name); put("fillAndStroke", fillAndStroke)
        put("rotation", rotation.d); put("stretch", stretch.d); put("skewX", skewX.d); put("skewY", skewY.d)
        put("bottomSkew", bottomSkew.d); put("leftSkew", leftSkew.d)
        put("dateVisible", dateVisible); put("dateStyle", dateStyle.name); put("dateFont", dateFont)
        put("dateSize", dateSize.d); put("dateX", dateX.d); put("dateY", dateY.d); put("dateRotation", dateRotation.d)
        put("dateAutoColor", dateAutoColor); put("dateColor", dateColor); put("dateAllCaps", dateAllCaps)
    }.toString()

    companion object {
        private val Float.d get() = toDouble()

        fun fromJson(json: String?): ClockSpec {
            if (json.isNullOrBlank()) return ClockSpec()
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return ClockSpec()
            val d = ClockSpec()
            fun f(k: String, def: Float) = o.optDouble(k, def.toDouble()).toFloat()
            fun b(k: String, def: Boolean) = o.optBoolean(k, def)
            fun i(k: String, def: Int) = o.optInt(k, def)
            fun s(k: String, def: String) = o.optString(k, def)
            return ClockSpec(
                visible = b("visible", d.visible),
                kind = enumOr(s("kind", ""), d.kind),
                size = f("size", d.size), x = f("x", d.x), y = f("y", d.y),
                format = enumOr(s("format", ""), d.format),
                layering = enumOr(s("layering", ""), d.layering),
                font = s("font", d.font),
                letterSpacing = f("letterSpacing", d.letterSpacing),
                lineSpacing = f("lineSpacing", d.lineSpacing),
                autoColor = b("autoColor", d.autoColor), color = i("color", d.color),
                secondaryColor = if (o.has("secondaryColor")) o.optInt("secondaryColor") else null,
                gradient = b("gradient", d.gradient), gradientAngle = f("gradientAngle", d.gradientAngle),
                gradientScale = f("gradientScale", d.gradientScale), gradientOffset = f("gradientOffset", d.gradientOffset),
                opacity = f("opacity", d.opacity),
                atmosphere = b("atmosphere", d.atmosphere), atmosphereOpacity = f("atmosphereOpacity", d.atmosphereOpacity),
                atmosphereAmount = f("atmosphereAmount", d.atmosphereAmount), atmosphereLuma = f("atmosphereLuma", d.atmosphereLuma),
                edge = b("edge", d.edge), edgeWidth = f("edgeWidth", d.edgeWidth),
                edgeGlow = f("edgeGlow", d.edgeGlow), edgeLuma = f("edgeLuma", d.edgeLuma),
                shadow = b("shadow", d.shadow), shadowX = f("shadowX", d.shadowX), shadowY = f("shadowY", d.shadowY),
                shadowBlur = f("shadowBlur", d.shadowBlur), shadowColor = i("shadowColor", d.shadowColor),
                shadowOpacity = f("shadowOpacity", d.shadowOpacity),
                stroke = b("stroke", d.stroke), strokeWidth = f("strokeWidth", d.strokeWidth),
                strokeColor = i("strokeColor", d.strokeColor),
                strokeTarget = enumOr(s("strokeTarget", ""), d.strokeTarget),
                fillAndStroke = b("fillAndStroke", d.fillAndStroke),
                rotation = f("rotation", d.rotation), stretch = f("stretch", d.stretch),
                skewX = f("skewX", d.skewX), skewY = f("skewY", d.skewY),
                bottomSkew = f("bottomSkew", d.bottomSkew), leftSkew = f("leftSkew", d.leftSkew),
                dateVisible = b("dateVisible", d.dateVisible),
                dateStyle = enumOr(s("dateStyle", ""), d.dateStyle),
                dateFont = s("dateFont", d.dateFont), dateSize = f("dateSize", d.dateSize),
                dateX = f("dateX", d.dateX), dateY = f("dateY", d.dateY), dateRotation = f("dateRotation", d.dateRotation),
                dateAutoColor = b("dateAutoColor", d.dateAutoColor), dateColor = i("dateColor", d.dateColor),
                dateAllCaps = b("dateAllCaps", d.dateAllCaps),
            )
        }

        private inline fun <reified E : Enum<E>> enumOr(name: String, def: E): E =
            enumValues<E>().firstOrNull { it.name == name } ?: def
    }
}

/** App-wide clock options from Settings. */
data class TimeOptions(
    /** 0 = follow the phone, 1 = 12-hour, 2 = 24-hour. */
    val hourMode: Int = 0,
    val leadingZero: Boolean = true,
)

/** The parts of a time string, so each can be coloured, stroked or layered on its own. */
enum class TimeRole { HOURS, MINUTES, SECONDS, SEPARATOR }

data class TimeToken(val text: String, val role: TimeRole)

/** Pure time-text helpers (no Android), shared by the painter and unit tests. */
object TimeText {

    /** Hour digits for [hourOfDay] 0..23. */
    fun hours(hourOfDay: Int, is24: Boolean, leadingZero: Boolean): String {
        var h = hourOfDay
        if (!is24) { h %= 12; if (h == 0) h = 12 }
        return if (leadingZero) h.toString().padStart(2, '0') else h.toString()
    }

    fun twoDigits(n: Int) = n.toString().padStart(2, '0')

    /** Lines of tokens for a format: one line, or HH over MM (over SS) when stacked. */
    fun lines(format: TimeFormat, hh: String, mm: String, ss: String): List<List<TimeToken>> {
        if (format.stacked) {
            return buildList {
                add(listOf(TimeToken(hh, TimeRole.HOURS)))
                add(listOf(TimeToken(mm, TimeRole.MINUTES)))
                if (format.seconds) add(listOf(TimeToken(ss, TimeRole.SECONDS)))
            }
        }
        val sep = format.separator
        return listOf(buildList {
            add(TimeToken(hh, TimeRole.HOURS))
            if (sep.isNotEmpty()) add(TimeToken(sep, TimeRole.SEPARATOR))
            add(TimeToken(mm, TimeRole.MINUTES))
            if (format.seconds) {
                add(TimeToken(sep, TimeRole.SEPARATOR))
                add(TimeToken(ss, TimeRole.SECONDS))
            }
        })
    }

    /** Whether a token goes in front of the subject for a layering choice. */
    fun inFront(layering: Layering, role: TimeRole): Boolean = when (layering) {
        Layering.ON_TOP -> true
        Layering.HOURS_FORWARD -> role == TimeRole.HOURS
        Layering.MINUTES_FORWARD -> role == TimeRole.MINUTES
        Layering.STANDARD -> false
    }
}

/**
 * Converts the clock settings of Parallax Depth 1.0.0 (separate keys per scene)
 * into a [ClockSpec], so existing scenes keep their look after the update.
 */
object LegacyClock {

    fun toSpec(old: Map<String, *>): ClockSpec {
        val d = ClockSpec()
        val factor = 0.6f + 0.8f * ((old["clock_size"] as? Int) ?: 50) / 100f
        val size = 0.16f * factor
        val position = (old["clock_position"] as? Int) ?: 37
        val baseline = 0.22f + 0.48f * position / 100f
        val y = (baseline - size / 2f).coerceIn(0.05f, 0.95f)
        val showClock = (old["show_clock"] as? Boolean) ?: true
        val font = when ((old["clock_font"] as? Int) ?: 0) {
            1 -> "sys:black"
            2 -> "sys:thin"
            3 -> "sys:serif"
            4 -> "sys:mono"
            else -> "sys:condensed"
        }
        // 1.0.0 colour presets: Auto, White, Black, Green+black, Amber+white, Sky+white.
        val preset: Pair<Int, Int>? = when ((old["clock_color"] as? Int) ?: 0) {
            1 -> WHITE to WHITE
            2 -> BLACK to BLACK
            3 -> 0xFF0B8048.toInt() to BLACK
            4 -> 0xFFFFB347.toInt() to WHITE
            5 -> 0xFF7FC8FF.toInt() to WHITE
            else -> null
        }
        return d.copy(
            visible = showClock,
            dateVisible = showClock,
            kind = if ((old["clock_type"] as? Int) == 1) ClockKind.SPLIT_FLAP else ClockKind.DIGITAL,
            size = size,
            x = ((old["clock_x"] as? Int) ?: 50) / 100f,
            y = y,
            font = font,
            dateFont = font,
            layering = if ((old["subject_in_front"] as? Boolean) == false) Layering.ON_TOP else Layering.STANDARD,
            autoColor = preset == null,
            color = preset?.first ?: d.color,
            secondaryColor = preset?.let { if (it.second != it.first) it.second else null },
            dateAutoColor = preset == null,
            dateColor = preset?.second ?: d.dateColor,
            dateSize = 0.026f * factor,
            dateX = ((old["clock_x"] as? Int) ?: 50) / 100f,
            dateY = (y - size / 2f - 0.035f).coerceIn(0.03f, 0.95f),
        )
    }

    /** True when a scene's settings came from 1.0.0 and have no spec yet. */
    fun hasLegacyKeys(old: Map<String, *>) =
        listOf("clock_position", "clock_type", "clock_font", "clock_color", "clock_size").any { it in old }

    private const val WHITE = -0x1 // 0xFFFFFFFF
    private const val BLACK = -0x1000000 // 0xFF000000
}
