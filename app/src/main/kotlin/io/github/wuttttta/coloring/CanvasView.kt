package io.github.wuttttta.coloring

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * The coloring page: shows it, and turns fingers and pens into paint.
 *
 * Three layers, bottom to top: white paper, the child's colors ([Doc.color]), the black line art.
 * The lines are always on top, so no amount of scribbling can damage the drawing.
 *
 * One finger (or a pen) paints, two fingers zoom and move the page. While a pen is on the screen
 * fingers are ignored, so a hand resting on the glass doesn't paint.
 */
class CanvasView(context: Context) : View(context) {

    enum class Tool {
        /** Tap an area to fill it. */
        FILL,
        /** Paints only inside the area the stroke started in. */
        BRUSH,
        /** Paints anywhere. */
        MARKER,
        ERASER,
    }

    var tool = Tool.FILL
    var color = Color.RED
    /** Paint with changing rainbow colors instead of [color]. */
    var rainbow = false
    /** 0 = thin, 1 = medium, 2 = thick. */
    var sizeIndex = 1

    var onUndoChanged: ((Boolean) -> Unit)? = null
    var onZoomChanged: ((Boolean) -> Unit)? = null

    /** True when the colors changed since the page was loaded or last handed out for saving. */
    var dirty = false
        private set

    private class Doc(val lines: Bitmap, val regions: RegionMap, val color: Bitmap) {
        val w = color.width
        val h = color.height
        val canvas = Canvas(color)
        /** The colors as they were when the current stroke began: the source of undo patches. */
        val before: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val beforeCanvas = Canvas(before)
        /** Where a stay-inside-the-lines stroke is drawn before it is cut to its region. */
        val scratch: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val scratchCanvas = Canvas(scratch)
    }

    /** A piece of the color layer as it was before an action. */
    private class Patch(val bitmap: Bitmap, val x: Int, val y: Int)

    private var doc: Doc? = null
    private val undoStack = ArrayDeque<Patch>()
    private var undoBytes = 0L

    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val srcPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
    private val clearMode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val paperPaint = Paint().apply { color = Color.WHITE }
    private val shadowPaint = Paint().apply { color = 0x22000000 }

    // ---- view transform ----
    private val viewMatrix = Matrix()
    private val viewInverse = Matrix()
    private var baseScale = 1f
    private var zoom = 1f
    private var tx = 0f
    private var ty = 0f
    private val pt = FloatArray(2)

    // ---- current gesture ----
    private enum class Mode { NONE, DRAW, PINCH, WAIT_UP }
    private var mode = Mode.NONE
    private var activeId = -1
    private var penDown = false
    private var strokeTool = Tool.FILL
    private var strokeErase = false
    private var strokeRegion = 0
    private var strokeStarted = false
    private val strokeDirty = Rect()
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var hue = Random.nextFloat() * 360f
    private val hsv = floatArrayOf(0f, 0.85f, 1f)
    private var buf = IntArray(0)
    private val rainbowTable: IntArray by lazy {
        IntArray(360) { Color.HSVToColor(floatArrayOf(it.toFloat(), 0.85f, 1f)) }
    }
    private val segRect = Rect()
    private var pinchDist = 1f
    private var pinchX = 0f
    private var pinchY = 0f

    // ---- fill animation ----
    private var fillBmp: Bitmap? = null
    private var fillLeft = 0
    private var fillTop = 0
    private var fillCx = 0f
    private var fillCy = 0f
    private var fillRadius = 0f
    private var fillMax = 0f
    private var fillAnim: ValueAnimator? = null
    private val fillClip = Path()

    // ---- "page finished" check and confetti ----
    private val bg = Executors.newSingleThreadExecutor { r -> Thread(r, "page-check").apply { isDaemon = true } }
    private var checkBuf = IntArray(0)
    private var checking = false
    private var recheck = false
    private var wasComplete = false
    private var silentCheck = false

    private class Bit(var x: Float, var y: Float, val vx: Float, val vy: Float, val color: Int, val size: Float, var rot: Float, val vr: Float)
    private val bits = ArrayList<Bit>()
    private var confettiLast = 0L
    private var confettiEnd = 0L
    private val bitPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    val hasPage: Boolean get() = doc != null
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val isZoomed: Boolean get() = zoom > 1.01f

