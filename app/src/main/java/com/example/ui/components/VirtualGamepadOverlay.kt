package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.engine.GamepadState
import kotlin.math.hypot

@Composable
fun VirtualGamepadOverlay(
    gamepadState: GamepadState,
    onUpdateState: ((GamepadState) -> GamepadState) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeFill = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
    val idleFill = Color(0xFF1E1116).copy(alpha = 0.56f)
    val borderStroke = Color.White.copy(alpha = 0.22f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 18.dp)
    ) {
        // Top shoulder triggers: LT/LB and RT/RB
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(top = 56.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PadPillButton(
                    label = "LT",
                    pressed = gamepadState.leftTrigger > 0.3f,
                    activeColor = activeFill,
                    idleColor = idleFill,
                    borderColor = borderStroke,
                    onPressChange = { p -> onUpdateState { it.copy(leftTrigger = if (p) 1f else 0f) } }
                )
                PadPillButton(
                    label = "LB",
                    pressed = gamepadState.buttonLb,
                    activeColor = activeFill,
                    idleColor = idleFill,
                    borderColor = borderStroke,
                    onPressChange = { p -> onUpdateState { it.copy(buttonLb = p) } }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PadPillButton(
                    label = "RB",
                    pressed = gamepadState.buttonRb,
                    activeColor = activeFill,
                    idleColor = idleFill,
                    borderColor = borderStroke,
                    onPressChange = { p -> onUpdateState { it.copy(buttonRb = p) } }
                )
                PadPillButton(
                    label = "RT",
                    pressed = gamepadState.rightTrigger > 0.3f,
                    activeColor = activeFill,
                    idleColor = idleFill,
                    borderColor = borderStroke,
                    onPressChange = { p -> onUpdateState { it.copy(rightTrigger = if (p) 1f else 0f) } }
                )
            }
        }

        // Left thumbstick + D-pad
        Row(
            modifier = Modifier.align(Alignment.BottomStart),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            VirtualThumbstick(
                x = gamepadState.leftX,
                y = gamepadState.leftY,
                onMove = { nx, ny -> onUpdateState { it.copy(leftX = nx, leftY = ny) } }
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PadRoundButton("▲", 40.dp, gamepadState.dpadUp, activeFill, idleFill, borderStroke) { p ->
                    onUpdateState { it.copy(dpadUp = p) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    PadRoundButton("◀", 40.dp, gamepadState.dpadLeft, activeFill, idleFill, borderStroke) { p ->
                        onUpdateState { it.copy(dpadLeft = p) }
                    }
                    PadRoundButton("▶", 40.dp, gamepadState.dpadRight, activeFill, idleFill, borderStroke) { p ->
                        onUpdateState { it.copy(dpadRight = p) }
                    }
                }
                PadRoundButton("▼", 40.dp, gamepadState.dpadDown, activeFill, idleFill, borderStroke) { p ->
                    onUpdateState { it.copy(dpadDown = p) }
                }
            }
        }

        // Center Select / Start buttons
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PadPillButton(
                label = "VIEW",
                pressed = gamepadState.buttonSelect,
                activeColor = activeFill,
                idleColor = idleFill,
                borderColor = borderStroke,
                width = 64.dp,
                onPressChange = { p -> onUpdateState { it.copy(buttonSelect = p) } }
            )
            PadPillButton(
                label = "MENU",
                pressed = gamepadState.buttonStart,
                activeColor = activeFill,
                idleColor = idleFill,
                borderColor = borderStroke,
                width = 64.dp,
                onPressChange = { p -> onUpdateState { it.copy(buttonStart = p) } }
            )
        }

        // Right ABXY diamond cluster
        Column(
            modifier = Modifier.align(Alignment.BottomEnd),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PadRoundButton("Y", 50.dp, gamepadState.buttonY, activeFill, idleFill, borderStroke) { p ->
                onUpdateState { it.copy(buttonY = p) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(42.dp)) {
                PadRoundButton("X", 50.dp, gamepadState.buttonX, activeFill, idleFill, borderStroke) { p ->
                    onUpdateState { it.copy(buttonX = p) }
                }
                PadRoundButton("B", 50.dp, gamepadState.buttonB, activeFill, idleFill, borderStroke) { p ->
                    onUpdateState { it.copy(buttonB = p) }
                }
            }
            PadRoundButton("A", 50.dp, gamepadState.buttonA, activeFill, idleFill, borderStroke) { p ->
                onUpdateState { it.copy(buttonA = p) }
            }
        }
    }
}

@Composable
private fun VirtualThumbstick(
    x: Float,
    y: Float,
    onMove: (Float, Float) -> Unit
) {
    val accent = MaterialTheme.colorScheme.secondary
    Box(
        modifier = Modifier
            .size(116.dp)
            .clip(CircleShape)
            .background(Color(0xFF1E1116).copy(alpha = 0.52f))
            .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val radius = size.width / 2f
                    fun dispatch(pos: Offset) {
                        val dx = pos.x - radius
                        val dy = pos.y - radius
                        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                        val clamped = dist.coerceAtMost(radius * 0.72f)
                        val nx = if (dist > 0.001f) (dx / dist) * (clamped / (radius * 0.72f)) else 0f
                        val ny = if (dist > 0.001f) (dy / dist) * (clamped / (radius * 0.72f)) else 0f
                        onMove(nx.coerceIn(-1f, 1f), ny.coerceIn(-1f, 1f))
                    }
                    dispatch(down.position)
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.pressed) {
                            dispatch(change.position)
                            change.consume()
                        } else {
                            break
                        }
                    } while (true)
                    onMove(0f, 0f)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val travel = size.width * 0.28f
            val knob = Offset(center.x + (x * travel), center.y + (y * travel))
            drawCircle(
                color = accent.copy(alpha = 0.72f),
                radius = size.width * 0.2f,
                center = knob
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.4f),
                radius = size.width * 0.08f,
                center = knob
            )
        }
    }
}

@Composable
private fun PadRoundButton(
    label: String,
    size: Dp,
    pressed: Boolean,
    activeColor: Color,
    idleColor: Color,
    borderColor: Color,
    onPressChange: (Boolean) -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (pressed) activeColor else idleColor)
            .border(1.dp, if (pressed) Color.White.copy(alpha = 0.6f) else borderColor, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onPressChange(true)
                    waitForUpOrCancellation()
                    onPressChange(false)
                }
            }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White
        )
    }
}

@Composable
private fun PadPillButton(
    label: String,
    pressed: Boolean,
    activeColor: Color,
    idleColor: Color,
    borderColor: Color,
    width: Dp = 56.dp,
    onPressChange: (Boolean) -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(width)
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (pressed) activeColor else idleColor)
            .border(1.dp, if (pressed) Color.White.copy(alpha = 0.6f) else borderColor, RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onPressChange(true)
                    waitForUpOrCancellation()
                    onPressChange(false)
                }
            }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White
        )
    }
}
