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
    private data class Wp(val name: String, val base: Int, val blobs: List<Blob>, val stripes: Boolean = false, val linear: IntArray? = null,
                          val img: Int = 0, val dark: Boolean = false)

    private fun pic(name: String, res: Int, top: Int, dark: Boolean) = Wp(name, top, emptyList(), img = res, dark = dark)

    private val LIST = listOf(
        pic("Blue Flow", R.drawable.wp_blue_flow, 0xFF0B1E5B.toInt(), true),
        pic("Sky Layers", R.drawable.wp_sky_layers, 0xFFF0F7FF.toInt(), false),
        pic("Coral Ribbons", R.drawable.wp_coral_ribbons, 0xFFFFF6EF.toInt(), false),
        pic("Mint Waves", R.drawable.wp_mint_waves, 0xFFF0FDF9.toInt(), false),
        pic("Dunes", R.drawable.wp_dunes, 0xFFFFCF9A.toInt(), false),
        pic("Lilac Glow", R.drawable.wp_lilac_glow, 0xFFEDE9FE.toInt(), false),
        pic("Golden Hour", R.drawable.wp_golden_hour, 0xFFFFF7ED.toInt(), false),
        pic("Aurora", R.drawable.wp_aurora, 0xFF020617.toInt(), true),
        pic("Neon Ribbon", R.drawable.wp_neon_ribbon, 0xFF030712.toInt(), true),
        pic("Graphite", R.drawable.wp_graphite, 0xFF0F1115.toInt(), true),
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
    fun topColor(i: Int): Int { val w = LIST[i.coerceIn(0, LIST.size - 1)]; return if (w.img != 0) w.base else w.linear?.first() ?: w.base }
    fun isDark(i: Int): Boolean = LIST[i.coerceIn(0, LIST.size - 1)].let { it.dark || it.name == "Night sky" || it.name == "Waves" }
    val count get() = LIST.size

    fun selected(ctx: Context) = ctx.getSharedPreferences("ktlook", Context.MODE_PRIVATE).getInt("wallpaper2", 0).coerceIn(0, LIST.size - 1)
    fun select(ctx: Context, i: Int) = ctx.getSharedPreferences("ktlook", Context.MODE_PRIVATE).edit().putInt("wallpaper2", i).apply()

    @Volatile private var appCtx: Context? = null
    private val cache = HashMap<String, android.graphics.Bitmap>()

    /** Loads a picture wallpaper scaled down to about [targetW] pixels wide (keeps memory low). */
    private fun bitmap(res: Int, targetW: Int): android.graphics.Bitmap? {
        val c = appCtx ?: return null
        val key = "$res@$targetW"
        synchronized(cache) { cache[key]?.let { return it } }
        return try {
            val o = android.graphics.BitmapFactory.Options(); o.inJustDecodeBounds = true
            android.graphics.BitmapFactory.decodeResource(c.resources, res, o)
            var s = 1; while (o.outWidth / (s * 2) >= targetW) s *= 2
            val o2 = android.graphics.BitmapFactory.Options(); o2.inSampleSize = s
            val b = android.graphics.BitmapFactory.decodeResource(c.resources, res, o2)
            synchronized(cache) {
                if (targetW > 500) cache.keys.filter { it.substringAfter('@').toInt() > 500 }.forEach { cache.remove(it) }   // keep one full-size picture
                cache[key] = b
            }
            b
        } catch (e: Throwable) { null }
    }

    /** Draws a picture so it fills the screen without stretching (center crop). */
    private class CropDrawable(val bmp: android.graphics.Bitmap) : Drawable() {
        private val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.DITHER_FLAG)
        override fun draw(c: android.graphics.Canvas) {
            val b = bounds; if (b.width() <= 0 || b.height() <= 0) return
            val sc = maxOf(b.width() / bmp.width.toFloat(), b.height() / bmp.height.toFloat())
            val w = bmp.width * sc; val h = bmp.height * sc
            val l = b.left + (b.width() - w) / 2f; val t = b.top + (b.height() - h) / 2f
            c.drawBitmap(bmp, null, android.graphics.RectF(l, t, l + w, t + h), p)
        }
        override fun setAlpha(a: Int) { p.alpha = a }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) { p.colorFilter = cf }
        @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
    }

    /** Call once with any context so picture wallpapers can load. */
    fun init(ctx: Context) { appCtx = ctx.applicationContext }

    /** A drawable for wallpaper [i]; [widthPx] sizes the soft blobs (and picks the picture size). */
    fun drawable(i: Int, widthPx: Int): Drawable {
        val w = LIST[i.coerceIn(0, LIST.size - 1)]
        if (w.img != 0) { bitmap(w.img, maxOf(widthPx, 200))?.let { return CropDrawable(it) }; return ColorDrawable(w.base) }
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
        init(ctx)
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
