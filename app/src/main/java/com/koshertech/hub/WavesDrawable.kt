package com.koshertech.hub

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * The KosherTech "Waves" wallpaper: soft blue sky with sweeping curves,
 * a deep-blue arc at the top and colorful rings in the bottom corner.
 */
class WavesDrawable : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(c: Canvas) {
        val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
        if (w <= 0 || h <= 0) return
        // sky
        p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF9DBDF3.toInt(), 0xFFC9DBF8.toInt(), 0xFFE6EEFC.toInt(), 0xFFD5E2FA.toInt()),
            floatArrayOf(0f, .35f, .7f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)

        // big deep-blue sweep across the top
        var path = Path()
        path.moveTo(0f, 0f); path.lineTo(w * .68f, 0f)
        path.cubicTo(w * .58f, h * .14f, w * .38f, h * .24f, 0f, h * .3f); path.close()
        p.shader = LinearGradient(0f, 0f, w * .6f, h * .25f, 0xFF1A5FD0.toInt(), 0xFF3B7FE8.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(path, p)

        // lighter band under it
        path = Path()
        path.moveTo(0f, h * .3f); path.cubicTo(w * .38f, h * .24f, w * .58f, h * .14f, w * .68f, 0f)
        path.lineTo(w, 0f); path.lineTo(w, h * .06f)
        path.cubicTo(w * .7f, h * .24f, w * .4f, h * .38f, 0f, h * .46f); path.close()
        p.shader = LinearGradient(0f, 0f, w, h * .4f, 0xFF4C86E4.toInt(), 0xFF86ADEE.toInt(), Shader.TileMode.CLAMP)
        p.alpha = 210; c.drawPath(path, p); p.alpha = 255

        // soft wave lower left
        path = Path()
        path.moveTo(0f, h * .78f); path.cubicTo(w * .3f, h * .7f, w * .6f, h * .76f, w, h * .62f)
        path.lineTo(w, h); path.lineTo(0f, h); path.close()
        p.shader = LinearGradient(0f, h * .6f, 0f, h, 0x66A9C4F5, 0x99B9D0F7.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(path, p)

        // colorful rings, bottom-right corner
        p.shader = null
        val cx = w * 1.02f; val cy = h * 1.02f
        val rings = intArrayOf(0xFF34A853.toInt(), 0xFFFBBC04.toInt(), 0xFFEA4335.toInt())
        val r0 = w * .5f; val band = w * .075f
        for ((i, col) in rings.withIndex()) {
            val r = r0 - i * band
            p.color = col
            c.drawOval(RectF(cx - r, cy - r, cx + r, cy + r), p)
        }
        // inner fill matches the corner so only arcs show
        p.color = 0xFFEA4335.toInt()
    }

    override fun setAlpha(alpha: Int) { p.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { p.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
