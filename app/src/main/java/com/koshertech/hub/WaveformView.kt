package com.koshertech.hub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Shows the waveform. One finger: drag to select (or drag a selection edge),
 * tap to set the cursor. Two fingers: pinch to zoom, slide to scroll.
 */
class WaveformView(ctx: Context) : View(ctx) {

    var pcm: Pcm? = null
        set(v) { field = v; showAll() }
    var selStart = 0; var selEnd = 0          // frames; equal = just a cursor
    var playhead = -1
    var viewStart = 0; var viewEnd = 1
    var onChange: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7C3AED.toInt(); strokeWidth = 1f }
    private val waveSel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4C1D95.toInt(); strokeWidth = 1f }
    private val selBg = Paint().apply { color = 0x33F97316 }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF97316.toInt(); strokeWidth = 2.5f * resources.displayMetrics.density }
    private val head = Paint().apply { color = 0xFF10B981.toInt(); strokeWidth = 2f * resources.displayMetrics.density }
    private val mid = Paint().apply { color = 0xFFE2E8F0.toInt() }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF64748B.toInt(); textSize = 10f * resources.displayMetrics.density }

    fun showAll() { viewStart = 0; viewEnd = max(1, pcm?.frames ?: 1); invalidate() }
    fun zoomTo(a: Int, b: Int) {
        val p = pcm ?: return
        if (b - a < 10) return
        val pad = (b - a) / 10
        viewStart = max(0, a - pad); viewEnd = min(p.frames, b + pad); invalidate()
    }
    fun zoom(factor: Float, centerFrame: Int = (viewStart + viewEnd) / 2) {
        val p = pcm ?: return
        val span = viewEnd - viewStart
        val newSpan = (span / factor).toInt().coerceIn(min(p.frames, p.rate / 20), p.frames)
        val rel = (centerFrame - viewStart).toFloat() / span
        var s = centerFrame - (newSpan * rel).toInt()
        s = s.coerceIn(0, max(0, p.frames - newSpan))
        viewStart = s; viewEnd = s + newSpan; invalidate()
    }

    private fun xToFrame(x: Float): Int {
        val p = pcm ?: return 0
        val f = viewStart + ((x / width) * (viewEnd - viewStart)).toInt()
        return f.coerceIn(0, p.frames)
    }
    private fun frameToX(f: Int) = (f - viewStart).toFloat() / (viewEnd - viewStart) * width

    override fun onDraw(c: Canvas) {
        c.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), 18 * d, 18 * d, bg)
        val p = pcm ?: return
        val top = 16 * d; val h = height - top - 4 * d; val cy = top + h / 2
        c.drawLine(0f, cy, width.toFloat(), cy, mid)
        val a = min(selStart, selEnd); val b = max(selStart, selEnd)
        if (b > a) c.drawRect(frameToX(a), top, frameToX(b), height.toFloat(), selBg)
        val span = viewEnd - viewStart
        val per = span.toDouble() / width
        val ch = p.channels
        for (x in 0 until width) {
            val f0 = viewStart + (x * per).toInt()
            val f1 = min(p.frames, viewStart + ((x + 1) * per).toInt().coerceAtLeast(f0 + 1))
            var lo = 0; var hi = 0
            val step = max(1, (f1 - f0) / 64)
            var f = f0
            while (f < f1) {
                val v = p.data[f * ch].toInt()
                if (v < lo) lo = v; if (v > hi) hi = v
                f += step
            }
            val inSel = f0 in a until b
            c.drawLine(x.toFloat(), cy - hi / 32768f * h / 2, x.toFloat(), cy - lo / 32768f * h / 2 + 1, if (inSel) waveSel else wave)
        }
        // time marks
        val secs = span.toDouble() / p.rate
        val tick = listOf(0.1, 0.5, 1.0, 5.0, 10.0, 30.0, 60.0, 300.0).first { secs / it <= 6 }
        var t = Math.ceil(viewStart.toDouble() / p.rate / tick) * tick
        while (t * p.rate < viewEnd) {
            val x = frameToX((t * p.rate).toInt())
            c.drawText(AudioEditorActivity.fmt(t), x + 3 * d, 11 * d, txt)
            c.drawLine(x, 13 * d, x, top, txt)
            t += tick
        }
        // selection edges / cursor
        c.drawLine(frameToX(selStart), top, frameToX(selStart), height.toFloat(), handle)
        if (selEnd != selStart) c.drawLine(frameToX(selEnd), top, frameToX(selEnd), height.toFloat(), handle)
        for (e in listOf(selStart, selEnd)) c.drawCircle(frameToX(e), top + 2 * d, 6 * d, handle)
        if (playhead >= 0) c.drawLine(frameToX(playhead), top, frameToX(playhead), height.toFloat(), head)
    }

    // ---- touch ----
    private var dragging = -1          // 0 = start edge, 1 = end edge
    private var downX = 0f
    private var lastFocus = 0f
    private var multi = false
    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(g: ScaleGestureDetector): Boolean {
            zoom(g.scaleFactor, xToFrame(g.focusX)); return true
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (pcm == null) return false
        parent?.requestDisallowInterceptTouchEvent(true)
        scaler.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                multi = false; downX = e.x
                val near = 24 * d
                dragging = when {
                    abs(e.x - frameToX(selEnd)) < near && selEnd != selStart -> 1
                    abs(e.x - frameToX(selStart)) < near -> 0
                    else -> -1
                }
                if (dragging == -1) { selStart = xToFrame(e.x); selEnd = selStart; dragging = 1 }
                changed()
            }
            MotionEvent.ACTION_POINTER_DOWN -> { multi = true; lastFocus = focus(e) }
            MotionEvent.ACTION_MOVE -> {
                if (multi && e.pointerCount >= 2) {
                    val fx = focus(e)
                    val shift = ((lastFocus - fx) / width * (viewEnd - viewStart)).toInt()
                    val p = pcm!!; val span = viewEnd - viewStart
                    viewStart = (viewStart + shift).coerceIn(0, max(0, p.frames - span)); viewEnd = viewStart + span
                    lastFocus = fx; invalidate()
                } else if (!multi) {
                    val f = xToFrame(e.x)
                    if (dragging == 0) selStart = f else selEnd = f
                    changed()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (selStart > selEnd) { val t = selStart; selStart = selEnd; selEnd = t }
                dragging = -1; changed()
            }
        }
        return true
    }
    private fun focus(e: MotionEvent): Float { var s = 0f; for (i in 0 until e.pointerCount) s += e.getX(i); return s / e.pointerCount }
    private fun changed() { invalidate(); onChange?.invoke() }
}
