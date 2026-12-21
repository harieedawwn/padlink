package app.padlink.ui.play

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.padlink.core.*
import app.padlink.haptics.PadHaptics
import app.padlink.link.LatencyTestRecorder
import app.padlink.link.PadStateSink
import app.padlink.ui.common.PadRenderer
import app.padlink.ui.common.isReduceMotionEnabled
import app.padlink.ui.theme.PadStrokeTokens
import app.padlink.ui.theme.ThemeCatalogSpec

/**
 * Low-latency multi-touch controller View.
 * Zero-allocation input path: MotionEvent -> TouchEngine -> PadStateSink (ReportPump),
 * bypassing Compose state completely.
 */
class PadView(context: Context) : View(context) {
    private val touchEngine = TouchEngine()
    private val keyBindings = KeyBindings()
    private val combinedState = PadState()
    private val renderer = PadRenderer()
    private val visualTracker = PadVisualTracker()
    private var reduceMotion = context.isReduceMotionEnabled()
    private val scratchRect = Rect()
    private val exclusionRects = listOf(Rect(), Rect())

    private var layout: Layout? = null
    private var catalog: ThemeCatalogSpec = ThemeCatalogSpec()
    private var defaultAccentId: String = "amber"
    private var defaultStyle: String = "tinted"
    private var cutoutLeft = 0
    private var cutoutRight = 0
    private var cutoutTop = 0
    private var cutoutBottom = 0
    private var chromePointerId = -1
    private var animScheduled = false
    private var lastAnimMs = 0L
    private var lastFingerDownEventTimeMs = 0L

