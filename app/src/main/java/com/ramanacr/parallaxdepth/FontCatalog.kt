package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Typeface

/**
 * Fonts for the clock and date: a few built-in Android families plus the
 * open-licensed (SIL OFL) fonts bundled in assets/fonts, and any other
 * TTF/OTF dropped there. Ids: "sys:<name>" or "asset:<file>".
 */
object FontCatalog {

    data class Entry(val id: String, val label: String)

    const val DEFAULT = "sys:condensed"

    private val SYSTEM = listOf(
        Entry("sys:condensed", "Condensed"),
        Entry("sys:black", "Black"),
        Entry("sys:thin", "Thin"),
        Entry("sys:serif", "Serif"),
        Entry("sys:mono", "Mono"),
    )

    /** Display names for the bundled files; others use their file name. */
    private val NAMES = mapOf(
        "SixCaps.ttf" to "Six Caps", "LeagueGothic.ttf" to "League Gothic", "BebasNeue.ttf" to "Bebas Neue",
        "Anton.ttf" to "Anton", "Oswald.ttf" to "Oswald", "Teko.ttf" to "Teko",
        "BigShouldersDisplay.ttf" to "Big Shoulders", "ArchivoBlack.ttf" to "Archivo Black",
        "RubikMonoOne.ttf" to "Rubik Mono", "Orbitron.ttf" to "Orbitron", "Michroma.ttf" to "Michroma",
        "Audiowide.ttf" to "Audiowide", "MajorMonoDisplay.ttf" to "Major Mono", "VT323.ttf" to "VT323",
        "Monoton.ttf" to "Monoton", "Righteous.ttf" to "Righteous", "PlayfairDisplay.ttf" to "Playfair",
        "Pacifico.ttf" to "Pacifico",
    )

    private var cached: List<Entry>? = null
    private val typefaces = HashMap<String, Typeface>()

    fun all(context: Context): List<Entry> = cached ?: run {
        val files = (context.assets.list("fonts") ?: emptyArray())
            .filter { it.endsWith(".ttf", true) || it.endsWith(".otf", true) }
        val ordered = NAMES.keys.filter { it in files } + files.filter { it !in NAMES }.sorted()
        (SYSTEM + ordered.map { Entry("asset:$it", NAMES[it] ?: it.substringBeforeLast('.')) })
            .also { cached = it }
    }

    fun label(context: Context, id: String) = all(context).firstOrNull { it.id == id }?.label ?: "Condensed"

    @Synchronized
    fun typeface(context: Context, id: String): Typeface = typefaces.getOrPut(id) {
        when {
            id.startsWith("asset:") -> runCatching {
                Typeface.createFromAsset(context.assets, "fonts/" + id.removePrefix("asset:"))
            }.getOrNull()
            id == "sys:black" -> Typeface.create("sans-serif-black", Typeface.NORMAL)
            id == "sys:thin" -> Typeface.create("sans-serif-thin", Typeface.NORMAL)
            id == "sys:serif" -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            id == "sys:mono" -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            else -> null
        } ?: Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
}
