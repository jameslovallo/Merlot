package com.example.engine

import android.content.Context
import android.hardware.input.InputManager
import android.os.Build
import android.os.CombinedVibration
import android.os.VibrationEffect
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.example.data.local.GameEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class GamepadLayout(val id: String, val label: String) {
    XBOX_XINPUT("XBOX", "Xbox / XInput"),
    NINTENDO_SWAPPED("NINTENDO", "Swap A↔B & X↔Y")
}

data class ConnectedController(
    val deviceId: Int,
    val name: String,
    val vendorId: Int,
    val productId: Int,
    val supportsRumble: Boolean,
    val batteryPercent: Int?
)

data class GamepadState(
    val leftX: Float = 0f,
    val leftY: Float = 0f,
    val rightX: Float = 0f,
    val rightY: Float = 0f,
    val leftTrigger: Float = 0f,
    val rightTrigger: Float = 0f,
    val dpadUp: Boolean = false,
    val dpadDown: Boolean = false,
    val dpadLeft: Boolean = false,
    val dpadRight: Boolean = false,
    val buttonA: Boolean = false,
    val buttonB: Boolean = false,
    val buttonX: Boolean = false,
    val buttonY: Boolean = false,
    val buttonLb: Boolean = false,
    val buttonRb: Boolean = false,
    val buttonL3: Boolean = false,
    val buttonR3: Boolean = false,
    val buttonStart: Boolean = false,
    val buttonSelect: Boolean = false,
    val buttonGuide: Boolean = false
) {
    fun toXInputBitmask(layout: GamepadLayout): Int {
        var mask = 0
        if (dpadUp) mask = mask or 0x0001
        if (dpadDown) mask = mask or 0x0002
        if (dpadLeft) mask = mask or 0x0004
        if (dpadRight) mask = mask or 0x0008
        if (buttonStart) mask = mask or 0x0010
        if (buttonSelect) mask = mask or 0x0020
        if (buttonL3) mask = mask or 0x0040
        if (buttonR3) mask = mask or 0x0080
        if (buttonLb) mask = mask or 0x0100
        if (buttonRb) mask = mask or 0x0200
        if (buttonGuide) mask = mask or 0x0400

        val mappedA = if (layout == GamepadLayout.NINTENDO_SWAPPED) buttonB else buttonA
        val mappedB = if (layout == GamepadLayout.NINTENDO_SWAPPED) buttonA else buttonB
        val mappedX = if (layout == GamepadLayout.NINTENDO_SWAPPED) buttonY else buttonX
        val mappedY = if (layout == GamepadLayout.NINTENDO_SWAPPED) buttonX else buttonY

        if (mappedA) mask = mask or 0x1000
        if (mappedB) mask = mask or 0x2000
        if (mappedX) mask = mask or 0x4000
        if (mappedY) mask = mask or 0x8000
        return mask
    }

    fun toHexReport(layout: GamepadLayout): String {
        val btn = toXInputBitmask(layout)
        val lt = (leftTrigger.coerceIn(0f, 1f) * 255f).roundToInt()
        val rt = (rightTrigger.coerceIn(0f, 1f) * 255f).roundToInt()
        val lx = (leftX.coerceIn(-1f, 1f) * 32767f).roundToInt()
        val ly = (-leftY.coerceIn(-1f, 1f) * 32767f).roundToInt()
        val rx = (rightX.coerceIn(-1f, 1f) * 32767f).roundToInt()
        val ry = (-rightY.coerceIn(-1f, 1f) * 32767f).roundToInt()
        return "BTN:0x${btn.toString(16).uppercase().padStart(4, '0')} LT:$lt RT:$rt LS:($lx,$ly) RS:($rx,$ry)"
    }
}

class GamepadController(private val context: Context) {
    private val inputManager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager

    private val _controllers = MutableStateFlow<List<ConnectedController>>(emptyList())
    val controllers: StateFlow<List<ConnectedController>> = _controllers.asStateFlow()

    private val _state = MutableStateFlow(GamepadState())
    val state: StateFlow<GamepadState> = _state.asStateFlow()

    private val _deadzone = MutableStateFlow(0.12f)
    val deadzone: StateFlow<Float> = _deadzone.asStateFlow()

    private val _layout = MutableStateFlow(GamepadLayout.XBOX_XINPUT)
    val layout: StateFlow<GamepadLayout> = _layout.asStateFlow()

