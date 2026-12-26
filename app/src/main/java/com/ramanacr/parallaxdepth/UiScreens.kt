@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.ramanacr.parallaxdepth

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.Uri
import android.os.PowerManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

const val REPO_URL = "https://github.com/ramanacr/parallax-depth-wallpaper"
private const val SPONSOR_URL = "https://github.com/sponsors/ramanacr"

// --- Library ------------------------------------------------------------------------------

/** The user's scenes: tap to edit, heart for auto wallpaper, long-press to delete. */
@Composable
fun LibraryScreen(state: AppState, onOpenStudio: () -> Unit, onAddPhoto: () -> Unit) {
    val context = LocalContext.current
    val entries = remember(state.scenesVersion) { state.settings.store.list() }
    val favourites = remember(state.scenesVersion) { state.settings.favourites }
    var toDelete by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Library", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            FilledTonalButton(onClick = onAddPhoto) { Text("Add photo") }
        }
        Hint("Tap a scene to edit it in the Studio. ♥ adds it to Auto wallpaper. Long-press to delete.")
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(entries, key = { it.id }) { entry ->
                SceneTile(
                    entry = entry,
                    current = entry.id == state.currentScene,
                    favourite = entry.id in favourites,
                    onOpen = { state.useScene(entry.id); onOpenStudio() },
                    onFavourite = { state.toggleFavourite(entry.id) },
                    onDelete = { if (!entry.isSample) toDelete = entry.id },
                )
            }
        }
        Button(
            onClick = { setAsWallpaper(context) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(52.dp),
        ) { Text("Set as wallpaper", fontWeight = FontWeight.Bold) }
    }

    toDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete this scene?") },
            text = { Text("The layers made from your photo are removed from the app. Your original photo is not touched.") },
            confirmButton = { TextButton(onClick = { state.deleteScene(id); toDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SceneTile(
    entry: SceneStore.Entry, current: Boolean, favourite: Boolean,
    onOpen: () -> Unit, onFavourite: () -> Unit, onDelete: () -> Unit,
) {
    val thumb = remember(entry.id) { entry.thumb?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.aspectRatio(0.5f).clip(shape)
            .border(if (current) 3.dp else 1.dp, if (current) Accent else Color(0x33FFFFFF), shape)
            .combinedClickable(onClick = onOpen, onLongClick = onDelete),
    ) {
        if (thumb != null) {
            Image(thumb, contentDescription = "Saved scene", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Image(
                painterResource(R.drawable.wallpaper_thumbnail), contentDescription = "Sample scene",
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        }
        IconButton(
            onClick = onFavourite,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(34.dp).clip(CircleShape).background(Color(0x88000000)),
        ) {
            Icon(
                if (favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = if (favourite) "Remove from favourites" else "Add to favourites",
                tint = if (favourite) Accent else Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
        if (entry.isSample) {
            Text(
                "Sample", color = Color.White, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x88000000)).padding(4.dp),
            )
        }
    }
}

// --- New photo ----------------------------------------------------------------------------

/** Pick a photo; the subject is found on the phone and the new scene opens in the Studio. */
@Composable
fun PhotoScreen(state: AppState, onSceneReady: () -> Unit) {
    val context = LocalContext.current
    var askDownload by remember { mutableStateOf<Uri?>(null) }
    var use3d by remember { mutableStateOf(state.settings.use3dDepth) }

    fun build(uri: Uri) {
        state.buildScene(uri, PreviewSurfaceView.screenAspect(context)) { message ->
            message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            onSceneReady()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (state.settings.use3dDepth && !state.depth.isModelReady) askDownload = uri else build(uri)
    }

    Column(
        Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
    ) {
        Text("New scene", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
        Hint("Pick any photo. The app finds the subject on your phone, places the clock behind it and opens the result in the Studio. Your photo never leaves your phone.")
        Section {
            Button(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = state.busy == null,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Choose photo", fontWeight = FontWeight.Bold, fontSize = 17.sp) }
            state.busy?.let { text ->
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(text, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        Section(note = if (state.depth.isModelReady) "3D model downloaded." else if (state.depth.hasOutdatedModel) "A better 3D model is available: a one-time 51 MB download (Depth Anything V2, from GitHub)." else "Needs a one-time 51 MB download (Depth Anything V2, from GitHub). Without it you still get the subject-in-front effect.") {
            SwitchRow("3D depth for my photos", use3d, subtitle = "Every part of the picture moves by its own depth") { v ->
                use3d = v
                state.settings.use3dDepth = v
            }
        }
    }

    askDownload?.let { uri ->
        AlertDialog(
            onDismissRequest = { askDownload = null },
            title = { Text("Download 3D depth model?") },
            text = { Text("For full 3D, the app needs a depth model (Depth Anything V2, 51 MB, downloaded once from GitHub). Without it, your photo still gets the subject-in-front effect.") },
            confirmButton = {
                TextButton(onClick = {
                    askDownload = null
                    state.downloadModel { error ->
                        error?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                        build(uri)
                    }
                }) { Text("Download") }
            },
            dismissButton = { TextButton(onClick = { askDownload = null; build(uri) }) { Text("Not now") } },
        )
    }
}

// --- Settings -----------------------------------------------------------------------------

@Composable
fun SettingsScreen(state: AppState) {
    val context = LocalContext.current
    val st = state.settings
    var tick by remember { mutableIntStateOf(0) } // re-read settings after a change
    fun changed() { tick++; st.applyTo(state.renderer) }
    var licences by remember { mutableStateOf(false) }

    if (tick < 0) return // reading tick makes this screen refresh after each change
    Column(Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Text("Settings", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))

        ExpandableSection("Clock settings", "12/24-hour, where the clock shows") {
            ChipRow("Hour format", listOf(0, 1, 2), st.hourMode, { listOf("Phone setting", "12-hour", "24-hour")[it] }) { st.hourMode = it; changed() }
            SwitchRow("Leading zero", st.leadingZero, subtitle = "09:41 instead of 9:41") { st.leadingZero = it; changed() }
            ChipRow(
                "Show the clock on", listOf(WallpaperSettings.CLOCK_HOME_ONLY, WallpaperSettings.CLOCK_EVERYWHERE, WallpaperSettings.CLOCK_LOCK_ONLY),
                st.clockWhere, { when (it) { WallpaperSettings.CLOCK_HOME_ONLY -> "Home screen"; WallpaperSettings.CLOCK_LOCK_ONLY -> "Lock screen"; else -> "Both" } },
            ) { st.clockWhere = it; changed() }
            Text("Android draws its own clock on the lock screen, so \"Home screen\" avoids two clocks. Formats with seconds use a little more battery.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        ExpandableSection("Animation settings", "Motion, smoothing, frame rate") {
            SliderRow("Motion smoothing", st.smoothing / 100f, 0f..1f, 0.75f, ::pct0) { st.smoothing = (it * 100).toInt(); changed() }
            SwitchRow("Pan with home screen pages", st.pageScroll) { st.pageScroll = it; changed() }
            SwitchRow("Zoom in when unlocking", st.unlockZoom) { st.unlockZoom = it; changed() }
            ChipRow(
                "Frame rate", listOf(WallpaperSettings.FPS_AUTO, WallpaperSettings.FPS_60, WallpaperSettings.FPS_30), st.frameRate,
                { when (it) { WallpaperSettings.FPS_60 -> "60 fps"; WallpaperSettings.FPS_30 -> "30 fps"; else -> "Auto" } },
            ) { st.frameRate = it; changed() }
            Text("Auto uses 60 fps, and 30 fps on battery saver. Nothing is drawn while the phone is still.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        val favCount = remember(state.scenesVersion, tick) { st.liveFavourites().size }
        val autoStatus = when {
            !st.autoWallpaper -> "Off"
            favCount < 2 -> "On, but needs at least 2 favourites ($favCount)"
            else -> listOfNotNull(
                AutoWallpaper.nextChangeText(st.autoInterval, st.autoLastChange, System.currentTimeMillis()) ?: "Changes on every unlock",
                "$favCount favourites",
            ).joinToString(", ")
        }
        ExpandableSection("Auto wallpaper", autoStatus) {
            SwitchRow("Change wallpaper automatically", st.autoWallpaper, subtitle = "Moves through your ♥ favourites in the Library") {
                st.autoWallpaper = it; changed()
            }
            ChipRow("Change", AutoWallpaper.INTERVALS, st.autoInterval, { AutoWallpaper.label(it) }) { st.autoInterval = it; changed() }
        }

        ExpandableSection("App & permissions", "Wallpaper, 3D model, sensors") {
            val modelReady = remember(state.scenesVersion, tick) { state.depth.isModelReady }
            val sensor = remember { (context.getSystemService(Context.SENSOR_SERVICE) as SensorManager).getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null }
            val saver = remember(tick) { context.getSystemService(PowerManager::class.java).isPowerSaveMode }
            Button(onClick = { setAsWallpaper(context) }, modifier = Modifier.fillMaxWidth()) { Text("Set as wallpaper") }
            Spacer(Modifier.height(8.dp))
            InfoLine("3D depth model", if (modelReady) "Downloaded (51 MB)" else "Not downloaded")
            if (modelReady) {
                OutlinedButton(onClick = { state.deleteModel(); changed() }) { Text("Delete model") }
            } else {
                OutlinedButton(onClick = { state.downloadModel { e -> e?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }; changed() } },
                    enabled = state.busy == null) { Text(state.busy ?: "Download model") }
            }
            InfoLine("Motion sensor", if (sensor) "Available" else "Not available: the wallpaper stays still")
            InfoLine("Battery saver", if (saver) "On: 30 fps and a slower sensor" else "Off")
            InfoLine("Photos", "Uses the system photo picker: no gallery permission needed")
        }

        ExpandableSection("Diagnostics", "For reporting a problem") {
            var shown by remember { mutableIntStateOf(0) }
            val facts = remember(shown) { Diagnostics.device(context) }
            val events = remember(shown) { Diagnostics.recent(context, 25) }
            facts.forEach { (k, v) -> InfoLine(k, v) }
            Text("Recent events", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
            if (events.isEmpty()) Text("Nothing yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            events.asReversed().forEach { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 1.dp)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(onClick = {
                    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Parallax Depth diagnostics", Diagnostics.report(context)))
                    android.widget.Toast.makeText(context, "Report copied. Paste it into a message or an issue.", android.widget.Toast.LENGTH_LONG).show()
                }) { Text("Copy report") }
                TextButton(onClick = { Diagnostics.clear(context); shown++ }) { Text("Clear") }
                TextButton(onClick = { shown++ }) { Text("Refresh") }
            }
            Text("The report has phone and app details and recent events only: no photos or personal data. Nothing is sent unless you paste it somewhere.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }

        ExpandableSection("Support & about", "Version ${BuildConfig.VERSION_NAME}") {
            LinkRow("Privacy policy") { open(context, "$REPO_URL/blob/main/PRIVACY.md") }
            LinkRow("Report a problem or suggest a feature") { open(context, "$REPO_URL/issues") }
            LinkRow("Source code") { open(context, REPO_URL) }
            LinkRow("Open-source licences") { licences = true }
            if (BuildConfig.SHOW_SPONSOR) {
                LinkRow("♥ Sponsor development") { open(context, SPONSOR_URL) }
            }
        }

        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp))
                .background(PanelHigh).clickable { share(context) }.padding(18.dp),
        ) {
            Column {
                Text("Share with a friend", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("Spread the word and help others make 3D wallpapers", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (licences) {
        AlertDialog(
            onDismissRequest = { licences = false },
            title = { Text("Open-source licences") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Fonts (SIL Open Font License 1.1): Six Caps, League Gothic, Bebas Neue, Anton, Oswald, Teko, " +
                            "Big Shoulders Display, Archivo Black, Rubik Mono One, Orbitron, Michroma, Audiowide, " +
                            "Major Mono Display, VT323, Monoton, Righteous, Playfair Display, Pacifico. " +
                            "Licence texts are included in the app (assets/fonts/licenses).\n\n" +
                            "Depth Anything V2 Small depth model: Apache License 2.0, the Depth Anything authors (downloaded on request).\n\n" +
                            "TensorFlow Lite, AndroidX and Jetpack Compose: Apache License 2.0.\n\n" +
                            "ML Kit subject segmentation: Google APIs Terms of Service.",
                        fontSize = 14.sp,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { licences = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, fontSize = 15.sp)
        Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LinkRow(text: String, onClick: () -> Unit) {
    Text(
        text, color = Accent, fontSize = 15.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 12.dp),
    )
}

// --- Shared actions -----------------------------------------------------------------------

/** Opens the system preview for this wallpaper; falls back to the general picker. */
fun setAsWallpaper(context: Context) {
    WallpaperSettings(context).saveSceneSettings()
    val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
        ComponentName(context, ParallaxWallpaperService::class.java),
    )
    try {
        context.startActivity(direct)
    } catch (e: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        } catch (e2: ActivityNotFoundException) {
            Toast.makeText(context, "No live wallpaper picker on this device", Toast.LENGTH_LONG).show()
        }
    }
}

private fun open(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

private fun share(context: Context) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "Parallax Depth: turn your photos into 3D live wallpapers with a clock behind the subject. $REPO_URL")
    }
    runCatching { context.startActivity(Intent.createChooser(send, "Share Parallax Depth")) }
}
