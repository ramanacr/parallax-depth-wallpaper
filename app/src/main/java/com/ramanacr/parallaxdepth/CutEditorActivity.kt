package com.ramanacr.parallaxdepth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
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
 * *not* subject dimmed (or, for a layer, all but that layer); Erase takes parts out of the subject, Restore puts
 * them back in. Things can also be put in layers of their own, each with its own
 * depth ([OwnLayers]). Both work with a brush, with the magic lasso (a loose
 * loop that snaps to the thing inside it, [MagicLasso]) or with the magnetic lasso
 * (a line that sticks to the edge it is drawn along, [MagneticLasso]). One finger paints, two
 * fingers zoom and move. Save redoes the cut (glow and edges are still worked
 * out automatically).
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
        // The app is always dark, so the system bars need light icons in light mode too.
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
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
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                        CutEditor(m, onClose = { finish() }, onSelect = { select(m, it) }, onTool = { use(m, it) }, onSave = { save(builder, sceneId, m) })
                    }
                }
            }
        }
    }

    /** Works out a selection off the main thread and applies it. */
    private fun select(m: CutModel, find: () -> MagicLasso.Selection?) {
        m.finding = true
        loader.execute {
            val found = runCatching(find)
            runOnUiThread {
                m.finding = false
                m.dropLine()
                found.onSuccess {
                    if (it == null) return@onSuccess
                    m.apply(it)
                    if (!it.snapped) Toast.makeText(this, "No clear edge there, so your loop was used as drawn.", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Diagnostics.error(this, "CutEditor", "Lasso failed", it)
                    Toast.makeText(this, "Couldn't select that. Try a smaller loop.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun use(m: CutModel, tool: CutTool) {
        m.dropLine()
        m.tool = tool
        if (tool != CutTool.MAGNETIC || m.magnet != null) return
        // Finding the edges of the whole photo takes a moment, once.
        m.finding = true
        loader.execute {
            val magnet = runCatching { m.makeMagnet() }
            runOnUiThread {
                m.finding = false
                magnet.onSuccess { m.magnet = it }.onFailure {
                    Diagnostics.error(this, "CutEditor", "Magnetic lasso failed", it)
                    m.tool = CutTool.BRUSH
                    Toast.makeText(this, "The magnetic lasso couldn't start.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun save(builder: SceneBuilder, sceneId: String, m: CutModel) {
        m.saving = true
        val settings = WallpaperSettings(this)
        val depth = DepthEstimator(this).takeIf { settings.use3dDepth && it.isModelReady }
        builder.recut(sceneId, m.edits.copyOf(), m.layers.map { OwnLayers.Mask(it.alpha.copyOf(), it.depth) }, depth) { result ->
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

enum class CutTool { BRUSH, MAGIC, MAGNETIC }

/** A layer being edited. The colour only marks it in the editor. */
class EditLayer(val alpha: ByteArray, depth: Float, val color: Color) {
    var depth by mutableFloatStateOf(depth)
}

/** Editing state: the photo, the automatic matte, the strokes, the layers and the undo history. */
class CutModel(src: SceneBuilder.CutSource) {
    val w = src.photo.width
    val h = src.photo.height
    private val bitmap = src.photo
    val photo: ImageBitmap = bitmap.asImageBitmap()
    private val matte = src.matte
    val edits = src.edits
    var layers by mutableStateOf(src.own.mapIndexed { i, m -> EditLayer(m.alpha, m.depth, LAYER_COLORS[i % LAYER_COLORS.size]) })
        private set

    /** Shows what is not subject, at up to 1080 px wide (enough for the screen). */
    private val scale = min(1f, 1080f / w)
    private val ow = max(1, (w * scale).roundToInt())
    private val oh = max(1, (h * scale).roundToInt())
    private val overlayBitmap: Bitmap = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
    val overlay: ImageBitmap = overlayBitmap.asImageBitmap()

    /** Bumped when the overlay changes, so the canvas redraws. */
    var version by mutableIntStateOf(0)
    /** The layer being painted, or null for the subject. */
    var target by mutableStateOf<EditLayer?>(null)
        private set
    /** Paint into the target (Restore, or Add for a layer) rather than out of it. */
    var restore by mutableStateOf(false)
    var tool by mutableStateOf(CutTool.BRUSH)
    /** Brush size in dp on screen (so it feels the same at any zoom). */
    var brushDp by mutableFloatStateOf(28f)
    var showMask by mutableStateOf(true)
    var saving by mutableStateOf(false)
    /** The magnetic lasso, once it has been chosen, and its line so far (x, y pairs in photo pixels). */
    var magnet: MagneticLasso? = null
    var line by mutableStateOf(FloatArray(0))
        private set
    /** The lasso is looking for the thing in the loop. */
    var finding by mutableStateOf(false)
    val busy get() = saving || finding
    var changed by mutableStateOf(false)
    var canUndo by mutableStateOf(false)

    /** A copy of everything an edit can change. */
    private class Step(val edits: ByteArray, val layers: List<EditLayer>, val alphas: List<ByteArray>, val target: EditLayer?)

    private val undo = ArrayDeque<Step>()
    private var strokeStarted = false

    init { refresh(all()) }

    /** Goes over to the subject (null) or a layer. Only that one is shown clear, so the overlay changes. */
    fun edit(layer: EditLayer?) {
        target = layer
        restore = layer != null
        refresh(all())
    }

    private fun all() = CutEdits.Box(0, 0, w, h)

    private fun remember() {
        undo.addLast(Step(edits.copyOf(), layers, layers.map { it.alpha.copyOf() }, target))
        while (undo.size > 3 && undo.sumOf { it.edits.size.toLong() * (1 + it.alphas.size) } > UNDO_BYTES) undo.removeFirst()
        canUndo = true
    }

    fun startStroke() {
        remember()
        strokeStarted = true
    }

    fun strokeTo(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float) {
        if (!strokeStarted) return
        val mark = marker()
        val box = CutEdits.stroke(w, h, x0, y0, x1, y1, radius) { i, s -> mark.mark(i, s) }
        refresh(box)
        changed = true
    }

    private fun marker() = OwnLayers.Marker(edits, layers.map { it.alpha }.toTypedArray(), layers.indexOf(target), restore)

    fun endStroke() { strokeStarted = false }

    /** Off the main thread: what the loop (in photo pixels) selects. */
    fun find(loopX: FloatArray, loopY: FloatArray): MagicLasso.Selection {
        val xs = MagicLasso.reachEdges(loopX, w)
        val ys = MagicLasso.reachEdges(loopY, h)
        val box = MagicLasso.area(xs, ys, w, h)
        val bw = box.right - box.left
        val bh = box.bottom - box.top
        val px = IntArray(bw * bh)
        bitmap.getPixels(px, 0, bw, box.left, box.top, bw, bh)
        // Taken out of something: the thing is part of that. Put in a layer: it is probably part of the cut-out.
        // Restored: it is something the automatic cut missed, so that is no help.
        val from = target?.alpha?.takeIf { !restore }
        // What is in another layer is hidden and stays there, so it is not what is meant.
        val others = layers.filter { it !== target }.map { it.alpha }.toTypedArray()
        val hint = if (target == null && restore) null else ByteArray(bw * bh) {
            val i = (box.top + it / bw) * w + box.left + it % bw
            from?.get(i) ?: if (others.any { a -> a[i] < 0 }) 0 // 128 or more
            else (CutEdits.apply((matte[i].toInt() and 0xFF) / 255f, edits[i]) * 255f).roundToInt().toByte()
        }
        return MagicLasso.select(px, box, xs, ys, hint)
    }

    fun makeMagnet(): MagneticLasso {
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        return MagneticLasso(px, w, h)
    }

    /** Changes the magnetic lasso's line and shows it. */
    inline fun trace(change: MagneticLasso.() -> Unit) {
        val l = magnet ?: return
        l.change()
        showLine()
    }

    fun showLine() { line = magnet?.line() ?: FloatArray(0) }

    fun dropLine() {
        magnet?.clear()
        line = FloatArray(0)
    }

    fun apply(sel: MagicLasso.Selection) {
        remember()
        val mark = marker()
        CutEdits.forSelected(w, sel) { i, s -> mark.mark(i, s) }
        changed = true
        refresh(sel.box)
    }

    fun addLayer() {
        if (layers.size >= OwnLayers.MAX) return
        remember()
        val color = LAYER_COLORS.first { c -> layers.none { it.color == c } }
        val layer = EditLayer(ByteArray(w * h), OwnLayers.NEW_DEPTH, color)
        layers = layers + layer
        edit(layer)
        if (tool == CutTool.BRUSH) tool = CutTool.MAGIC
    }

    fun removeLayer(l: EditLayer) {
        remember()
        layers = layers - l
        target = null
        changed = true
        refresh(all())
    }

    /** A one-finger touch that turned into a pinch: take back what it painted. */
    fun cancelStroke() {
        if (!strokeStarted) return
        strokeStarted = false
        undo()
    }

    fun undo() {
        val prev = undo.removeLastOrNull() ?: return
        prev.edits.copyInto(edits)
        prev.layers.forEachIndexed { k, l -> prev.alphas[k].copyInto(l.alpha) }
        layers = prev.layers
        if (target !in layers) target = prev.target
        canUndo = undo.isNotEmpty()
        changed = true
        refresh(all())
    }

    fun clearEdits() {
        remember()
        edits.fill(CutEdits.NEUTRAL.toByte())
        layers = emptyList()
        target = null
        changed = true
        refresh(all())
    }

    /** Recomputes the overlay over [box] (photo pixels). */
    private fun refresh(box: CutEdits.Box) {
        if (box.isEmpty) return
        val ox0 = max(0, floor(box.left * scale).toInt()); val ox1 = min(ow, ceil(box.right * scale).toInt() + 1)
        val oy0 = max(0, floor(box.top * scale).toInt()); val oy1 = min(oh, ceil(box.bottom * scale).toInt() + 1)
        val rw = ox1 - ox0; val rh = oy1 - oy0
        if (rw <= 0 || rh <= 0) return
        val px = IntArray(rw * rh)
        val alphas = layers.map { it.alpha }.toTypedArray()
        val tints = layers.map { HIDDEN or (mix(it.color.toArgb() shr 16) shl 16) or (mix(it.color.toArgb() shr 8) shl 8) or mix(it.color.toArgb()) }.toIntArray()
        val shown = layers.indexOf(target)
        for (oy in 0 until rh) {
            val y = min(h - 1, ((oy0 + oy + 0.5f) / scale).toInt())
            for (ox in 0 until rw) {
                val x = min(w - 1, ((ox0 + ox + 0.5f) / scale).toInt())
                val i = y * w + x
                val a = if (shown >= 0) (alphas[shown][i].toInt() and 0xFF) / 255f else CutEdits.apply((matte[i].toInt() and 0xFF) / 255f, edits[i])
                // What is being edited: clear. The rest: dimmed with a cool tint, less so while filling
                // a layer, as the things to put in it must be seen. In another layer: hidden, in a hint of its colour.
                val dim = ((1f - a) * if (shown >= 0) 155f else 185f).roundToInt()
                var c = (dim shl 24) or 0x0A0E1E
                for (k in alphas.indices) if (k != shown && alphas[k][i] < 0) c = tints[k] // 128 or more
                px[oy * rw + ox] = c
            }
        }
        overlayBitmap.setPixels(px, 0, rw, ox0, oy0, rw, rh)
        version++
    }

    private companion object {
        /** How much of another layer is covered, and its colour darkened for that. */
        const val HIDDEN = 0xE6 shl 24
        fun mix(c: Int) = (c and 0xFF) / 8 + 4

        val LAYER_COLORS = listOf(Color(0xFF3FA9F5), Color(0xFFE858C8), Color(0xFF58D68D))
        const val UNDO_BYTES = 48L * 1024 * 1024
    }
}

@Composable
private fun CutEditor(m: CutModel, onClose: () -> Unit, onSelect: (() -> MagicLasso.Selection?) -> Unit, onTool: (CutTool) -> Unit, onSave: () -> Unit) {
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    BackHandler { if (m.changed) confirmDiscard = true else onClose() }

    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (m.changed) confirmDiscard = true else onClose() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Edit cut-out", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { m.showMask = !m.showMask }) { Text(if (m.showMask) "Hide mask" else "Show mask") }
            TextButton(onClick = { if (m.line.isNotEmpty()) m.trace { back() } else m.undo() }, enabled = (m.canUndo || m.line.isNotEmpty()) && !m.busy) { Text("Undo") }
            IconButton(onClick = { confirmReset = true }, enabled = !m.busy) {
                Icon(Icons.Filled.Refresh, contentDescription = "Clear all edits")
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            PaintCanvas(m, onSelect)
            if (m.busy) {
                Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Accent)
                        Spacer(Modifier.padding(6.dp))
                        Text(if (m.saving) "Redoing the cut…" else "Finding the edges…")
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 16.dp, vertical = 10.dp)) {
            val layer = m.target
            Text(
                when {
                    m.tool == CutTool.MAGNETIC && m.line.isEmpty() -> "Trace along an edge; the line sticks to it. Two fingers zoom."
                    m.tool == CutTool.MAGNETIC -> "Lift and go on whenever you like. Come back to the start, or tap Done."
                    m.tool == CutTool.MAGIC && layer == null -> "Loop loosely around something to ${if (m.restore) "restore" else "erase"} it. Two fingers zoom."
                    m.tool == CutTool.MAGIC -> "Loop loosely around something to ${if (m.restore) "put it in" else "take it out of"} this layer. Two fingers zoom."
                    else -> if (layer == null) "One finger paints, two fingers zoom. Dimmed = not subject." else "One finger paints, two fingers zoom. Dimmed = not in this layer."
                },
                fontSize = 13.sp, color = Color(0xFFB0B4BE), minLines = 2, maxLines = 2,
            )
            // What is being edited: the subject, or a layer of its own.
            ChipRow {
                ToolChip("Subject", layer == null) { if (!m.busy && layer != null) m.edit(null) }
                m.layers.forEachIndexed { i, l -> ToolChip("Layer ${i + 1}", layer === l, l.color) { if (!m.busy) m.edit(l) } }
                if (m.layers.size < OwnLayers.MAX) ToolChip("+ Layer", false) { if (!m.busy) m.addLayer() }
            }
            ChipRow {
                ToolChip(if (layer == null) "Erase" else "Take out", !m.restore) { if (!m.busy) m.restore = false }
                ToolChip(if (layer == null) "Restore" else "Add", m.restore) { if (!m.busy) m.restore = true }
            }
            ChipRow {
                ToolChip("Brush", m.tool == CutTool.BRUSH) { if (!m.busy) onTool(CutTool.BRUSH) }
                ToolChip("Magic lasso", m.tool == CutTool.MAGIC) { if (!m.busy) onTool(CutTool.MAGIC) }
                ToolChip("Magnetic lasso", m.tool == CutTool.MAGNETIC) { if (!m.busy) onTool(CutTool.MAGNETIC) }
            }
            // Always there with this tool: if it came and went, the photo would move under the finger.
            if (m.tool == CutTool.MAGNETIC) Row {
                TextButton(onClick = { m.dropLine() }, enabled = m.line.isNotEmpty() && !m.busy) { Text("Cancel line") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { m.magnet?.let { l -> onSelect { l.select(0f) } } }, enabled = m.line.isNotEmpty() && !m.busy) { Text("Done") }
            }
            if (m.tool == CutTool.BRUSH) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Brush", fontSize = 14.sp, modifier = Modifier.width(56.dp))
                Slider(
                    value = m.brushDp, onValueChange = { m.brushDp = it }, valueRange = 8f..90f,
                    modifier = Modifier.weight(1f),
                )
            }
            if (layer != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Depth", fontSize = 14.sp, modifier = Modifier.width(56.dp))
                    Slider(
                        value = layer.depth, onValueChange = { layer.depth = it; m.changed = true }, valueRange = 0f..OwnLayers.NEAREST,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            layer.depth < ParallaxRenderer.CLOCK_DEPTH -> "Behind the clock"
                            layer.depth <= OwnLayers.SUBJECT_DEPTH -> "In front of the clock, behind the subject"
                            else -> "In front of the subject"
                        },
                        fontSize = 13.sp, color = Color(0xFFB0B4BE), modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { m.removeLayer(layer) }, enabled = !m.busy) { Text("Delete layer") }
                }
            }
            Button(
                onClick = onSave, enabled = !m.busy,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black),
            ) { Text("Save", fontWeight = FontWeight.Bold) }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("Your changes since the last save will be lost.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onClose() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Clear all edits?") },
            text = { Text("The cut-out goes back to the automatic one, and your layers are removed. You can undo this.") },
            confirmButton = { TextButton(onClick = { m.clearEdits(); confirmReset = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun ToolChip(text: String, selected: Boolean, color: Color = Accent, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(text) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = color, selectedLabelColor = Color.Black,
            labelColor = if (color == Accent) MaterialTheme.colorScheme.onSurfaceVariant else color,
        ),
    )
}

private val MAGNET_REACH = 8.dp
private val LOUPE = 56.dp
private const val LOUPE_ZOOM = 2.5f

/** The photo, the mask and the brush or lasso, with paint, pinch-zoom and pan. */
@Composable
private fun PaintCanvas(m: CutModel, onSelect: (() -> MagicLasso.Selection?) -> Unit) {
    val density = LocalDensity.current
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var cursor by remember { mutableStateOf<Offset?>(null) }
    var loop by remember { mutableStateOf(emptyList<Offset>()) } // on screen
    var loupe by remember { mutableStateOf<Offset?>(null) } // what is enlarged, as the finger covers it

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

            /** How far the magnetic line may go to find an edge: the same on screen at any zoom. */
            fun reach() = MAGNET_REACH.toPx() / (fit() * zoom)

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (m.busy) return@awaitEachGesture
                val lasso = m.tool == CutTool.MAGIC
                val magnetic = m.tool == CutTool.MAGNETIC
                if (magnetic && m.magnet == null) return@awaitEachGesture
                var painting = true
                var last = toImage(down.position)
                if (lasso) loop = listOf(down.position)
                else if (magnetic) {
                    loupe = down.position
                    m.trace { start(last.x, last.y, reach()) }
                } else {
                    cursor = down.position
                    m.startStroke()
                    m.strokeTo(last.x, last.y, last.x, last.y, radius())
                }
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size >= 2) {
                        if (painting) {
                            if (magnetic) m.trace { back() } else if (!lasso) m.cancelStroke()
                            painting = false; cursor = null; loop = emptyList(); loupe = null
                        }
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
                        if (lasso) {
                            if ((p - loop.last()).getDistance() > 4f) loop = loop + p
                            pressed[0].consume()
                            continue
                        }
                        val now = toImage(p)
                        if (magnetic) {
                            m.trace { moveTo(now.x, now.y, reach()) }
                            loupe = p
                            pressed[0].consume()
                            continue
                        }
                        m.strokeTo(last.x, last.y, now.x, now.y, radius())
                        last = now
                        cursor = p
                        pressed[0].consume()
                    }
                }
                if (painting && lasso) {
                    val points = loop.map { toImage(it) }
                    // A tap or a tiny scribble isn't a loop.
                    val span = with(density) { 16.dp.toPx() }
                    if (loop.maxOf { it.x } - loop.minOf { it.x } > span && loop.maxOf { it.y } - loop.minOf { it.y } > span) {
                        onSelect { m.find(FloatArray(points.size) { points[it].x }, FloatArray(points.size) { points[it].y }) }
                    }
                } else if (painting && magnetic) {
                    m.trace { stop() }
                    val l = m.magnet
                    val r = reach()
                    if (l != null && l.closes(2.5f * r)) onSelect { l.select(r) }
                } else if (painting) m.endStroke()
                loop = emptyList()
                cursor = null
                loupe = null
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
        fun DrawScope.picture(thin: Float) {
            drawImage(m.photo, dstOffset = dstOffset, dstSize = dstSize, filterQuality = FilterQuality.Medium)
            if (m.showMask) drawImage(m.overlay, dstOffset = dstOffset, dstSize = dstSize, filterQuality = FilterQuality.Low)
            val line = m.line
            if (line.size >= 2) {
                fun at(i: Int) = Offset(size.width / 2f + pan.x + (line[2 * i] - m.w / 2f) * s, size.height / 2f + pan.y + (line[2 * i + 1] - m.h / 2f) * s)
                val path = Path().apply { at(0).let { moveTo(it.x, it.y) }; for (i in 1 until line.size / 2) at(i).let { lineTo(it.x, it.y) } }
                drawPath(path, Color.Black.copy(alpha = 0.6f), style = Stroke(width = 7f * thin))
                drawPath(path, Accent, style = Stroke(width = 3.5f * thin))
                // Where it began, which is where to come back to.
                drawCircle(Color.Black.copy(alpha = 0.6f), radius = 15f * thin, center = at(0))
                drawCircle(Color.White, radius = 11f * thin, center = at(0))
            }
        }
        picture(1f)
        loupe?.let { f ->
            val r = LOUPE.toPx()
            val gap = 10.dp.toPx()
            // In the corner away from the finger.
            val c = Offset(if (f.x < size.width / 2) size.width - r - gap else r + gap, r + gap)
            val round = Path().apply { addOval(Rect(c, r)) }
            clipPath(round) {
                drawCircle(Color.Black, radius = r, center = c)
                withTransform({ translate(c.x - f.x, c.y - f.y); scale(LOUPE_ZOOM, LOUPE_ZOOM, f) }) { picture(1f / LOUPE_ZOOM) }
            }
            drawCircle(Color.White, radius = r, center = c, style = Stroke(width = 3f))
            drawCircle(Color.White, radius = 5f, center = c, style = Stroke(width = 2f))
        }
        if (loop.size > 1) {
            val path = Path().apply { moveTo(loop[0].x, loop[0].y); loop.drop(1).forEach { lineTo(it.x, it.y) }; close() }
            val dash = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))
            drawPath(path, Color.Black.copy(alpha = 0.6f), style = Stroke(width = 7f))
            drawPath(path, Color.White, style = Stroke(width = 4f, pathEffect = dash))
        }
        cursor?.let { c ->
            val r = with(density) { m.brushDp.dp.toPx() }
            val color = if (m.restore) Color(0xFF7CFFB2) else Accent
            drawCircle(Color.Black.copy(alpha = 0.6f), radius = r, center = c, style = Stroke(width = 4f))
            drawCircle(color, radius = r, center = c, style = Stroke(width = 2f))
        }
    }
}
