package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "games")
data class GameEntity(
    @PrimaryKey val id: String,
    val title: String,
    val installerFileName: String,
    val installerType: String,
    val installerSizeBytes: Long,
    val installerSha256: String,
    val binaryFormatLabel: String,
    val containerPath: String,
    val posterLocalPath: String? = null,
    val posterUrl: String? = null,
    val steamGridGameId: Int? = null,
    val displayWidth: Int = 1200,
    val displayHeight: Int = 540,
    val targetFps: Int = 30,
    val fullscreen: Boolean = true,
    val vulkanBackend: String = "DXVK",
    val cpuAffinityMask: String = "0x1F0",
    val box64Preset: String = "TENSOR_G3",
    val presentMode: String = "fifo",
    val accentSeed: Int = 0,
    val installedAt: Long = System.currentTimeMillis(),
    val lastLaunchedAt: Long? = null
)
