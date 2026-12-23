package com.ramanacr.parallaxdepth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Touch-up for a wallpaper's cut-out. The photo is shown with everything that is
 * *not* subject dimmed; Erase paints parts out of the subject, Restore paints
 * them back in. One finger paints, two fingers zoom and move. Save redoes the
 * cut with the strokes (glow and edges are still worked out automatically).
 */
class CutEditorActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_SCENE = "scene"

        fun open(context: Context, sceneId: String) {
            context.startActivity(Intent(context, CutEditorActivity::class.java).putExtra(EXTRA_SCENE, sceneId))
        }
    }

    private val loader = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val sceneId = intent.getStringExtra(EXTRA_SCENE) ?: return finish()
        val builder = SceneBuilder(this)
        val model = mutableStateOf<CutModel?>(null)
        loader.execute {
            val src = runCatching { builder.loadCutSource(sceneId) }.getOrNull()
            runOnUiThread {
                if (src == null) {
                    Toast.makeText(this, "This wallpaper can't be edited.", Toast.LENGTH_LONG).show()
                    finish()
                } else model.value = CutModel(src)
            }
        }
        setContent {
            AppTheme {
                val m = model.value
                if (m == null) {
                    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Accent)
                    }
                } else {
                    CutEditor(m, onClose = { finish() }, onSave = { save(builder, sceneId, m) })
                }
            }
        }
    }

    private fun save(builder: SceneBuilder, sceneId: String, m: CutModel) {
        m.saving = true
        val settings = WallpaperSettings(this)
        val depth = DepthEstimator(this).takeIf { settings.use3dDepth && it.isModelReady }
        builder.recut(sceneId, m.edits.copyOf(), depth) { result ->
            m.saving = false
            result.onSuccess { hasSubject ->
                // The running wallpaper listens to settings changes: tell it the files changed.
                settings.prefs.edit().putLong(WallpaperSettings.KEY_SCENES_REPAIRED, System.currentTimeMillis()).apply()
                val text = if (hasSubject) "Cut-out saved" else "Saved: no subject left, so the clock is drawn on top"
                Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
                setResult(Activity.RESULT_OK)
                finish()
            }.onFailure {
                Toast.makeText(this, "Couldn't save the cut-out.", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroy() {
        loader.shutdown()
        super.onDestroy()
    }
}

/** Editing state: the photo, the automatic matte, the strokes and their undo history. */
class CutModel(src: SceneBuilder.CutSource) {
    val w = src.photo.width
    val h = src.photo.height
    val photo: ImageBitmap = src.photo.asImageBitmap()
    private val matte = src.matte
    val edits = src.edits

    /** Shows what is not subject, at up to 1080 px wide (enough for the screen). */
    private val scale = min(1f, 1080f / w)
    private val ow = max(1, (w * scale).roundToInt())
    private val oh = max(1, (h * scale).roundToInt())
    private val overlayBitmap: Bitmap = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
    val overlay: ImageBitmap = overlayBitmap.asImageBitmap()

    /** Bumped when the overlay changes, so the canvas redraws. */
    var version by mutableIntStateOf(0)
    var restore by mutableStateOf(false)
    /** Brush size in dp on screen (so it feels the same at any zoom). */
    var brushDp by mutableFloatStateOf(28f)
    var showMask by mutableStateOf(true)
    var saving by mutableStateOf(false)
    var changed by mutableStateOf(false)
    var canUndo by mutableStateOf(false)

    private val undo = ArrayDeque<ByteArray>()
    private var strokeStarted = false

    init { refresh(CutEdits.Box(0, 0, w, h)) }

    fun startStroke() {
        undo.addLast(edits.copyOf())
        while (undo.size > 12) undo.removeFirst()
        strokeStarted = true
        canUndo = true
    }

    fun strokeTo(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float) {
        if (!strokeStarted) return
        refresh(CutEdits.line(edits, w, h, x0, y0, x1, y1, radius, restore))
        changed = true
    }

    fun endStroke() { strokeStarted = false }

    /** A one-finger touch that turned into a pinch: take back what it painted. */
    fun cancelStroke() {
        if (!strokeStarted) return
        strokeStarted = false
        undo()
    }

    fun undo() {
        val prev = undo.removeLastOrNull() ?: return
        prev.copyInto(edits)
        canUndo = undo.isNotEmpty()
        changed = true
        refresh(CutEdits.Box(0, 0, w, h))
    }

    fun clearEdits() {
        startStroke(); strokeStarted = false
        edits.fill(CutEdits.NEUTRAL.toByte())
        changed = true
        refresh(CutEdits.Box(0, 0, w, h))
    }

    /** Recomputes the overlay over [box] (photo pixels). */
    private fun refresh(box: CutEdits.Box) {
        if (box.isEmpty) return
        val ox0 = max(0, floor(box.left * scale).toInt()); val ox1 = min(ow, ceil(box.right * scale).toInt() + 1)
        val oy0 = max(0, floor(box.top * scale).toInt()); val oy1 = min(oh, ceil(box.bottom * scale).toInt() + 1)
        val rw = ox1 - ox0; val rh = oy1 - oy0
        if (rw <= 0 || rh <= 0) return
        val px = IntArray(rw * rh)
        for (oy in 0 until rh) {
            val y = min(h - 1, ((oy0 + oy + 0.5f) / scale).toInt())
            for (ox in 0 until rw) {
                val x = min(w - 1, ((ox0 + ox + 0.5f) / scale).toInt())
                val i = y * w + x
                val a = CutEdits.apply((matte[i].toInt() and 0xFF) / 255f, edits[i])
                // Not subject: dim with a cool tint. Subject: clear.
                val dim = ((1f - a) * 185f).roundToInt()
                px[oy * rw + ox] = (dim shl 24) or 0x0A0E1E
            }
        }
        overlayBitmap.setPixels(px, 0, rw, ox0, oy0, rw, rh)
        version++
    }
}

@Composable
private fun CutEditor(m: CutModel, onClose: () -> Unit, onSave: () -> Unit) {
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    BackHandler { if (m.changed) confirmDiscard = true else onClose() }

    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (m.changed) confirmDiscard = true else onClose() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Edit cut-out", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { m.undo() }, enabled = m.canUndo && !m.saving) { Text("Undo") }
            IconButton(onClick = { confirmReset = true }, enabled = !m.saving) {
                Icon(Icons.Filled.Refresh, contentDescription = "Clear all edits")
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            PaintCanvas(m)
            if (m.saving) {
                Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Accent)
                        Spacer(Modifier.padding(6.dp))
                        Text("Redoing the cut…")
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                "Dimmed = background. One finger paints, two fingers zoom.",
                fontSize = 13.sp, color = Color(0xFFB0B4BE),
            )
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolChip("Erase", !m.restore) { m.restore = false }
                ToolChip("Restore", m.restore) { m.restore = true }
                Spacer(Modifier.weight(1f))
                ToolChip(if (m.showMask) "Hide mask" else "Show mask", false) { m.showMask = !m.showMask }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Brush", fontSize = 14.sp, modifier = Modifier.width(56.dp))
                Slider(
                    value = m.brushDp, onValueChange = { m.brushDp = it }, valueRange = 8f..90f,
                    modifier = Modifier.weight(1f),
                )
            }
            Button(
                onClick = onSave, enabled = !m.saving,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black),
            ) { Text("Save", fontWeight = FontWeight.Bold) }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("Your brush strokes since the last save will be lost.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onClose() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Clear all edits?") },
            text = { Text("The cut-out goes back to the automatic one. You can undo this.") },
            confirmButton = { TextButton(onClick = { m.clearEdits(); confirmReset = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ToolChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(text) },
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = Color.Black),
    )
}

