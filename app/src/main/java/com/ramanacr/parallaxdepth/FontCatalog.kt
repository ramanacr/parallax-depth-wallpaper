package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Typeface

/**
 * Fonts for the clock and date: a few built-in Android families plus about 95
 * open-licensed (SIL OFL) fonts bundled in assets/fonts (their licences are in
 * assets/fonts/licenses), and any other TTF/OTF dropped there.
 * Ids: "sys:<name>" or "asset:<file>". Favourites and recently used fonts are
 * remembered for the picker.
 */
object FontCatalog {

    enum class Category(val label: String) {
        CONDENSED("Condensed"), BOLD("Bold"), DIGITAL("Digital"), ROUNDED("Rounded"),
        SERIF("Serif"), SCRIPT("Script"), FUN("Fun"),
    }

    data class Entry(val id: String, val label: String, val category: Category)

    const val DEFAULT = "sys:condensed"

    private val SYSTEM = listOf(
        Entry("sys:condensed", "Condensed", Category.CONDENSED),
        Entry("sys:black", "Black", Category.BOLD),
        Entry("sys:thin", "Thin", Category.CONDENSED),
        Entry("sys:serif", "Serif", Category.SERIF),
        Entry("sys:mono", "Mono", Category.DIGITAL),
    )

    private class F(val file: String, val label: String, val category: Category)

    /** The bundled fonts, in picker order. */
    private val BUNDLED = listOf(
        F("Anton.ttf", "Anton", Category.CONDENSED),
        F("BebasNeue.ttf", "Bebas Neue", Category.CONDENSED),
        F("BigShouldersDisplay.ttf", "Big Shoulders", Category.CONDENSED),
        F("LeagueGothic.ttf", "League Gothic", Category.CONDENSED),
        F("Oswald.ttf", "Oswald", Category.CONDENSED),
        F("SixCaps.ttf", "Six Caps", Category.CONDENSED),
        F("Teko.ttf", "Teko", Category.CONDENSED),
        F("AlumniSans.ttf", "Alumni Sans", Category.CONDENSED),
        F("Antonio.ttf", "Antonio", Category.CONDENSED),
        F("ArchivoNarrow.ttf", "Archivo Narrow", Category.CONDENSED),
        F("BarlowCondensed.ttf", "Barlow Condensed", Category.CONDENSED),
        F("FjallaOne.ttf", "Fjalla One", Category.CONDENSED),
        F("Khand.ttf", "Khand", Category.CONDENSED),
        F("LeagueSpartan.ttf", "League Spartan", Category.CONDENSED),
        F("Mohave.ttf", "Mohave", Category.CONDENSED),
        F("PathwayGothicOne.ttf", "Pathway Gothic One", Category.CONDENSED),
        F("Rajdhani.ttf", "Rajdhani", Category.CONDENSED),
        F("SmoochSans.ttf", "Smooch Sans", Category.CONDENSED),
        F("SofiaSansExtraCondensed.ttf", "Sofia Sans Extra Condensed", Category.CONDENSED),
        F("Staatliches.ttf", "Staatliches", Category.CONDENSED),
        F("YanoneKaffeesatz.ttf", "Yanone Kaffeesatz", Category.CONDENSED),
        F("ArchivoBlack.ttf", "Archivo Black", Category.BOLD),
        F("RubikMonoOne.ttf", "Rubik Mono", Category.BOLD),
        F("BlackOpsOne.ttf", "Black Ops One", Category.BOLD),
        F("BricolageGrotesque.ttf", "Bricolage Grotesque", Category.BOLD),
        F("Bungee.ttf", "Bungee", Category.BOLD),
        F("BungeeInline.ttf", "Bungee Inline", Category.BOLD),
        F("BungeeShade.ttf", "Bungee Shade", Category.BOLD),
        F("Chango.ttf", "Chango", Category.BOLD),
        F("ClimateCrisis.ttf", "Climate Crisis", Category.BOLD),
        F("DelaGothicOne.ttf", "Dela Gothic One", Category.BOLD),
        F("FasterOne.ttf", "Faster One", Category.BOLD),
        F("LilitaOne.ttf", "Lilita One", Category.BOLD),
        F("PassionOne.ttf", "Passion One", Category.BOLD),
        F("RacingSansOne.ttf", "Racing Sans One", Category.BOLD),
        F("RammettoOne.ttf", "Rammetto One", Category.BOLD),
        F("Shrikhand.ttf", "Shrikhand", Category.BOLD),
        F("TitanOne.ttf", "Titan One", Category.BOLD),
        F("Audiowide.ttf", "Audiowide", Category.DIGITAL),
        F("MajorMonoDisplay.ttf", "Major Mono", Category.DIGITAL),
        F("Michroma.ttf", "Michroma", Category.DIGITAL),
        F("Orbitron.ttf", "Orbitron", Category.DIGITAL),
        F("VT323.ttf", "VT323", Category.DIGITAL),
        F("Aldrich.ttf", "Aldrich", Category.DIGITAL),
        F("BaiJamjuree.ttf", "Bai Jamjuree", Category.DIGITAL),
        F("ChakraPetch.ttf", "Chakra Petch", Category.DIGITAL),
        F("DotGothic16.ttf", "DotGothic16", Category.DIGITAL),
        F("Doto.ttf", "Doto", Category.DIGITAL),
        F("Exo2.ttf", "Exo 2", Category.DIGITAL),
        F("JetBrainsMono.ttf", "JetBrains Mono", Category.DIGITAL),
        F("NovaSquare.ttf", "Nova Square", Category.DIGITAL),
        F("Oxanium.ttf", "Oxanium", Category.DIGITAL),
        F("ShareTechMono.ttf", "Share Tech Mono", Category.DIGITAL),
        F("Silkscreen.ttf", "Silkscreen", Category.DIGITAL),
        F("SpaceGrotesk.ttf", "Space Grotesk", Category.DIGITAL),
        F("SpaceMono.ttf", "Space Mono", Category.DIGITAL),
        F("Tomorrow.ttf", "Tomorrow", Category.DIGITAL),
        F("TurretRoad.ttf", "Turret Road", Category.DIGITAL),
        F("Wallpoet.ttf", "Wallpoet", Category.DIGITAL),
        F("Righteous.ttf", "Righteous", Category.ROUNDED),
        F("Baloo2.ttf", "Baloo 2", Category.ROUNDED),
        F("Fredoka.ttf", "Fredoka", Category.ROUNDED),
        F("Nunito.ttf", "Nunito", Category.ROUNDED),
        F("Quicksand.ttf", "Quicksand", Category.ROUNDED),
        F("Sniglet.ttf", "Sniglet", Category.ROUNDED),
        F("VarelaRound.ttf", "Varela Round", Category.ROUNDED),
        F("PlayfairDisplay.ttf", "Playfair", Category.SERIF),
        F("BodoniModa.ttf", "Bodoni Moda", Category.SERIF),
        F("Cinzel.ttf", "Cinzel", Category.SERIF),
        F("CormorantGaramond.ttf", "Cormorant Garamond", Category.SERIF),
        F("DMSerifDisplay.ttf", "DM Serif Display", Category.SERIF),
        F("Fraunces.ttf", "Fraunces", Category.SERIF),
        F("Gloock.ttf", "Gloock", Category.SERIF),
        F("LibreCaslonDisplay.ttf", "Libre Caslon Display", Category.SERIF),
        F("PoiretOne.ttf", "Poiret One", Category.SERIF),
        F("Prata.ttf", "Prata", Category.SERIF),
        F("RozhaOne.ttf", "Rozha One", Category.SERIF),
        F("Pacifico.ttf", "Pacifico", Category.SCRIPT),
        F("Bangers.ttf", "Bangers", Category.SCRIPT),
        F("Caveat.ttf", "Caveat", Category.SCRIPT),
        F("DancingScript.ttf", "Dancing Script", Category.SCRIPT),
        F("GreatVibes.ttf", "Great Vibes", Category.SCRIPT),
        F("KaushanScript.ttf", "Kaushan Script", Category.SCRIPT),
        F("Sacramento.ttf", "Sacramento", Category.SCRIPT),
        F("Monoton.ttf", "Monoton", Category.FUN),
        F("AllertaStencil.ttf", "Allerta Stencil", Category.FUN),
        F("BigShouldersStencilDisplay.ttf", "Big Shoulders Stencil Display", Category.FUN),
        F("BungeeHairline.ttf", "Bungee Hairline", Category.FUN),
        F("RubikBeastly.ttf", "Rubik Beastly", Category.FUN),
        F("RubikDistressed.ttf", "Rubik Distressed", Category.FUN),
        F("RubikGlitch.ttf", "Rubik Glitch", Category.FUN),
        F("RubikMoonrocks.ttf", "Rubik Moonrocks", Category.FUN),
        F("RubikWetPaint.ttf", "Rubik Wet Paint", Category.FUN),
        F("SairaStencilOne.ttf", "Saira Stencil One", Category.FUN),
        F("SedgwickAveDisplay.ttf", "Sedgwick Ave Display", Category.FUN),
    )

