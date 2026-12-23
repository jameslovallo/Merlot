package com.example.engine

import android.content.Context
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.winlator.widget.XServerView
import com.winlator.xconnector.UnixSocketConfig
import com.winlator.xconnector.XConnectorEpoll
import com.winlator.xserver.Pointer
import com.winlator.xserver.ScreenInfo
import com.winlator.xserver.XClientConnectionHandler
import com.winlator.xserver.XClientRequestHandler
import com.winlator.xserver.XServer
import kotlin.math.abs

/**
 * Hosts the bundled in-app X server (the Winlator-derived Java X11 server) and its OpenGL ES
 * surface. The server listens on <runtimeDir>/tmp/.X11-unix/X0, which PRoot binds to /tmp inside
 * the guest, so Wine connects to DISPLAY=:0 without any external app.
 */
class XServerHost(private val context: Context) {

    private var server: XServer? = null
    private var connector: XConnectorEpoll? = null
    private var screenInfo: ScreenInfo? = null
    private var view: XServerView? = null

    private var leftButtonDown = false
    private var twoFingerGesture = false
    private var twoFingerMoved = false
    private var gestureDownTime = 0L
    private var twoFingerY = 0f

    val isRunning: Boolean
        @Synchronized get() = server != null

    /** Reason the last [start] call failed, for the UI snackbar and logs. */
    @Volatile
    var lastError: String? = null
        private set

    @Synchronized
    fun start(width: Int, height: Int): Boolean {
        stopLocked()
        lastError = null
        return runCatching {
            val info = ScreenInfo(width, height)
            val socketConfig = UnixSocketConfig.create(
                RuntimeManager.runtimeDir(context).absolutePath,
                UnixSocketConfig.XSERVER_PATH
            )
            val xs = XServer(info)
            val epoll = XConnectorEpoll(
                socketConfig,
                XClientConnectionHandler(xs),
                XClientRequestHandler()
            )
            epoll.setInitialInputBufferCapacity(262144)
            epoll.setCanReceiveAncillaryMessages(true)
            epoll.start()
            server = xs
            connector = epoll
            screenInfo = info
            Log.i(TAG, "In-app X server listening at ${socketConfig.path} (${width}x$height)")
            true
        }.getOrElse { err ->
            Log.e(TAG, "In-app X server failed to start", err)
            lastError = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
            stopLocked()
            false
        }
    }

    @Synchronized
    fun stop() {
        stopLocked()
    }

    private fun stopLocked() {
        val epoll = connector
        connector = null
        if (epoll != null) {
            runCatching { epoll.destroy() }.onFailure { Log.w(TAG, "X connector stop failed", it) }
        }
        val oldView = view
        view = null
        if (oldView != null) {
            runCatching { oldView.onPause() }
        }
        server = null
        screenInfo = null
        leftButtonDown = false
        twoFingerGesture = false
    }

    /**
     * Builds the GL surface for the running X server. Call this on the UI thread.
     */
    @Synchronized
    fun createView(uiContext: Context): View? {
        val xs = server ?: return null
        view?.let { return it }
        val created = XServerView(uiContext, xs)
        xs.setRenderer(created.renderer)
        created.isFocusable = true
        created.isFocusableInTouchMode = true
        created.setOnTouchListener { v, event -> handleTouch(v, event) }
        created.setOnKeyListener { _, _, event -> handleKey(event) }
        created.requestFocus()
        view = created
        return created
    }

    private fun mapToGuest(view: View, x: Float, y: Float): Pair<Int, Int> {
        val info = screenInfo ?: return 0 to 0
        val vt = (view as? XServerView)?.renderer?.viewTransformation
        val viewWidth = view.width.coerceAtLeast(1).toFloat()
        val viewHeight = view.height.coerceAtLeast(1).toFloat()
        val hasTransform = vt != null && vt.viewWidth > 0 && vt.viewHeight > 0
        val width = if (hasTransform) vt!!.viewWidth.toFloat() else viewWidth
        val height = if (hasTransform) vt!!.viewHeight.toFloat() else viewHeight
        val offsetX = if (hasTransform) vt!!.viewOffsetX.toFloat() else 0f
        val offsetY = if (hasTransform) vt!!.viewOffsetY.toFloat() else 0f
        val gx = (((x - offsetX) / width) * info.width).toInt().coerceIn(0, info.width - 1)
        val gy = (((y - offsetY) / height) * info.height).toInt().coerceIn(0, info.height - 1)
        return gx to gy
    }

    /**
     * Direct touch acts as the X pointer: touch and drag moves the pointer and holds the left
     * button; a two-finger tap is a right click; a two-finger drag sends wheel events.
     */
    private fun handleTouch(view: View, event: MotionEvent): Boolean {
        val xs = server ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                twoFingerGesture = false
                twoFingerMoved = false
                gestureDownTime = event.eventTime
                leftButtonDown = true
                val (gx, gy) = mapToGuest(view, event.x, event.y)
                xs.injectPointerMove(gx, gy)
                xs.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2 && !twoFingerGesture) {
                    if (leftButtonDown) {
                        xs.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT)
                        leftButtonDown = false
                    }
                    twoFingerGesture = true
                    twoFingerMoved = false
                    twoFingerY = event.getY(0)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (twoFingerGesture) {
                    val y = event.getY(0)
                    val dy = y - twoFingerY
                    val threshold = view.height.coerceAtLeast(1) * 0.08f
                    if (abs(dy) > threshold) {
                        twoFingerMoved = true
                        val button = if (dy < 0) {
                            Pointer.Button.BUTTON_SCROLL_UP
                        } else {
                            Pointer.Button.BUTTON_SCROLL_DOWN
                        }
                        xs.injectPointerButtonPress(button)
                        xs.injectPointerButtonRelease(button)
                        twoFingerY = y
                    }
                } else if (leftButtonDown) {
                    val (gx, gy) = mapToGuest(view, event.x, event.y)
                    xs.injectPointerMove(gx, gy)
                }
            }
            MotionEvent.ACTION_UP -> {
                if (twoFingerGesture) {
                    if (!twoFingerMoved && event.eventTime - gestureDownTime < 450L) {
                        val (gx, gy) = mapToGuest(view, event.getX(0), event.getY(0))
                        xs.injectPointerMove(gx, gy)
                        xs.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT)
                        xs.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT)
                    }
                    twoFingerGesture = false
                } else {
                    val (gx, gy) = mapToGuest(view, event.x, event.y)
                    xs.injectPointerMove(gx, gy)
                    if (leftButtonDown) {
                        xs.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT)
                        leftButtonDown = false
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (leftButtonDown) {
                    xs.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT)
                    leftButtonDown = false
                }
                twoFingerGesture = false
            }
        }
        return true
    }

    private fun handleKey(event: KeyEvent): Boolean {
        val xs = server ?: return false
        return runCatching { xs.keyboard.onKeyEvent(event) }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "MerlotXServer"
    }
}
