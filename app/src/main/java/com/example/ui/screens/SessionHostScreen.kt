package com.example.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.GameEntity
import com.example.data.model.Box64Preset
import com.example.data.model.DisplayPreset
import com.example.data.model.HardwareCapabilities
import com.example.data.model.PresentMode
import com.example.data.model.VulkanBackend
import com.example.engine.ConnectedController
import com.example.engine.GamepadLayout
import com.example.engine.GamepadState
import com.example.engine.RunnerState
import com.example.engine.RunnerStatus
import com.example.engine.TensorG3Optimizer
import com.example.engine.XServerHost
import com.example.ui.components.ControllerHudPanel
import com.example.ui.components.VirtualGamepadOverlay
import java.io.File

@Composable
fun SessionHostScreen(
    game: GameEntity,
    hardware: HardwareCapabilities,
    runnerState: RunnerState,
    inAppDisplay: XServerHost,
    controllers: List<ConnectedController>,
    gamepadState: GamepadState,
    gamepadLayout: GamepadLayout,
    gamepadDeadzone: Float,
    snackbarHostState: SnackbarHostState,
    onUpdateConfig: (GameEntity) -> Unit,
    onCreateShortcut: (GameEntity) -> Unit,
    onOpenRuntimeSetup: () -> Unit,
    onLayoutChange: (GamepadLayout) -> Unit,
    onDeadzoneChange: (Float) -> Unit,
    onUpdateVirtualGamepad: ((GamepadState) -> GamepadState) -> Unit,
    onTestRumble: () -> Unit,
    onSaveInputProfile: (GameEntity) -> Unit,
    onNotify: (String) -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var showControls by remember { mutableStateOf(true) }
    var showTuningPanel by remember { mutableStateOf(false) }
    var showControllerPanel by remember { mutableStateOf(false) }
    var virtualPadEnabled by remember { mutableStateOf(false) }
    val consoleScroll = rememberScrollState()

    LaunchedEffect(runnerState.logs.size) {
        consoleScroll.animateScrollTo(consoleScroll.maxValue)
    }

    BackHandler {
        when {
            showTuningPanel -> showTuningPanel = false
            showControllerPanel -> showControllerPanel = false
            else -> onExit()
        }
    }

    DisposableEffect(activity) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())

        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = prevOrientation
        }
    }

    val cutoutPadding = WindowInsets.displayCutout.asPaddingValues()
    val displayView = remember { inAppDisplay.createView(context) }
    val displayRunning = runnerState.status == RunnerStatus.RUNNING
    val displayVisible = displayView != null &&
        (runnerState.status == RunnerStatus.PREPARING || displayRunning)
    val posterFile = remember(game.posterLocalPath) {
        game.posterLocalPath?.let { File(it) }?.takeIf { it.exists() }
    }

    val aspectRatio = remember(game.displayWidth, game.displayHeight) {
        (game.displayWidth.toFloat() / game.displayHeight.toFloat()).coerceIn(1.2f, 2.6f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070304))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (!showTuningPanel && !showControllerPanel) {
                    showControls = !showControls
                }
            }
    ) {
        if (posterFile != null) {
            AsyncImage(
                model = posterFile,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.24f)
                    .blur(32.dp)
            )
        }

        // Virtual display surface (exact 1200x540 fullscreen ratio by default)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(cutoutPadding),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight(if (game.fullscreen) 1f else 0.9f)
                    .aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.surfaceContainer,
                                Color(0xFF0B0507)
                            )
                        )
                    )
                    .border(
                        width = 0.75.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (displayVisible && displayView != null) {
                    AndroidView(
                        factory = { displayView as View },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("session_xserver_view")
                    )
                }
                if (!displayRunning) Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = game.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${game.displayWidth}×${game.displayHeight} · ${game.targetFps} FPS · ${game.vulkanBackend} · Affinity ${game.cpuAffinityMask}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (controllers.isNotEmpty()) {
                            "XInput ready · ${controllers.first().name} (${gamepadState.toHexReport(gamepadLayout)})"
                        } else if (virtualPadEnabled) {
                            "On-screen XInput (${gamepadState.toHexReport(gamepadLayout)})"
                        } else {
                            "Connect a controller or toggle the on-screen gamepad from the controller icon above."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    val statusColor = when (runnerState.status) {
                        RunnerStatus.FAILED -> MaterialTheme.colorScheme.error
                        RunnerStatus.RUNNING -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(
                        text = sessionStatusText(
                            runnerState = runnerState,
                            bundledRuntimePresent = hardware.bundledRuntimePresent,
                            socName = hardware.socName,
                            vulkanVersionLabel = hardware.vulkanVersionLabel
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = statusColor,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth(0.78f)
                            .testTag("session_status_text")
                    )

                    if (runnerState.logs.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF120A0D).copy(alpha = 0.7f),
                            modifier = Modifier
                                .fillMaxWidth(0.82f)
                                .heightIn(max = 132.dp)
                                .testTag("session_console")
                        ) {
                            Column(
                                modifier = Modifier
                                    .verticalScroll(consoleScroll)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "In-app console",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                runnerState.logs.takeLast(16).forEach { line ->
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onOpenRuntimeSetup,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("session_runtime_setup_button")
                        ) {
                            Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Wine & Box64")
                        }

                        OutlinedButton(
                            onClick = {
                                val script = TensorG3Optimizer.buildExportScript(game)
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("Merlot Tensor G3 Profile", script))
                                onNotify("Copied Tensor G3 launch script to clipboard")
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("session_copy_profile_button")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy profile")
                        }

                    }
                }
            }
        }

        // Optional translucent On-Screen Virtual Gamepad
        AnimatedVisibility(
            visible = virtualPadEnabled && !showTuningPanel && !showControllerPanel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                .padding(cutoutPadding)
        ) {
            VirtualGamepadOverlay(
                gamepadState = gamepadState,
                onUpdateState = onUpdateVirtualGamepad
            )
        }

        // Floating minimal top HUD overlay. It stays visible while the game display owns touch.
        AnimatedVisibility(
            visible = (showControls || displayRunning) && !showTuningPanel && !showControllerPanel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(cutoutPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.86f)
                ) {
                    IconButton(
                        onClick = onExit,
                        modifier = Modifier.testTag("session_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.86f)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showControllerPanel = true },
                            modifier = Modifier.testTag("session_controller_button")
                        ) {
                            Box {
                                Icon(
                                    imageVector = Icons.Rounded.SportsEsports,
                                    contentDescription = "Controller settings",
                                    tint = if (controllers.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                if (controllers.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .align(Alignment.TopEnd)
                                            .clip(CircleShape)
                                            .background(Color(0xFF4ADE80))
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { onCreateShortcut(game) },
                            modifier = Modifier.testTag("session_shortcut_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddToHomeScreen,
                                contentDescription = stringResource(R.string.cd_add_shortcut),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = { showTuningPanel = true },
                            modifier = Modifier.testTag("session_tune_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = stringResource(R.string.cd_configure_display),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }

        // Controller HUD & Live XInput Drawer
        AnimatedVisibility(
            visible = showControllerPanel,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            ControllerHudPanel(
                controllers = controllers,
                state = gamepadState,
                layout = gamepadLayout,
                deadzone = gamepadDeadzone,
                virtualPadEnabled = virtualPadEnabled,
                onToggleVirtualPad = { virtualPadEnabled = it },
                onLayoutChange = onLayoutChange,
                onDeadzoneChange = onDeadzoneChange,
                onTestRumble = onTestRumble,
                onSaveProfile = {
                    onSaveInputProfile(game)
                    showControllerPanel = false
                },
                onClose = { showControllerPanel = false },
                modifier = Modifier.padding(end = cutoutPadding.calculateRightPadding(LayoutDirection.Ltr))
            )
        }

        // Tensor G3 & Virtual Display Tuning Side Panel
        AnimatedVisibility(
            visible = showTuningPanel,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            TensorTuningPanel(
                game = game,
                hardware = hardware,
                onSave = { updated ->
                    onUpdateConfig(updated)
                    showTuningPanel = false
                },
                onClose = { showTuningPanel = false },
                modifier = Modifier.padding(end = cutoutPadding.calculateRightPadding(LayoutDirection.Ltr))
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp)
        ) { data ->
            Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun sessionStatusText(
    runnerState: RunnerState,
    bundledRuntimePresent: Boolean,
    socName: String,
    vulkanVersionLabel: String
): String = when (runnerState.status) {
    RunnerStatus.PREPARING -> runnerState.message ?: "Preparing bundled Wine runtime…"
    RunnerStatus.RUNNING -> runnerState.message ?: "Running inside Merlot"
    RunnerStatus.EXITED -> runnerState.message ?: "Session ended"
    RunnerStatus.FAILED -> runnerState.message ?: "Session failed"
    RunnerStatus.IDLE -> if (bundledRuntimePresent) {
        "Bundled Wine, Box64 and PRoot runtime ready. Launching inside Merlot ($socName · Vulkan $vulkanVersionLabel)."
    } else {
        "Bundled runtime is not installed in this build. Open Wine & Box64 setup to unpack it."
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TensorTuningPanel(
    game: GameEntity,
    hardware: HardwareCapabilities,
    onSave: (GameEntity) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var width by remember(game) { mutableIntStateOf(game.displayWidth) }
    var height by remember(game) { mutableIntStateOf(game.displayHeight) }
    var fps by remember(game) { mutableIntStateOf(game.targetFps) }
    var backend by remember(game) { mutableStateOf(VulkanBackend.fromId(game.vulkanBackend)) }
    var box64 by remember(game) { mutableStateOf(Box64Preset.fromId(game.box64Preset)) }
    var presentMode by remember(game) { mutableStateOf(PresentMode.fromId(game.presentMode)) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.96f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 8.dp,
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        modifier = modifier
            .width(340.dp)
            .fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tensor G3 & Display",
                    style = MaterialTheme.typography.headlineSmall
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("tuning_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close)
                    )
                }
            }

            Text(
                text = "${hardware.gpuDriverNote} · ${hardware.totalRamGb} GB RAM · ${hardware.cpuCoreCount} cores",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))
            Text("Virtual Display", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DisplayPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = width == preset.width && height == preset.height,
                        onClick = {
                            width = preset.width
                            height = preset.height
                        },
                        label = { Text(preset.label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Frame Rate Cap", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(30, 45, 60).forEach { target ->
                    FilterChip(
                        selected = fps == target,
                        onClick = { fps = target },
                        label = { Text("$target FPS", style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Vulkan Translation", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VulkanBackend.entries.forEach { b ->
                    FilterChip(
                        selected = backend == b,
                        onClick = { backend = b },
                        label = { Text(b.shortTag, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Box64 Dynarec", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box64Preset.entries.forEach { p ->
                    FilterChip(
                        selected = box64 == p,
                        onClick = { box64 = p },
                        label = { Text(p.displayName, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Vulkan Present Mode", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PresentMode.entries.forEach { mode ->
                    FilterChip(
                        selected = presentMode == mode,
                        onClick = { presentMode = mode },
                        label = { Text(mode.id.uppercase(), style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = {
                    onSave(
                        game.copy(
                            displayWidth = width,
                            displayHeight = height,
                            targetFps = fps,
                            vulkanBackend = backend.id,
                            box64Preset = box64.id,
                            presentMode = presentMode.id,
                            cpuAffinityMask = hardware.bigCoreMaskHex
                        )
                    )
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("tuning_save_button")
            ) {
                Text("Save profile")
            }
        }
    }
}
