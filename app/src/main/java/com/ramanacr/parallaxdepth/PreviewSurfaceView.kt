package com.ramanacr.parallaxdepth

import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Build
import android.util.AttributeSet
import android.util.DisplayMetrics
import android.view.View
import android.view.WindowManager
import kotlin.math.roundToInt

/**
 * The settings preview. It keeps the shape of the phone's full screen
 * (like a small copy of the home screen), so the picture, the clock position
 * and the clock size look exactly as they will on the wallpaper, instead of
 * being cropped to fit a wide panel.
 */
class PreviewSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs) {

    /** Full-screen width / height, portrait. */
    private val aspect: Float = screenAspect(context)
        val w = minOf(a, b).toFloat()
        val h = maxOf(a, b).toFloat()
        if (h > 0f) w / h else 9f / 20f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availW = View.MeasureSpec.getSize(widthMeasureSpec)
        val availH = View.MeasureSpec.getSize(heightMeasureSpec)
        // Largest screen-shaped box that fits the space we're given.
        var w = availW
        var h = (w / aspect).roundToInt()
        if (availH in 1 until h) {
            h = availH
            w = (h * aspect).roundToInt()
        }
        setMeasuredDimension(w, h)
    }

    companion object {
        /** The phone's full-screen width / height in portrait. */
        fun screenAspect(context: Context): Float {
            val wm = context.getSystemService(WindowManager::class.java)
            val (a, b) = if (Build.VERSION.SDK_INT >= 30) {
                val bounds = wm.maximumWindowMetrics.bounds
                bounds.width() to bounds.height()
            } else {
                val m = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(m)
                m.widthPixels to m.heightPixels
            }
            val w = minOf(a, b).toFloat()
            val h = maxOf(a, b).toFloat()
            return if (h > 0f) w / h else 9f / 20f
        }
    }
}
