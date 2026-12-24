package com.ramanacr.parallaxdepth

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FontCatalogTest {

    private val fonts = File("src/main/assets/fonts")

    /** File names of the catalog's bundled fonts (read from the private list). */
    private fun bundledFiles(): List<String> {
        val field = FontCatalog::class.java.getDeclaredField("BUNDLED").apply { isAccessible = true }
        val list = field.get(FontCatalog) as List<*>
        return list.map { f -> f!!.javaClass.getDeclaredField("file").apply { isAccessible = true }.get(f) as String }
    }

    @Test
    fun everyBundledFontExistsWithItsLicence() {
        val files = bundledFiles()
        assertTrue("about a hundred fonts", files.size >= 90)
        for (f in files) {
            assertTrue("missing $f", File(fonts, f).isFile)
            assertTrue("missing licence for $f", File(fonts, "licenses/${f.substringBeforeLast('.')}-OFL.txt").isFile)
        }
        assertTrue("no duplicates", files.toSet().size == files.size)
    }

    @Test
    fun everyFontFileIsInTheCatalog() {
        val files = bundledFiles().toSet()
        val onDisk = fonts.listFiles()!!.filter { it.isFile && it.name.endsWith(".ttf") }.map { it.name }
        for (f in onDisk) assertTrue("$f has no name or category", f in files)
    }
}
