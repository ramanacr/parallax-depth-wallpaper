@file:OptIn(ExperimentalMaterial3Api::class)

package com.ramanacr.parallaxdepth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import android.graphics.Color as AColor

/** What the colour picker returns. */
sealed interface ColorChoice {
    data object Auto : ColorChoice
    data object Clear : ColorChoice
    data class Pick(val color: Int) : ColorChoice
}

private val SWATCHES = listOf(
    0xFFFFFFFF, 0xFF141414, 0xFFFFB347, 0xFFFFD60A, 0xFF077D4B, 0xFF30D158,
    0xFF7FC8FF, 0xFF0A84FF, 0xFFBF5AF2, 0xFFFF375F, 0xFFFF453A, 0xFFC7A27C,
).map { it.toInt() }

/**
 * Hue, saturation and brightness sliders, a hex box and swatches.
 * [allowAuto] adds "Auto" (colour from the picture); [allowClear] adds "Clear".
 */
@Composable
fun ColorPickerDialog(
    title: String,
    initial: Int,
    allowAuto: Boolean = false,
    allowClear: Boolean = false,
    onDismiss: () -> Unit,
    onChoose: (ColorChoice) -> Unit,
) {
    val hsv = remember { FloatArray(3).also { AColor.colorToHSV(initial, it) } }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var s by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    val color = AColor.HSVToColor(floatArrayOf(h, s, v))
    var hexText by remember { mutableStateOf(hex(initial)) }

    fun setColor(c: Int) {
        val out = FloatArray(3)
        AColor.colorToHSV(c, out)
        h = out[0]; s = out[1]; v = out[2]
        hexText = hex(c)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = Panel) {
            Column(Modifier.padding(20.dp)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(14.dp)).background(Color(color))
                        .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(14.dp)),
                )
                Spacer(Modifier.height(10.dp))

                Text("Hue", fontSize = 13.sp)
                Box(
                    Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(
                        Brush.horizontalGradient((0..6).map { Color(AColor.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) })
                    )
                )
                Slider(value = h, onValueChange = { h = it; hexText = hex(AColor.HSVToColor(floatArrayOf(it, s, v))) }, valueRange = 0f..360f)
                Text("Saturation", fontSize = 13.sp)
                Slider(value = s, onValueChange = { s = it; hexText = hex(AColor.HSVToColor(floatArrayOf(h, it, v))) })
                Text("Brightness", fontSize = 13.sp)
                Slider(value = v, onValueChange = { v = it; hexText = hex(AColor.HSVToColor(floatArrayOf(h, s, it))) })

                OutlinedTextField(
                    value = hexText,
                    onValueChange = { text ->
                        hexText = text
                        parseHex(text)?.let { c ->
                            val out = FloatArray(3)
                            AColor.colorToHSV(c, out)
                            h = out[0]; s = out[1]; v = out[2]
                        }
                    },
                    label = { Text("Hex") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in SWATCHES.take(6)) Swatch(c) { setColor(c) }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in SWATCHES.drop(6)) Swatch(c) { setColor(c) }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (allowAuto) TextButton(onClick = { onChoose(ColorChoice.Auto) }) { Text("Auto") }
                    if (allowClear) TextButton(onClick = { onChoose(ColorChoice.Clear) }) { Text("Clear") }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(onClick = { onChoose(ColorChoice.Pick(color)) }) { Text("OK") }
                }
            }
        }
    }
}

@Composable
private fun Swatch(c: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(Color(c))
            .border(1.dp, Color(0x55FFFFFF), CircleShape).clickable(onClick = onClick),
    )
}

private fun parseHex(text: String): Int? {
    val t = text.trim().removePrefix("#")
    if (t.length != 6 || t.any { it.uppercaseChar() !in "0123456789ABCDEF" }) return null
    return (0xFF000000.toInt()) or t.toInt(16)
}

/** Every font, each shown in its own face with [sample]. */
@Composable
fun FontPickerDialog(title: String, selected: String, sample: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val fonts = remember { FontCatalog.all(context) }
    var favourites by remember { mutableStateOf(FontCatalog.favourites(context)) }
    val recent = remember { FontCatalog.recent(context) }
    // Filters: all, favourites, recent, then each category.
    val filters = remember { listOf("All", "\u2605 Favourites", "Recent") + FontCatalog.Category.entries.map { it.label } }
    var filter by rememberSaveable { mutableStateOf("All") }
    val shown = when (filter) {
        "All" -> fonts
        filters[1] -> fonts.filter { it.id in favourites }
        "Recent" -> recent.mapNotNull { id -> fonts.firstOrNull { it.id == id } }
        else -> fonts.filter { it.category.label == filter }
    }
    val pick = { id: String -> FontCatalog.noteUsed(context, id); onPick(id) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(24.dp), color = Panel, modifier = Modifier.fillMaxWidth(0.94f)) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f).padding(4.dp))
                    Text("${fonts.size} fonts", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    items(filters) { f ->
                        FilterChip(
                            selected = f == filter, onClick = { filter = f }, label = { Text(f) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = Color.Black),
                        )
                    }
                }
                if (shown.isEmpty()) {
                    Text(
                        if (filter == "Recent") "Fonts you pick show up here." else "Tap the star on a font to keep it here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 40.dp, horizontal = 8.dp),
                    )
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.heightIn(max = 520.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(shown, key = { it.id }) { f ->
                        val family = remember(f.id) { FontFamily(FontCatalog.typeface(context, f.id)) }
                        val isSel = f.id == selected
                        val fav = f.id in favourites
                        Box(
                            Modifier.clip(RoundedCornerShape(14.dp)).background(PanelHigh)
                                .border(if (isSel) 2.dp else 0.dp, if (isSel) Accent else Color.Transparent, RoundedCornerShape(14.dp))
                                .clickable { pick(f.id) },
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(sample, fontFamily = family, fontSize = 30.sp, maxLines = 1, overflow = TextOverflow.Clip)
                                Text(f.label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                            Text(
                                if (fav) "\u2605" else "\u2606",
                                color = if (fav) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 20.sp,
                                modifier = Modifier.align(Alignment.TopEnd)
                                    .clickable { favourites = FontCatalog.toggleFavourite(context, f.id) }
                                    .padding(8.dp),
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}
