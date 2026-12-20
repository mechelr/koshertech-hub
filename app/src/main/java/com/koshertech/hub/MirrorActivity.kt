package com.koshertech.hub

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Mirror — front camera, Apple-style.
 * Ring light (screen glows white around you), zoom, freeze frame, true/mirror view, grid,
 * and "Save look" / "Check" to compare with your best look. Nothing leaves the phone.
 */
class MirrorActivity : AppCompatActivity() {
    private lateinit var preview: PreviewView
    private lateinit var frozen: ImageView
    private lateinit var ring: View
    private lateinit var grid: View
    private lateinit var stage: FrameLayout
    private var camera: Camera? = null
    private var ringOn = false; private var gridOn = false; private var trueView = false; private var isFrozen = false
    private val refFile by lazy { File(filesDir, "mirror_reference.jpg") }
    private val btns = mutableMapOf<String, Pair<FrameLayout, TextView>>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK; window.navigationBarColor = Color.BLACK
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this); root.setBackgroundColor(Color.BLACK)
        // ring light = white frame around the picture
        ring = View(this); ring.setBackgroundColor(0xFFFFF8EE.toInt()); ring.visibility = View.GONE
        root.addView(ring, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        stage = FrameLayout(this)
        stage.background = GradientDrawable().apply { setColor(Color.BLACK); cornerRadius = dp(28).toFloat() }
        stage.clipToOutline = true
        preview = PreviewView(this); preview.scaleType = PreviewView.ScaleType.FILL_CENTER
        stage.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frozen = ImageView(this); frozen.scaleType = ImageView.ScaleType.CENTER_CROP; frozen.visibility = View.GONE
        stage.addView(frozen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        grid = object : View(this) {
            val p = Paint().apply { color = 0x66FFFFFF; strokeWidth = dp(1).toFloat() }
            override fun onDraw(c: Canvas) {
                for (i in 1..2) { c.drawLine(width * i / 3f, 0f, width * i / 3f, height.toFloat(), p); c.drawLine(0f, height * i / 3f, width.toFloat(), height * i / 3f, p) }
            }
        }
        grid.visibility = View.GONE
        stage.addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(stage, stageParams())

        // top bar: title + Done
        val top = FrameLayout(this); top.setPadding(dp(18), dp(14), dp(18), dp(8))
        val title = TextView(this); title.text = "Mirror"; title.textSize = 17f; title.setTextColor(Color.WHITE); title.setTypeface(title.typeface, Typeface.BOLD)
        top.addView(title, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        val done = TextView(this); done.text = "Done"; done.textSize = 17f; done.setTextColor(0xFFFFD60A.toInt()); done.setTypeface(done.typeface, Typeface.BOLD)
        done.setOnClickListener { finish() }
        top.addView(done, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        // bottom: zoom + controls
        val bottom = LinearLayout(this); bottom.orientation = LinearLayout.VERTICAL; bottom.gravity = Gravity.CENTER_HORIZONTAL
        bottom.setPadding(dp(18), dp(6), dp(18), dp(18))
        val zoomRow = LinearLayout(this); zoomRow.orientation = LinearLayout.HORIZONTAL; zoomRow.gravity = Gravity.CENTER_VERTICAL
        zoomRow.background = GradientDrawable().apply { setColor(0x66000000); cornerRadius = dp(20).toFloat() }
        zoomRow.setPadding(dp(14), dp(2), dp(14), dp(2))
        val zl = TextView(this); zl.text = "1×"; zl.setTextColor(0xFFFFD60A.toInt()); zl.textSize = 13f; zl.setTypeface(zl.typeface, Typeface.BOLD)
        val zoom = SeekBar(this); zoom.max = 100
        zoom.progressTintList = android.content.res.ColorStateList.valueOf(0xFFFFD60A.toInt())
        zoom.thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        zoom.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                camera?.cameraControl?.setLinearZoom(p / 100f)
                zl.text = String.format(java.util.Locale.US, "%.1f×", 1f + p / 50f)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        zoomRow.addView(zl, LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT))
        zoomRow.addView(zoom, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(zoomRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val ctr = LinearLayout(this); ctr.orientation = LinearLayout.HORIZONTAL; ctr.gravity = Gravity.CENTER_VERTICAL
        ctr.addView(tool("light", "💡", "Light") { toggleRing() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        ctr.addView(tool("flip", "⇋", "Mirror") { toggleTrue() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // big shutter = freeze
        val shutter = FrameLayout(this)
        shutter.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT); setStroke(dp(4), Color.WHITE) }
        val inner = View(this); inner.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
        shutter.addView(inner, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
        shutter.setOnClickListener { toggleFreeze() }
        ctr.addView(shutter, LinearLayout.LayoutParams(dp(72), dp(72)))
        ctr.addView(tool("grid", "#", "Grid") { toggleGrid() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        ctr.addView(tool("check", "✓", "Check") { checkLook() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(ctr, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(14) })
        val save = TextView(this); save.text = "Save as my best look"; save.textSize = 14f; save.setTextColor(0xFFFFD60A.toInt())
        save.gravity = Gravity.CENTER; save.setPadding(0, dp(12), 0, 0); save.setOnClickListener { saveReference() }
        bottom.addView(save)
        root.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else requestPermissions(arrayOf(Manifest.permission.CAMERA), 71)
    }

    private fun stageParams(): FrameLayout.LayoutParams {
        val inset = if (ringOn) dp(26) else dp(8)
        return FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).also {
            it.setMargins(inset, dp(52) + (if (ringOn) dp(10) else 0), inset, dp(210))
        }
    }

    private fun tool(key: String, glyph: String, label: String, click: () -> Unit): LinearLayout {
        val col = LinearLayout(this); col.orientation = LinearLayout.VERTICAL; col.gravity = Gravity.CENTER_HORIZONTAL
        val f = FrameLayout(this)
        val g = TextView(this); g.text = glyph; g.textSize = 20f; g.setTextColor(Color.WHITE); g.gravity = Gravity.CENTER
        f.addView(g, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        col.addView(f, LinearLayout.LayoutParams(dp(48), dp(48)))
        val t = TextView(this); t.text = label; t.textSize = 11f; t.setTextColor(0xFFD1D1D6.toInt()); t.setPadding(0, dp(4), 0, 0)
        col.addView(t)
        col.setOnClickListener { click() }
        btns[key] = f to g; paintTool(key, false)
        return col
    }

    private fun paintTool(key: String, on: Boolean) {
        val (f, g) = btns[key] ?: return
        f.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) 0xFFFFD60A.toInt() else 0x44FFFFFF) }
        g.setTextColor(if (on) Color.BLACK else Color.WHITE)
    }

    private fun toggleRing() {
        ringOn = !ringOn; ring.visibility = if (ringOn) View.VISIBLE else View.GONE
        stage.layoutParams = stageParams()
        val lp = window.attributes; lp.screenBrightness = if (ringOn) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; window.attributes = lp
        paintTool("light", ringOn)
    }

    private fun toggleTrue() {
        // The front camera preview is mirrored; "True view" shows you the way others see you.
        trueView = !trueView
        preview.scaleX = if (trueView) -1f else 1f; frozen.scaleX = preview.scaleX
        btns["flip"]?.second?.text = if (trueView) "⇆" else "⇋"
        paintTool("flip", trueView)
        Toast.makeText(this, if (trueView) "True view — how others see you" else "Mirror view", Toast.LENGTH_SHORT).show()
    }

    private fun toggleGrid() { gridOn = !gridOn; grid.visibility = if (gridOn) View.VISIBLE else View.GONE; paintTool("grid", gridOn) }

    private fun toggleFreeze() {
        if (isFrozen) { isFrozen = false; frozen.visibility = View.GONE; return }
        val b = preview.bitmap ?: return
        frozen.setImageBitmap(b); frozen.visibility = View.VISIBLE; isFrozen = true
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startCamera()
        else Toast.makeText(this, "Camera access is needed for the mirror.", Toast.LENGTH_LONG).show()
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val useCase = Preview.Builder().build(); useCase.setSurfaceProvider(preview.surfaceProvider)
                provider.unbindAll()
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, useCase)
            } catch (e: Exception) { Toast.makeText(this, "Couldn't start the camera.", Toast.LENGTH_SHORT).show() }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun saveReference() {
        val bmp = preview.bitmap ?: run { Toast.makeText(this, "Give the camera a second, then try again.", Toast.LENGTH_SHORT).show(); return }
        try { FileOutputStream(refFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }; Toast.makeText(this, "Saved as your best look ✓", Toast.LENGTH_SHORT).show() }
        catch (e: Exception) { Toast.makeText(this, "Couldn't save the photo.", Toast.LENGTH_SHORT).show() }
    }

    /** Compare now with your saved best look — shown in an Apple-style sheet. */
    private fun checkLook() {
        if (!refFile.exists()) { Toast.makeText(this, "First tap \"Save as my best look\" on a good day.", Toast.LENGTH_LONG).show(); return }
        val now = preview.bitmap ?: return
        val ref = BitmapFactory.decodeFile(refFile.absolutePath) ?: return
        val match = similarity(now, ref)
        val (verdict, color) = when {
            match >= 68 -> "You're good to go" to 0xFF34C759.toInt()
            match >= 45 -> "Almost — quick check of hair & collar" to 0xFFFF9500.toInt()
            else -> "Give yourself a once-over" to 0xFF5856D6.toInt()
        }
        IosUi.sheet(this, "Morning Check", "Done", { it.dismiss() }) { col, _ ->
            val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL
            fun pic(b: Bitmap, label: String): LinearLayout {
                val c = LinearLayout(this); c.orientation = LinearLayout.VERTICAL; c.gravity = Gravity.CENTER_HORIZONTAL
                val iv = ImageView(this); iv.setImageBitmap(b); iv.scaleType = ImageView.ScaleType.CENTER_CROP
                iv.background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(Color.BLACK) }; iv.clipToOutline = true
                c.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(200)))
                val t = TextView(this); t.text = label; t.textSize = 13f; t.setTextColor(IosUi.SUB); t.setPadding(0, dp(6), 0, 0); c.addView(t)
                return c
            }
            row.addView(pic(now, "Now"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.marginEnd = dp(6) })
            row.addView(pic(ref, "Best look"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.marginStart = dp(6) })
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(12) })
            val g = IosUi.group(this, col)
            IosUi.row(this, g, R.drawable.ic_x_star, color, verdict, chevron = false)
            IosUi.row(this, g, R.drawable.ic_x_mirror, 0xFF8E8E93.toInt(), "Match", "$match%", chevron = false, last = true)
            IosUi.footer(this, col, "Lighting and angle change this — your own eyes are the final say.")
        }.show()
    }

    private fun similarity(a: Bitmap, b: Bitmap): Int {
        val n = 16
        val ga = gray(Bitmap.createScaledBitmap(a, n, n, true)); val gb = gray(Bitmap.createScaledBitmap(b, n, n, true))
        var diff = 0L; for (i in ga.indices) diff += abs(ga[i] - gb[i])
        return (100.0 * (1.0 - diff.toDouble() / (255L * ga.size))).toInt().coerceIn(0, 100)
    }

    private fun gray(bmp: Bitmap): IntArray {
        val out = IntArray(bmp.width * bmp.height); var k = 0
        for (y in 0 until bmp.height) for (x in 0 until bmp.width) {
            val c = bmp.getPixel(x, y); out[k++] = (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
        }
        return out
    }
}