    private val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshConnectedControllers()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshConnectedControllers()
        override fun onInputDeviceChanged(deviceId: Int) = refreshConnectedControllers()
    }

    fun startListening() {
        refreshConnectedControllers()
        inputManager?.registerInputDeviceListener(listener, null)
    }

    fun stopListening() {
        inputManager?.unregisterInputDeviceListener(listener)
    }

    fun refreshConnectedControllers() {
        val found = InputDevice.getDeviceIds().toList().mapNotNull { id ->
            val device = InputDevice.getDevice(id) ?: return@mapNotNull null
            if (!isGamepadDevice(device)) return@mapNotNull null
            val hasRumble = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                device.vibratorManager.vibratorIds.isNotEmpty()
            } else {
                @Suppress("DEPRECATION")
                device.vibrator.hasVibrator()
            }
            val batteryPct = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cap = device.batteryState.capacity
                if (cap in 0f..1f) (cap * 100f).roundToInt() else null
            } else {
                null
            }
            ConnectedController(
                deviceId = device.id,
                name = device.name.ifBlank { "Gamepad" },
                vendorId = device.vendorId,
                productId = device.productId,
                supportsRumble = hasRumble,
                batteryPercent = batteryPct
            )
        }
        _controllers.value = found
    }

    fun setDeadzone(value: Float) {
        _deadzone.value = value.coerceIn(0f, 0.35f)
    }

    fun setLayout(layout: GamepadLayout) {
        _layout.value = layout
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        val source = event.source
        val isFromPad = (source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (source and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
        if (!isFromPad) return false

        val pressed = event.action == KeyEvent.ACTION_DOWN
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false

        var handled = true
        _state.update { s ->
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> s.copy(buttonA = pressed)
                KeyEvent.KEYCODE_BUTTON_B -> s.copy(buttonB = pressed)
                KeyEvent.KEYCODE_BUTTON_X -> s.copy(buttonX = pressed)
                KeyEvent.KEYCODE_BUTTON_Y -> s.copy(buttonY = pressed)
                KeyEvent.KEYCODE_BUTTON_L1 -> s.copy(buttonLb = pressed)
                KeyEvent.KEYCODE_BUTTON_R1 -> s.copy(buttonRb = pressed)
                KeyEvent.KEYCODE_BUTTON_L2 -> s.copy(leftTrigger = if (pressed) 1f else 0f)
                KeyEvent.KEYCODE_BUTTON_R2 -> s.copy(rightTrigger = if (pressed) 1f else 0f)
                KeyEvent.KEYCODE_BUTTON_THUMBL -> s.copy(buttonL3 = pressed)
                KeyEvent.KEYCODE_BUTTON_THUMBR -> s.copy(buttonR3 = pressed)
                KeyEvent.KEYCODE_BUTTON_START -> s.copy(buttonStart = pressed)
                KeyEvent.KEYCODE_BUTTON_SELECT -> s.copy(buttonSelect = pressed)
                KeyEvent.KEYCODE_BUTTON_MODE -> s.copy(buttonGuide = pressed)
                KeyEvent.KEYCODE_DPAD_UP -> s.copy(dpadUp = pressed)
                KeyEvent.KEYCODE_DPAD_DOWN -> s.copy(dpadDown = pressed)
                KeyEvent.KEYCODE_DPAD_LEFT -> s.copy(dpadLeft = pressed)
                KeyEvent.KEYCODE_DPAD_RIGHT -> s.copy(dpadRight = pressed)
                else -> {
                    handled = false
                    s
                }
            }
        }
        return handled
    }

    fun handleMotionEvent(event: MotionEvent): Boolean {
        val isJoystick = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!isJoystick || event.action != MotionEvent.ACTION_MOVE) return false

        val dz = _deadzone.value
        val (lx, ly) = applyRadialDeadzone(
            event.getAxisValue(MotionEvent.AXIS_X),
            event.getAxisValue(MotionEvent.AXIS_Y),
            dz
        )
        val rawRx = event.getAxisValue(MotionEvent.AXIS_Z)
            .takeIf { abs(it) > 0.001f } ?: event.getAxisValue(MotionEvent.AXIS_RX)
        val rawRy = event.getAxisValue(MotionEvent.AXIS_RZ)
            .takeIf { abs(it) > 0.001f } ?: event.getAxisValue(MotionEvent.AXIS_RY)
        val (rx, ry) = applyRadialDeadzone(rawRx, rawRy, dz)

        val lt = maxOf(
            event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_BRAKE)
        ).coerceIn(0f, 1f)
        val rt = maxOf(
            event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_GAS)
        ).coerceIn(0f, 1f)

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)

        _state.update {
            it.copy(
                leftX = lx,
                leftY = ly,
                rightX = rx,
                rightY = ry,
                leftTrigger = lt,
                rightTrigger = rt,
                dpadLeft = hatX < -0.5f,
                dpadRight = hatX > 0.5f,
                dpadUp = hatY < -0.5f,
                dpadDown = hatY > 0.5f
            )
        }
        return true
    }

    fun updateVirtualState(transform: (GamepadState) -> GamepadState) {
        _state.update(transform)
    }

    fun triggerRumble(durationMs: Long = 160L, amplitude: Int = 180): Boolean {
        val device = _controllers.value.firstOrNull { it.supportsRumble }
            ?.let { InputDevice.getDevice(it.deviceId) } ?: return false
        val effect = VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255))
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                device.vibratorManager.vibrate(CombinedVibration.createParallel(effect))
            } else {
                @Suppress("DEPRECATION")
                device.vibrator.vibrate(effect)
            }
            true
        }.getOrDefault(false)
    }

    fun saveInputConfigForGame(game: GameEntity) {
        val dir = File(game.containerPath).apply { mkdirs() }
        val file = File(dir, "merlot_input.conf")
        val pad = _controllers.value.firstOrNull()
        file.writeText(
            buildString {
                appendLine("# Merlot XInput Controller Profile")
                appendLine("layout=${_layout.value.id}")
                appendLine("deadzone=${"%.2f".format(_deadzone.value)}")
                appendLine("xinput_enabled=1")
                appendLine("dinput_fallback=1")
                if (pad != null) {
                    appendLine("controller_name=${pad.name}")
                    appendLine("controller_vid_pid=${"%04X:%04X".format(pad.vendorId, pad.productId)}")
                }
            }
        )
    }

    private fun applyRadialDeadzone(x: Float, y: Float, deadzone: Float): Pair<Float, Float> {
        val mag = hypot(x.toDouble(), y.toDouble()).toFloat()
        if (mag < deadzone || mag < 1e-4f) return 0f to 0f
        val scaled = ((mag - deadzone) / (1f - deadzone)).coerceIn(0f, 1f)
        val factor = scaled / mag
        return (x * factor).coerceIn(-1f, 1f) to (y * factor).coerceIn(-1f, 1f)
    }

    private fun isGamepadDevice(device: InputDevice): Boolean {
        if (device.isVirtual) return false
        val sources = device.sources
        return (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }
}
