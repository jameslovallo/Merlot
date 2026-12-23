package com.example.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.GameEntity
import com.example.data.remote.GitHubAsset
import com.example.data.remote.GitHubReleasesClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import kotlin.math.min

data class RuntimeReleaseInfo(
    val componentId: String,
    val title: String,
    val repo: String,
    val tagName: String,
    val publishedDate: String,
    val htmlUrl: String,
    val recommendedAssetName: String?,
    val recommendedAssetSizeBytes: Long,
    val recommendedAssetUrl: String?,
    val architectureNote: String
)

data class StagedRuntimeArchive(
    val fileName: String,
    val formatLabel: String,
    val sizeBytes: Long,
    val sha256Short: String,
    val uriString: String,
    val stagedAt: Long
)

data class RuntimeSetupState(
    val isChecking: Boolean = false,
    val isInstalling: Boolean = false,
    val installProgress: Float = 0f,
    val installStep: String? = null,
    val error: String? = null,
    val wineRelease: RuntimeReleaseInfo? = null,
    val box64Release: RuntimeReleaseInfo? = null,
    val stagedArchives: List<StagedRuntimeArchive> = emptyList(),
    val nativeLibsPresent: Boolean = false,
    val runtimeReady: Boolean = false,
    val bundledComponents: List<BundledRuntimeComponent> = emptyList(),
    val bundledLibraryCount: Int = 0,
    val bundledGeneratedAt: Long? = null,
    val manifestSavedAt: Long? = null
)

object RuntimeManager {
    private const val MAX_HASH_BYTES = 16L * 1024L * 1024L

    private val requiredRootfsDirs = listOf(
        "opt/wine/bin",
        "opt/wine/lib/wine/aarch64-unix",
        "opt/wine/lib/wine/aarch64-windows",
        "opt/wine/lib/wine/i386-windows",
        "opt/wine/share",
        "opt/box64",
        "tmp",
        "proc",
        "dev",
        "sys",
        "etc",
        "home/merlot"
    )

    fun runtimeDir(context: Context): File =
        File(context.filesDir, "runtime").apply { mkdirs() }

    fun rootfsDir(context: Context): File =
        File(runtimeDir(context), "rootfs").apply { mkdirs() }

    /**
     * Host-side prefix directory for a game. The path is intentionally short (about 52 bytes):
     * Wine puts its Unix socket at WINEPREFIX/.wineserver/server-<dev>-<ino>/socket, and a host
     * path longer than 107 bytes does not fit in sockaddr_un.sun_path. PRoot then moves the
     * socket to a temporary path that other sessions cannot reach, which makes Wine fail with
     * "a wine server seems to be running, but I cannot connect to it".
     */
    fun shortContainerDir(context: Context, gameId: String): File {
        val shortId = gameId.lowercase()
            .filter { it in 'a'..'z' || it in '0'..'9' }
            .take(10)
            .ifEmpty { "game" }
        return File(context.applicationInfo.dataDir, "p/$shortId")
    }

    /**
     * Moves a legacy prefix (files/prefixes/<uuid>) to the short host path and returns the game
     * with the updated [GameEntity.containerPath]. Existing prefixes are moved in place, so
     * installed games keep their files.
     */
    @Synchronized
    fun migrateContainerPath(context: Context, game: GameEntity): GameEntity {
        val target = shortContainerDir(context, game.id)
        val legacy = File(game.containerPath)
        if (legacy.absolutePath == target.absolutePath) {
            target.mkdirs()
            return game
        }
        if (!target.exists() && legacy.exists()) {
            target.parentFile?.mkdirs()
            if (!legacy.renameTo(target)) {
                runCatching {
                    legacy.copyRecursively(target, overwrite = true)
                    legacy.deleteRecursively()
                }
            }
        }
        target.mkdirs()
        return game.copy(containerPath = target.absolutePath)
    }

    private fun manifestFile(context: Context): File =
        File(runtimeDir(context), "release_manifest.json")

    private fun archivesFile(context: Context): File =
        File(runtimeDir(context), "staged_archives.json")

    private fun installedBundleFile(context: Context): File =
        File(runtimeDir(context), "installed_bundle.json")

