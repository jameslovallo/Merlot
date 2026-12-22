package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.InstallStage
import com.example.ui.components.DeleteConfirmDialog
import com.example.ui.components.InstallSheet
import com.example.ui.components.PosterContextSheet
import com.example.ui.components.RuntimeSetupSheet
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SessionHostScreen

@Composable
fun MerlotApp(
    viewModel: LibraryViewModel,
    onPickInstaller: () -> Unit,
    onPickRuntimeArchive: () -> Unit
) {
    val games by viewModel.games.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val installStage by viewModel.installStage.collectAsStateWithLifecycle()
    val activeSessionGame by viewModel.activeSessionGame.collectAsStateWithLifecycle()
    val contextGame by viewModel.contextGame.collectAsStateWithLifecycle()
    val pendingDeleteGame by viewModel.pendingDeleteGame.collectAsStateWithLifecycle()
    val runtimeState by viewModel.runtimeState.collectAsStateWithLifecycle()
    val showRuntimeSheet by viewModel.showRuntimeSheet.collectAsStateWithLifecycle()
    val runnerState by viewModel.runnerState.collectAsStateWithLifecycle()

    val controllers by viewModel.gamepadController.controllers.collectAsStateWithLifecycle()
    val gamepadState by viewModel.gamepadController.state.collectAsStateWithLifecycle()
    val gamepadLayout by viewModel.gamepadController.layout.collectAsStateWithLifecycle()
    val gamepadDeadzone by viewModel.gamepadController.deadzone.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    AnimatedContent(
        targetState = activeSessionGame,
        transitionSpec = {
            (fadeIn(tween(240)) + scaleIn(initialScale = 0.96f, animationSpec = tween(240)))
                .togetherWith(fadeOut(tween(180)))
        },
        label = "merlot_root_screen"
    ) { sessionGame ->
        if (sessionGame != null) {
            SessionHostScreen(
                game = sessionGame,
                hardware = hardware,
                runnerState = runnerState,
                inAppDisplay = viewModel.inAppDisplay,
                controllers = controllers,
                gamepadState = gamepadState,
                gamepadLayout = gamepadLayout,
                gamepadDeadzone = gamepadDeadzone,
                snackbarHostState = snackbarHostState,
                onUpdateConfig = viewModel::updateSessionConfig,
                onCreateShortcut = viewModel::createLauncherShortcut,
                onOpenRuntimeSetup = viewModel::openRuntimeSheet,
                onLayoutChange = viewModel::updateGamepadLayout,
                onDeadzoneChange = viewModel::updateGamepadDeadzone,
                onUpdateVirtualGamepad = viewModel::updateVirtualGamepad,
                onTestRumble = viewModel::testGamepadRumble,
                onSaveInputProfile = viewModel::saveInputProfile,
                onNotify = viewModel::emitMessage,
                onExit = viewModel::exitSession
            )
        } else {
            LibraryScreen(
                games = games,
                snackbarHostState = snackbarHostState,
                onAddClick = onPickInstaller,
                onOpenRuntimeSetup = viewModel::openRuntimeSheet,
                onGameClick = viewModel::launchGame,
                onGameLongClick = viewModel::openContextMenu
            )
        }
    }

    if (installStage !is InstallStage.Idle) {
        InstallSheet(
            stage = installStage,
            hardware = hardware,
            steamGridConfigured = viewModel.isSteamGridConfigured,
            onConfirmInstall = viewModel::confirmInstall,
            onLaunchInstalled = { game ->
                viewModel.dismissInstallSheet()
                viewModel.launchGame(game)
            },
            onOpenRuntimeSetup = viewModel::openRuntimeSheet,
            onDismiss = viewModel::dismissInstallSheet
        )
    }

    if (showRuntimeSheet) {
        RuntimeSetupSheet(
            state = runtimeState,
            onCheckLatest = viewModel::checkLatestRuntimes,
            onInstallBundled = viewModel::installBundledRuntime,
            onImportArchive = onPickRuntimeArchive,
            onRemoveArchive = viewModel::removeStagedArchive,
            onDismiss = viewModel::dismissRuntimeSheet
        )
    }

    contextGame?.let { game ->
        PosterContextSheet(
            game = game,
            onCreateShortcut = { viewModel.createLauncherShortcut(game) },
            onRefreshPoster = { viewModel.refreshPoster(game) },
            onDelete = { viewModel.requestDelete(game) },
            onDismiss = viewModel::dismissContextMenu
        )
    }

    pendingDeleteGame?.let { game ->
        DeleteConfirmDialog(
            game = game,
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::dismissDeleteDialog
        )
    }
}
