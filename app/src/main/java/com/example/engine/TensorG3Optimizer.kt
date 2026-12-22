package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.data.local.GameEntity
import com.example.data.model.Box64Preset
import com.example.data.model.HardwareCapabilities
import com.example.data.model.PresentMode
import com.example.data.model.VulkanBackend
import java.io.File
import kotlin.math.roundToInt

object TensorG3Optimizer {

    private val knownRunnerPackages = listOf(
        "com.winlator" to "Winlator",
        "com.winlator.glibc" to "Winlator Glibc",
        "com.winlator.frost" to "Winlator Frost",
        "app.gamenative" to "GameNative",
        "com.micewine.emu" to "MiceWine"
    )

    fun probeHardware(context: Context): HardwareCapabilities {
        val pm = context.packageManager
        val vulkanVersion = pm.systemAvailableFeatures
            .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
            ?.version ?: 0
        val vulkanLevel = pm.systemAvailableFeatures
            .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL }
            ?.version ?: 0

        val vulkanSupported = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL) ||
            vulkanVersion > 0
        val vulkanVersionLabel = if (vulkanVersion > 0) {
            val major = vulkanVersion ushr 22
            val minor = (vulkanVersion ushr 12) and 0x3FF
            val patch = vulkanVersion and 0xFFF
            "$major.$minor.$patch"
        } else {
            "Unavailable"
        }

        val socRaw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN } ?: Build.HARDWARE
        } else {
            Build.HARDWARE
        }
        val deviceHint = "${Build.MODEL} ${Build.DEVICE} $socRaw".lowercase()
        val isTensorG3 = deviceHint.contains("tensor") ||
            deviceHint.contains("gs301") ||
            deviceHint.contains("zuma") ||
            deviceHint.contains("shiba") ||
            deviceHint.contains("husky") ||
            deviceHint.contains("akita")

        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)
        val totalRamGb = if (memInfo.totalMem > 0) {
            ((memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)) * 10.0).roundToInt() / 10.0
        } else {
            8.0
        }

        val coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val freqs = readCpuMaxFrequenciesMhz(coreCount)
        val bigMask = computeBigCoreAffinityMask(freqs, isTensorG3)

        val runtimeDir = File(context.filesDir, "runtime")
        val bundledRuntimePresent = runtimeDir.exists() &&
            File(runtimeDir, "wine").exists() &&
            File(runtimeDir, "box64").exists()

        val installedRunners = knownRunnerPackages.mapNotNull { (pkg, label) ->
            val hasApp = runCatching {
                pm.getLaunchIntentForPackage(pkg) != null
            }.getOrDefault(false)
            if (hasApp) "$label ($pkg)" else null
        }

        val gpuDriverNote = if (isTensorG3) {
            "Arm Immortalis-G715s MC10 · Proprietary Vulkan ICD"
        } else {
            "System Vulkan ICD (Level $vulkanLevel)"
        }

        return HardwareCapabilities(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            socName = if (isTensorG3) "Google Tensor G3 ($socRaw)" else socRaw,
            isTensorG3 = isTensorG3,
            vulkanSupported = vulkanSupported,
            vulkanVersionLabel = vulkanVersionLabel,
            vulkanHardwareLevel = vulkanLevel,
            totalRamGb = totalRamGb,
            cpuCoreCount = coreCount,
            cpuMaxFreqMhz = freqs,
            bigCoreMaskHex = bigMask,
            gpuDriverNote = gpuDriverNote,
            bundledRuntimePresent = bundledRuntimePresent,
            installedExternalRunners = installedRunners
        )
    }

    private fun readCpuMaxFrequenciesMhz(coreCount: Int): List<Int> {
        return (0 until coreCount).map { idx ->
            runCatching {
                val f = File("/sys/devices/system/cpu/cpu$idx/cpufreq/cpuinfo_max_freq")
                if (f.canRead()) {
                    f.readText().trim().toIntOrNull()?.div(1000) ?: 0
                } else {
                    0
                }
            }.getOrDefault(0)
        }
    }

    private fun computeBigCoreAffinityMask(freqsMhz: List<Int>, isTensorG3: Boolean): String {
        if (isTensorG3 && freqsMhz.size >= 9) {
            // Tensor G3 topology: cpu0-3 Cortex-A510 (LITTLE), cpu4-7 Cortex-A715 (Mid), cpu8 Cortex-X3 (Prime)
            return "0x1F0"
        }
        val maxFreq = freqsMhz.maxOrNull() ?: 0
        if (maxFreq <= 0) return if (isTensorG3) "0x1F0" else "0xF0"
        val threshold = (maxFreq * 0.65).toInt()
        var mask = 0
        freqsMhz.forEachIndexed { idx, freq ->
            if (freq >= threshold && idx < 31) {
                mask = mask or (1 shl idx)
            }
        }
        if (mask == 0) {
            mask = (1 shl freqsMhz.size) - 1
        }
        return "0x${mask.toString(16).uppercase()}"
    }

    fun buildEnvProfile(game: GameEntity): Map<String, String> {
        val backend = VulkanBackend.fromId(game.vulkanBackend)
        val preset = Box64Preset.fromId(game.box64Preset)
        val present = PresentMode.fromId(game.presentMode)

        return linkedMapOf(
            "MERLOT_GAME_ID" to game.id,
            "MERLOT_VIRTUAL_DISPLAY" to "${game.displayWidth}x${game.displayHeight}",
            "MERLOT_FULLSCREEN" to if (game.fullscreen) "1" else "0",
            "MERLOT_TARGET_FPS" to game.targetFps.toString(),
            "MERLOT_CPU_AFFINITY" to game.cpuAffinityMask,
            "MERLOT_GPU_TARGET" to "Immortalis-G715s_MC10",
            "WINEDLLOVERRIDES" to when (backend) {
                VulkanBackend.DXVK -> "d3d11,d3d10core,dxgi,d3d9=n,b"
                VulkanBackend.VKD3D -> "d3d12,d3d12core,dxgi=n,b"
                VulkanBackend.WINED3D -> "d3d11,d3d9=b"
            },
            "BOX64_DYNAREC" to "1",
            "BOX64_DYNAREC_BIGBLOCK" to preset.bigBlock.toString(),
            "BOX64_DYNAREC_STRONGMEM" to preset.strongMem.toString(),
            "BOX64_DYNAREC_SAFEFLAGS" to preset.safeFlags.toString(),
            "BOX64_DYNAREC_FASTNAN" to "1",
            "BOX64_DYNAREC_FASTROUND" to "1",
            "BOX64_DYNAREC_WAIT" to "1",
            "BOX64_DYNACACHE" to "1",
            "BOX64_DYNACACHE_FOLDER" to "${game.containerPath}/box64_cache",
            "BOX64_NOBANNER" to "1",
            "MERLOT_WINE_ARCH" to "wow64",
            "DXVK_STATE_CACHE" to "1",
            "DXVK_STATE_CACHE_PATH" to "${game.containerPath}/shader_cache",
            "DXVK_FRAME_RATE" to game.targetFps.toString(),
            "DXVK_HUD" to "fps,devinfo,compiler",
            "DXVK_LOG_LEVEL" to "error",
            "VKD3D_CONFIG" to "no_upload_hvv,dxr11",
            "VKD3D_FEATURE_LEVEL" to "12_1",
            "MESA_VK_WSI_PRESENT_MODE" to present.id,
            "WINEESYNC" to "1",
            "WINEFSYNC" to "1",
            "WINE_CPU_TOPOLOGY" to "5:4,5,6,7,8"
        )
    }

    fun buildDxvkConf(game: GameEntity): String {
        val syncInterval = if (game.presentMode == PresentMode.FIFO.id) 1 else 0
        return buildString {
            appendLine("# Generated by Merlot for Google Tensor G3 (Immortalis-G715s MC10)")
            appendLine("dxvk.enableAsync = False")
            appendLine("dxvk.numCompilerThreads = 4")
            appendLine("dxvk.enableGraphicsPipelineLibrary = True")
            appendLine("dxvk.trackPipelineLifetime = True")
            appendLine("dxgi.syncInterval = $syncInterval")
            appendLine("dxgi.maxFrameLatency = 1")
            appendLine("dxgi.maxFrameRate = ${game.targetFps}")
            appendLine("d3d11.maxFeatureLevel = 11_1")
            appendLine("d3d11.relaxedBarriers = True")
            appendLine("d3d9.maxFrameRate = ${game.targetFps}")
            appendLine("d3d9.presentInterval = $syncInterval")
        }
    }

    fun buildExportScript(game: GameEntity): String {
        val env = buildEnvProfile(game)
        return buildString {
            appendLine("#!/usr/bin/env sh")
            appendLine("# Merlot Tensor G3 Launch Profile — ${game.title}")
            appendLine("# Target: Pixel 8 (1200x540 half-res integer scale @ ${game.targetFps} FPS)")
            env.forEach { (k, v) ->
                appendLine("export $k=\"$v\"")
            }
            appendLine()
            appendLine("# Pin execution to Cortex-A715 x4 + Cortex-X3 (0x${game.cpuAffinityMask.removePrefix("0x")})")
            appendLine("taskset ${game.cpuAffinityMask} wine explorer /desktop=shell,${game.displayWidth}x${game.displayHeight} \"C:\\\\Program Files\\\\${game.installerFileName}\"")
        }
    }

    fun writeContainerConfigs(game: GameEntity) {
        val dir = File(game.containerPath)
        val cacheDir = File(dir, "shader_cache")
        val driveC = File(dir, "drive_c/Program Files")
        dir.mkdirs()
        cacheDir.mkdirs()
        driveC.mkdirs()

        File(dir, "dxvk.conf").writeText(buildDxvkConf(game))
        File(dir, "tensor_g3_profile.env").writeText(
            buildEnvProfile(game).entries.joinToString("\n") { "${it.key}=${it.value}" } + "\n"
        )
        File(dir, "launch_merlot.sh").writeText(buildExportScript(game))
    }
}