    /** Shows a page, or nothing (blank paper) with null. */
    fun setPage(page: Pages.Loaded?) {
        endFillNow()
        doc?.let {
            // Never drawn to the screen, so safe to free right away.
            it.before.recycle()
            it.scratch.recycle()
        }
        clearUndo()
        bits.clear()
        mode = Mode.NONE
        dirty = false
        wasComplete = false
        doc = if (page == null) null else Doc(page.lines, page.regions, page.color)
        zoom = 1f
        fit()
        onUndoChanged?.invoke(false)
        onZoomChanged?.invoke(false)
        // Learn quietly whether the page is already finished, so reopening it doesn't celebrate again.
        silentCheck = true
        checkComplete()
        invalidate()
    }

    /** The color layer, to store as the child's progress. Marks it as saved. */
    fun colorForSaving(): Bitmap? {
        endFillNow()
        dirty = false
        return doc?.color
    }

    /** The finished picture: paper, colors and lines in one new bitmap. */
    fun snapshot(): Bitmap? {
        val d = doc ?: return null
        endFillNow()
        val out = Bitmap.createBitmap(d.w, d.h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(d.color, 0f, 0f, null)
        c.drawBitmap(d.lines, 0f, 0f, null)
        return out
    }

    fun undo() {
        val d = doc ?: return
        endFillNow()
        val p = undoStack.removeLastOrNull() ?: return
        d.canvas.drawBitmap(p.bitmap, p.x.toFloat(), p.y.toFloat(), srcPaint)
        undoBytes -= p.bitmap.byteCount
        p.bitmap.recycle()
        changed()
    }

    /** Wipes all colors. It is one undo step, so a mistaken tap can be taken back. */
    fun clearAll() {
        val d = doc ?: return
        endFillNow()
        pushUndo(d.color.copy(Bitmap.Config.ARGB_8888, false), 0, 0)
        d.color.eraseColor(Color.TRANSPARENT)
        changed()
    }

    fun resetZoom() {
        zoom = 1f
        fit()
        onZoomChanged?.invoke(false)
        invalidate()
    }

    /** A burst of confetti over the page. */
    fun celebrate() {
        if (width == 0) return
        val colors = intArrayOf(
            0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(), 0xFF43A047.toInt(),
            0xFF1E88E5.toInt(), 0xFF8E24AA.toInt(), 0xFFEC407A.toInt(), 0xFF26C6DA.toInt(),
        )
        val unit = height / 100f
        bits.clear()
        repeat(110) {
            bits.add(
                Bit(
                    x = Random.nextFloat() * width,
                    y = -Random.nextFloat() * height * 0.6f,
                    vx = (Random.nextFloat() - 0.5f) * 30f * unit,
                    vy = (45f + Random.nextFloat() * 55f) * unit,
                    color = colors[it % colors.size],
                    size = (1.6f + Random.nextFloat() * 1.8f) * unit,
                    rot = Random.nextFloat() * 360f,
                    vr = (Random.nextFloat() - 0.5f) * 600f,
                )
            )
        }
        confettiLast = SystemClock.uptimeMillis()
        confettiEnd = confettiLast + 3200
        invalidate()
    }

    // ------------------------------------------------------------------ layout and drawing

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    /** Recomputes the page-to-screen matrix, keeping the page inside the view. */
    private fun fit() {
        val d = doc
        if (d == null || width == 0 || height == 0) return
        val margin = min(width, height) * 0.03f
        baseScale = min((width - 2 * margin) / d.w, (height - 2 * margin) / d.h)
        val s = baseScale * zoom
        val pw = d.w * s
        val ph = d.h * s
        tx = if (pw <= width) (width - pw) / 2 else tx.coerceIn(width - pw, 0f)
        ty = if (ph <= height) (height - ph) / 2 else ty.coerceIn(height - ph, 0f)
        viewMatrix.reset()
        viewMatrix.postScale(s, s)
        viewMatrix.postTranslate(tx, ty)
        viewMatrix.invert(viewInverse)
    }

    override fun onDraw(canvas: Canvas) {
        val d = doc
        if (d != null) {
            canvas.save()
            canvas.concat(viewMatrix)
            val off = d.w * 0.006f
            canvas.drawRect(off, off, d.w + off, d.h + off, shadowPaint)
            canvas.drawRect(0f, 0f, d.w.toFloat(), d.h.toFloat(), paperPaint)
            canvas.drawBitmap(d.color, 0f, 0f, bmpPaint)
            val fb = fillBmp
            if (fb != null) {
                canvas.save()
                fillClip.rewind()
                fillClip.addCircle(fillCx, fillCy, fillRadius, Path.Direction.CW)
                canvas.clipPath(fillClip)
                canvas.drawBitmap(fb, fillLeft.toFloat(), fillTop.toFloat(), bmpPaint)
                canvas.restore()
            }
            canvas.drawBitmap(d.lines, 0f, 0f, bmpPaint)
            canvas.restore()
        }
        drawConfetti(canvas)
    }

    private fun drawConfetti(canvas: Canvas) {
        if (bits.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        val dt = min(0.05f, (now - confettiLast) / 1000f)
        confettiLast = now
        var visible = false
        for (b in bits) {
            b.x += b.vx * dt
            b.y += b.vy * dt
            b.rot += b.vr * dt
            if (b.y < height + b.size) visible = true
            bitPaint.color = b.color
            canvas.save()
            canvas.rotate(b.rot, b.x, b.y)
            canvas.drawRect(b.x - b.size, b.y - b.size * 0.6f, b.x + b.size, b.y + b.size * 0.6f, bitPaint)
            canvas.restore()
        }
        if (!visible || now > confettiEnd) bits.clear() else postInvalidateOnAnimation()
    }

    // ------------------------------------------------------------------ touch

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val d = doc ?: return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                beginStroke(d, e, 0)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                if (isPen(e, i)) {
                    // A pen arriving after a resting hand takes over.
                    if (!penDown) {
                        cancelStroke(d)
                        beginStroke(d, e, i)
                    }
                } else if (!penDown && mode != Mode.PINCH && e.pointerCount >= 2) {
                    cancelStroke(d)
                    mode = Mode.PINCH
                    readPinch(e)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.DRAW) {
                    val i = e.findPointerIndex(activeId)
                    if (i >= 0) {
                        for (k in 0 until e.historySize) {
                            moveStroke(d, e.getHistoricalX(i, k), e.getHistoricalY(i, k), e.getHistoricalPressure(i, k))
                        }
                        moveStroke(d, e.getX(i), e.getY(i), e.getPressure(i))
                    }
                } else if (mode == Mode.PINCH && e.pointerCount >= 2) {
                    pinch(e)
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (mode == Mode.PINCH) {
                    mode = Mode.WAIT_UP
                } else if (mode == Mode.DRAW && e.getPointerId(e.actionIndex) == activeId) {
                    endStroke(d)
                    mode = Mode.WAIT_UP
                }
            }
            MotionEvent.ACTION_UP -> {
                if (mode == Mode.DRAW) endStroke(d)
                mode = Mode.NONE
                penDown = false
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelStroke(d)
                mode = Mode.NONE
                penDown = false
            }
        }
        return true
    }

