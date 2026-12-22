@file:OptIn(ExperimentalMaterial3Api::class)

package com.ramanacr.parallaxdepth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** Amber on near-black, matching the app icon. */
val Accent = Color(0xFFFFB347)
val Panel = Color(0xFF15171C)
val PanelHigh = Color(0xFF1F222A)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color(0xFF1A1200),
            secondary = Accent,
            background = Color.Black,
            surface = Panel,
            surfaceVariant = PanelHigh,
            onSurface = Color(0xFFECEEF2),
            onSurfaceVariant = Color(0xFFB4B9C4),
        ),
        content = content,
    )
}

/** A titled group of controls on a raised card. */
@Composable
fun Section(title: String? = null, note: String? = null, content: @Composable () -> Unit) {
    Surface(
        color = PanelHigh,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (title != null) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(4.dp))
            }
            content()
            if (note != null) {
                Spacer(Modifier.height(6.dp))
                Text(note, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A card that opens and closes, for Settings. */
@Composable
fun ExpandableSection(title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Surface(
        color = PanelHigh,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    if (subtitle != null) {
                        Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Icon(
                    if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (open) "Collapse" else "Expand",
                )
            }
            if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) { content() }
        }
    }
}

/**
 * Label, value and a reset button on one line, the slider below.
 * [format] turns the value into what the user reads (e.g. "26.4%").
 */
@Composable
fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    default: Float,
    format: (Float) -> String,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 15.sp)
            Text(format(value), color = Accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            IconButton(onClick = { onChange(default) }, enabled = enabled && value != default, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Refresh, contentDescription = "Reset $label", modifier = Modifier.size(18.dp))
            }
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            enabled = enabled,
        )
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** A row of choices that scrolls sideways when it doesn't fit. */
@Composable
fun <T> ChipRow(label: String?, options: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        if (label != null) Text(label, fontSize = 15.sp, modifier = Modifier.padding(bottom = 4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (o in options) {
                FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(text(o)) })
            }
        }
    }
}

/** A colour swatch with its hex code; [color] null shows "Auto" or "None". */
@Composable
fun ColorRow(label: String, color: Int?, emptyText: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            Text(
                color?.let { hex(it) } ?: emptyText,
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(
            Modifier.size(width = 72.dp, height = 36.dp).clip(RoundedCornerShape(10.dp))
                .background(color?.let { Color(it) } ?: Color.Transparent)
                .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (color == null) Text(emptyText, fontSize = 12.sp, color = Accent)
        }
    }
}

/** A clickable row showing a font's name and a sample in that font. */
@Composable
fun FontRow(label: String, fontName: String, sample: @Composable () -> Unit, onBrowse: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onBrowse).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            Text(fontName, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Browse fonts", fontSize = 13.sp, color = Accent, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(8.dp))
        sample()
    }
}

fun hex(color: Int) = String.format(Locale.US, "#%06X", color and 0xFFFFFF)
fun pct(v: Float) = String.format(Locale.US, "%.1f%%", v * 100f)
fun pct0(v: Float) = String.format(Locale.US, "%.0f%%", v * 100f)
fun deg(v: Float) = String.format(Locale.US, "%.0f°", v)
fun num(v: Float) = String.format(Locale.US, "%.2f", v)
fun times(v: Float) = String.format(Locale.US, "%.1fx", v)
fun px(v: Float) = String.format(Locale.US, "%.1fpx", v)
