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
        Wp("Waves", 0xFF1A5FD0.toInt(), emptyList()),
        Wp("Clean", 0xFFF6F7FB.toInt(), emptyList()),
        Wp("Ocean", 0xFFBFD4FB.toInt(), listOf(Blob(0xFF8AB4F8.toInt(), .85f, .1f, 1.1f), Blob(0xFFE8F0FE.toInt(), .1f, .95f, 1.2f)),
            linear = intArrayOf(0xFFA8C7FA.toInt(), 0xFFD3E3FD.toInt(), 0xFFF0F4FF.toInt())),
        Wp("Lavender", 0xFFE3D7FF.toInt(), listOf(Blob(0xFFC5A8FF.toInt(), .15f, .1f, 1.1f), Blob(0xFFFFD8F0.toInt(), .9f, .9f, 1.1f)),
            linear = intArrayOf(0xFFD0BCFF.toInt(), 0xFFEADDFF.toInt(), 0xFFF7F0FF.toInt())),
        Wp("Mint", 0xFFCDEBD6.toInt(), listOf(Blob(0xFF81C995.toInt(), .8f, .15f, 1.0f), Blob(0xFFE6F4EA.toInt(), .2f, .9f, 1.2f)),
            linear = intArrayOf(0xFFA8DAB5.toInt(), 0xFFCEEAD6.toInt(), 0xFFF1F8F3.toInt())),
        Wp("Sunset", 0xFFFFD9CC.toInt(), listOf(Blob(0xFFFFB199.toInt(), .2f, .1f, 1.1f), Blob(0xFFFDE293.toInt(), .9f, .85f, 1.1f)),
            linear = intArrayOf(0xFFFFB4A1.toInt(), 0xFFFFDBCF.toInt(), 0xFFFFF4EC.toInt())),
        Wp("Golden", 0xFFFFF0C2.toInt(), listOf(Blob(0xFFFDD663.toInt(), .3f, .05f, 1.1f), Blob(0xFFFFE4D1.toInt(), .9f, .95f, 1.2f)),
            linear = intArrayOf(0xFFFDE293.toInt(), 0xFFFEF0C7.toInt(), 0xFFFFFAEB.toInt())),
        Wp("Teal", 0xFFC4ECF0.toInt(), listOf(Blob(0xFF78D9EC.toInt(), .8f, .1f, 1.1f), Blob(0xFFD2E3FC.toInt(), .1f, .9f, 1.2f)),
            linear = intArrayOf(0xFF9FE3EE.toInt(), 0xFFCDF1F5.toInt(), 0xFFF0FBFC.toInt())),
        Wp("Rose", 0xFFFFD6E3.toInt(), listOf(Blob(0xFFFF9EBF.toInt(), .2f, .15f, 1.0f), Blob(0xFFE9D5FF.toInt(), .9f, .9f, 1.2f)),
            linear = intArrayOf(0xFFFFB8CF.toInt(), 0xFFFFE0EA.toInt(), 0xFFFFF5F8.toInt())),
        Wp("Night sky", 0xFF2B3A67.toInt(), listOf(Blob(0xFF5B6FD6.toInt(), .8f, .15f, 1.1f), Blob(0xFF7B61FF.toInt(), .15f, .9f, 1.1f)),
            linear = intArrayOf(0xFF1E2A50.toInt(), 0xFF2E3B73.toInt(), 0xFF3A3F86.toInt()))
    )
    /** The color at the top of wallpaper [i] (for the status bar). */
    fun topColor(i: Int): Int { val w = LIST[i.coerceIn(0, LIST.size - 1)]; return w.linear?.first() ?: w.base }
    fun isDark(i: Int): Boolean = LIST[i.coerceIn(0, LIST.size - 1)].name.let { it == "Night sky" || it == "Waves" }
    val count get() = LIST.size

    fun selected(ctx: Context) = ctx.getSharedPreferences("ktlook", Context.MODE_PRIVATE).getInt("wallpaper", 0).coerceIn(0, LIST.size - 1)
    fun select(ctx: Context, i: Int) = ctx.getSharedPreferences("ktlook", Context.MODE_PRIVATE).edit().putInt("wallpaper", i).apply()

    /** A drawable for wallpaper [i]; [widthPx] sizes the soft blobs. */
    fun drawable(i: Int, widthPx: Int): Drawable {
        val w = LIST[i.coerceIn(0, LIST.size - 1)]
        if (w.name == "Waves") return WavesDrawable()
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

    fun showPicker(ctx: Context, onClose: (() -> Unit)? = null, onApply: () -> Unit) {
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
        val cellH = (cellW * 1.3f).toInt()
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
            val lp = GridLayout.LayoutParams(); lp.width = cellW; lp.height = cellH; lp.setMargins(dp(4), dp(4), dp(4), dp(4))
            f.layoutParams = lp
            f.setOnClickListener { sel = i; paint() }
            cells.add(f); grid.addView(f)
        }
        paint()
        // The wallpapers scroll; the "Set wallpaper" button always stays on screen.
        val sv = android.widget.ScrollView(ctx); sv.isVerticalScrollBarEnabled = false
        sv.addView(grid)
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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
        dlg.window?.setLayout((ctx.resources.displayMetrics.widthPixels - dp(24)), (ctx.resources.displayMetrics.heightPixels * 0.82f).toInt())
        dlg.setOnDismissListener { onClose?.invoke() }
        dlg.show()
    }
}