    private fun isPen(e: MotionEvent, i: Int): Boolean {
        val t = e.getToolType(i)
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER
    }

    private fun toPage(x: Float, y: Float) {
        pt[0] = x
        pt[1] = y
        viewInverse.mapPoints(pt)
    }

    private fun beginStroke(d: Doc, e: MotionEvent, i: Int) {
        endFillNow()
        mode = Mode.DRAW
        activeId = e.getPointerId(i)
        penDown = isPen(e, i)
        // The eraser end of a pen, or its side button, erases whatever tool is selected.
        val penErase = e.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER ||
            (penDown && (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0)
        strokeTool = if (penErase) Tool.ERASER else tool
        strokeErase = strokeTool == Tool.ERASER
        strokeStarted = false
        strokeDirty.setEmpty()
        toPage(e.getX(i), e.getY(i))
        downX = pt[0]
        downY = pt[1]
        lastX = pt[0]
        lastY = pt[1]
        if (strokeTool == Tool.FILL) return
        d.beforeCanvas.drawBitmap(d.color, 0f, 0f, srcPaint)
        strokeStarted = true
        strokeRegion = if (strokeTool == Tool.BRUSH) d.regions.near(downX.toInt(), downY.toInt(), 14) else 0
        segment(d, lastX, lastY, lastX, lastY, strokeWidth(d, e.getPressure(i)))
    }

    private fun moveStroke(d: Doc, sx: Float, sy: Float, pressure: Float) {
        if (strokeTool == Tool.FILL) return
        toPage(sx, sy)
        val x = pt[0]
        val y = pt[1]
        val dist = hypot(x - lastX, y - lastY)
        if (dist < 1.5f) return
        hue = (hue + dist * 0.35f) % 360f
        segment(d, lastX, lastY, x, y, strokeWidth(d, pressure))
        lastX = x
        lastY = y
    }

    private fun endStroke(d: Doc) {
        if (strokeTool == Tool.FILL) {
            fill(d, downX, downY)
            return
        }
        if (!strokeStarted) return
        strokeStarted = false
        if (strokeDirty.isEmpty) return
        val r = strokeDirty
        pushUndo(Bitmap.createBitmap(d.before, r.left, r.top, r.width(), r.height()), r.left, r.top)
        changed()
    }

    /** A second finger landed: this was the start of a zoom, not a stroke. Put the colors back. */
    private fun cancelStroke(d: Doc) {
        if (mode == Mode.DRAW && strokeStarted && !strokeDirty.isEmpty) {
            d.canvas.drawBitmap(d.before, 0f, 0f, srcPaint)
            invalidate()
        }
        strokeStarted = false
        mode = Mode.NONE
    }

    private fun strokeWidth(d: Doc, pressure: Float): Float {
        var w = when (sizeIndex) {
            0 -> 24f
            1 -> 52f
            else -> 100f
        } * d.w / 1600f
        if (strokeErase) w *= 1.3f
        // Pens report real pressure; fingers don't, so they get the plain width.
        if (penDown) w *= (0.45f + pressure).coerceIn(0.5f, 1.4f)
        return w
    }

    private fun strokeColor(): Int {
        if (!rainbow) return color
        hsv[0] = hue
        return Color.HSVToColor(hsv)
    }

    /** Paints one piece of a stroke, from (x0, y0) to (x1, y1) in page pixels. */
    private fun segment(d: Doc, x0: Float, y0: Float, x1: Float, y1: Float, wd: Float) {
        val pad = wd / 2 + 2
        val l = max(0, floor(min(x0, x1) - pad).toInt())
        val t = max(0, floor(min(y0, y1) - pad).toInt())
        val r = min(d.w, ceil(max(x0, x1) + pad).toInt())
        val b = min(d.h, ceil(max(y0, y1) + pad).toInt())
        if (l >= r || t >= b) return
        val c = if (strokeErase) Color.BLACK else strokeColor()
        val xfer = if (strokeErase) clearMode else null
        strokePaint.strokeWidth = wd
        strokePaint.color = c
        strokePaint.xfermode = xfer
        dotPaint.color = c
        dotPaint.xfermode = xfer
        val dot = x0 == x1 && y0 == y1
        if (strokeTool != Tool.BRUSH) {
            if (dot) d.canvas.drawCircle(x0, y0, wd / 2, dotPaint) else d.canvas.drawLine(x0, y0, x1, y1, strokePaint)
        } else {
            // Stay inside the lines: draw on the scratch layer, drop every pixel outside the
            // region the stroke belongs to, then put the rest on the color layer.
            var reg = strokeRegion
            if (reg == 0) {
                reg = d.regions.at(x1.toInt(), y1.toInt())
                strokeRegion = reg
                if (reg == 0) return
            }
            val sc = d.scratchCanvas
            sc.save()
            sc.clipRect(l, t, r, b)
            sc.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            if (dot) sc.drawCircle(x0, y0, wd / 2, dotPaint) else sc.drawLine(x0, y0, x1, y1, strokePaint)
            sc.restore()
            val rw = r - l
            val rh = b - t
            if (buf.size < rw * rh) buf = IntArray(rw * rh * 2)
            val px = buf
            d.scratch.getPixels(px, 0, rw, l, t, rw, rh)
            val lab = d.regions.labels
            var k = 0
            for (yy in t until b) {
                var i = yy * d.w + l
                for (xx in 0 until rw) {
                    if (lab[i] != reg) px[k] = 0
                    i++
                    k++
                }
            }
            d.scratch.setPixels(px, 0, rw, l, t, rw, rh)
            segRect.set(l, t, r, b)
            d.canvas.drawBitmap(d.scratch, segRect, segRect, null)
        }
        strokeDirty.union(l, t, r, b)
        invalidate()
    }

    // ------------------------------------------------------------------ fill

    private fun fill(d: Doc, x: Float, y: Float) {
        val reg = d.regions.near(x.toInt(), y.toInt(), 10)
        if (reg == 0) return
        val bounds = d.regions.bounds
        val l = bounds[reg * 4]
        val t = bounds[reg * 4 + 1]
        val bw = bounds[reg * 4 + 2] - l
        val bh = bounds[reg * 4 + 3] - t
        if (bw <= 0 || bh <= 0) return
        val px = IntArray(bw * bh)
        val lab = d.regions.labels
        val solid = color
        val rain = rainbow
        val start = hue
        val table = rainbowTable
        val step = 300f / (bw + bh)
        var k = 0
        for (yy in 0 until bh) {
            var i = (t + yy) * d.w + l
            for (xx in 0 until bw) {
                if (lab[i] == reg) {
                    px[k] = if (rain) table[(start + (xx + yy) * step).toInt() % 360] else solid
                }
                i++
                k++
            }
        }
        hue = (hue + 47f) % 360f
        pushUndo(Bitmap.createBitmap(d.color, l, t, bw, bh), l, t)
        fillBmp = Bitmap.createBitmap(px, bw, bh, Bitmap.Config.ARGB_8888)
        fillLeft = l
        fillTop = t
        fillCx = x
        fillCy = y
        fillMax = max(
            max(hypot(x - l, y - t), hypot(l + bw - x, y - t)),
            max(hypot(x - l, t + bh - y), hypot(l + bw - x, t + bh - y)),
        ) + 2f
        fillRadius = 0f
        fillAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                fillRadius = fillMax * (it.animatedValue as Float)
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    commitFill()
                }
            })
            start()
        }
    }

    /** Puts the fill being animated onto the color layer. */
    private fun commitFill() {
        val fb = fillBmp ?: return
        fillBmp = null
        fillAnim = null
        val d = doc
        if (d != null) {
            d.canvas.drawBitmap(fb, fillLeft.toFloat(), fillTop.toFloat(), null)
            changed()
        }
    }

    /** Finishes a running fill animation right now, so the next action sees its paint. */
    private fun endFillNow() {
        val a = fillAnim
        fillAnim = null
        a?.removeAllListeners()
        a?.cancel()
        commitFill()
    }

    // ------------------------------------------------------------------ undo and state

    private fun pushUndo(b: Bitmap, x: Int, y: Int) {
        undoStack.addLast(Patch(b, x, y))
        undoBytes += b.byteCount
        while (undoStack.size > 1 && (undoStack.size > MAX_UNDO || undoBytes > MAX_UNDO_BYTES)) {
            val old = undoStack.removeFirst()
            undoBytes -= old.bitmap.byteCount
            old.bitmap.recycle()
        }
    }

    private fun clearUndo() {
        for (p in undoStack) p.bitmap.recycle()
        undoStack.clear()
        undoBytes = 0
    }

    private fun changed() {
        dirty = true
        onUndoChanged?.invoke(undoStack.isNotEmpty())
        checkComplete()
        invalidate()
    }

    /** Looks, off the UI thread, whether the whole page is colored now; confetti when it just became so. */
    private fun checkComplete() {
        val d = doc ?: return
        if (d.regions.count < 3) return
        if (checking) {
            recheck = true
            return
        }
        checking = true
        val n = d.w * d.h
        if (checkBuf.size != n) checkBuf = IntArray(n)
        val px = checkBuf
        d.color.getPixels(px, 0, d.w, 0, 0, d.w, d.h)
        val silent = silentCheck
        silentCheck = false
        bg.execute {
            val done = d.regions.isComplete(px)
            post {
                checking = false
                if (doc === d) {
                    if (done && !wasComplete && !silent) celebrate()
                    wasComplete = done
                }
                if (recheck) {
                    recheck = false
                    checkComplete()
                }
            }
        }
    }

    // ------------------------------------------------------------------ zoom

    private fun readPinch(e: MotionEvent) {
        pinchX = (e.getX(0) + e.getX(1)) / 2
        pinchY = (e.getY(0) + e.getY(1)) / 2
        pinchDist = max(1f, hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)))
    }

    private fun pinch(e: MotionEvent) {
        val ox = pinchX
        val oy = pinchY
        val od = pinchDist
        readPinch(e)
        val newZoom = (zoom * pinchDist / od).coerceIn(1f, MAX_ZOOM)
        val k = newZoom / zoom
        // Keep the page point that was under the fingers under them.
        tx = pinchX - (ox - tx) * k
        ty = pinchY - (oy - ty) * k
        val was = isZoomed
        zoom = newZoom
        fit()
        if (was != isZoomed) onZoomChanged?.invoke(isZoomed)
        invalidate()
    }

    private companion object {
        const val MAX_UNDO = 30
        const val MAX_UNDO_BYTES = 40L * 1024 * 1024
        const val MAX_ZOOM = 6f
    }
}
