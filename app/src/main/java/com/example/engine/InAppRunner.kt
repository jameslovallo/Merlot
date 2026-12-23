package com.example.engine

import android.content.Context
import android.system.Os
import android.system.OsConstants
import com.example.data.local.GameEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

enum class RunnerStatus { IDLE, PREPARING, RUNNING, EXITED, FAILED }

data class RunnerState(
    val status: RunnerStatus = RunnerStatus.IDLE,
    val exitCode: Int? = null,
    val message: String? = null,
    val logs: List<String> = emptyList()
)

data class LaunchPlan(
    val command: List<String>,
    val env: Map<String, String>,
    val workingDir: String
)

/**
 * Runs a Windows installer/game inside Merlot with the bundled runtime:
 * PRoot creates the root filesystem view, Wine (Proton ARM64EC) is the Windows layer and the
 * bundled DXVK / VKD3D / FEX / WowBox64 payloads are bind-mounted into the prefix.
 */
class InAppRunner(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(RunnerState())
    val state: StateFlow<RunnerState> = _state.asStateFlow()

    @Volatile
    private var process: Process? = null

    fun start(game: GameEntity) {
        stopInternal(updateStatus = false)
        _state.value = RunnerState(
            status = RunnerStatus.PREPARING,
            message = "Preparing bundled Wine runtime…"
        )

        scope.launch {
            appendLog("Merlot in-app runtime: ${game.title}")
            if (!RuntimeManager.isBundledRuntimeReady(context)) {
                updateStatus(RunnerStatus.PREPARING, "Installing bundled runtime packages…")
                val install = RuntimeManager.installBundledRuntime(context) { step, _ ->
                    updateStatus(RunnerStatus.PREPARING, step)
                }
                if (install.isFailure) {
                    fail("Runtime install failed: ${install.exceptionOrNull()?.message ?: "unknown error"}")
                    return@launch
                }
            }

            val plan = runCatching { buildLaunchPlan(context, game) }.getOrElse { err ->
                fail("Could not prepare launch: ${err.message ?: "unknown error"}")
                return@launch
            }

            appendLog("Launching Wine in PRoot…")
            val builder = ProcessBuilder(plan.command)
                .directory(File(plan.workingDir))
                .redirectErrorStream(true)
            builder.environment().putAll(plan.env)

            val started = runCatching { builder.start() }.getOrElse { err ->
                fail("Could not start PRoot: ${err.message ?: "unknown error"}")
                return@launch
            }
            process = started

            updateStatus(RunnerStatus.RUNNING, "Wine session running inside Merlot")

            val logFile = runCatching {
                File(game.containerPath, "merlot_session.log").apply { parentFile?.mkdirs() }
            }.getOrNull()

            runCatching {
                started.inputStream.bufferedReader().use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        appendLog(line)
                        if (logFile != null) {
                            runCatching { logFile.appendText(line + "\n") }
                        }
                    }
                }
                val code = started.waitFor()
                if (process === started) process = null
                if (_state.value.status == RunnerStatus.RUNNING) {
                    appendLog("Process exited with code $code")
                    _state.update {
                        it.copy(
                            status = RunnerStatus.EXITED,
                            exitCode = code,
                            message = "Session ended (exit code $code)"
                        )
                    }
                }
            }.onFailure { err ->
                if (process === started) process = null
                if (_state.value.status == RunnerStatus.RUNNING) {
                    fail("Session error: ${err.message ?: "unknown error"}")
                }
            }
        }
    }

    fun stop() {
        stopInternal(updateStatus = true)
    }

    fun shutdown() {
        stopInternal(updateStatus = false)
        scope.cancel()
    }

    private fun stopInternal(updateStatus: Boolean) {
        val running = process
        process = null
        if (running != null) {
            appendLog("Stopping session…")
            requestQuit(running)
            scope.launch {
                runCatching {
                    if (!running.waitFor(1500, TimeUnit.MILLISECONDS)) {
                        running.destroyForcibly()
                    }
                }
            }
        }
        if (updateStatus) {
            _state.update { current ->
                if (current.status == RunnerStatus.PREPARING || current.status == RunnerStatus.RUNNING) {
                    current.copy(status = RunnerStatus.EXITED, message = "Session stopped")
                } else {
                    current
                }
            }
        }
    }

    private fun updateStatus(status: RunnerStatus, message: String) {
        _state.update { it.copy(status = status, message = message) }
    }

    private fun fail(message: String) {
        appendLog(message)
        _state.update {
            it.copy(status = RunnerStatus.FAILED, message = message)
        }
    }

    private fun appendLog(line: String) {
        val trimmed = line.trimEnd()
        if (trimmed.isEmpty()) return
        _state.update { current ->
            val next = (current.logs + trimmed).takeLast(MAX_LOG_LINES)
            current.copy(logs = next)
        }
    }

    companion object {
        private const val MAX_LOG_LINES = 240

        /**
         * PRoot ignores SIGTERM and exits only after SIGKILL, which leaves the traced Wine and
         * wineserver processes alive. PRoot handles SIGQUIT by killing all tracees and exiting,
         * so the prefix lock and the in-app X server connections are released cleanly.
         */
        private fun requestQuit(running: Process) {
            val pid = findProotPid() ?: return
            runCatching { Os.kill(pid, OsConstants.SIGQUIT) }
        }

        /**
         * java.lang.Process has no pid() in the Android SDK, so locate our direct PRoot child by
         * reading /proc. PRoot runs as <nativeLibraryDir>/libmw_proot.so.
         */
        private fun findProotPid(): Int? {
            val appPid = android.os.Process.myPid()
            return runCatching {
                File("/proc").listFiles()?.firstOrNull { dir ->
                    val pid = dir.name.toIntOrNull() ?: return@firstOrNull false
                    if (pid == appPid) return@firstOrNull false
                    val cmdline = runCatching {
                        File(dir, "cmdline").readBytes().toString(Charsets.UTF_8)
                    }.getOrNull()
                    if (cmdline == null || !cmdline.contains(RuntimeBundle.PROOT_LIB)) return@firstOrNull false
                    val stat = runCatching { File(dir, "stat").readText() }.getOrNull()
                        ?: return@firstOrNull false
                    // /proc/<pid>/stat: pid (comm) state ppid ...; comm can contain spaces.
                    val fields = stat.substringAfterLast(')').trim().split(' ')
                    fields.getOrNull(1)?.toIntOrNull() == appPid
                }?.name?.toIntOrNull()
            }.getOrNull()
        }

        /**
         * Builds the PRoot command line for a game. Every bundled library in nativeLibraryDir is
         * bind-mounted to its guest path, so Wine executes from the APK native library directory
         * (allowed by Android W^X) while seeing a normal Wine layout under /opt/wine and a normal
         * Windows prefix under /home/merlot/<gameId>.
         */
        fun buildLaunchPlan(context: Context, game: GameEntity): LaunchPlan {
            val manifest = RuntimeBundle.load(context)
                ?: error("No bundled runtime manifest in this APK")
            val nativeDir = RuntimeBundle.nativeLibDir(context)
            val proot = File(nativeDir, RuntimeBundle.PROOT_LIB)
            val prootLoader = File(nativeDir, RuntimeBundle.PROOT_LOADER_LIB)
            require(proot.exists()) { "PRoot binary is not bundled" }
            require(prootLoader.exists()) { "PRoot loader is not bundled" }

            val runtimeDir = RuntimeManager.runtimeDir(context)
            val rootfs = RuntimeManager.rootfsDir(context)
            val tmpDir = File(runtimeDir, "tmp").apply { mkdirs() }
            val containerDir = File(game.containerPath).apply { mkdirs() }
            val prefixGuest = "/home/merlot/${game.id}"
            // Stale wineserver state from a killed session makes the next launch fail with
            // "a wine server seems to be running, but I cannot connect to it".
            File(containerDir, ".wineserver").deleteRecursively()
            // PRoot temporary socket aliases left behind by a SIGKILLed session.
            runCatching {
                tmpDir.listFiles()?.forEach { child ->
                    if (child.name.startsWith("proot-")) child.deleteRecursively()
                }
            }
            File(containerDir, "drive_c/windows/system32").mkdirs()
            File(containerDir, "drive_c/windows/syswow64").mkdirs()
            File(containerDir, "drive_c/merlot_installers").mkdirs()
            File(containerDir, "box64_cache").mkdirs()
            File(containerDir, "shader_cache").mkdirs()
            val dosDevices = File(containerDir, "dosdevices").apply { mkdirs() }
            ensureSymlink(File(dosDevices, "c:"), "../drive_c")
            ensureSymlink(File(dosDevices, "z:"), "/")

            val command = mutableListOf<String>()
            command += proot.absolutePath
            command += "--kill-on-exit"
            command += listOf("-r", rootfs.absolutePath)
            command += listOf("-w", prefixGuest)

            // Android system runtime: bionic linker64, libc and Vulkan/EGL libraries.
            // /linkerconfig is not bound: Android denies apps access to that directory. The
            // linker falls back to its default configuration and still finds libraries in
            // /apex and /system.
            for (dir in listOf("/system", "/apex", "/vendor", "/product", "/system_ext", "/odm")) {
                if (File(dir).isDirectory) {
                    command += listOf("-b", "$dir:$dir")
                }
            }
            // The linker reads /linkerconfig/ld.config.txt; binding the file (not the directory)
            // is allowed and removes the repeated "failed to find generated linker configuration"
            // warnings in the session log.
            val linkerConfig = File("/linkerconfig/ld.config.txt")
            if (linkerConfig.isFile && linkerConfig.canRead()) {
                command += listOf("-b", "${linkerConfig.absolutePath}:${linkerConfig.absolutePath}")
            }
            command += listOf("-b", "/dev:/dev")
            command += listOf("-b", "/proc:/proc")
            command += listOf("-b", "/sys:/sys")
            command += listOf("-b", "${tmpDir.absolutePath}:/tmp")
            command += listOf("-b", "${containerDir.absolutePath}:$prefixGuest")

            // Wine's winex11.so links against libandroid-sysvshm.so, and winevulkan/dlopen looks
            // for libvulkan.so.1. Make both visible next to the other driver libraries.
            val sysvShm = File(nativeDir, "libandroid_sysvshm.so")
            if (sysvShm.exists()) {
                command += listOf("-b", "${sysvShm.absolutePath}:/opt/wine/lib/libandroid-sysvshm.so")
            }
            val systemVulkan = File("/system/lib64/libvulkan.so")
            if (systemVulkan.isFile) {
                command += listOf("-b", "${systemVulkan.absolutePath}:/opt/wine/lib/libvulkan.so.1")
            }

            for (binding in manifest.libs) {
                val lib = File(nativeDir, binding.libName)
                if (!lib.exists()) continue
                val guestPath = when {
                    binding.guestTarget.startsWith(RuntimeBundle.SYSTEM32_PLACEHOLDER) ->
                        "$prefixGuest/drive_c/windows/system32/" +
                            binding.guestTarget.removePrefix(RuntimeBundle.SYSTEM32_PLACEHOLDER)
                    binding.guestTarget.startsWith(RuntimeBundle.SYSWOW64_PLACEHOLDER) ->
                        "$prefixGuest/drive_c/windows/syswow64/" +
                            binding.guestTarget.removePrefix(RuntimeBundle.SYSWOW64_PLACEHOLDER)
                    else -> binding.guestTarget
                }
                command += listOf("-b", "${lib.absolutePath}:$guestPath")
            }

            command += "/opt/wine/bin/wine"
            command += "explorer"
            command += "/desktop=Merlot,${game.displayWidth}x${game.displayHeight}"
            command += "C:\\merlot_installers\\${game.installerFileName}"

            val env = linkedMapOf<String, String>()
            env.putAll(TensorG3Optimizer.buildEnvProfile(game))
            env["HOME"] = prefixGuest
            env["DISPLAY"] = ":0"
            env["XDG_RUNTIME_DIR"] = "/tmp"
            env["TMPDIR"] = "/tmp"
            env["PATH"] = "/opt/wine/bin:/opt/box64:/system/bin"
            env["WINEPREFIX"] = prefixGuest
            env["WINEARCH"] = "win64"
            env["WINEDEBUG"] = "-all"
            env["PROOT_TMP_DIR"] = tmpDir.absolutePath
            env["PROOT_LOADER"] = prootLoader.absolutePath
            // /opt/wine/lib also holds the bundled Termux X11 client libraries (libX11.so,
            // libXext.so, ...) that winex11.so needs.
            env["LD_LIBRARY_PATH"] = "/opt/wine/lib/wine/aarch64-unix:/opt/wine/lib"
            env["XUSERFILESEARCHPATH"] = "/opt/wine/share/wine"
            env["LC_ALL"] = "C"
            env["LANG"] = "C"

            return LaunchPlan(
                command = command,
                env = env,
                workingDir = rootfs.absolutePath
            )
        }

        private fun ensureSymlink(link: File, target: String) {
            if (runCatching { Os.readlink(link.absolutePath) }.isSuccess) return
            runCatching { Os.symlink(target, link.absolutePath) }
        }
    }
}