    /**
     * True when the APK carries the bundled runtime libraries (PRoot, Wine, Box64).
     */
    fun hasBundledNativeRuntime(context: Context): Boolean {
        val nativeDir = RuntimeBundle.nativeLibDir(context)
        return File(nativeDir, RuntimeBundle.PROOT_LIB).exists() &&
            File(nativeDir, RuntimeBundle.PROOT_LOADER_LIB).exists() &&
            File(nativeDir, RuntimeBundle.WINE_LIB).exists() &&
            File(nativeDir, RuntimeBundle.BOX64_LIB).exists()
    }

    /**
     * True when the bundled binaries are present and their data files are unpacked into the
     * PRoot root filesystem. In-app sessions can start only when this is true.
     */
    fun isBundledRuntimeReady(context: Context): Boolean {
        val bundle = RuntimeBundle.load(context) ?: return false
        val installed = runCatching {
            val file = installedBundleFile(context)
            if (!file.exists()) null else JSONObject(file.readText())
        }.getOrNull() ?: return false
        if (installed.optLong("generatedAt") != bundle.generatedAt || bundle.generatedAt <= 0L) {
            return false
        }
        val nativeDir = RuntimeBundle.nativeLibDir(context)
        if (!File(nativeDir, RuntimeBundle.PROOT_LIB).exists()) return false
        if (!File(nativeDir, RuntimeBundle.PROOT_LOADER_LIB).exists()) return false
        if (!File(nativeDir, RuntimeBundle.WINE_LIB).exists()) return false
        val rootfs = rootfsDir(context)
        if (!File(rootfs, "opt/wine/share/wine/wine.inf").exists()) return false
        return requiredRootfsDirs.all { File(rootfs, it).isDirectory }
    }