/** The photo, the mask and the brush, with paint, pinch-zoom and pan. */
@Composable
private fun PaintCanvas(m: CutModel) {
    val density = LocalDensity.current
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var cursor by remember { mutableStateOf<Offset?>(null) }

    Canvas(
        Modifier.fillMaxSize().pointerInput(m) {
            fun fit() = min(size.width / m.w.toFloat(), size.height / m.h.toFloat())
            fun center() = Offset(size.width / 2f, size.height / 2f)
            fun toImage(p: Offset): Offset {
                val s = fit() * zoom
                val c = center() + pan
                return Offset((p.x - c.x) / s + m.w / 2f, (p.y - c.y) / s + m.h / 2f)
            }
            fun radius() = with(density) { m.brushDp.dp.toPx() } / (fit() * zoom)

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (m.saving) return@awaitEachGesture
                var painting = true
                var last = toImage(down.position)
                cursor = down.position
                m.startStroke()
                m.strokeTo(last.x, last.y, last.x, last.y, radius())
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size >= 2) {
                        if (painting) { m.cancelStroke(); painting = false; cursor = null }
                        val centroid = event.calculateCentroid()
                        val anchor = toImage(centroid)
                        val newZoom = (zoom * event.calculateZoom()).coerceIn(1f, 10f)
                        val s = fit() * newZoom
                        // Keep the point under the fingers where it is, then follow the pan.
                        pan = centroid - center() - Offset((anchor.x - m.w / 2f) * s, (anchor.y - m.h / 2f) * s) + event.calculatePan()
                        zoom = newZoom
                        if (zoom <= 1.001f) pan = Offset.Zero
                        event.changes.forEach { it.consume() }
                    } else if (painting) {
                        val p = pressed[0].position
                        val now = toImage(p)
                        m.strokeTo(last.x, last.y, now.x, now.y, radius())
                        last = now
                        cursor = p
                        pressed[0].consume()
                    }
                }
                if (painting) m.endStroke()
                cursor = null
            }
        },
    ) {
        m.version // redraw when the overlay changes
        val s = min(size.width / m.w, size.height / m.h) * zoom
        val dw = (m.w * s).roundToInt()
        val dh = (m.h * s).roundToInt()
        val left = (size.width / 2f + pan.x - dw / 2f).roundToInt()
        val top = (size.height / 2f + pan.y - dh / 2f).roundToInt()
        val dstOffset = IntOffset(left, top)
        val dstSize = IntSize(dw, dh)
        drawImage(m.photo, dstOffset = dstOffset, dstSize = dstSize, filterQuality = FilterQuality.Medium)
        if (m.showMask) drawImage(m.overlay, dstOffset = dstOffset, dstSize = dstSize, filterQuality = FilterQuality.Low)
        cursor?.let { c ->
            val r = with(density) { m.brushDp.dp.toPx() }
            val color = if (m.restore) Color(0xFF7CFFB2) else Accent
            drawCircle(Color.Black.copy(alpha = 0.6f), radius = r, center = c, style = Stroke(width = 4f))
            drawCircle(color, radius = r, center = c, style = Stroke(width = 2f))
        }
    }
}
