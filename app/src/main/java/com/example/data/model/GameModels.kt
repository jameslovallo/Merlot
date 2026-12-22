package com.example.data.model

import com.example.data.local.GameEntity

enum class InstallerType(val extension: String, val label: String) {
    EXE("exe", "EXE"),
    MSI("msi", "MSI")
}

enum class DisplayPreset(
    val width: Int,
    val height: Int,
    val label: String,
    val note: String
) {
    PIXEL8_HALF(1200, 540, "1200×540", "Half-res Pixel 8 (Default)"),
    SD_WIDE(960, 432, "960×432", "Ultra-fast thermal saver"),
    HD_WIDE(1600, 720, "1600×720", "Sharp 2/3 res"),
    FULL_FHD_WIDE(2400, 1080, "2400×1080", "Native 1:1")
}

enum class VulkanBackend(val id: String, val displayName: String, val shortTag: String) {
    DXVK("DXVK", "DXVK (DX9–11 → Vulkan)", "DXVK"),
    VKD3D("VKD3D", "VKD3D-Proton (DX12 → Vulkan)", "VKD3D"),
    WINED3D("WINED3D", "WineD3D Vulkan", "WineD3D");

    companion object {
        fun fromId(id: String): VulkanBackend =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: DXVK
    }
}

enum class Box64Preset(
    val id: String,
    val displayName: String,
    val bigBlock: Int,
    val strongMem: Int,
    val safeFlags: Int
) {
    PERFORMANCE("PERFORMANCE", "Performance", 3, 0, 0),
    TENSOR_G3("TENSOR_G3", "Tensor G3 Balanced", 2, 1, 1),
    COMPATIBILITY("COMPATIBILITY", "Stability", 1, 2, 2);

    companion object {
        fun fromId(id: String): Box64Preset =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: TENSOR_G3
    }
}

enum class PresentMode(val id: String, val label: String) {
    MAILBOX("mailbox", "Mailbox (low latency)"),
    FIFO("fifo", "FIFO (vsync 30fps cap)"),
    IMMEDIATE("immediate", "Immediate (uncapped)");

    companion object {
        fun fromId(id: String): PresentMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: FIFO
    }
}

data class InstallerInspection(
    val uriString: String,
    val fileName: String,
    val suggestedTitle: String,
    val installerType: InstallerType,
    val sizeBytes: Long,
    val sha256Short: String,
    val binaryFormatLabel: String,
    val magicValid: Boolean
)

data class HardwareCapabilities(
    val deviceModel: String,
    val socName: String,
    val isTensorG3: Boolean,
    val vulkanSupported: Boolean,
    val vulkanVersionLabel: String,
    val vulkanHardwareLevel: Int,
    val totalRamGb: Double,
    val cpuCoreCount: Int,
    val cpuMaxFreqMhz: List<Int>,
    val bigCoreMaskHex: String,
    val gpuDriverNote: String,
    val bundledRuntimePresent: Boolean,
    val installedExternalRunners: List<String>
)

sealed interface InstallStage {
    data object Idle : InstallStage
    data object Inspecting : InstallStage
    data class ReadyToConfirm(val inspection: InstallerInspection) : InstallStage
    data class Staging(val title: String, val stepLabel: String, val progress: Float) : InstallStage
    data class Completed(val game: GameEntity, val posterStatusNote: String) : InstallStage
    data class Failed(val message: String) : InstallStage
}

sealed interface PosterFetchResult {
    data class Fetched(
        val localPath: String,
        val remoteUrl: String,
        val steamGridGameId: Int
    ) : PosterFetchResult

    data object MissingApiKey : PosterFetchResult
    data class NotFound(val query: String) : PosterFetchResult
    data class Error(val message: String) : PosterFetchResult
}
