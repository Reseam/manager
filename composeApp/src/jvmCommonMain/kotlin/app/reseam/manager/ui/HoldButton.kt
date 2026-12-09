package app.reseam.manager.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.reseam.manager.data.Gesture
import app.reseam.manager.data.HoldSpec
import app.reseam.manager.data.PointerKind
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.components.Spinner
import app.reseam.manager.ui.theme.Motion
import app.reseam.manager.ui.theme.Opacity
import app.reseam.manager.ui.theme.Sizes
import app.reseam.manager.ui.theme.Space
import kotlin.math.round
import kotlin.time.TimeSource
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** [filled] while the button shows the hold's progress, [full] once it has lasted long enough. */
private enum class HoldPhase(val label: StringResource, val filled: Boolean = false, val full: Boolean = false) {
    Idle(Res.string.hold_idle),
    Holding(Res.string.hold_holding, filled = true),
    Full(Res.string.hold_release, filled = true, full = true),
    Early(Res.string.hold_early),
    Late(Res.string.hold_late),
    Held(Res.string.hold_verifying, filled = true, full = true),
}

/** Fills while held for [HoldSpec.requiredMs], then has to be let go within [HoldSpec.releaseMs]. */
@Composable
internal fun HoldButton(hold: HoldSpec, verifying: Boolean, onHeld: (Gesture) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val shown = remember { TimeSource.Monotonic.markNow() }
    var phase by remember { mutableStateOf(HoldPhase.Idle) }
    val held by rememberUpdatedState(onHeld)
    LaunchedEffect(phase) { if (phase == HoldPhase.Full) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    val fill by animateFloatAsState(
        targetValue = if (phase.filled) 1f else 0f,
        animationSpec = if (phase == HoldPhase.Holding) tween(hold.requiredMs.toInt(), easing = LinearEasing) else tween(Motion.short4),
    )
    val colors = MaterialTheme.colorScheme
    val label = stringResource(phase.label)
    Box(
        Modifier
            .fillMaxWidth()
            .height(Sizes.buttonLg)
            .clip(CircleShape)
            .background(colors.secondaryContainer)
            .semantics { contentDescription = label }
            .holdGesture(hold, shown, enabled = phase != HoldPhase.Held, onPhase = { phase = it }, onHeld = { gesture ->
                phase = HoldPhase.Held
                held(gesture)
            }),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(fill).background(if (phase.full) colors.primary else colors.primary.copy(alpha = Opacity.progress)))
        val content = if (phase.full) colors.onPrimary else colors.onSecondaryContainer
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            if (phase == HoldPhase.Held && verifying) Spinner(Modifier.size(Sizes.iconMd), color = content)
            else Icon(if (phase == HoldPhase.Held) Icons.Check else Icons.Download, contentDescription = null, tint = content, modifier = Modifier.size(Sizes.iconMd))
            Text(label, style = MaterialTheme.typography.titleMedium, color = content)
        }
    }
}

/** Measures each press the way the source's own page does, and counts the pointer's moves over the button before it. */
private fun Modifier.holdGesture(hold: HoldSpec, shown: TimeSource.Monotonic.ValueTimeMark, enabled: Boolean, onPhase: (HoldPhase) -> Unit, onHeld: (Gesture) -> Unit) = pointerInput(hold, enabled) {
    if (!enabled) return@pointerInput
    coroutineScope {
        var approach = 0
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val down = event.changes.first()
                if (!down.changedToDown()) {
                    if (event.type == PointerEventType.Move) approach++
                    continue
                }
                down.consume()
                val pressed = TimeSource.Monotonic.markNow()
                val timer = launch {
                    onPhase(HoldPhase.Holding)
                    delay(hold.requiredMs)
                    onPhase(HoldPhase.Full)
                    delay(hold.releaseMs)
                    onPhase(HoldPhase.Late)
                }
                var moves = 0
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                    moves++
                }
                timer.cancel()
                val heldMs = pressed.elapsedNow().inWholeMilliseconds
                when {
                    heldMs < hold.requiredMs -> onPhase(HoldPhase.Early)
                    heldMs > hold.requiredMs + hold.releaseMs -> onPhase(HoldPhase.Late)
                    else -> onHeld(
                        Gesture(
                            heldMs = heldMs,
                            waitedMs = (pressed - shown).inWholeMilliseconds,
                            moves = moves,
                            pointer = down.type.kind(),
                            x = ((down.position.x - size.width / 2f) / density).tenths(),
                            y = ((down.position.y - size.height / 2f) / density).tenths(),
                            approach = approach,
                        ),
                    )
                }
            }
        }
    }
}

private fun PointerType.kind() = when (this) {
    PointerType.Mouse -> PointerKind.Mouse
    PointerType.Stylus, PointerType.Eraser -> PointerKind.Pen
    else -> PointerKind.Touch
}

private fun Float.tenths() = round(this * 10f) / 10f
