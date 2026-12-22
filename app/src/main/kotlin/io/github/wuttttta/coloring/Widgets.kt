package io.github.wuttttta.coloring

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SweepGradient
import android.view.View
import android.view.ViewGroup
import kotlin.math.min

/**
 * A panel of equal square cells, [cols] wide and [rows] tall, as tall as its parent.
 * The cell size comes from the height, so every button is as big as the screen allows.
 */
class CellGrid(context: Context, private val cols: Int, private val rows: Int, private val maxCell: Int) : ViewGroup(context) {

    private var cell = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = MeasureSpec.getSize(heightMeasureSpec)
        cell = min(maxCell, (h - paddingTop - paddingBottom) / rows).coerceAtLeast(1)
        val spec = MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(spec, spec)
        setMeasuredDimension(cols * cell + paddingLeft + paddingRight, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val top = paddingTop + ((b - t) - paddingTop - paddingBottom - rows * cell) / 2
        for (i in 0 until childCount) {
            val x = paddingLeft + (i % cols) * cell
            val y = top + (i / cols) * cell
            getChildAt(i).layout(x, y, x + cell, y + cell)
        }
    }
}

/**
 * The gallery's cards: [rows] rows of 4:3 tiles filling the height, as many columns as needed
 * (it sits in a horizontal scroller). Filled top to bottom, then left to right.
 */
class TileGrid(context: Context, private val rows: Int, private val gap: Int) : ViewGroup(context) {

    private var tileW = 0
    private var tileH = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = MeasureSpec.getSize(heightMeasureSpec)
        tileH = ((h - paddingTop - paddingBottom - gap * (rows - 1)) / rows).coerceAtLeast(1)
        tileW = tileH * 4 / 3
        val ws = MeasureSpec.makeMeasureSpec(tileW, MeasureSpec.EXACTLY)
        val hs = MeasureSpec.makeMeasureSpec(tileH, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(ws, hs)
        val columns = (childCount + rows - 1) / rows
        setMeasuredDimension(paddingLeft + paddingRight + columns * tileW + (columns - 1).coerceAtLeast(0) * gap, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val x = paddingLeft + (i / rows) * (tileW + gap)
            val y = paddingTop + (i % rows) * (tileH + gap)
            getChildAt(i).layout(x, y, x + tileW, y + tileH)
        }
    }
}

/** One color of the palette: a big dot, bigger with a ring when it is the chosen one. */
class Swatch(context: Context, val color: Int, val rainbow: Boolean) : View(context) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (rainbow) fill.shader = SweepGradient(w / 2f, h / 2f, RAINBOW, null) else fill.color = color
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val half = min(width, height) / 2f
        val r = half * (if (isSelected) 0.80f else 0.66f)
        if (isSelected) {
            edge.color = 0xFF37474F.toInt()
            edge.strokeWidth = half * 0.10f
            canvas.drawCircle(cx, cy, half * 0.92f, edge)
        }
        canvas.drawCircle(cx, cy, r, fill)
        edge.color = 0x40000000
        edge.strokeWidth = half * 0.04f
        canvas.drawCircle(cx, cy, r, edge)
    }

    companion object {
        val RAINBOW = intArrayOf(
            0xFFE53935.toInt(), 0xFFFDD835.toInt(), 0xFF43A047.toInt(), 0xFF26C6DA.toInt(),
            0xFF1E88E5.toInt(), 0xFF8E24AA.toInt(), 0xFFE53935.toInt(),
        )
    }
}

/** A brush-size button: a dot as big as the line it makes, in the chosen color. */
class SizeDot(context: Context, private val fraction: Float) : View(context) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x40000000
    }
    private var rainbow = false

    fun show(color: Int, rainbow: Boolean) {
        this.rainbow = rainbow
        fill.color = color
        fill.shader = if (rainbow && width > 0) SweepGradient(width / 2f, height / 2f, Swatch.RAINBOW, null) else null
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (rainbow) fill.shader = SweepGradient(w / 2f, h / 2f, Swatch.RAINBOW, null)
    }

    override fun onDraw(canvas: Canvas) {
        val half = min(width, height) / 2f
        val r = half * fraction
        canvas.drawCircle(width / 2f, height / 2f, r, fill)
        edge.strokeWidth = half * 0.04f
        canvas.drawCircle(width / 2f, height / 2f, r, edge)
    }
}
