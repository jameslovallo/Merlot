package com.example.data.repository

import android.content.Context
import com.example.data.local.GameDao
import com.example.data.local.GameEntity
import com.example.data.model.HardwareCapabilities
import com.example.data.model.InstallerInspection
import com.example.data.model.PosterFetchResult
import com.example.data.remote.SteamGridDbClient
import com.example.engine.InstallerInspector
import com.example.engine.RuntimeManager
import com.example.engine.TensorG3Optimizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.UUID
import kotlin.math.abs

class GameRepository(
    private val context: Context,
    private val gameDao: GameDao
) {
    val allGames: Flow<List<GameEntity>> = gameDao.observeAllGames()

    suspend fun getGameById(id: String): GameEntity? = gameDao.getGameById(id)

    fun probeHardware(): HardwareCapabilities = TensorG3Optimizer.probeHardware(context)

    suspend fun inspectInstaller(uri: android.net.Uri): Result<InstallerInspection> =
        withContext(Dispatchers.IO) {
            InstallerInspector.inspectUri(context, uri)
        }

    suspend fun stageAndInstallGame(
        inspection: InstallerInspection,
        customTitle: String,
        displayWidth: Int = 1200,
        displayHeight: Int = 540,
        targetFps: Int = 30,
        vulkanBackend: String = "DXVK",
        box64Preset: String = "TENSOR_G3",
        onProgress: (stepLabel: String, progress: Float) -> Unit
    ): Pair<GameEntity, PosterFetchResult> = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val containerDir = RuntimeManager.shortContainerDir(context, id)
        val hw = TensorG3Optimizer.probeHardware(context)

        onProgress("Creating Wine/Box64 container prefix…", 0.22f)
        InstallerInspector.stageInstallerIntoContainer(
            context = context,
            inspection = inspection,
            containerPath = containerDir.absolutePath
        ) { copyFraction ->
            onProgress("Staging ${inspection.installerType.label} installer…", 0.22f + (copyFraction * 0.36f))
        }

        val initialEntity = GameEntity(
            id = id,
            title = customTitle.trim().ifBlank { inspection.suggestedTitle },
            installerFileName = inspection.fileName,
            installerType = inspection.installerType.name,
            installerSizeBytes = inspection.sizeBytes,
            installerSha256 = inspection.sha256Short,
            binaryFormatLabel = inspection.binaryFormatLabel,
            containerPath = containerDir.absolutePath,
            displayWidth = displayWidth,
            displayHeight = displayHeight,
            targetFps = targetFps,
            fullscreen = true,
            vulkanBackend = vulkanBackend,
            cpuAffinityMask = hw.bigCoreMaskHex,
            box64Preset = box64Preset,
            presentMode = "fifo",
            accentSeed = abs(customTitle.hashCode())
        )

        onProgress("Writing Tensor G3 Vulkan profile (${displayWidth}×${displayHeight})…", 0.68f)
        TensorG3Optimizer.writeContainerConfigs(initialEntity)

        onProgress("Fetching poster from SteamGridDB…", 0.84f)
        val posterResult = fetchAndCachePoster(id, initialEntity.title)

        val finalEntity = when (posterResult) {
            is PosterFetchResult.Fetched -> initialEntity.copy(
                posterLocalPath = posterResult.localPath,
                posterUrl = posterResult.remoteUrl,
                steamGridGameId = posterResult.steamGridGameId
            )
            else -> initialEntity
        }

        gameDao.insertGame(finalEntity)
        onProgress("Ready in library", 1.0f)
        finalEntity to posterResult
    }

    suspend fun refreshPoster(game: GameEntity): PosterFetchResult = withContext(Dispatchers.IO) {
        val result = fetchAndCachePoster(game.id, game.title)
        if (result is PosterFetchResult.Fetched) {
            gameDao.updateGame(
                game.copy(
                    posterLocalPath = result.localPath,
                    posterUrl = result.remoteUrl,
                    steamGridGameId = result.steamGridGameId
                )
            )
        }
        result
    }

    /**
     * Keeps [containerPath] on the short host path and moves a legacy prefix in place. Returns
     * the updated entity and saves it when the path changed.
     */
    suspend fun ensureContainerPath(game: GameEntity): GameEntity = withContext(Dispatchers.IO) {
        val migrated = RuntimeManager.migrateContainerPath(context, game)
        if (migrated !== game) gameDao.updateGame(migrated)
        migrated
    }

    suspend fun migrateContainerPaths() = withContext(Dispatchers.IO) {
        gameDao.getAllGames().forEach { ensureContainerPath(it) }
    }

    suspend fun updateGameConfig(updated: GameEntity): GameEntity = withContext(Dispatchers.IO) {
        val prepared = ensureContainerPath(updated)
        TensorG3Optimizer.writeContainerConfigs(prepared)
        gameDao.updateGame(prepared)
        prepared
    }

    suspend fun markLaunched(id: String) = withContext(Dispatchers.IO) {
        gameDao.markLaunched(id, System.currentTimeMillis())
    }

    suspend fun deleteGame(game: GameEntity) = withContext(Dispatchers.IO) {
        gameDao.deleteGameById(game.id)
        runCatching {
            File(game.containerPath).deleteRecursively()
            val shortDir = RuntimeManager.shortContainerDir(context, game.id)
            if (shortDir.absolutePath != game.containerPath) shortDir.deleteRecursively()
        }
        game.posterLocalPath?.let { path ->
            runCatching { File(path).delete() }
        }
    }

    private suspend fun fetchAndCachePoster(gameId: String, title: String): PosterFetchResult {
        if (!SteamGridDbClient.isConfigured()) {
            return PosterFetchResult.MissingApiKey
        }

        return try {
            val cleanQuery = title.trim()
            val searchResp = SteamGridDbClient.api.searchGames(cleanQuery)
            val match = searchResp.data.firstOrNull()
                ?: return PosterFetchResult.NotFound(cleanQuery)

            val gridsResp = SteamGridDbClient.api.getGridsForGame(gameId = match.id)
            val bestGrid = gridsResp.data
                .sortedByDescending { it.score }
                .firstOrNull()
                ?: return PosterFetchResult.NotFound(match.name)

            val postersDir = File(context.filesDir, "posters").apply { mkdirs() }
            val outFile = File(postersDir, "$gameId.jpg")

            val request = Request.Builder().url(bestGrid.url).build()
            SteamGridDbClient.okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return PosterFetchResult.Error("HTTP ${resp.code} downloading poster")
                }
                val body = resp.body ?: return PosterFetchResult.Error("Empty image response")
                outFile.outputStream().use { output ->
                    body.byteStream().copyTo(output)
                }
            }

            PosterFetchResult.Fetched(
                localPath = outFile.absolutePath,
                remoteUrl = bestGrid.url,
                steamGridGameId = match.id
            )
        } catch (t: Throwable) {
            PosterFetchResult.Error(t.message ?: "SteamGridDB lookup failed")
        }
    }
}
