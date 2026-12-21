package app.padlink.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import app.padlink.core.Layout
import app.padlink.core.PlayArea
import app.padlink.core.TouchEngine
import app.padlink.core.TouchPhase
import app.padlink.ui.common.PadRenderer
import app.padlink.ui.play.PadVisualTracker
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.ThemeCatalogSpec

internal data class TouchTestSnapshot(
    val fingerCount: Int = 0,
    val buttons: Int = 0,
    val lt: Float = 0f,
    val rt: Float = 0f,
    val lx: Float = 0f,
    val ly: Float = 0f,
    val rx: Float = 0f,
    val ry: Float = 0f,
)

/**
 * Local multi-touch diagnostic View using the real [TouchEngine] and [PadRenderer].
 * Never sends data over Bluetooth or UDP.
 */
internal class MultiTouchTestView(context: Context) : View(context) {
    private val touchEngine = TouchEngine()
    private val renderer = PadRenderer().apply { showChrome = false }
    private val visualTracker = PadVisualTracker()

    private var layout: Layout? = null
    private var catalog: ThemeCatalogSpec = ThemeCatalogSpec()
    private var defaultAccentId: String = "amber"
    private var defaultStyle: String = "tinted"

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
        color = PadColors.AccentDefault.let {
            android.graphics.Color.argb(
                220,
                (it.red * 255).toInt(),
                (it.green * 255).toInt(),
                (it.blue * 255).toInt(),
            )
        }
    }
    private val ringRadius = 26f * resources.displayMetrics.density

    private var pointerCount = 0
    private val pointerX = FloatArray(TouchEngine.MAX_POINTERS)
    private val pointerY = FloatArray(TouchEngine.MAX_POINTERS)
    private var lastSnapshot = TouchTestSnapshot()

    var onSnapshot: (TouchTestSnapshot) -> Unit = {}

    fun bind(layout: Layout, catalog: ThemeCatalogSpec, accentId: String, style: String) {
        if (this.layout == layout && this.catalog == catalog &&
            this.defaultAccentId == accentId && this.defaultStyle == style
        ) return
        this.layout = layout
        this.catalog = catalog
        this.defaultAccentId = accentId
        this.defaultStyle = style
        rebuildGeometry()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildGeometry()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val now = SystemClock.uptimeMillis()
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                touchEngine.onEvent(event.getPointerId(idx), TouchPhase.DOWN, event.getX(idx), event.getY(idx), now)
                recordPointers(event, excludeIndex = -1)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    touchEngine.onEvent(event.getPointerId(i), TouchPhase.MOVE, event.getX(i), event.getY(i), now)
                }
                recordPointers(event, excludeIndex = -1)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                touchEngine.onEvent(event.getPointerId(idx), TouchPhase.UP, event.getX(idx), event.getY(idx), now)
                recordPointers(event, excludeIndex = idx)
            }
            MotionEvent.ACTION_CANCEL -> {
                touchEngine.cancelAll()
                pointerCount = 0
            }
            else -> return false
        }
        visualTracker.sync(touchEngine, renderer, dtMs = 0f, detectHaptic = false, reduceMotion = true)
        publishSnapshotIfChanged()
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        renderer.draw(canvas)
        for (i in 0 until pointerCount) {
            canvas.drawCircle(pointerX[i], pointerY[i], ringRadius, ringPaint)
        }
    }

    private fun recordPointers(event: MotionEvent, excludeIndex: Int) {
        var out = 0
        for (i in 0 until event.pointerCount) {
            if (i == excludeIndex) continue
            if (out >= TouchEngine.MAX_POINTERS) break
            pointerX[out] = event.getX(i)
            pointerY[out] = event.getY(i)
            out++
        }
        pointerCount = out
    }

    private fun publishSnapshotIfChanged() {
        val st = touchEngine.state
        val next = TouchTestSnapshot(
            fingerCount = pointerCount,
            buttons = st.buttons,
            lt = st.lt,
            rt = st.rt,
            lx = st.lx,
            ly = st.ly,
            rx = st.rx,
            ry = st.ry,
        )
        if (next != lastSnapshot) {
            lastSnapshot = next
            onSnapshot(next)
        }
    }

    private fun rebuildGeometry() {
        val current = layout ?: return
        if (width <= 0 || height <= 0) return
        val isLandscape = width >= height
        val area = PlayArea(0f, 0f, width.toFloat(), height.toFloat())
        val controls = if (isLandscape) current.landscape else current.portrait
        renderer.configure(current, controls, area, isLandscape, catalog, defaultAccentId, defaultStyle)
        touchEngine.setControls(
            controls,
            area,
            floating = current.floatingSticks,
            stickCompL = current.stickCompL,
            stickCompR = current.stickCompR,
        )
        visualTracker.resetForControls(controls, touchEngine, renderer.controlCount)
        pointerCount = 0
        publishSnapshotIfChanged()
        invalidate()
    }
}
