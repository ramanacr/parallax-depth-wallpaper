package com.ramanacr.parallaxdepth

import android.app.Activity
import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Saved scenes: tap one to use it (its own clock settings come with it),
 * long-press to delete. The built-in sample is always last.
 */
class GalleryActivity : Activity() {

    private lateinit var settings: WallpaperSettings
    private lateinit var grid: GridView
    private var entries = emptyList<SceneStore.Entry>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = WallpaperSettings(this)
        val density = resources.displayMetrics.density

        grid = GridView(this).apply {
            numColumns = 3
            val gap = (8 * density).toInt()
            horizontalSpacing = gap
            verticalSpacing = gap
            setPadding(gap * 2, gap * 2, gap * 2, gap * 2)
            clipToPadding = false
            setOnItemClickListener { _, _, position, _ ->
                settings.switchTo(entries[position].id)
                finish()
            }
            setOnItemLongClickListener { _, _, position, _ ->
                confirmDelete(entries[position])
                true
            }
        }

        val title = TextView(this).apply {
            text = getString(R.string.gallery_title)
            setTextColor(getColor(R.color.text))
            textSize = 20f
            setPadding((20 * density).toInt(), (20 * density).toInt(), 0, 0)
        }
        val hint = TextView(this).apply {
            text = getString(R.string.gallery_hint)
            setTextColor(getColor(R.color.text))
            alpha = 0.7f
            setPadding((20 * density).toInt(), (4 * density).toInt(), 0, 0)
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(getColor(R.color.panel))
            addView(title)
            addView(hint)
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        })
        reload()
    }

    private fun reload() {
        entries = settings.store.list()
        grid.adapter = Adapter()
    }

    private fun confirmDelete(entry: SceneStore.Entry) {
        if (entry.isSample) return
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_scene)
            .setMessage(R.string.delete_scene_message)
            .setPositiveButton(R.string.delete) { _, _ ->
                settings.deleteScene(entry.id)
                reload()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = entries.size
        override fun getItem(position: Int) = entries[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val entry = entries[position]
            val density = resources.displayMetrics.density
            // The grid may not be measured yet, so size cells from the screen width.
            val cellWidth = (resources.displayMetrics.widthPixels - 64 * density) / 3
            val cell = FrameLayout(this@GalleryActivity).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (cellWidth * 2.1f).toInt().coerceAtLeast(1))
                clipToOutline = true
                background = GradientDrawable().apply {
                    cornerRadius = 12 * density
                    setColor(Color.BLACK)
                    if (entry.id == settings.currentScene) setStroke((3 * density).toInt(), getColor(R.color.accent))
                }
                setPadding((3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt())
            }
            val image = ImageView(this@GalleryActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                val thumb = entry.thumb
                if (thumb != null) setImageBitmap(BitmapFactory.decodeFile(thumb.path))
                else setImageResource(R.drawable.wallpaper_thumbnail)
                contentDescription = if (entry.isSample) getString(R.string.sample_scene) else getString(R.string.saved_scene)
            }
            cell.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            if (entry.isSample) {
                cell.addView(TextView(this@GalleryActivity).apply {
                    text = getString(R.string.sample_scene)
                    setTextColor(Color.WHITE)
                    setBackgroundColor(0x88000000.toInt())
                    gravity = Gravity.CENTER
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            }
            return cell
        }
    }
}