    private var cached: List<Entry>? = null
    private val typefaces = HashMap<String, Typeface>()

    fun all(context: Context): List<Entry> = cached ?: run {
        val files = (context.assets.list("fonts") ?: emptyArray())
            .filter { it.endsWith(".ttf", true) || it.endsWith(".otf", true) }.toSet()
        val known = BUNDLED.filter { it.file in files }.map { Entry("asset:${it.file}", it.label, it.category) }
        val extra = (files - BUNDLED.map { it.file }.toSet()).sorted()
            .map { Entry("asset:$it", it.substringBeforeLast('.'), Category.BOLD) }
        (SYSTEM + known + extra).also { cached = it }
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

    // Favourites and recents, shared by the clock and date pickers.

    private fun prefs(context: Context) = context.getSharedPreferences("fonts", Context.MODE_PRIVATE)

    fun favourites(context: Context): Set<String> = prefs(context).getStringSet("favourites", emptySet()) ?: emptySet()

    fun toggleFavourite(context: Context, id: String): Set<String> {
        val now = favourites(context).toMutableSet().apply { if (!add(id)) remove(id) }
        prefs(context).edit().putStringSet("favourites", now).apply()
        return now
    }

    fun recent(context: Context): List<String> =
        prefs(context).getString("recent", "")!!.split(',').filter { it.isNotBlank() }

    fun noteUsed(context: Context, id: String) {
        val list = (listOf(id) + recent(context).filter { it != id }).take(MAX_RECENT)
        prefs(context).edit().putString("recent", list.joinToString(",")).apply()
    }

    private const val MAX_RECENT = 12
}
