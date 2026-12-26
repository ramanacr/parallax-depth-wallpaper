package com.ramanacr.parallaxdepth

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small on-device log of what the app did and what went wrong (scene builds
 * and their timings, texture loads and their memory, errors), kept in the
 * app's own files so the user can copy a report from Settings and send it.
 * Nothing leaves the phone unless the user copies it. No photos or personal data.
 */
object Diagnostics {

    private const val FILE = "diagnostics.log"
    private const val MAX_LINES = 300
    private val lock = Any()
    private val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    fun info(context: Context, tag: String, message: String) = write(context, "I", tag, message, null)

    fun error(context: Context, tag: String, message: String, t: Throwable? = null) = write(context, "E", tag, message, t)

    private fun write(context: Context, level: String, tag: String, message: String, t: Throwable?) {
        if (level == "E") Log.e(tag, message, t) else Log.i(tag, message)
        runCatching {
            val line = buildString {
                append(time.format(Date())).append(' ').append(level).append(' ').append(tag).append(": ").append(message)
                if (t != null) append(" — ").append(t.javaClass.simpleName).append(": ").append(t.message?.take(200))
            }
            synchronized(lock) {
                val f = File(context.applicationContext.filesDir, FILE)
                f.appendText(line.replace('\n', ' ') + "\n")
                // Keep it short: trim to the newest lines now and then.
                if (f.length() > MAX_LINES * 160L) {
                    val lines = f.readLines()
                    f.writeText(lines.takeLast(MAX_LINES / 2).joinToString("\n", postfix = "\n"))
                }
            }
        }
    }

    fun recent(context: Context, lines: Int = 80): List<String> = runCatching {
        synchronized(lock) { File(context.applicationContext.filesDir, FILE).takeIf { it.exists() }?.readLines()?.takeLast(lines) }
    }.getOrNull() ?: emptyList()

    fun clear(context: Context) {
        synchronized(lock) { File(context.applicationContext.filesDir, FILE).delete() }
    }

    /** Device facts that matter for this app. */
    fun device(context: Context): List<Pair<String, String>> {
        val am = context.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val prefs = context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)
        return listOf(
            "App" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "Phone" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Memory" to "${mem.totalMem / (1 shl 20)} MB total, app limit ${am.memoryClass} MB" + if (am.isLowRamDevice) ", low-RAM device" else "",
            "GPU texture limit" to (prefs.getInt("gl_max_texture", 0).takeIf { it > 0 }?.let { "$it px" } ?: "not seen yet"),
            "Last wallpaper load" to (prefs.getString("last_load", null) ?: "not seen yet"),
            "3D depth model" to if (DepthEstimator(context).isModelReady) "Depth Anything V2 Small, downloaded" else "not downloaded",
        )
    }

    fun note(context: Context, key: String, value: String) {
        context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE).edit().putString(key, value).apply()
    }

    fun noteInt(context: Context, key: String, value: Int) {
        context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE).edit().putInt(key, value).apply()
    }

    /** Text to paste into a bug report. */
    fun report(context: Context): String = buildString {
        appendLine("Parallax Depth diagnostics")
        for ((k, v) in device(context)) appendLine("$k: $v")
        appendLine()
        appendLine("Recent events:")
        recent(context, 120).forEach { appendLine(it) }
    }
}
