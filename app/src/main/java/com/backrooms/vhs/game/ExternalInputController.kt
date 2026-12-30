package com.backrooms.vhs.game

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.backrooms.vhs.ui.GameScreenMode
import com.backrooms.vhs.ui.GameViewModel
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

/**
 * Controlador unificado de entrada externa (Gamepad HID/Bluetooth/USB, Teclado y Mouse).
 * Coexiste con los controles táctiles sin interferir cuando el dispositivo externo está en reposo.
 */
class ExternalInputController(
    private val viewModel: GameViewModel,
    private val onRequestPointerCapture: () -> Unit,
    private val onReleasePointerCapture: () -> Unit
) {
    private companion object {
        const val STICK_DEADZONE = 0.15f
        const val TRIGGER_THRESHOLD = 0.35f
        const val HAT_THRESHOLD = 0.5f
        const val MAX_LOOK_DELTA_PX = 220f
        const val MOUSE_LOOK_MULTIPLIER = 1.15f
        const val GAMEPAD_YAW_RATE_RAD = 2.85f
        const val GAMEPAD_PITCH_RATE_RAD = 2.15f
    }

    // Teclas de movimiento mantenidas
    private var keyW = false
    private var keyS = false
    private var keyA = false
    private var keyD = false
    private var keyUp = false
    private var keyDown = false
    private var keyLeft = false
    private var keyRight = false

    // Acciones mantenidas (independientes por fuente para evitar bloqueos)
    private var keyShiftHeld = false
    private var padL3Held = false
    private var keyQHeld = false
    private var mouseLmbDismantleHeld = false
    private var padL2DigitalHeld = false
    private var padL2AnalogHeld = false
    private var keyTHeld = false
    private var padR2DigitalHeld = false
    private var padR2AnalogHeld = false

    // Ejes analógicos actuales de gamepad
    private var padMoveX = 0f
    private var padMoveY = 0f

    // Estado previo para evitar sobrescribir controles táctiles en reposo
    private var wasExternalMoveActive = false
    private var wasExternalSprintActive = false
    private var wasExternalDismantleActive = false
    private var wasExternalPttActive = false

    // Detección de flanco para D-pad analógico (HAT)
    private var prevHatX = 0
    private var prevHatY = 0

    // Cursor relativo fallback para mouse sin pointer capture (API 24-25 / emuladores)
    private var lastHoverX = Float.NaN
    private var lastHoverY = Float.NaN

    // Seguimiento de puntero capturado
    @Volatile
    var isPointerCaptured: Boolean = false

    fun syncMode(mode: GameScreenMode, hasNpcDialog: Boolean) {
        if (mode != GameScreenMode.PLAYING || hasNpcDialog) {
            onReleasePointerCapture()
            resetAllInputs()
        }
    }

    fun resetAllInputs() {
        keyW = false
        keyS = false
        keyA = false
        keyD = false
        keyUp = false
        keyDown = false
        keyLeft = false
        keyRight = false

        keyShiftHeld = false
        padL3Held = false
        keyQHeld = false
        mouseLmbDismantleHeld = false
        padL2DigitalHeld = false
        padL2AnalogHeld = false
        keyTHeld = false
        padR2DigitalHeld = false
        padR2AnalogHeld = false

        padMoveX = 0f
        padMoveY = 0f
        prevHatX = 0
        prevHatY = 0
        lastHoverX = Float.NaN
        lastHoverY = Float.NaN

        viewModel.renderer.externalLookRateX = 0f
        viewModel.renderer.externalLookRateY = 0f

        if (wasExternalMoveActive) {
            viewModel.setJoystickInput(0f, 0f)
            wasExternalMoveActive = false
        }
        if (wasExternalSprintActive) {
            viewModel.setSprinting(false)
            wasExternalSprintActive = false
        }
        if (wasExternalDismantleActive) {
            viewModel.setDismantling(false)
            wasExternalDismantleActive = false
        }
        if (wasExternalPttActive) {
            viewModel.setRadioPtt(false)
            wasExternalPttActive = false
        }
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        val state = viewModel.uiState.value
        val mode = state.mode
        val isDown = event.action == KeyEvent.ACTION_DOWN
        val isUp = event.action == KeyEvent.ACTION_UP
        if (!isDown && !isUp) return false

        val keyCode = event.keyCode
        val isRepeat = event.repeatCount > 0
        val fromGamepad = isGamepadKeySource(event.source)

        // Manejo universal de cierre/pausa fuera de la partida activa sin bloquear campos de texto
        if (mode != GameScreenMode.PLAYING) {
            if (!isDown || isRepeat) return false
            return handleOverlayKey(mode, keyCode, fromGamepad)
        }

        val hasNpcDialog = state.npcDialog != null
        val isBuildActive = state.hud.build.active

        // Teclas de gamepad (Xbox / PlayStation / HID)
        if (fromGamepad && handleGamepadKey(keyCode, isDown, isRepeat, hasNpcDialog, isBuildActive)) {
            return true
        }

        // Teclado: diálogo NPC abierto
        if (hasNpcDialog) {
            if (!isDown || isRepeat) return false
            return when (keyCode) {
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE -> {
                    viewModel.claimNpcSupplies()
                    true
                }
                KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_E -> {
                    viewModel.dismissNpcDialog()
                    true
                }
                else -> false
            }
        }

        // Movimiento con teclado (WASD / flechas que no vengan de D-pad de gamepad)
        if (!fromGamepad) {
            when (keyCode) {
                KeyEvent.KEYCODE_W -> { keyW = isDown; pushCombinedMovement(); return true }
                KeyEvent.KEYCODE_S -> { keyS = isDown; pushCombinedMovement(); return true }
                KeyEvent.KEYCODE_A -> { keyA = isDown; pushCombinedMovement(); return true }
                KeyEvent.KEYCODE_D -> { keyD = isDown; pushCombinedMovement(); return true }
                KeyEvent.KEYCODE_DPAD_UP -> { keyUp = isDown; pushCombinedMovement(); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { keyDown = isDown; pushCombinedMovement(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { keyLeft = isDown; pushCombinedMovement(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { keyRight = isDown; pushCombinedMovement(); return true }
                KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                    keyShiftHeld = isDown
                    pushCombinedSprint()
                    return true
                }
                KeyEvent.KEYCODE_Q -> {
                    keyQHeld = isDown
                    pushCombinedDismantle()
                    return true
                }
                KeyEvent.KEYCODE_T -> {
                    keyTHeld = isDown
                    pushCombinedPtt()
                    return true
                }
            }
        }

        // Acciones de un solo toque (solo flanco de bajada, ignorar autorepeat)
        if (!isDown || isRepeat) return false

        return when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> {
                if (isBuildActive) viewModel.confirmBuildPlacement() else viewModel.requestJump()
                true
            }
            KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_CTRL_LEFT -> {
                viewModel.toggleCrouch()
                true
            }
            KeyEvent.KEYCODE_E -> {
                viewModel.interactWithTarget()
                true
            }
            KeyEvent.KEYCODE_F -> {
                viewModel.toggleFlashlight()
                true
            }
            KeyEvent.KEYCODE_1 -> { viewModel.onHotbarSlotTap(0); true }
            KeyEvent.KEYCODE_2 -> { viewModel.onHotbarSlotTap(1); true }
            KeyEvent.KEYCODE_3 -> { viewModel.onHotbarSlotTap(2); true }
            KeyEvent.KEYCODE_4 -> { viewModel.onHotbarSlotTap(3); true }
            KeyEvent.KEYCODE_5 -> { viewModel.onHotbarSlotTap(4); true }
            KeyEvent.KEYCODE_R -> {
                if (isBuildActive) viewModel.rotateBuildRight() else viewModel.toggleRadioPower()
                true
            }
            KeyEvent.KEYCODE_Z -> {
                if (isBuildActive) { viewModel.rotateBuildLeft(); true } else false
            }
            KeyEvent.KEYCODE_X -> {
                if (isBuildActive) { viewModel.rotateBuildRight(); true } else false
            }
            KeyEvent.KEYCODE_G -> {
                if (isBuildActive) { viewModel.toggleBuildSnap(); true } else false
            }
            KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_TAB -> {
                onReleasePointerCapture()
                viewModel.openInventory()
                true
            }
            KeyEvent.KEYCODE_K -> {
                onReleasePointerCapture()
                viewModel.openCrafting()
                true
            }
            KeyEvent.KEYCODE_M -> {
                onReleasePointerCapture()
                viewModel.openMap()
                true
            }
            KeyEvent.KEYCODE_V -> {
                viewModel.toggleMic()
                true
            }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (isBuildActive) {
                    viewModel.confirmBuildPlacement()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_P -> {
                onReleasePointerCapture()
                if (isBuildActive) {
                    viewModel.cancelBuildMode()
                } else {
                    viewModel.openPause()
                }
                true
            }
            else -> false
        }
    }

    private fun handleOverlayKey(
        mode: GameScreenMode,
        keyCode: Int,
        fromGamepad: Boolean
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_ESCAPE -> {
                if (mode == GameScreenMode.SAVE_SELECT) {
                    viewModel.exitToMenuWithoutSave()
                    true
                } else if (mode != GameScreenMode.TITLE && mode != GameScreenMode.GAME_OVER && mode != GameScreenMode.MULTIPLAYER) {
                    viewModel.closeOverlay()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_BUTTON_B -> {
                if (mode == GameScreenMode.SAVE_SELECT) {
                    viewModel.exitToMenuWithoutSave()
                    true
                } else if (mode != GameScreenMode.TITLE && mode != GameScreenMode.GAME_OVER && mode != GameScreenMode.MULTIPLAYER) {
                    viewModel.closeOverlay()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_BUTTON_START -> {
                if (mode == GameScreenMode.PAUSED ||
                    mode == GameScreenMode.INVENTORY ||
                    mode == GameScreenMode.CRAFTING ||
                    mode == GameScreenMode.MAP ||
                    mode == GameScreenMode.STORAGE ||
                    mode == GameScreenMode.CRT ||
                    mode == GameScreenMode.SETTINGS
                ) {
                    viewModel.closeOverlay()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_BUTTON_SELECT -> {
                if (mode == GameScreenMode.MAP) {
                    viewModel.closeOverlay()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_TAB -> {
                if (!fromGamepad && mode == GameScreenMode.INVENTORY) {
                    viewModel.closeOverlay()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_K -> {
                if (!fromGamepad && mode == GameScreenMode.CRAFTING) {
                    viewModel.closeOverlay()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_M -> {
                if (!fromGamepad && mode == GameScreenMode.MAP) {
                    viewModel.closeOverlay()
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    private fun handleGamepadKey(
        keyCode: Int,
        isDown: Boolean,
        isRepeat: Boolean,
        hasNpcDialog: Boolean,
        isBuildActive: Boolean
    ): Boolean {
        // Mantener estado de botones analógicos/mantenidos
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_THUMBL -> {
                padL3Held = isDown
                pushCombinedSprint()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_L2 -> {
                padL2DigitalHeld = isDown
                pushCombinedDismantle()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_R2 -> {
                if (isBuildActive) {
                    if (isDown && !isRepeat) viewModel.confirmBuildPlacement()
                } else {
                    padR2DigitalHeld = isDown
                    pushCombinedPtt()
                }
                return true
            }
        }

        if (!isDown || isRepeat) return false

        if (hasNpcDialog) {
            return when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> { viewModel.claimNpcSupplies(); true }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X -> { viewModel.dismissNpcDialog(); true }
                else -> false
            }
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> {
                if (isBuildActive) viewModel.confirmBuildPlacement() else viewModel.requestJump()
                true
            }
            KeyEvent.KEYCODE_BUTTON_B -> {
                if (isBuildActive) viewModel.cancelBuildMode() else viewModel.toggleCrouch()
                true
            }
            KeyEvent.KEYCODE_BUTTON_X -> {
                viewModel.interactWithTarget()
                true
            }
            KeyEvent.KEYCODE_BUTTON_Y -> {
                viewModel.toggleFlashlight()
                true
            }
            KeyEvent.KEYCODE_BUTTON_L1 -> {
                if (isBuildActive) viewModel.rotateBuildLeft() else cycleHotbar(-1)
                true
            }
            KeyEvent.KEYCODE_BUTTON_R1 -> {
                if (isBuildActive) viewModel.rotateBuildRight() else cycleHotbar(1)
                true
            }
            KeyEvent.KEYCODE_BUTTON_THUMBR -> {
                if (isBuildActive) viewModel.toggleBuildSnap() else viewModel.toggleMic()
                true
            }
            KeyEvent.KEYCODE_BUTTON_SELECT -> {
                onReleasePointerCapture()
                viewModel.openMap()
                true
            }
            KeyEvent.KEYCODE_BUTTON_START -> {
                onReleasePointerCapture()
                viewModel.openPause()
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                onReleasePointerCapture()
                viewModel.openInventory()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                onReleasePointerCapture()
                viewModel.openMap()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (isBuildActive) viewModel.rotateBuildLeft() else cycleHotbar(-1)
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isBuildActive) viewModel.rotateBuildRight() else cycleHotbar(1)
                true
            }
            else -> false
        }
    }

    fun handleGenericMotionEvent(event: MotionEvent): Boolean {
        val state = viewModel.uiState.value
        if (state.mode != GameScreenMode.PLAYING || state.npcDialog != null) {
            return false
        }

        val source = event.source
        val isJoystick = (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        val isMouse = (source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
        val isBuildActive = state.hud.build.active

        // Rueda del mouse
        if (event.actionMasked == MotionEvent.ACTION_SCROLL && isMouse) {
            val scrollY = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (scrollY != 0f) {
                if (isBuildActive) {
                    if (scrollY > 0f) viewModel.rotateBuildLeft() else viewModel.rotateBuildRight()
                } else {
                    cycleHotbar(if (scrollY > 0f) -1 else 1)
                }
                return true
            }
        }

        // Mouse hover fallback cuando pointer capture no está activo (API 24-25 / emulador)
        if (isMouse && !isPointerCaptured) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER -> {
                    lastHoverX = event.x
                    lastHoverY = event.y
                    return false
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    lastHoverX = Float.NaN
                    lastHoverY = Float.NaN
                    return false
                }
                MotionEvent.ACTION_HOVER_MOVE -> {
                    if (!lastHoverX.isNaN() && !lastHoverY.isNaN()) {
                        val dx = (event.x - lastHoverX).coerceIn(-MAX_LOOK_DELTA_PX, MAX_LOOK_DELTA_PX)
                        val dy = (event.y - lastHoverY).coerceIn(-MAX_LOOK_DELTA_PX, MAX_LOOK_DELTA_PX)
                        if (abs(dx) > 0.01f || abs(dy) > 0.01f) {
                            viewModel.addLookDelta(dx * MOUSE_LOOK_MULTIPLIER, dy * MOUSE_LOOK_MULTIPLIER)
                        }
                    }
                    lastHoverX = event.x
                    lastHoverY = event.y
                    return false
                }
                MotionEvent.ACTION_BUTTON_PRESS -> {
                    return handleMouseButton(event.actionButton, isDown = true, isBuildActive = isBuildActive)
                }
                MotionEvent.ACTION_BUTTON_RELEASE -> {
                    return handleMouseButton(event.actionButton, isDown = false, isBuildActive = isBuildActive)
                }
            }
        }

        // Ejes analógicos de Gamepad
        if (isJoystick && event.actionMasked == MotionEvent.ACTION_MOVE) {
            // Stick izquierdo (movimiento)
            val rawLx = event.getAxisValue(MotionEvent.AXIS_X)
            val rawLy = event.getAxisValue(MotionEvent.AXIS_Y)
            padMoveX = applyDeadzone(rawLx, STICK_DEADZONE)
            padMoveY = -applyDeadzone(rawLy, STICK_DEADZONE) // adelante en Android es -Y
            pushCombinedMovement()

            // Stick derecho (cámara suave continua)
            var rawRx = event.getAxisValue(MotionEvent.AXIS_Z)
            var rawRy = event.getAxisValue(MotionEvent.AXIS_RZ)
            if (abs(rawRx) < STICK_DEADZONE && abs(rawRy) < STICK_DEADZONE) {
                rawRx = event.getAxisValue(MotionEvent.AXIS_RX)
                rawRy = event.getAxisValue(MotionEvent.AXIS_RY)
            }
            val sx = applyQuadraticCurve(rawRx, STICK_DEADZONE)
            val sy = applyQuadraticCurve(rawRy, STICK_DEADZONE)
            val sens = state.settings.lookSensitivity.coerceIn(0.3f, 3.0f)
            viewModel.renderer.externalLookRateX = sx * GAMEPAD_YAW_RATE_RAD * sens
            viewModel.renderer.externalLookRateY = -sy * GAMEPAD_PITCH_RATE_RAD * sens

            // Gatillos analógicos L2/R2
            val lTrigger = maxOf(
                event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
                event.getAxisValue(MotionEvent.AXIS_BRAKE)
            )
            val rTrigger = maxOf(
                event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                event.getAxisValue(MotionEvent.AXIS_GAS)
            )
            val nextL2 = lTrigger > TRIGGER_THRESHOLD
            if (nextL2 != padL2AnalogHeld) {
                padL2AnalogHeld = nextL2
                pushCombinedDismantle()
            }
            val nextR2 = rTrigger > TRIGGER_THRESHOLD
            if (nextR2 != padR2AnalogHeld) {
                padR2AnalogHeld = nextR2
                if (isBuildActive) {
                    if (nextR2) viewModel.confirmBuildPlacement()
                } else {
                    pushCombinedPtt()
                }
            }

            // D-pad analógico (HAT axes con detección de flanco)
            val hatX = axisToHatDir(event.getAxisValue(MotionEvent.AXIS_HAT_X))
            val hatY = axisToHatDir(event.getAxisValue(MotionEvent.AXIS_HAT_Y))
            if (hatX != 0 && hatX != prevHatX) {
                if (isBuildActive) {
                    if (hatX < 0) viewModel.rotateBuildLeft() else viewModel.rotateBuildRight()
                } else {
                    cycleHotbar(hatX)
                }
            }
            if (hatY != 0 && hatY != prevHatY) {
                if (hatY < 0) {
                    onReleasePointerCapture()
                    viewModel.openInventory()
                } else {
                    onReleasePointerCapture()
                    viewModel.openMap()
                }
            }
            prevHatX = hatX
            prevHatY = hatY
            return true
        }

        return false
    }

    /**
     * Procesa eventos relativos del puntero cuando el mouse está capturado (API 26+).
     */
    fun handleCapturedPointerEvent(event: MotionEvent): Boolean {
        val state = viewModel.uiState.value
        if (state.mode != GameScreenMode.PLAYING || state.npcDialog != null) {
            onReleasePointerCapture()
            return false
        }
        val isBuildActive = state.hud.build.active

        return when (event.actionMasked) {
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                val dx = event.x.coerceIn(-MAX_LOOK_DELTA_PX, MAX_LOOK_DELTA_PX)
                val dy = event.y.coerceIn(-MAX_LOOK_DELTA_PX, MAX_LOOK_DELTA_PX)
                if (abs(dx) > 0.01f || abs(dy) > 0.01f) {
                    viewModel.addLookDelta(dx * MOUSE_LOOK_MULTIPLIER, dy * MOUSE_LOOK_MULTIPLIER)
                }
                true
            }
            MotionEvent.ACTION_SCROLL -> {
                val scrollY = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                if (scrollY != 0f) {
                    if (isBuildActive) {
                        if (scrollY > 0f) viewModel.rotateBuildLeft() else viewModel.rotateBuildRight()
                    } else {
                        cycleHotbar(if (scrollY > 0f) -1 else 1)
                    }
                }
                true
            }
            MotionEvent.ACTION_BUTTON_PRESS -> {
                handleMouseButton(event.actionButton, isDown = true, isBuildActive = isBuildActive)
            }
            MotionEvent.ACTION_BUTTON_RELEASE -> {
                handleMouseButton(event.actionButton, isDown = false, isBuildActive = isBuildActive)
            }
            else -> true
        }
    }

    fun tryCapturePointerOnMouseClick(event: MotionEvent): Boolean {
        val state = viewModel.uiState.value
        if (state.mode != GameScreenMode.PLAYING || state.npcDialog != null) return false
        val isMouse = (event.source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
        if (isMouse && event.actionMasked == MotionEvent.ACTION_DOWN && !isPointerCaptured) {
            onRequestPointerCapture()
            return true
        }
        return false
    }

    private fun handleMouseButton(button: Int, isDown: Boolean, isBuildActive: Boolean): Boolean {
        return when (button) {
            MotionEvent.BUTTON_PRIMARY -> {
                if (isDown) {
                    if (isBuildActive) {
                        viewModel.confirmBuildPlacement()
                    } else {
                        viewModel.interactWithTarget()
                        mouseLmbDismantleHeld = true
                        pushCombinedDismantle()
                    }
                } else if (mouseLmbDismantleHeld) {
                    mouseLmbDismantleHeld = false
                    pushCombinedDismantle()
                }
                true
            }
            MotionEvent.BUTTON_SECONDARY -> {
                if (isDown) {
                    if (isBuildActive) viewModel.cancelBuildMode() else viewModel.toggleFlashlight()
                }
                true
            }
            MotionEvent.BUTTON_TERTIARY -> {
                if (isDown && isBuildActive) {
                    viewModel.toggleBuildSnap()
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    private fun cycleHotbar(delta: Int) {
        val current = viewModel.uiState.value.inventory.selectedHotbarIndex
        val next = ((current + delta) % 5 + 5) % 5
        viewModel.onHotbarSlotTap(next)
    }

    private fun pushCombinedMovement() {
        var kx = 0f
        var ky = 0f
        if (keyW || keyUp) ky += 1f
        if (keyS || keyDown) ky -= 1f
        if (keyD || keyRight) kx += 1f
        if (keyA || keyLeft) kx -= 1f

        var mx = kx + padMoveX
        var my = ky + padMoveY
        val len = hypot(mx, my)
        if (len > 1f) {
            mx /= len
            my /= len
        }
        val active = abs(mx) > 0.001f || abs(my) > 0.001f
        if (active) {
            viewModel.setJoystickInput(mx, my)
            wasExternalMoveActive = true
        } else if (wasExternalMoveActive) {
            viewModel.setJoystickInput(0f, 0f)
            wasExternalMoveActive = false
        }
    }

    private fun pushCombinedSprint() {
        val held = keyShiftHeld || padL3Held
        if (held != wasExternalSprintActive) {
            wasExternalSprintActive = held
            viewModel.setSprinting(held)
        }
    }

    private fun pushCombinedDismantle() {
        val held = keyQHeld || mouseLmbDismantleHeld || padL2DigitalHeld || padL2AnalogHeld
        if (held != wasExternalDismantleActive) {
            wasExternalDismantleActive = held
            viewModel.setDismantling(held)
        }
    }

    private fun pushCombinedPtt() {
        val held = keyTHeld || padR2DigitalHeld || padR2AnalogHeld
        if (held != wasExternalPttActive) {
            wasExternalPttActive = held
            viewModel.setRadioPtt(held)
        }
    }

    private fun applyDeadzone(value: Float, deadzone: Float): Float {
        val a = abs(value)
        if (a < deadzone) return 0f
        val norm = ((a - deadzone) / (1f - deadzone)).coerceIn(0f, 1f)
        return sign(value) * norm
    }

    private fun applyQuadraticCurve(value: Float, deadzone: Float): Float {
        val linear = applyDeadzone(value, deadzone)
        return sign(linear) * linear * linear
    }

    private fun axisToHatDir(v: Float): Int = when {
        v <= -HAT_THRESHOLD -> -1
        v >= HAT_THRESHOLD -> 1
        else -> 0
    }

    private fun isGamepadKeySource(source: Int): Boolean {
        return (source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }
}