    /**
     * Unpacks the bundled runtime data files from APK assets into the PRoot root filesystem and
     * records the installed bundle version. Runs fully on-device, no network needed.
     */
    suspend fun installBundledRuntime(
        context: Context,
        onProgress: (step: String, progress: Float) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bundle = RuntimeBundle.load(context)
                ?: error("This APK has no bundled runtime manifest (assets/runtime/bundle.json).")
            val nativeDir = RuntimeBundle.nativeLibDir(context)
            val missing = listOf(
                RuntimeBundle.PROOT_LIB,
                RuntimeBundle.PROOT_LOADER_LIB,
                RuntimeBundle.WINE_LIB,
                RuntimeBundle.BOX64_LIB
            ).firstOrNull { !File(nativeDir, it).exists() }
            if (missing != null) {
                error("Bundled runtime library $missing is missing from this APK.")
            }

            onProgress("Preparing root filesystem…", 0.04f)
            val rootfs = rootfsDir(context)
            requiredRootfsDirs.forEach { File(rootfs, it).mkdirs() }
            File(runtimeDir(context), "tmp").mkdirs()

            val total = bundle.dataFiles.size.coerceAtLeast(1)
            bundle.dataFiles.forEachIndexed { index, assetPath ->
                val relative = assetPath.removePrefix("runtime/data/")
                val out = File(rootfs, relative)
                out.parentFile?.mkdirs()
                context.assets.open(assetPath).use { input ->
                    out.outputStream().use { output -> input.copyTo(output) }
                }
                onProgress(
                    "Unpacking ${relative.substringAfterLast('/')}…",
                    0.05f + ((index + 1).toFloat() / total) * 0.9f
                )
            }

            val installed = JSONObject().apply {
                put("generatedAt", bundle.generatedAt)
                put("installedAt", System.currentTimeMillis())
                put("components", JSONArray().apply {
                    bundle.components.forEach { component ->
                        put(JSONObject().apply {
                            put("id", component.id)
                            put("version", component.version)
                        })
                    }
                })
            }
            installedBundleFile(context).writeText(installed.toString(2))
            onProgress("Bundled runtime ready", 1f)
            Unit
        }
    }

    fun loadLocalState(context: Context): RuntimeSetupState {
        val manifest = runCatching {
            val f = manifestFile(context)
            if (!f.exists()) null else JSONObject(f.readText())
        }.getOrNull()

        val archives = runCatching {
            val f = archivesFile(context)
            if (!f.exists()) emptyList() else {
                val arr = JSONArray(f.readText())
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    StagedRuntimeArchive(
                        fileName = o.getString("fileName"),
                        formatLabel = o.getString("formatLabel"),
                        sizeBytes = o.getLong("sizeBytes"),
                        sha256Short = o.getString("sha256Short"),
                        uriString = o.getString("uriString"),
                        stagedAt = o.getLong("stagedAt")
                    )
                }
            }
        }.getOrDefault(emptyList())

        val bundle = RuntimeBundle.load(context)
        val nativePresent = hasBundledNativeRuntime(context)

        return RuntimeSetupState(
            wineRelease = manifest?.optJSONObject("wine")?.let(::parseReleaseInfo),
            box64Release = manifest?.optJSONObject("box64")?.let(::parseReleaseInfo),
            stagedArchives = archives,
            nativeLibsPresent = nativePresent,
            runtimeReady = isBundledRuntimeReady(context),
            bundledComponents = bundle?.components.orEmpty(),
            bundledLibraryCount = bundle?.libs?.size ?: 0,
            bundledGeneratedAt = bundle?.generatedAt?.takeIf { it > 0L },
            manifestSavedAt = manifest?.optLong("savedAt")?.takeIf { it > 0L }
        )
    }

    suspend fun fetchLatestReleases(context: Context): Result<RuntimeSetupState> =
        withContext(Dispatchers.IO) {
            runCatching {
                val box64 = GitHubReleasesClient.api.latestBox64()
                val wine = GitHubReleasesClient.api.latestWineBuilds()

                val wineAsset = selectBestWineAsset(wine.assets)
                val box64Asset = box64.assets.firstOrNull {
                    it.name.lowercase().contains("arm64") || it.name.lowercase().contains("aarch64")
                } ?: box64.assets.firstOrNull()

                val wineInfo = RuntimeReleaseInfo(
                    componentId = "wine_wow64",
                    title = "Wine WoW64 (Upstream)",
                    repo = "Kron4ek/Wine-Builds",
                    tagName = wine.tagName.ifBlank { "latest" },
                    publishedDate = wine.publishedAt?.take(10).orEmpty(),
                    htmlUrl = wine.htmlUrl.ifBlank { "https://github.com/Kron4ek/Wine-Builds/releases" },
                    recommendedAssetName = wineAsset?.name,
                    recommendedAssetSizeBytes = wineAsset?.size ?: 0L,
                    recommendedAssetUrl = wineAsset?.browserDownloadUrl,
                    architectureNote = "Reference upstream build. Merlot runs the bundled Proton ARM64EC package inside the app."
                )

                val box64Info = RuntimeReleaseInfo(
                    componentId = "box64",
                    title = "Box64 (Upstream)",
                    repo = "ptitSeb/box64",
                    tagName = box64.tagName.ifBlank { "latest" },
                    publishedDate = box64.publishedAt?.take(10).orEmpty(),
                    htmlUrl = box64.htmlUrl.ifBlank { "https://github.com/ptitSeb/box64/releases" },
                    recommendedAssetName = box64Asset?.name,
                    recommendedAssetSizeBytes = box64Asset?.size ?: 0L,
                    recommendedAssetUrl = box64Asset?.browserDownloadUrl,
                    architectureNote = "Includes DynaCache for faster shader & JIT startup"
                )

                val savedAt = System.currentTimeMillis()
                val manifestJson = JSONObject().apply {
                    put("savedAt", savedAt)
                    put("wine", serializeReleaseInfo(wineInfo))
                    put("box64", serializeReleaseInfo(box64Info))
                }
                manifestFile(context).writeText(manifestJson.toString(2))

                val local = loadLocalState(context)
                local.copy(
                    isChecking = false,
                    error = null,
                    wineRelease = wineInfo,
                    box64Release = box64Info,
                    manifestSavedAt = savedAt
                )
            }
        }

    suspend fun stageRuntimeArchive(context: Context, uri: Uri): Result<StagedRuntimeArchive> =
        withContext(Dispatchers.IO) {
            runCatching {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }

                var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "runtime.tar.xz"
                var sizeBytes = -1L
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) {
                            cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }

                val lower = displayName.lowercase()
                val allowed = listOf(".wcp", ".tar.xz", ".txz", ".tzst", ".tar.zst", ".tar.gz", ".tgz", ".zip")
                if (allowed.none { lower.endsWith(it) }) {
                    throw IllegalArgumentException("Choose a .wcp, .tar.xz, .txz, .tzst, .tar.gz, or .zip runtime archive")
                }

                val digest = MessageDigest.getInstance("SHA-256")
                val header = ByteArray(16)
                var headerLen = 0
                var totalHashed = 0L

                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val buf = ByteArray(32 * 1024)
                    while (totalHashed < MAX_HASH_BYTES) {
                        val toRead = min(buf.size.toLong(), MAX_HASH_BYTES - totalHashed).toInt()
                        val n = stream.read(buf, 0, toRead)
                        if (n <= 0) break
                        if (headerLen < header.size) {
                            val copy = min(n, header.size - headerLen)
                            System.arraycopy(buf, 0, header, headerLen, copy)
                            headerLen += copy
                        }
                        digest.update(buf, 0, n)
                        totalHashed += n
                    }
                } ?: error("Could not read archive stream.")

                val formatLabel = detectArchiveFormat(header, headerLen)
                val shaShort = digest.digest().joinToString("") { "%02x".format(it) }.take(12)

                val entry = StagedRuntimeArchive(
                    fileName = displayName,
                    formatLabel = formatLabel,
                    sizeBytes = sizeBytes,
                    sha256Short = shaShort,
                    uriString = uri.toString(),
                    stagedAt = System.currentTimeMillis()
                )

                val existing = loadLocalState(context).stagedArchives
                    .filterNot { it.fileName == entry.fileName }
                val updated = listOf(entry) + existing
                writeStagedArchives(context, updated)
                entry
            }
        }

    fun removeStagedArchive(context: Context, fileName: String) {
        val updated = loadLocalState(context).stagedArchives.filterNot { it.fileName == fileName }
        writeStagedArchives(context, updated)
    }

    private fun writeStagedArchives(context: Context, archives: List<StagedRuntimeArchive>) {
        val arr = JSONArray()
        archives.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("fileName", a.fileName)
                    put("formatLabel", a.formatLabel)
                    put("sizeBytes", a.sizeBytes)
                    put("sha256Short", a.sha256Short)
                    put("uriString", a.uriString)
                    put("stagedAt", a.stagedAt)
                }
            )
        }
        archivesFile(context).writeText(arr.toString(2))
    }

    private fun selectBestWineAsset(assets: List<GitHubAsset>): GitHubAsset? {
        return assets.firstOrNull { it.name.contains("amd64-wow64.tar.xz", ignoreCase = true) }
            ?: assets.firstOrNull { it.name.contains("wow64", ignoreCase = true) }
            ?: assets.firstOrNull { it.name.endsWith(".tar.xz", ignoreCase = true) }
            ?: assets.firstOrNull()
    }

    private fun detectArchiveFormat(header: ByteArray, len: Int): String {
        return when {
            len >= 6 &&
                header[0] == 0xFD.toByte() && header[1] == 0x37.toByte() &&
                header[2] == 0x7A.toByte() && header[3] == 0x58.toByte() &&
                header[4] == 0x5A.toByte() && header[5] == 0x00.toByte() -> "XZ Archive"
            len >= 4 &&
                header[0] == 0x28.toByte() && header[1] == 0xB5.toByte() &&
                header[2] == 0x2F.toByte() && header[3] == 0xFD.toByte() -> "Zstd Archive"
            len >= 2 &&
                header[0] == 0x1F.toByte() && header[1] == 0x8B.toByte() -> "Gzip Archive"
            len >= 4 &&
                header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() -> "ZIP / WCP Archive"
            else -> "Runtime Archive"
        }
    }

    private fun serializeReleaseInfo(info: RuntimeReleaseInfo): JSONObject = JSONObject().apply {
        put("componentId", info.componentId)
        put("title", info.title)
        put("repo", info.repo)
        put("tagName", info.tagName)
        put("publishedDate", info.publishedDate)
        put("htmlUrl", info.htmlUrl)
        put("recommendedAssetName", info.recommendedAssetName ?: JSONObject.NULL)
        put("recommendedAssetSizeBytes", info.recommendedAssetSizeBytes)
        put("recommendedAssetUrl", info.recommendedAssetUrl ?: JSONObject.NULL)
        put("architectureNote", info.architectureNote)
    }

    private fun parseReleaseInfo(o: JSONObject): RuntimeReleaseInfo = RuntimeReleaseInfo(
        componentId = o.optString("componentId"),
        title = o.optString("title"),
        repo = o.optString("repo"),
        tagName = o.optString("tagName"),
        publishedDate = o.optString("publishedDate"),
        htmlUrl = o.optString("htmlUrl"),
        recommendedAssetName = o.optString("recommendedAssetName").takeIf { it.isNotBlank() && it != "null" },
        recommendedAssetSizeBytes = o.optLong("recommendedAssetSizeBytes"),
        recommendedAssetUrl = o.optString("recommendedAssetUrl").takeIf { it.isNotBlank() && it != "null" },
        architectureNote = o.optString("architectureNote")
    )
}
