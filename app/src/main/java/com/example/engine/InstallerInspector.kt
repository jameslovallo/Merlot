package com.example.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.InstallerInspection
import com.example.data.model.InstallerType
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.min

object InstallerInspector {

    private const val MAX_HASH_BYTES = 16L * 1024L * 1024L // fingerprint up to 16 MB for snappy UI
    private const val MAX_LOCAL_COPY_BYTES = 150L * 1024L * 1024L // avoid exhausting phone storage on huge installers

    private val msiOleSignature = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
    )

    fun inspectUri(context: Context, uri: Uri): Result<InstallerInspection> = runCatching {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        val (displayName, sizeBytes) = queryFileMeta(context, uri)
        val lower = displayName.lowercase()
        val installerType = when {
            lower.endsWith(".msi") -> InstallerType.MSI
            lower.endsWith(".exe") -> InstallerType.EXE
            else -> throw IllegalArgumentException(
                "Please choose a Windows .exe or .msi installer file (selected: $displayName)"
            )
        }

        val (binaryFormatLabel, magicValid, shaShort) = analyzeBinary(context, uri, installerType)
        val suggestedTitle = deriveGameTitle(displayName)

        InstallerInspection(
            uriString = uri.toString(),
            fileName = displayName,
            suggestedTitle = suggestedTitle,
            installerType = installerType,
            sizeBytes = sizeBytes,
            sha256Short = shaShort,
            binaryFormatLabel = binaryFormatLabel,
            magicValid = magicValid
        )
    }

    private fun queryFileMeta(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "installer.exe"
        var size = -1L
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
                    cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                }
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    size = cursor.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    private fun analyzeBinary(
        context: Context,
        uri: Uri,
        expectedType: InstallerType
    ): Triple<String, Boolean, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        val header = ByteArray(1024)
        var headerRead = 0
        var totalHashed = 0L

        context.contentResolver.openInputStream(uri)?.use { stream ->
            val buf = ByteArray(32 * 1024)
            while (totalHashed < MAX_HASH_BYTES) {
                val toRead = min(buf.size.toLong(), MAX_HASH_BYTES - totalHashed).toInt()
                val n = stream.read(buf, 0, toRead)
                if (n <= 0) break
                if (headerRead < header.size) {
                    val copy = min(n, header.size - headerRead)
                    System.arraycopy(buf, 0, header, headerRead, copy)
                    headerRead += copy
                }
                digest.update(buf, 0, n)
                totalHashed += n
            }
        } ?: error("Unable to open installer stream.")

        val shaHex = digest.digest().joinToString("") { "%02x".format(it) }.take(12)

        return if (expectedType == InstallerType.MSI) {
            val isOle = headerRead >= 8 && msiOleSignature.indices.all { header[it] == msiOleSignature[it] }
            Triple(
                if (isOle) "OLE2 Compound MSI" else "MSI (unverified header)",
                isOle,
                shaHex
            )
        } else {
            val isMz = headerRead >= 2 && header[0] == 'M'.code.toByte() && header[1] == 'Z'.code.toByte()
            var archLabel = "PE Executable"
            if (isMz && headerRead >= 0x40) {
                val peOffset = ByteBuffer.wrap(header, 0x3C, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (peOffset in 0x40..(headerRead - 6) &&
                    header[peOffset] == 'P'.code.toByte() &&
                    header[peOffset + 1] == 'E'.code.toByte()
                ) {
                    val machine = ByteBuffer.wrap(header, peOffset + 4, 2)
                        .order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
                    archLabel = when (machine) {
                        0x8664 -> "PE32+ x86-64"
                        0x014C -> "PE32 x86"
                        0xAA64 -> "PE32+ ARM64"
                        else -> "PE Executable (0x${machine.toString(16).uppercase()})"
                    }
                } else {
                    archLabel = "MZ Executable"
                }
            } else if (!isMz) {
                archLabel = "EXE (unverified header)"
            }
            Triple(archLabel, isMz, shaHex)
        }
    }

    fun stageInstallerIntoContainer(
        context: Context,
        inspection: InstallerInspection,
        containerPath: String,
        onProgress: (Float) -> Unit
    ) {
        val dir = File(containerPath)
        val installerDir = File(dir, "drive_c/merlot_installers")
        installerDir.mkdirs()

        val uri = Uri.parse(inspection.uriString)
        val refFile = File(dir, "installer_ref.txt")
        refFile.writeText(
            buildString {
                appendLine("uri=${inspection.uriString}")
                appendLine("fileName=${inspection.fileName}")
                appendLine("format=${inspection.binaryFormatLabel}")
                appendLine("sha256_prefix=${inspection.sha256Short}")
                appendLine("sizeBytes=${inspection.sizeBytes}")
            }
        )

        if (inspection.sizeBytes in 1..MAX_LOCAL_COPY_BYTES) {
            val outFile = File(installerDir, inspection.fileName)
            var copied = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        onProgress((copied.toFloat() / inspection.sizeBytes.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
        } else {
            onProgress(1f)
        }
    }

    fun deriveGameTitle(fileName: String): String {
        val withoutExt = fileName.substringBeforeLast('.')
        val cleaned = withoutExt
            .replace(Regex("[._-]+"), " ")
            .replace(Regex("(?i)\\b(setup|install|installer|win64|win32|x64|x86|gog|steam|repack|full|final|build|patch|update|v\\d+(\\.\\d+)*)\\b"), " ")
            .replace(Regex("\\(\\s*\\)|\\[\\s*]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.isNotBlank()) {
            cleaned.split(" ")
                .joinToString(" ") { word ->
                    if (word.length <= 2 && word.all { it.isLetter() && it.isUpperCase() }) {
                        word
                    } else {
                        word.replaceFirstChar { it.uppercase() }
                    }
                }
        } else {
            withoutExt.replaceFirstChar { it.uppercase() }
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown size"
        return when {
            bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
            bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
            else -> "$bytes B"
        }
    }
}
