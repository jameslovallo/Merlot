package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.ConnectedController
import com.example.engine.GamepadLayout
import com.example.engine.GamepadState
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControllerHudPanel(
    controllers: List<ConnectedController>,
    state: GamepadState,
    layout: GamepadLayout,
    deadzone: Float,
    virtualPadEnabled: Boolean,
    onToggleVirtualPad: (Boolean) -> Unit,
    onLayoutChange: (GamepadLayout) -> Unit,
    onDeadzoneChange: (Float) -> Unit,
    onTestRumble: () -> Unit,
    onSaveProfile: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.96f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 8.dp,
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        modifier = modifier
            .width(348.dp)
            .fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.SportsEsports,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Controller & XInput",
                        style = MaterialTheme.typography.headlineSmall
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("controller_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Connected physical controllers list
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    if (controllers.isEmpty()) {
                        Text(
                            text = "No physical controller detected",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Pair a Bluetooth/USB gamepad or toggle the on-screen touch controller below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        controllers.forEach { pad ->
                            Text(
                                text = pad.name,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "VID:PID ${"%04X:%04X".format(pad.vendorId, pad.productId)}" +
                                    (pad.batteryPercent?.let { " · $it% battery" } ?: "") +
                                    if (pad.supportsRumble) " · Rumble" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Live XInput telemetry & stick visualizer
            Text(
                text = "Live XInput State",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MiniStickViz("LS", state.leftX, state.leftY, state.buttonL3)
                MiniStickViz("RS", state.rightX, state.rightY, state.buttonR3)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        BtnChip("A", state.buttonA)
                        BtnChip("B", state.buttonB)
                        BtnChip("X", state.buttonX)
                        BtnChip("Y", state.buttonY)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        BtnChip("LB", state.buttonLb)
                        BtnChip("RB", state.buttonRb)
                        BtnChip("LT", state.leftTrigger > 0.25f)
                        BtnChip("RT", state.rightTrigger > 0.25f)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = state.toHexReport(layout),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("On-screen gamepad", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Touch XInput overlay",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = virtualPadEnabled,
                    onCheckedChange = onToggleVirtualPad,
                    modifier = Modifier.testTag("virtual_gamepad_toggle")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text("Face button mapping", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GamepadLayout.entries.forEach { option ->
                    FilterChip(
                        selected = layout == option,
                        onClick = { onLayoutChange(option) },
                        label = { Text(option.label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Stick deadzone (${(deadzone * 100f).roundToInt()}%)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            Slider(
                value = deadzone,
                onValueChange = onDeadzoneChange,
                valueRange = 0f..0.30f
            )

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onTestRumble,
                    enabled = controllers.any { it.supportsRumble },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("controller_rumble_button")
                ) {
                    Icon(Icons.Rounded.Vibration, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Rumble")
                }
                Button(
                    onClick = onSaveProfile,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.1f)
                        .height(48.dp)
                        .testTag("controller_save_button")
                ) {
                    Text("Save input")
                }
            }
        }
    }
}

@Composable
private fun MiniStickViz(label: String, x: Float, y: Float, pressed: Boolean) {
    val dotColor = if (pressed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    val ringColor = MaterialTheme.colorScheme.outlineVariant
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, if (pressed) dotColor else ringColor, CircleShape)
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val travel = size.width * 0.34f
                drawCircle(
                    color = dotColor,
                    radius = 6.dp.toPx(),
                    center = Offset(c.x + (x * travel), c.y + (y * travel))
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BtnChip(label: String, active: Boolean) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 30.dp, height = 24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (active) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerHighest
            )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
