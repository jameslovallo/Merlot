package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.GameEntity
import com.example.data.local.MerlotDatabase
import com.example.data.model.HardwareCapabilities
import com.example.data.model.InstallStage
import com.example.data.model.InstallerInspection
import com.example.data.model.PosterFetchResult
import com.example.data.remote.SteamGridDbClient
import com.example.data.repository.GameRepository
import com.example.engine.GamepadController
import com.example.engine.GamepadLayout
import com.example.engine.GamepadState
import com.example.engine.InAppRunner
import com.example.engine.RunnerState
import com.example.engine.RuntimeManager
import com.example.engine.RuntimeSetupState
import com.example.engine.ShortcutHelper
import com.example.engine.XServerHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = GameRepository(
        context = application,
        gameDao = MerlotDatabase.getInstance(application).gameDao()
    )

    val games: StateFlow<List<GameEntity>> = repository.allGames
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _hardware = MutableStateFlow(repository.probeHardware())
    val hardware: StateFlow<HardwareCapabilities> = _hardware.asStateFlow()

    private val _installStage = MutableStateFlow<InstallStage>(InstallStage.Idle)
    val installStage: StateFlow<InstallStage> = _installStage.asStateFlow()

    private val _activeSessionGame = MutableStateFlow<GameEntity?>(null)
    val activeSessionGame: StateFlow<GameEntity?> = _activeSessionGame.asStateFlow()

    private val _contextGame = MutableStateFlow<GameEntity?>(null)
    val contextGame: StateFlow<GameEntity?> = _contextGame.asStateFlow()

    private val _pendingDeleteGame = MutableStateFlow<GameEntity?>(null)
    val pendingDeleteGame: StateFlow<GameEntity?> = _pendingDeleteGame.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val gamepadController = GamepadController(application).also { it.startListening() }

    private val runner = InAppRunner(application)
    val runnerState: StateFlow<RunnerState> = runner.state
    val inAppDisplay = XServerHost(application)

    private val _runtimeState = MutableStateFlow(RuntimeManager.loadLocalState(application))
    val runtimeState: StateFlow<RuntimeSetupState> = _runtimeState.asStateFlow()

    private val _showRuntimeSheet = MutableStateFlow(false)
    val showRuntimeSheet: StateFlow<Boolean> = _showRuntimeSheet.asStateFlow()

    init {
        // Move prefixes created by older builds to the short host path that Wine needs for its
        // Unix socket (sockaddr_un.sun_path is limited to 107 bytes).
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.migrateContainerPaths() }
        }
    }

    override fun onCleared() {
        gamepadController.stopListening()
        runner.shutdown()
        inAppDisplay.stop()
        super.onCleared()
    }

    val isSteamGridConfigured: Boolean
        get() = SteamGridDbClient.isConfigured()

    fun openRuntimeSheet() {
        _runtimeState.value = RuntimeManager.loadLocalState(getApplication())
        _showRuntimeSheet.value = true
    }

    fun dismissRuntimeSheet() {
        _showRuntimeSheet.value = false
    }

    fun checkLatestRuntimes() {
        viewModelScope.launch {
            _runtimeState.value = _runtimeState.value.copy(isChecking = true, error = null)
            RuntimeManager.fetchLatestReleases(getApplication())
                .onSuccess { updated ->
                    _runtimeState.value = updated
                    _snackbarEvents.emit("Fetched latest upstream Wine & Box64 release info")
                }
                .onFailure { err ->
                    _runtimeState.value = _runtimeState.value.copy(
                        isChecking = false,
                        error = "Couldn't reach GitHub releases: ${err.message ?: "network error"}"
                    )
                }
        }
    }

    fun installBundledRuntime() {
        if (_runtimeState.value.isInstalling) return
        viewModelScope.launch {
            _runtimeState.value = _runtimeState.value.copy(
                isInstalling = true,
                installProgress = 0f,
                installStep = "Preparing root filesystem…",
                error = null
            )
            RuntimeManager.installBundledRuntime(getApplication()) { step, progress ->
                _runtimeState.value = _runtimeState.value.copy(
                    isInstalling = true,
                    installStep = step,
                    installProgress = progress
                )
            }.onSuccess {
                _runtimeState.value = RuntimeManager.loadLocalState(getApplication())
                _snackbarEvents.emit("Bundled in-app runtime is ready")
            }.onFailure { err ->
                _runtimeState.value = _runtimeState.value.copy(
                    isInstalling = false,
                    installStep = null,
                    error = err.message ?: "Could not unpack the bundled runtime"
                )
            }
        }
    }

    fun onRuntimeArchivePicked(uri: Uri) {
        viewModelScope.launch {
            RuntimeManager.stageRuntimeArchive(getApplication(), uri)
                .onSuccess { entry ->
                    _runtimeState.value = RuntimeManager.loadLocalState(getApplication())
                    _snackbarEvents.emit("Staged ${entry.fileName} (#${entry.sha256Short})")
                }
                .onFailure { err ->
                    _runtimeState.value = _runtimeState.value.copy(
                        error = err.message ?: "Could not stage runtime archive"
                    )
                }
        }
    }

    fun removeStagedArchive(fileName: String) {
        RuntimeManager.removeStagedArchive(getApplication(), fileName)
        _runtimeState.value = RuntimeManager.loadLocalState(getApplication())
    }

    fun updateGamepadLayout(layout: GamepadLayout) = gamepadController.setLayout(layout)

    fun updateGamepadDeadzone(value: Float) = gamepadController.setDeadzone(value)

    fun updateVirtualGamepad(transform: (GamepadState) -> GamepadState) =
        gamepadController.updateVirtualState(transform)

    fun testGamepadRumble() {
        val ok = gamepadController.triggerRumble()
        emitMessage(if (ok) "Sent rumble pulse" else "Connected controller doesn't report rumble support")
    }

    fun saveInputProfile(game: GameEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            gamepadController.saveInputConfigForGame(game)
            _snackbarEvents.emit("Saved XInput profile for ${game.title}")
        }
    }

    fun onInstallerPicked(uri: Uri) {
        viewModelScope.launch {
            _installStage.value = InstallStage.Inspecting
            repository.inspectInstaller(uri)
                .onSuccess { inspection ->
                    _installStage.value = InstallStage.ReadyToConfirm(inspection)
                }
                .onFailure { error ->
                    _installStage.value = InstallStage.Failed(
                        error.message ?: "Could not read installer file."
                    )
                }
        }
    }

    fun confirmInstall(
        inspection: InstallerInspection,
        customTitle: String,
        displayWidth: Int,
        displayHeight: Int,
        targetFps: Int,
        vulkanBackend: String,
        box64Preset: String
    ) {
        viewModelScope.launch {
            _installStage.value = InstallStage.Staging(customTitle, "Preparing container…", 0.08f)
            runCatching {
                repository.stageAndInstallGame(
                    inspection = inspection,
                    customTitle = customTitle,
                    displayWidth = displayWidth,
                    displayHeight = displayHeight,
                    targetFps = targetFps,
                    vulkanBackend = vulkanBackend,
                    box64Preset = box64Preset
                ) { step, progress ->
                    _installStage.value = InstallStage.Staging(customTitle, step, progress)
                }
            }.onSuccess { (game, posterResult) ->
                val note = when (posterResult) {
                    is PosterFetchResult.Fetched -> "Poster fetched from SteamGridDB"
                    is PosterFetchResult.MissingApiKey -> "Add STEAMGRIDDB_API_KEY in Secrets to auto-fetch SteamGridDB posters"
                    is PosterFetchResult.NotFound -> "No SteamGridDB poster found for \"${posterResult.query}\""
                    is PosterFetchResult.Error -> "Poster fetch skipped: ${posterResult.message}"
                }
                _installStage.value = InstallStage.Completed(game, note)
            }.onFailure { err ->
                _installStage.value = InstallStage.Failed(err.message ?: "Failed to stage installer")
            }
        }
    }

    fun dismissInstallSheet() {
        _installStage.value = InstallStage.Idle
    }

    fun openContextMenu(game: GameEntity) {
        _contextGame.value = game
    }

    fun dismissContextMenu() {
        _contextGame.value = null
    }

    fun requestDelete(game: GameEntity) {
        _contextGame.value = null
        _pendingDeleteGame.value = game
    }

    fun dismissDeleteDialog() {
        _pendingDeleteGame.value = null
    }

    fun confirmDelete() {
        val target = _pendingDeleteGame.value ?: return
        _pendingDeleteGame.value = null
        viewModelScope.launch {
            repository.deleteGame(target)
            if (_activeSessionGame.value?.id == target.id) {
                inAppDisplay.stop()
                _activeSessionGame.value = null
            }
            _snackbarEvents.emit("Removed ${target.title}")
        }
    }

    fun createLauncherShortcut(game: GameEntity) {
        _contextGame.value = null
        val requested = ShortcutHelper.requestGameShortcut(getApplication(), game)
        viewModelScope.launch {
            if (requested) {
                _snackbarEvents.emit("Shortcut requested for ${game.title}")
            } else {
                _snackbarEvents.emit("Pinned shortcuts aren't supported by your launcher")
            }
        }
    }

    fun refreshPoster(game: GameEntity) {
        _contextGame.value = null
        viewModelScope.launch {
            when (val res = repository.refreshPoster(game)) {
                is PosterFetchResult.Fetched -> _snackbarEvents.emit("Updated poster for ${game.title}")
                is PosterFetchResult.MissingApiKey -> _snackbarEvents.emit("Configure STEAMGRIDDB_API_KEY in AI Studio Secrets for posters")
                is PosterFetchResult.NotFound -> _snackbarEvents.emit("No SteamGridDB poster found for ${game.title}")
                is PosterFetchResult.Error -> _snackbarEvents.emit("Poster error: ${res.message}")
            }
        }
    }

    fun launchGame(game: GameEntity) {
        viewModelScope.launch {
            val prepared = withContext(Dispatchers.IO) {
                _hardware.value = repository.probeHardware()
                repository.ensureContainerPath(game)
            }
            val displayReady = inAppDisplay.start(prepared.displayWidth, prepared.displayHeight)
            if (!displayReady) {
                emitMessage(displayError("In-app X server could not start"))
            }
            _activeSessionGame.value = prepared
            repository.markLaunched(prepared.id)
            runner.start(prepared)
        }
    }

    fun launchGameById(gameId: String) {
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                repository.getGameById(gameId)?.let { game ->
                    _hardware.value = repository.probeHardware()
                    repository.ensureContainerPath(game)
                }
            }
            if (found != null) {
                if (!inAppDisplay.start(found.displayWidth, found.displayHeight)) {
                    emitMessage(displayError("In-app X server could not start"))
                }
                _activeSessionGame.value = found
                repository.markLaunched(found.id)
                runner.start(found)
            }
        }
    }

    private fun displayError(prefix: String): String {
        val detail = inAppDisplay.lastError
        return if (detail.isNullOrBlank()) {
            "$prefix; the session will run without a display"
        } else {
            "$prefix ($detail); the session will run without a display"
        }
    }

    fun exitSession() {
        runner.stop()
        inAppDisplay.stop()
        _activeSessionGame.value = null
    }

    fun updateSessionConfig(updated: GameEntity) {
        _activeSessionGame.value = updated
        viewModelScope.launch {
            repository.updateGameConfig(updated)
            _snackbarEvents.emit("Saved ${updated.displayWidth}×${updated.displayHeight} @ ${updated.targetFps} FPS profile")
        }
    }

    fun emitMessage(msg: String) {
        viewModelScope.launch {
            _snackbarEvents.emit(msg)
        }
    }
}
