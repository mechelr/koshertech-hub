package com.koshertech.hub

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Approved KosherTech wallpapers: soft gradients drawn in code (no pictures). */
object Wallpapers {
    // Each: base color, then soft color blobs (color, centerX, centerY, radius as fraction of width).
    private data class Blob(val c: Int, val x: Float, val y: Float, val r: Float)
    private data class Wp(val name: String, val base: Int, val blobs: List<Blob>, val stripes: Boolean = false, val linear: IntArray? = null)

    private val LIST = listOf(
        Wp("Clean", 0xFFF6F7FB.toInt(), emptyList()),
        Wp("Pixel", 0xFFE9E4F5.toInt(), listOf(Blob(0xFFD6E4FA.toInt(), .15f, .05f, 1.2f)), linear = intArrayOf(0xFFDDE6F7.toInt(), 0xFFE9E4F5.toInt(), 0xFFF3EEE6.toInt())),
        Wp("Dusk", 0xFFE8E3F3.toInt(), emptyList(), linear = intArrayOf(0xFFCFD8F2.toInt(), 0xFFE6DDF2.toInt(), 0xFFF6E6E6.toInt())),
        Wp("Sage", 0xFFE6EFE9.toInt(), emptyList(), linear = intArrayOf(0xFFD8E8DF.toInt(), 0xFFE9F0EA.toInt(), 0xFFF4F1E8.toInt())),
        Wp("Morning", 0xFFF7F8FC.toInt(), listOf(Blob(0xFFDCE7FF.toInt(), .1f, 0f, 1.3f), Blob(0xFFF3E8FF.toInt(), 1f, .3f, 1.0f), Blob(0xFFE0F7F1.toInt(), .5f, 1f, 1.1f))),
        Wp("Sunrise", 0xFFFFF7ED.toInt(), listOf(Blob(0xFFFDE68A.toInt(), .3f, .2f, 1.0f), Blob(0xFFFBCFE8.toInt(), .8f, .9f, 1.0f))),
        Wp("Mint", 0xFFF0FBF7.toInt(), listOf(Blob(0xFFD1FAE5.toInt(), .2f, .1f, 1.2f), Blob(0xFFDBEAFE.toInt(), .9f, .9f, 1.2f))),
        Wp("Garden", 0xFFF8FAFC.toInt(), listOf(Blob(0xFFC7D2FE.toInt(), .7f, .25f, 1.0f), Blob(0xFFA7F3D0.toInt(), .2f, .85f, 1.0f))),
        Wp("Stone", 0xFFEEF2F6.toInt(), listOf(Blob(0xFFF8FAFC.toInt(), .3f, .1f, 1.2f), Blob(0xFFE2E8F0.toInt(), .8f, 1f, 1.2f))),
        Wp("Lines", 0xFFF8FAFF.toInt(), emptyList(), stripes = true),
        Wp("Peach", 0xFFFFF5F0.toInt(), listOf(Blob(0xFFFEF3C7.toInt(), .2f, .05f, 1.2f), Blob(0xFFFFE4E6.toInt(), .8f, 1f, 1.2f))),
        Wp("Sky", 0xFFF0F9FF.toInt(), listOf(Blob(0xFFBAE6FD.toInt(), .5f, 0f, 1.3f))),
        Wp("Lavender", 0xFFF5F3FF.toInt(), listOf(Blob(0xFFEDE9FE.toInt(), .2f, .2f, 1.2f), Blob(0xFFE0F2FE.toInt(), .8f, .9f, 1.2f)))
    )
    val count get() = LIST.size

    fun selected(ctx: Context) = ctx.getSharedPreferences("ktlook", Context.MODE_PRIVATE).getInt("wallpaper", 0).coerceIn(0, LIST.size - 1)
    fun select(ctx: Context, i: Int) = ctx.getSharedPreferences("ktlook", Context.MODE_PRIVATE).edit().putInt("wallpaper", i).apply()

