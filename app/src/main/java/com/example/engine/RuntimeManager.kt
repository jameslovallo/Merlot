package com.example.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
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
    val error: String? = null,
    val wineRelease: RuntimeReleaseInfo? = null,
    val box64Release: RuntimeReleaseInfo? = null,
    val winlatorRelease: RuntimeReleaseInfo? = null,
    val stagedArchives: List<StagedRuntimeArchive> = emptyList(),
    val nativeLibsPresent: Boolean = false,
    val manifestSavedAt: Long? = null
)

object RuntimeManager {
    private const val MAX_HASH_BYTES = 16L * 1024L * 1024L

    private fun runtimeDir(context: Context): File =
        File(context.filesDir, "runtime").apply { mkdirs() }

    private fun manifestFile(context: Context): File =
        File(runtimeDir(context), "release_manifest.json")

    private fun archivesFile(context: Context): File =
        File(runtimeDir(context), "staged_archives.json")

    fun hasBundledNativeRuntime(context: Context): Boolean {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val hasWine = File(nativeDir, "libwine.so").exists() ||
            File(context.filesDir, "runtime/wine").exists()
        val hasBox64 = File(nativeDir, "libbox64.so").exists() ||
            File(context.filesDir, "runtime/box64").exists()
        return hasWine && hasBox64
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

        return RuntimeSetupState(
            wineRelease = manifest?.optJSONObject("wine")?.let(::parseReleaseInfo),
            box64Release = manifest?.optJSONObject("box64")?.let(::parseReleaseInfo),
            winlatorRelease = manifest?.optJSONObject("winlator")?.let(::parseReleaseInfo),
            stagedArchives = archives,
            nativeLibsPresent = hasBundledNativeRuntime(context),
            manifestSavedAt = manifest?.optLong("savedAt")?.takeIf { it > 0L }
        )
    }

    suspend fun fetchLatestReleases(context: Context): Result<RuntimeSetupState> =
        withContext(Dispatchers.IO) {
            runCatching {
                val box64 = GitHubReleasesClient.api.latestBox64()
                val wine = GitHubReleasesClient.api.latestWineBuilds()
                val winlator = runCatching { GitHubReleasesClient.api.latestWinlator() }.getOrNull()

                val wineAsset = selectBestWineAsset(wine.assets)
                val box64Asset = box64.assets.firstOrNull {
                    it.name.lowercase().contains("arm64") || it.name.lowercase().contains("aarch64")
                } ?: box64.assets.firstOrNull()
                val winlatorAsset = winlator?.assets?.firstOrNull {
                    it.name.lowercase().endsWith(".apk")
                } ?: winlator?.assets?.firstOrNull()

                val wineInfo = RuntimeReleaseInfo(
                    componentId = "wine_wow64",
                    title = "Wine WoW64",
                    repo = "Kron4ek/Wine-Builds",
                    tagName = wine.tagName.ifBlank { "latest" },
                    publishedDate = wine.publishedAt?.take(10).orEmpty(),
                    htmlUrl = wine.htmlUrl.ifBlank { "https://github.com/Kron4ek/Wine-Builds/releases" },
                    recommendedAssetName = wineAsset?.name,
                    recommendedAssetSizeBytes = wineAsset?.size ?: 0L,
                    recommendedAssetUrl = wineAsset?.browserDownloadUrl,
                    architectureNote = "Pure 64-bit WoW64 recommended for ARM64-only Tensor G3"
                )

                val box64Info = RuntimeReleaseInfo(
                    componentId = "box64",
                    title = "Box64",
                    repo = "ptitSeb/box64",
                    tagName = box64.tagName.ifBlank { "latest" },
                    publishedDate = box64.publishedAt?.take(10).orEmpty(),
                    htmlUrl = box64.htmlUrl.ifBlank { "https://github.com/ptitSeb/box64/releases" },
                    recommendedAssetName = box64Asset?.name,
                    recommendedAssetSizeBytes = box64Asset?.size ?: 0L,
                    recommendedAssetUrl = box64Asset?.browserDownloadUrl,
                    architectureNote = "Includes DynaCache for faster shader & JIT startup"
                )

                val winlatorInfo = winlator?.let {
                    RuntimeReleaseInfo(
                        componentId = "winlator",
                        title = "Winlator (Reference Runner)",
                        repo = "brunodev85/winlator",
                        tagName = it.tagName.ifBlank { "latest" },
                        publishedDate = it.publishedAt?.take(10).orEmpty(),
                        htmlUrl = it.htmlUrl.ifBlank { "https://github.com/brunodev85/winlator/releases" },
                        recommendedAssetName = winlatorAsset?.name,
                        recommendedAssetSizeBytes = winlatorAsset?.size ?: 0L,
                        recommendedAssetUrl = winlatorAsset?.browserDownloadUrl,
                        architectureNote = "Pre-compiled sideloadable companion runtime"
                    )
                }

                val savedAt = System.currentTimeMillis()
                val manifestJson = JSONObject().apply {
                    put("savedAt", savedAt)
                    put("wine", serializeReleaseInfo(wineInfo))
                    put("box64", serializeReleaseInfo(box64Info))
                    if (winlatorInfo != null) {
                        put("winlator", serializeReleaseInfo(winlatorInfo))
                    }
                }
                manifestFile(context).writeText(manifestJson.toString(2))

                loadLocalState(context).copy(
                    isChecking = false,
                    error = null,
                    wineRelease = wineInfo,
                    box64Release = box64Info,
                    winlatorRelease = winlatorInfo,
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
                val arr = JSONArray()
                updated.forEach { a ->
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
                entry
            }
        }

    fun removeStagedArchive(context: Context, fileName: String) {
        val updated = loadLocalState(context).stagedArchives.filterNot { it.fileName == fileName }
        val arr = JSONArray()
        updated.forEach { a ->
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
