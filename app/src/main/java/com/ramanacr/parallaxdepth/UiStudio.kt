@file:OptIn(ExperimentalMaterial3Api::class)

package com.ramanacr.parallaxdepth

import android.annotation.SuppressLint
import android.content.Intent
import android.widget.Toast
import android.opengl.GLSurfaceView
import android.os.PowerManager
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val TABS = listOf("Basics", "Atmosphere", "Typography", "Effects", "Transform", "Date", "Date settings")

@Composable
fun StudioScreen(state: AppState) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    var confirmReset by remember { mutableStateOf(false) }
    val screenHeight = LocalConfiguration.current.screenHeightDp

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        // Header: title, full-screen preview, reset.
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Studio", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            HeaderButton("Edit cut-out", icon = Icons.Filled.Edit) {
                val scene = SceneStore(context).get(state.currentScene)
                when {
                    scene == null || scene.isSample ->
                        Toast.makeText(context, "Add one of your photos to edit its cut-out.", Toast.LENGTH_LONG).show()
                    !scene.canEditCut ->
                        Toast.makeText(context, "This wallpaper was made before cut-out editing. Add the photo again to edit it.", Toast.LENGTH_LONG).show()
                    else -> CutEditorActivity.open(context, scene.id)
                }
            }
            Spacer(Modifier.width(8.dp))
            HeaderButton("Full-screen preview") {
                context.startActivity(Intent(context, FullPreviewActivity::class.java))
            }
            Spacer(Modifier.width(8.dp))
            HeaderButton("Reset style", reset = true) { confirmReset = true }
        }

        // Preview in the screen's own shape; tap the handle to make it smaller or bigger.
        val previewHeight = (screenHeight * if (expanded) 0.42f else 0.2f).dp
        Box(Modifier.fillMaxWidth().height(previewHeight).padding(top = 8.dp), contentAlignment = Alignment.Center) {
            LivePreview(state, Modifier.fillMaxHeight().aspectRatio(PreviewSurfaceView.screenAspect(context)))
        }
        Box(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(width = 44.dp, height = 5.dp).clip(CircleShape).background(Color(0xFF555A66)))
        }

        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp, containerColor = Panel) {
            TABS.forEachIndexed { i, title ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title, fontSize = 15.sp) })
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().background(Panel).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            when (tab) {
                0 -> BasicsTab(state)
                1 -> AtmosphereTab(state)
                2 -> TypographyTab(state)
                3 -> EffectsTab(state)
                4 -> TransformTab(state)
                5 -> DateTab(state)
                else -> DateSettingsTab(state)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset style?") },
            text = { Text("Fonts, colours, effects and transforms go back to the defaults for this picture. The time and date stay where they are.") },
            confirmButton = { TextButton(onClick = { state.resetStyle(); confirmReset = false }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HeaderButton(
    description: String,
    reset: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(44.dp).border(1.dp, Accent.copy(alpha = 0.5f), CircleShape),
        colors = IconButtonDefaults.iconButtonColors(containerColor = Accent.copy(alpha = 0.12f), contentColor = Accent),
    ) {
        Icon(icon ?: if (reset) Icons.Filled.Refresh else Icons.Filled.PlayArrow, contentDescription = description)
    }
}

/** The wallpaper renderer in a GL view, paused with the screen and drawing only when something changes. */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun LivePreview(state: AppState, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var view by remember { mutableStateOf<GLSurfaceView?>(null) }

    AndroidView(
        // On Android 11 and older a surface view clears all of the canvas it is drawn on, not only
        // its own place: without the clip, everything drawn before it (the header) disappears.
        modifier = modifier.clipToBounds(),
        factory = { ctx ->
            PreviewSurfaceView(ctx).apply {
                setEGLContextClientVersion(2)
                preserveEGLContextOnPause = true
                setRenderer(state.renderer)
                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                setOnTouchListener { v, e -> state.onPreviewTouch(e, v.width, v.height); true }
                contentDescription = "Wallpaper preview. Drag to move the time or the date."
            }.also { view = it }
        },
    )

    DisposableEffect(lifecycle, view) {
        val v = view ?: return@DisposableEffect onDispose { }
        val driver = FrameDriver(state.renderer::wantsFrame) { v.requestRender() }
        var running = false
        fun start() {
            if (running) return
            running = true
            val saver = context.getSystemService(PowerManager::class.java).isPowerSaveMode
            driver.maxFps = state.settings.maxFps(saver)
            state.tilt.start(lowPower = saver)
            v.onResume()
            driver.start()
        }
        fun stop() {
            if (!running) return
            running = false
            driver.stop()
            v.onPause()
            state.tilt.stop()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> start()
                Lifecycle.Event.ON_PAUSE -> stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            stop()
        }
    }
}

// --- Tabs -----------------------------------------------------------------------------

private val D = ClockSpec()

@Composable
private fun BasicsTab(state: AppState) {
    val s = state.spec
    Section {
        SwitchRow("Show time", s.visible) { v -> state.updateSpec { it.copy(visible = v) } }
        SliderRow("Font size", s.size, 0.03f..0.40f, D.size, ::pct) { v -> state.updateSpec { it.copy(size = v) } }
        SliderRow("Horizontal position", s.x, 0f..1f, D.x, ::pct0) { v -> state.updateSpec { it.copy(x = v) } }
        SliderRow("Vertical position", s.y, 0f..1f, D.y, ::pct0) { v -> state.updateSpec { it.copy(y = v) } }
    }
    Section(note = "How much the picture moves as you tilt the phone. Saved for this picture.") {
        SliderRow("3D depth intensity", state.intensity / 100f, 0f..1f, 0.6f, ::pct0) { v ->
            state.updateIntensity((v * 100).roundToInt())
        }
    }
    Section(note = "The depth that stays still while you tilt (point of view). Nearer parts move one way, farther parts the other. Saved for this picture.") {
        val presets = listOf(0 to "Background still", WallpaperSettings.DEFAULT_FOCUS to "Balanced", 100 to "Subject still")
        val chosen: Pair<Int, String>? = presets.firstOrNull { it.first == state.focus }
        ChipRow<Pair<Int, String>?>("Pivot", presets, chosen, { it?.second ?: "" }) { p -> p?.let { state.updateFocus(it.first) } }
        SliderRow("Pivot depth", state.focus / 100f, 0f..1f, WallpaperSettings.DEFAULT_FOCUS / 100f, ::pivotLabel) { v ->
            state.updateFocus((v * 100).roundToInt())
        }
    }
    Hint("Tip: drag the time or the date on the preview to move it.")
}

/** Live effects drawn between the picture's depth layers. */
@Composable
private fun AtmosphereTab(state: AppState) {
    val e = state.effect
    var pickColor by remember { mutableStateOf(false) }
    Section(note = "Particles drawn between the layers of your picture: behind your subject, around it or in front. Tilt the phone and they move with the depth; tilt sideways and the wind follows. Saved for this picture.") {
        ChipRow("Effect", EffectKind.entries, e.kind, { it.label }) { k -> state.updateEffect { it.copy(kind = k) } }
    }
    if (e.kind != EffectKind.NONE) {
        Section {
            ChipRow("Where", EffectPlace.entries, e.place, { it.label }) { p -> state.updateEffect { it.copy(place = p) } }
            SliderRow("Amount", e.amount, 0.05f..1f, 0.5f, ::pct0) { v -> state.updateEffect { it.copy(amount = v) } }
            SliderRow("Speed", e.speed, 0f..1f, 0.5f, ::pct0) { v -> state.updateEffect { it.copy(speed = v) } }
            SliderRow("Size", e.size, 0f..1f, 0.5f, ::pct0) { v -> state.updateEffect { it.copy(size = v) } }
            ColorRow("Colour", e.color, "${e.kind.label} default") { pickColor = true }
        }
        Hint("With battery saver on, effects stay on screen but stop moving.")
    }
    if (pickColor) {
        ColorPickerDialog(
            title = "Effect colour", initial = e.color ?: e.kind.defaultColor, allowClear = true,
            onDismiss = { pickColor = false },
        ) { choice ->
            // Clear goes back to the effect's own colour.
            val c = (choice as? ColorChoice.Pick)?.color
            state.updateEffect { it.copy(color = c) }
            pickColor = false
        }
    }
}

/** Pivot slider value: which end stays still, or the depth in between. */
private fun pivotLabel(v: Float): String = when {
    v <= 0.05f -> "Background"
    v >= 0.95f -> "Subject"
    else -> "${(v * 100).roundToInt()}%"
}

@Composable
private fun TypographyTab(state: AppState) {
    val context = LocalContext.current
    val s = state.spec
    var fontPicker by remember { mutableStateOf(false) }
    var colorFor by remember { mutableStateOf<String?>(null) }
    val sample = remember(s.format) { timeSample(s.format) }

    Section {
        ChipRow("Clock type", ClockKind.values().toList(), s.kind, { it.label }) { v -> state.updateSpec { it.copy(kind = v) } }
        if (s.kind == ClockKind.DIGITAL) {
            ChipRow("Clock style", TimeFormat.values().toList(), s.format, { it.label }) { v -> state.updateSpec { it.copy(format = v) } }
        }
        val layerings = if (s.kind == ClockKind.DIGITAL) Layering.values().toList() else listOf(Layering.STANDARD, Layering.ON_TOP)
        ChipRow("Depth layering", layerings, s.layering, { if (s.kind == ClockKind.DIGITAL) it.label else if (it == Layering.STANDARD) "Behind subject" else "In front" }) { v ->
            state.updateSpec { it.copy(layering = v) }
        }
    }
    if (s.kind == ClockKind.SPLIT_FLAP) {
        Hint("The split-flap board has its own look. Size and position are in Basics; fonts, colours and effects apply to the digital clock.")
        return
    }
    Section {
        val family = remember(s.font) { FontFamily(FontCatalog.typeface(context, s.font)) }
        FontRow("Font family", FontCatalog.label(context, s.font), sample = {
            Text(sample, fontFamily = family, fontSize = 36.sp, maxLines = 1)
        }) { fontPicker = true }
        SliderRow("Letter spacing", s.letterSpacing, -0.2f..0.5f, D.letterSpacing, ::num) { v -> state.updateSpec { it.copy(letterSpacing = v) } }
        if (s.format.stacked) {
            SliderRow("Line spacing", s.lineSpacing, 0.6f..1.6f, D.lineSpacing, ::num) { v -> state.updateSpec { it.copy(lineSpacing = v) } }
        }
    }
    Section(note = if (s.gradient) "The time uses a gradient from the font colour to the secondary colour." else "Hours use the font colour, minutes the secondary colour.") {
        ColorRow("Font colour", if (s.autoColor) null else s.color, "Auto") { colorFor = "primary" }
        ColorRow("Secondary colour", s.secondaryColor, "None") { colorFor = "secondary" }
        SwitchRow("Enable gradient", s.gradient) { v -> state.updateSpec { it.copy(gradient = v) } }
        if (s.gradient) {
            SliderRow("Gradient angle", s.gradientAngle, 0f..360f, D.gradientAngle, ::deg) { v -> state.updateSpec { it.copy(gradientAngle = v) } }
            SliderRow("Gradient scale", s.gradientScale, 0.2f..3f, D.gradientScale, ::times) { v -> state.updateSpec { it.copy(gradientScale = v) } }
            SliderRow("Gradient offset", s.gradientOffset, -1f..1f, D.gradientOffset, ::num) { v -> state.updateSpec { it.copy(gradientOffset = v) } }
        }
    }

    if (fontPicker) {
        FontPickerDialog("Clock font", s.font, sample, onDismiss = { fontPicker = false }) { id ->
            state.updateSpec { it.copy(font = id) }
            fontPicker = false
        }
    }
    colorFor?.let { which ->
        val primary = which == "primary"
        ColorPickerDialog(
            title = if (primary) "Font colour" else "Secondary colour",
            initial = if (primary) s.color else (s.secondaryColor ?: s.color),
            allowAuto = primary,
            allowClear = !primary,
            onDismiss = { colorFor = null },
        ) { choice ->
            state.updateSpec { cur ->
                when {
                    primary && choice is ColorChoice.Auto -> cur.copy(autoColor = true)
                    primary && choice is ColorChoice.Pick -> cur.copy(autoColor = false, color = choice.color)
                    !primary && choice is ColorChoice.Clear -> cur.copy(secondaryColor = null)
                    !primary && choice is ColorChoice.Pick -> cur.copy(secondaryColor = choice.color)
                    else -> cur
                }
            }
            colorFor = null
        }
    }
}

@Composable
private fun EffectsTab(state: AppState) {
    val s = state.spec
    var colorFor by remember { mutableStateOf<String?>(null) }
    if (s.kind == ClockKind.SPLIT_FLAP) {
        Hint("Effects apply to the digital clock. Switch the clock type in Typography.")
        return
    }

    Section {
        SliderRow("Text opacity", s.opacity, 0f..1f, D.opacity, ::pct0) { v -> state.updateSpec { it.copy(opacity = v) } }
    }
    Section("Atmospheric depth", note = "Tints the time with the colours of the picture behind it, as if it sat in the scene.") {
        SwitchRow("Enable atmospheric depth", s.atmosphere) { v -> state.updateSpec { it.copy(atmosphere = v) } }
        if (s.atmosphere) {
            SliderRow("Opacity", s.atmosphereOpacity, 0f..1f, D.atmosphereOpacity, ::pct0) { v -> state.updateSpec { it.copy(atmosphereOpacity = v) } }
            SliderRow("Amount", s.atmosphereAmount, 0f..1f, D.atmosphereAmount, ::pct0) { v -> state.updateSpec { it.copy(atmosphereAmount = v) } }
            SliderRow("Luma", s.atmosphereLuma, 0.3f..3f, D.atmosphereLuma, ::times) { v -> state.updateSpec { it.copy(atmosphereLuma = v) } }
        }
    }
    Section("Adaptive edge stroke", note = "The outline colour is sampled from the picture behind the time.") {
        SwitchRow("Enable edge stroke", s.edge) { v -> state.updateSpec { it.copy(edge = v) } }
        if (s.edge) {
            SliderRow("Edge width", s.edgeWidth, 0f..30f, D.edgeWidth, ::px) { v -> state.updateSpec { it.copy(edgeWidth = v) } }
            SliderRow("Glow intensity", s.edgeGlow, 0f..20f, D.edgeGlow, { String.format(Locale.US, "%.1f", it) }) { v -> state.updateSpec { it.copy(edgeGlow = v) } }
            SliderRow("Luma", s.edgeLuma, 0.3f..3f, D.edgeLuma, ::times) { v -> state.updateSpec { it.copy(edgeLuma = v) } }
        }
    }
    Section("Text shadow") {
        SwitchRow("Enable shadow", s.shadow) { v -> state.updateSpec { it.copy(shadow = v) } }
        if (s.shadow) {
            SliderRow("Shadow offset X", s.shadowX, -40f..40f, D.shadowX, ::px) { v -> state.updateSpec { it.copy(shadowX = v) } }
            SliderRow("Shadow offset Y", s.shadowY, -40f..40f, D.shadowY, ::px) { v -> state.updateSpec { it.copy(shadowY = v) } }
            SliderRow("Shadow blur", s.shadowBlur, 0f..60f, D.shadowBlur, ::px) { v -> state.updateSpec { it.copy(shadowBlur = v) } }
            ColorRow("Shadow colour", s.shadowColor, "") { colorFor = "shadow" }
            SliderRow("Shadow opacity", s.shadowOpacity, 0f..1f, D.shadowOpacity, ::pct0) { v -> state.updateSpec { it.copy(shadowOpacity = v) } }
        }
    }
    Section("Text stroke") {
        SwitchRow("Enable stroke", s.stroke) { v -> state.updateSpec { it.copy(stroke = v) } }
        if (s.stroke) {
            SliderRow("Stroke width", s.strokeWidth, 0f..20f, D.strokeWidth, ::px) { v -> state.updateSpec { it.copy(strokeWidth = v) } }
            ColorRow("Stroke colour", s.strokeColor, "") { colorFor = "stroke" }
            ChipRow("Stroke target", StrokeTarget.values().toList(), s.strokeTarget, { it.label }) { v -> state.updateSpec { it.copy(strokeTarget = v) } }
            SwitchRow("Fill and stroke", s.fillAndStroke, subtitle = "Off = stroke only") { v -> state.updateSpec { it.copy(fillAndStroke = v) } }
        }
    }

    colorFor?.let { which ->
        val shadow = which == "shadow"
        ColorPickerDialog(
            title = if (shadow) "Shadow colour" else "Stroke colour",
            initial = if (shadow) s.shadowColor else s.strokeColor,
            onDismiss = { colorFor = null },
        ) { choice ->
            if (choice is ColorChoice.Pick) {
                state.updateSpec { if (shadow) it.copy(shadowColor = choice.color) else it.copy(strokeColor = choice.color) }
            }
            colorFor = null
        }
    }
}

@Composable
private fun TransformTab(state: AppState) {
    val s = state.spec
    if (s.kind == ClockKind.SPLIT_FLAP) {
        Hint("Transforms apply to the digital clock. Switch the clock type in Typography.")
        return
    }
    Section {
        SliderRow("Rotation", s.rotation, -180f..180f, D.rotation, ::deg) { v -> state.updateSpec { it.copy(rotation = v) } }
        SliderRow("Stretch", s.stretch, 0.5f..2f, D.stretch, ::num) { v -> state.updateSpec { it.copy(stretch = v) } }
        SliderRow("Horizontal skew", s.skewX, -1f..1f, D.skewX, ::num) { v -> state.updateSpec { it.copy(skewX = v) } }
        SliderRow("Vertical skew", s.skewY, -1f..1f, D.skewY, ::num) { v -> state.updateSpec { it.copy(skewY = v) } }
        SliderRow("Bottom skew H", s.bottomSkew, -0.5f..0.5f, D.bottomSkew, ::num) { v -> state.updateSpec { it.copy(bottomSkew = v) } }
        SliderRow("Left skew V", s.leftSkew, -0.5f..0.5f, D.leftSkew, ::num) { v -> state.updateSpec { it.copy(leftSkew = v) } }
    }
}

@Composable
private fun DateTab(state: AppState) {
    val s = state.spec
    if (s.kind == ClockKind.SPLIT_FLAP) {
        Hint("The split-flap board shows the date in its own header.")
        return
    }
    Section("Display date") {
        SwitchRow("Show date", s.dateVisible) { v -> state.updateSpec { it.copy(dateVisible = v) } }
        SliderRow("Font size", s.dateSize, 0.01f..0.08f, D.dateSize, ::pct) { v -> state.updateSpec { it.copy(dateSize = v) } }
        SliderRow("Horizontal position", s.dateX, 0f..1f, D.dateX, ::pct0) { v -> state.updateSpec { it.copy(dateX = v) } }
        SliderRow("Vertical position", s.dateY, 0f..1f, D.dateY, ::pct0) { v -> state.updateSpec { it.copy(dateY = v) } }
        SliderRow("Rotation", s.dateRotation, -180f..180f, D.dateRotation, ::deg) { v -> state.updateSpec { it.copy(dateRotation = v) } }
    }
}

@Composable
private fun DateSettingsTab(state: AppState) {
    val context = LocalContext.current
    val s = state.spec
    var fontPicker by remember { mutableStateOf(false) }
    var colorPicker by remember { mutableStateOf(false) }
    val sample = remember(s.dateStyle, s.dateAllCaps) { dateSample(s) }
    if (s.kind == ClockKind.SPLIT_FLAP) {
        Hint("The split-flap board shows the date in its own header.")
        return
    }

    Section {
        ChipRow("Date format", DateStyle.values().toList(), s.dateStyle, { it.label }) { v -> state.updateSpec { it.copy(dateStyle = v) } }
    }
    Section {
        val family = remember(s.dateFont) { FontFamily(FontCatalog.typeface(context, s.dateFont)) }
        FontRow("Date font", FontCatalog.label(context, s.dateFont), sample = {
            Text(sample, fontFamily = family, fontSize = 20.sp, maxLines = 1)
        }) { fontPicker = true }
        ColorRow("Font colour", if (s.dateAutoColor) null else s.dateColor, "Auto") { colorPicker = true }
        SwitchRow("All caps", s.dateAllCaps) { v -> state.updateSpec { it.copy(dateAllCaps = v) } }
    }

    if (fontPicker) {
        FontPickerDialog("Date font", s.dateFont, sample, onDismiss = { fontPicker = false }) { id ->
            state.updateSpec { it.copy(dateFont = id) }
            fontPicker = false
        }
    }
    if (colorPicker) {
        ColorPickerDialog("Date colour", s.dateColor, allowAuto = true, onDismiss = { colorPicker = false }) { choice ->
            state.updateSpec { cur ->
                when (choice) {
                    is ColorChoice.Auto -> cur.copy(dateAutoColor = true)
                    is ColorChoice.Pick -> cur.copy(dateAutoColor = false, dateColor = choice.color)
                    else -> cur
                }
            }
            colorPicker = false
        }
    }
}

@Composable
fun Hint(text: String) {
    Text(
        text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

private fun timeSample(format: TimeFormat): String {
    val now = Date()
    val hh = DateFormat.format("HH", now).toString()
    val mm = DateFormat.format("mm", now).toString()
    val ss = DateFormat.format("ss", now).toString()
    return TimeText.lines(format, hh, mm, ss).joinToString(" ") { line -> line.joinToString("") { it.text } }
}

private fun dateSample(spec: ClockSpec): String {
    val text = DateFormat.format(spec.dateStyle.pattern, Date()).toString()
    return if (spec.dateAllCaps) text.uppercase(Locale.getDefault()) else text
}