    /** A drawable for wallpaper [i]; [widthPx] sizes the soft blobs. */
    fun drawable(i: Int, widthPx: Int): Drawable {
        val w = LIST[i.coerceIn(0, LIST.size - 1)]
        val layers = mutableListOf<Drawable>(ColorDrawable(w.base))
        if (w.linear != null) layers.add(GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, w.linear))
        if (w.stripes) {
            val g = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFEEF2FF.toInt(), 0xFFF8FAFF.toInt(), 0xFFEEF2FF.toInt(), 0xFFF8FAFF.toInt(), 0xFFEEF2FF.toInt()))
            layers.add(g)
        }
        for (b in w.blobs) {
            val g = GradientDrawable()
            g.gradientType = GradientDrawable.RADIAL_GRADIENT
            g.colors = intArrayOf(b.c, b.c and 0x00FFFFFF)
            g.setGradientCenter(b.x, b.y)
            g.gradientRadius = widthPx * b.r * 0.75f
            layers.add(g)
        }
        return LayerDrawable(layers.toTypedArray())
    }

    fun showPicker(ctx: Context, onApply: () -> Unit) {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val dlg = Dialog(ctx); dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        var sel = selected(ctx)
        val root = LinearLayout(ctx); root.orientation = LinearLayout.VERTICAL; root.setPadding(dp(20), dp(20), dp(20), dp(20))
        root.background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(28).toFloat() }
        val t = TextView(ctx); t.text = "Wallpaper"; t.textSize = 22f; t.setTextColor(0xFF0F172A.toInt()); t.setTypeface(t.typeface, Typeface.BOLD)
        root.addView(t)
        val s = TextView(ctx); s.text = "Approved KosherTech backgrounds"; s.textSize = 13f; s.setTextColor(0xFF64748B.toInt()); s.setPadding(0, dp(2), 0, dp(14))
        root.addView(s)
        val grid = GridLayout(ctx); grid.columnCount = 3
        val cells = mutableListOf<FrameLayout>()
        val cellW = ((ctx.resources.displayMetrics.widthPixels - dp(96)) / 3)
        fun paint() {
            for ((i, c) in cells.withIndex()) {
                c.foreground = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0); if (i == sel) setStroke(dp(3), 0xFF4F46E5.toInt()) }
            }
        }
        for (i in 0 until LIST.size) {
            val f = FrameLayout(ctx)
            val inner = android.view.View(ctx)
            val bg = drawable(i, cellW)
            inner.background = bg; inner.clipToOutline = true
            inner.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: android.view.View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(16).toFloat()) }
            }
            f.addView(inner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            val lp = GridLayout.LayoutParams(); lp.width = cellW; lp.height = (cellW * 1.45f).toInt(); lp.setMargins(dp(4), dp(4), dp(4), dp(4))
            f.layoutParams = lp
            f.setOnClickListener { sel = i; paint() }
            cells.add(f); grid.addView(f)
        }
        paint()
        root.addView(grid)
        val btn = TextView(ctx); btn.text = "Set wallpaper"; btn.gravity = Gravity.CENTER; btn.textSize = 16f; btn.setTextColor(Color.WHITE)
        btn.setTypeface(btn.typeface, Typeface.BOLD)
        btn.background = GradientDrawable().apply { setColor(0xFF4F46E5.toInt()); cornerRadius = dp(18).toFloat() }
        btn.setPadding(0, dp(15), 0, dp(15))
        val blp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); blp.topMargin = dp(16)
        btn.layoutParams = blp
        btn.setOnClickListener { select(ctx, sel); dlg.dismiss(); onApply() }
        root.addView(btn)
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dlg.window?.setLayout((ctx.resources.displayMetrics.widthPixels - dp(24)), ViewGroup.LayoutParams.WRAP_CONTENT)
        dlg.show()
    }
}