    var stateSink: PadStateSink? = null
    var haptics: PadHaptics? = null
    var onOpenPanel: (() -> Unit)? = null
    var showChrome: Boolean = true
        set(value) { field = value; renderer.showChrome = value }
    var unbufferedTouchEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (value && isAttachedToWindow && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_POINTER)
            }
        }

    private val animRunnable = Runnable {
        animScheduled = false
        val now = SystemClock.uptimeMillis()
        val dt = (now - lastAnimMs).coerceIn(1L, 64L).toFloat()
        lastAnimMs = now
        if (visualTracker.hasAnyTurboPressed(renderer.controlCount)) {
            touchEngine.tick(now)
            pushStateToSink()
        }
        syncVisuals(dt, detectHaptic = false)
    }

    private val keyDeadlineRunnable = Runnable {
        val now = SystemClock.uptimeMillis()
        if (keyBindings.tick(now)) pushStateToSink()
        scheduleNextKeyDeadline(now)
    }

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            if (cut.left != cutoutLeft || cut.right != cutoutRight || cut.top != cutoutTop || cut.bottom != cutoutBottom) {
                cutoutLeft = cut.left; cutoutRight = cut.right; cutoutTop = cut.top; cutoutBottom = cut.bottom
                rebuildGeometry(neutralize = true)
            }
            insets
        }
    }

    fun bind(layout: Layout, catalog: ThemeCatalogSpec, defaultAccentId: String, defaultStyle: String) {
        if (this.layout == layout && this.catalog == catalog &&
            this.defaultAccentId == defaultAccentId && this.defaultStyle == defaultStyle
        ) return
        this.layout = layout; this.catalog = catalog
        this.defaultAccentId = defaultAccentId; this.defaultStyle = defaultStyle
        keyBindings.setBindings(layout.volUp, layout.volDown)
        rebuildGeometry(neutralize = true)
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val isVolUp = code == KeyEvent.KEYCODE_VOLUME_UP
        val now = SystemClock.uptimeMillis()
        val consumed = when (event.action) {
            KeyEvent.ACTION_DOWN -> keyBindings.onKeyDown(isVolUp, now)
            KeyEvent.ACTION_UP -> keyBindings.onKeyUp(isVolUp, now)
            else -> false
        }
        if (consumed) { pushStateToSink(); scheduleNextKeyDeadline(now) }
        return consumed
    }

    fun cancelAllAndNeutralize() {
        removeCallbacks(keyDeadlineRunnable)
        chromePointerId = -1; lastFingerDownEventTimeMs = 0L
        if (renderer.chromePressAnim != 0f) {
            renderer.chromePressAnim = 0f
            renderer.getChromeDirtyBounds(scratchRect)
            invalidateDirtyRect(scratchRect)
        }
        touchEngine.cancelAll(); keyBindings.reset(); combinedState.reset()
        stateSink?.submitNeutral()
        syncVisuals(dtMs = PadStrokeTokens.PRESS_OUT_MS, detectHaptic = false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateGestureExclusion(w, h)
        rebuildGeometry(neutralize = true)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) reduceMotion = context.isReduceMotionEnabled() else cancelAllAndNeutralize()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (unbufferedTouchEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_POINTER)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(animRunnable); removeCallbacks(keyDeadlineRunnable)
        animScheduled = false; cancelAllAndNeutralize()
        super.onDetachedFromWindow()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (unbufferedTouchEnabled && Build.VERSION.SDK_INT < Build.VERSION_CODES.R && action == MotionEvent.ACTION_DOWN) {
            requestUnbufferedDispatch(event)
        }
        val now = SystemClock.uptimeMillis()
        val evTime = event.eventTime
        if (lastFingerDownEventTimeMs > 0L && action != MotionEvent.ACTION_DOWN) {
            LatencyTestRecorder.recordTouchPause((evTime - lastFingerDownEventTimeMs).coerceAtLeast(0L))
        }

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex; val pid = event.getPointerId(idx)
                val x = event.getX(idx); val y = event.getY(idx)
                if (showChrome && chromePointerId == -1 && renderer.hitTestChrome(x, y)) {
                    chromePointerId = pid; renderer.chromePressAnim = 1f; haptics?.onControlPress()
                    renderer.getChromeDirtyBounds(scratchRect); invalidateDirtyRect(scratchRect)
                    return true
                }
                touchEngine.onEvent(pid, TouchPhase.DOWN, x, y, now)
            }
            MotionEvent.ACTION_MOVE -> {
                var i = 0; val n = event.pointerCount
                while (i < n) {
                    val pid = event.getPointerId(i); val x = event.getX(i); val y = event.getY(i)
                    if (pid == chromePointerId) {
                        val next = if (renderer.hitTestChrome(x, y)) 1f else 0f
                        if (next != renderer.chromePressAnim) {
                            renderer.chromePressAnim = next
                            renderer.getChromeDirtyBounds(scratchRect); invalidateDirtyRect(scratchRect)
                        }
                    } else touchEngine.onEvent(pid, TouchPhase.MOVE, x, y, now)
                    i++
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex; val pid = event.getPointerId(idx)
                if (pid == chromePointerId) {
                    val inside = renderer.hitTestChrome(event.getX(idx), event.getY(idx))
                    chromePointerId = -1; renderer.chromePressAnim = 0f
                    renderer.getChromeDirtyBounds(scratchRect); invalidateDirtyRect(scratchRect)
                    if (inside) { cancelAllAndNeutralize(); onOpenPanel?.invoke() }
                    return true
                }
                touchEngine.onEvent(pid, TouchPhase.UP, event.getX(idx), event.getY(idx), now)
            }
            MotionEvent.ACTION_CANCEL -> { cancelAllAndNeutralize(); return true }
            else -> return false
        }

        val fingerDownAfter = when (action) {
            MotionEvent.ACTION_UP -> false
            MotionEvent.ACTION_POINTER_UP -> event.pointerCount > 1
            else -> true
        }
        lastFingerDownEventTimeMs = if (fingerDownAfter) evTime else 0L
        pushStateToSink(fingerDown = fingerDownAfter, touchEventUptimeMs = evTime)
        syncVisuals(dtMs = 0f, detectHaptic = true)
        return true
    }

    override fun onDraw(canvas: Canvas) { renderer.draw(canvas) }

    private fun pushStateToSink(fingerDown: Boolean = false, touchEventUptimeMs: Long = 0L) {
        combinedState.copyFrom(touchEngine.state)
        keyBindings.applyTo(combinedState)
        stateSink?.submit(combinedState, fingerDown = fingerDown, touchEventUptimeMs = touchEventUptimeMs)
    }

    private fun syncVisuals(dtMs: Float, detectHaptic: Boolean) {
        visualTracker.sync(touchEngine, renderer, dtMs, detectHaptic, reduceMotion = reduceMotion)
        if (visualTracker.shouldTriggerHaptic) haptics?.onControlPress()
        if (visualTracker.anyDirty) invalidateDirtyRect(visualTracker.dirtyRect)
        if (visualTracker.needNextFrame && !animScheduled) {
            animScheduled = true; lastAnimMs = SystemClock.uptimeMillis(); postOnAnimation(animRunnable)
        }
    }

    private fun rebuildGeometry(neutralize: Boolean) {
        val current = layout ?: return
        if (width <= 0 || height <= 0) return
        val isLandscape = width >= height
        val left = cutoutLeft.toFloat(); val right = cutoutRight.toFloat()
        val top = if (isLandscape) 0f else cutoutTop.toFloat()
        val bottom = if (isLandscape) 0f else cutoutBottom.toFloat()
        val area = PlayArea(left, top, (width - left - right).coerceAtLeast(1f), (height - top - bottom).coerceAtLeast(1f))
        val controls = if (isLandscape) current.landscape else current.portrait
        renderer.configure(current, controls, area, isLandscape, catalog, defaultAccentId, defaultStyle)
        touchEngine.setControls(controls, area, floating = current.floatingSticks, stickCompL = current.stickCompL, stickCompR = current.stickCompR)
        visualTracker.resetForControls(controls, touchEngine, renderer.controlCount)
        if (neutralize) { chromePointerId = -1; keyBindings.reset(); combinedState.reset(); stateSink?.submitNeutral() }
        invalidate()
    }

    private fun scheduleNextKeyDeadline(nowMs: Long) {
        removeCallbacks(keyDeadlineRunnable)
        val deadline = keyBindings.nextDeadlineMs() ?: return
        postDelayed(keyDeadlineRunnable, (deadline - nowMs).coerceAtLeast(1L))
    }

    private fun updateGestureExclusion(w: Int, h: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || w <= 0 || h <= 0) return
        val density = resources.displayMetrics.density
        val maxBandPx = (200f * density).toInt().coerceAtMost(h)
        val stripWidth = (40f * density).toInt().coerceAtMost(w / 4)
        val top = ((h - maxBandPx) * 0.65f).toInt().coerceIn(0, h - maxBandPx)
        exclusionRects[0].set(0, top, stripWidth, top + maxBandPx)
        exclusionRects[1].set(w - stripWidth, top, w, top + maxBandPx)
        systemGestureExclusionRects = exclusionRects
    }

    @Suppress("DEPRECATION")
    private fun invalidateDirtyRect(rect: Rect) { if (!rect.isEmpty) invalidate(rect) }
}
