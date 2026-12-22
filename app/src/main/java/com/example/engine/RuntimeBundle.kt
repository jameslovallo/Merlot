package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BundledRuntimeComponent(
    val id: String,
    val title: String,
    val version: String,
    val description: String,
    val sourceUrl: String,
    val sizeBytes: Long
)

data class RuntimeLibBinding(
    val libName: String,
    val guestTarget: String
)

data class RuntimeBundleManifest(
    val generatedAt: Long,
    val components: List<BundledRuntimeComponent>,
    val libs: List<RuntimeLibBinding>,
    val dataFiles: List<String>
)

/**
 * Reads the runtime package manifest that the `bundleRuntimePackages` Gradle task writes into
 * `assets/runtime/bundle.json`. The manifest describes which native payloads were bundled in
 * `jniLibs` and where each one must appear inside the PRoot root filesystem.
 */
object RuntimeBundle {
    const val BUNDLE_ASSET = "runtime/bundle.json"
    const val PROOT_LIB = "libmw_proot.so"
    const val PROOT_LOADER_LIB = "libmw_proot_loader.so"
    const val WINE_LIB = "libmw_wine_lib_wine_aarch64_unix_wine.so"
    const val BOX64_LIB = "libmw_box64_box64.so"

    const val SYSTEM32_PLACEHOLDER = "@@SYSTEM32@@/"
    const val SYSWOW64_PLACEHOLDER = "@@SYSWOW64@@/"

    fun nativeLibDir(context: Context): File =
        File(context.applicationInfo.nativeLibraryDir)

    fun load(context: Context): RuntimeBundleManifest? {
        return runCatching {
            val raw = context.assets.open(BUNDLE_ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
            parse(JSONObject(raw))
        }.getOrNull()
    }

    fun parse(json: JSONObject): RuntimeBundleManifest {
        val componentsJson = json.optJSONArray("components") ?: JSONArray()
        val components = (0 until componentsJson.length()).map { index ->
            val item = componentsJson.getJSONObject(index)
            BundledRuntimeComponent(
                id = item.optString("id"),
                title = item.optString("title"),
                version = item.optString("version", "latest"),
                description = item.optString("description"),
                sourceUrl = item.optString("url"),
                sizeBytes = item.optLong("size")
            )
        }
        val libsJson = json.optJSONArray("libs") ?: JSONArray()
        val libs = (0 until libsJson.length()).map { index ->
            val item = libsJson.getJSONObject(index)
            RuntimeLibBinding(
                libName = item.optString("lib"),
                guestTarget = item.optString("target")
            )
        }
        val dataJson = json.optJSONArray("data") ?: JSONArray()
        val dataFiles = (0 until dataJson.length()).map { dataJson.getString(it) }
        return RuntimeBundleManifest(
            generatedAt = json.optLong("generatedAt"),
            components = components,
            libs = libs,
            dataFiles = dataFiles
        )
    }
}
