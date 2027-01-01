package dartkamera.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

/** Quiet surfaces, one accent colour; orange and red only for "check this" and "wrong". */
class Palette(val bg: Color, val card: Color, val fill: Color, val line: Color, val ink: Color, val dim: Color, val accent: Color, val onAccent: Color, val warn: Color, val bad: Color)

private val Dark = Palette(Color.Black, Color(0xFF1C1C1E), Color(0xFF2C2C2E), Color(0xFF38383A), Color.White, Color(0xFF98989D), Color(0xFF30D158), Color.Black, Color(0xFFFF9F0A), Color(0xFFFF6961))
private val Light = Palette(Color(0xFFF2F2F7), Color.White, Color(0xFFE5E5EA), Color(0xFFD1D1D6), Color.Black, Color(0xFF6C6C70), Color(0xFF1F7A35), Color.White, Color(0xFFA85A00), Color(0xFFC4001D))
private val LocalPalette = staticCompositionLocalOf { Dark }
val ui: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current

@Composable fun Theme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme(); val p = if (dark) Dark else Light
    val base = if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(base.copy(primary = p.accent, onPrimary = p.onAccent, background = p.bg, surface = p.card, surfaceContainerHigh = p.card, surfaceContainerLow = p.card, onSurface = p.ink, onSurfaceVariant = p.dim)) {
        CompositionLocalProvider(LocalPalette provides p, LocalContentColor provides p.ink, LocalTextStyle provides TextStyle(fontSize = 17.sp, color = p.ink, letterSpacing = (-0.2).sp)) { content() }
    }
}

@Composable fun Digits(s: String, size: TextUnit, color: Color = ui.ink, m: Modifier = Modifier) =
    Text(s, m, color, fontSize = size, lineHeight = size * 1.05f, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.03).em, maxLines = 1, style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))

@Composable fun Caption(s: String, m: Modifier = Modifier) = Text(s, m.padding(horizontal = 16.dp), ui.dim, fontSize = 13.sp, lineHeight = 18.sp)

/** Rounded group of rows with hairlines between them. */
@Composable fun Group(vararg rows: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(ui.card)) {
    rows.forEachIndexed { i, r -> if (i > 0) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(ui.line)); r() }
}

@Composable fun Item(label: String, color: Color = ui.ink, onClick: (() -> Unit)? = null, enabled: Boolean = true, end: @Composable () -> Unit = {}) =
    Row((if (onClick != null) Modifier.clickable(enabled, role = Role.Button, onClick = onClick) else Modifier).fillMaxWidth().heightIn(min = 52.dp).alpha(if (enabled) 1f else 0.4f).padding(horizontal = 16.dp, vertical = 6.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(label, Modifier.weight(1f), color); end() }

@Composable fun SwitchItem(label: String, on: Boolean, change: (Boolean) -> Unit) = Row(Modifier.toggleable(on, role = Role.Switch, onValueChange = change).fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f))
    Switch(on, null, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = ui.accent, uncheckedThumbColor = Color.White, uncheckedTrackColor = ui.line, uncheckedBorderColor = Color.Transparent))
}

@Composable fun StepperItem(label: String, subtitle: String? = null, value: Int, range: IntRange, change: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label)
            if (subtitle != null) Text(subtitle, color = ui.dim, fontSize = 13.sp, lineHeight = 16.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).alpha(if (value > range.first) 1f else 0.35f).clip(CircleShape).background(ui.fill).clickable(value > range.first, role = Role.Button) { change(value - 1) }, Alignment.Center) {
                Text("−", Modifier.semantics { contentDescription = "$label −1" }, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.widthIn(min = 28.dp), Alignment.Center) { Digits("$value", 18.sp) }
            Box(Modifier.size(36.dp).alpha(if (value < range.last) 1f else 0.35f).clip(CircleShape).background(ui.fill).clickable(value < range.last, role = Role.Button) { change(value + 1) }, Alignment.Center) {
                Text("+", Modifier.semantics { contentDescription = "$label +1" }, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

@Composable fun FieldItem(value: String, hint: String, change: (String) -> Unit, remove: (() -> Unit)?, removeText: String) = Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    BasicTextField(value, change, Modifier.weight(1f).padding(vertical = 12.dp), textStyle = LocalTextStyle.current, singleLine = true, cursorBrush = SolidColor(ui.accent),
        decorationBox = { f -> Box { if (value.isEmpty()) Text(hint, color = ui.dim); f() } })
    if (remove != null) TextButton(remove) { Text(removeText, color = ui.bad, fontSize = 15.sp) }
}

@Composable fun Segmented(options: List<String>, selected: Int, m: Modifier = Modifier, pick: (Int) -> Unit) =
    Row(m.clip(RoundedCornerShape(10.dp)).background(ui.fill).padding(2.dp)) {
        options.forEachIndexed { i, o ->
            val back by animateColorAsState(if (i == selected) (if (isSystemInDarkTheme()) Color(0xFF636366) else Color.White) else Color.Transparent, label = "segment")
            Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(8.dp)).background(back).selectableItem(i == selected) { pick(i) }, Alignment.Center) {
                Text(o, fontSize = 15.sp, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
    }

private fun Modifier.selectableItem(on: Boolean, click: () -> Unit) = this.then(Modifier.selectable(on, role = Role.RadioButton, onClick = click))

@Composable fun Pill(label: String, m: Modifier = Modifier, main: Boolean = false, enabled: Boolean = true, click: () -> Unit) =
    Box(m.height(52.dp).alpha(if (enabled) 1f else 0.35f).clip(RoundedCornerShape(14.dp)).background(if (main) ui.accent else ui.fill).clickable(enabled, role = Role.Button, onClick = click).padding(horizontal = 12.dp), Alignment.Center) {
        Text(label, color = if (main) ui.onAccent else ui.ink, fontWeight = if (main) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }

@Composable fun MoreButton(label: String, click: () -> Unit) =
    Box(Modifier.size(44.dp).clip(CircleShape).background(ui.fill).clickable(onClickLabel = label, role = Role.Button, onClick = click), Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { repeat(3) { Box(Modifier.size(5.dp).clip(CircleShape).background(ui.ink)) } }
    }
