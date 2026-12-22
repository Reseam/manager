package app.reseam.manager.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.reseam.manager.resources.*
import app.reseam.manager.ui.theme.Radius
import app.reseam.manager.ui.theme.Space
import java.text.NumberFormat
import org.jetbrains.compose.resources.stringResource

/** Picks a color from a grid and, with [opacity], how see-through it is, or both from the color's code. */
@Composable
fun ColorPickerDialog(title: String, initial: Color, opacity: Boolean, onPick: (Color) -> Unit, onDismiss: () -> Unit) {
    var argb by rememberSaveable { mutableStateOf(initial.toArgb()) }
    var code by rememberSaveable { mutableStateOf(initial.code(opacity)) }
    val color = Color(argb)
    fun pick(picked: Color) {
        argb = picked.toArgb()
        code = picked.code(opacity)
    }
    Dialog(
        headline = title,
        onDismiss = onDismiss,
        actions = listOf(
            DialogAction(stringResource(Res.string.cancel), onDismiss),
            DialogAction(stringResource(Res.string.save), {
                onPick(color)
                onDismiss()
            }),
        ),
    ) {
        ColorGrid(selected = color.copy(alpha = 1f), onPick = { pick(it.copy(alpha = color.alpha)) })
        if (opacity) OpacityStrip(color, onChange = { pick(color.copy(alpha = it)) })
        Row(horizontalArrangement = Arrangement.spacedBy(Space.lg), verticalAlignment = Alignment.CenterVertically) {
            ColorSwatch(color, PREVIEW)
            TextField(
                value = code,
                onValueChange = { typed ->
                    code = typed
                    colorOf(typed)?.let { argb = (if (opacity) it else it.copy(alpha = 1f)).toArgb() }
                },
                label = stringResource(Res.string.color_code),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** [color] in a circle, over a checkerboard where it is see-through. */
@Composable
fun ColorSwatch(color: Color, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .drawBehind { checkerboard() }
            .background(color)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
    )
}

/** A color from its `#RRGGBB` or `#AARRGGBB` code, with or without the `#`. */
fun colorOf(code: String): Color? {
    val digits = code.trim().removePrefix("#")
    if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return when (digits.length) {
        6 -> Color(digits.toLong(16) or OPAQUE)
        8 -> Color(digits.toLong(16))
        else -> null
    }
}

fun Color.code(opacity: Boolean): String = if (opacity) "#%08X".format(toArgb()) else "#%06X".format(toArgb() and RGB)

@Composable
private fun ColorGrid(selected: Color, onPick: (Color) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.sm))) {
        GRID.forEach { row ->
            Row(Modifier.fillMaxWidth().height(CELL_HEIGHT)) {
                row.forEach { color -> ColorCell(color, color == selected, Modifier.weight(1f)) { onPick(color) } }
            }
        }
    }
}

@Composable
private fun ColorCell(color: Color, selected: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val ring = if (color.luminance() > 0.5f) Color.Black else Color.White
    Box(
        modifier
            .fillMaxHeight()
            .background(color)
            .then(if (selected || focused) Modifier.border(RING, ring) else Modifier)
            .selectable(selected, interactions, indication = null, role = Role.RadioButton, onClick = onPick)
            .semantics { contentDescription = color.code(opacity = false) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpacityStrip(color: Color, onChange: (Float) -> Unit) {
    val label = stringResource(Res.string.color_opacity)
    val opaque = color.copy(alpha = 1f)
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = color.alpha,
                onValueChange = onChange,
                modifier = Modifier.weight(1f).semantics { contentDescription = label },
                thumb = { Box(Modifier.size(STRIP).border(RING, MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f), CircleShape).border(RING - 1.dp, Color.White, CircleShape)) },
                track = {
                    Canvas(Modifier.fillMaxWidth().height(STRIP)) {
                        // The slider leaves half a thumb at each end of its track, which the strip covers.
                        val end = size.height / 2
                        inset(horizontal = -end, vertical = 0f) {
                            clipPath(Path().apply { addRoundRect(RoundRect(size.toRect(), CornerRadius(end))) }) {
                                checkerboard()
                                val fade = listOf(color.copy(alpha = 0f), opaque)
                                drawRect(Brush.horizontalGradient(if (layoutDirection == LayoutDirection.Rtl) fade.reversed() else fade, end, size.width - end))
                            }
                        }
                    }
                },
            )
            Text(
                NumberFormat.getPercentInstance().format(color.alpha),
                Modifier.width(PERCENTAGE_WIDTH),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.End,
            )
        }
    }
}

private fun DrawScope.checkerboard() {
    val square = Space.xs.toPx()
    drawRect(Color.White)
    for (row in 0..(size.height / square).toInt()) {
        for (column in (row % 2)..(size.width / square).toInt() step 2) {
            drawRect(Color.LightGray, Offset(column * square, row * square), Size(square, square))
        }
    }
}

private const val OPAQUE = 0xFF000000
private const val RGB = 0xFFFFFF
private val PREVIEW = 48.dp
private val CELL_HEIGHT = 28.dp
private val STRIP = 28.dp
private val RING = 3.dp
private val PERCENTAGE_WIDTH = 56.dp

// The grid of the settings Reseam adds to apps. Spaced by how different the hues look, which even steps are not.
private val HUES = listOf(0f, 20f, 38f, 52f, 85f, 140f, 180f, 210f, 250f, 310f)
private val SHADES = listOf(1f to 0.3f, 1f to 0.5f, 1f to 0.75f, 1f to 1f, 0.75f to 1f, 0.5f to 1f, 0.25f to 1f)
private val GRID: List<List<Color>> =
    listOf(HUES.indices.map { shade(0f, 0f, 1f - it / (HUES.size - 1f)) }) +
        SHADES.map { (saturation, brightness) -> HUES.map { shade(it, saturation, brightness) } }

// Rounded to the color its code stands for, so a picked color still equals its cell.
private fun shade(hue: Float, saturation: Float, brightness: Float) = Color(Color.hsv(hue, saturation, brightness).toArgb())
