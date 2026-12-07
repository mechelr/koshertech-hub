package com.koshertech.hub

import android.Manifest
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Offline audio editor: open, trim, cut a middle part, change volume, fade, insert another sound, save as M4A.
 * Opens from the Hub tile, or directly from a file manager ("Open with" / "Share" → KosherTech Audio Editor).
 */
class AudioEditorActivity : AppCompatActivity() {

    companion object {
        fun fmt(sec: Double): String {
            val s = max(0.0, sec)
            val m = (s / 60).toInt()
            val r = s - m * 60
            return if (m > 0) String.format("%d:%04.1f", m, r) else String.format("%.1fs", r)
        }
        private const val REQ_PERM = 41
        private const val REQ_BROWSE = 42
        private const val REQ_BROWSE_INSERT = 43
    }

    private var pcm: Pcm? = null
    private var fileName = "Audio"
    private val undo = ArrayDeque<Pcm>()

    private lateinit var wave: WaveformView
    private lateinit var info: TextView
    private lateinit var title: TextView
    private lateinit var playBtn: TextView
    private lateinit var editArea: LinearLayout
    private lateinit var empty: LinearLayout
    private lateinit var undoBtn: TextView

    private var track: AudioTrack? = null
    @Volatile private var playing = false
    private val ui = Handler(Looper.getMainLooper())
    private var pendingPick: ((Uri) -> Unit)? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun bg(color: Int, r: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat(); if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun button(text: String, fill: Int, fg: Int, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 14f; gravity = Gravity.CENTER; setTextColor(fg)
        setTypeface(typeface, Typeface.BOLD); background = bg(fill, 14, if (fill == Color.WHITE) 0xFFE2E8F0.toInt() else 0)
        setPadding(dp(8), dp(12), dp(8), dp(12)); isClickable = true; setOnClickListener { onClick() }
    }

    private fun row(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        v.forEachIndexed { i, x ->
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (i > 0) lp.marginStart = dp(8); x.layoutParams = lp; addView(x)
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(8) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(0xFFF5F7FD.toInt())

        // top bar
        val bar = LinearLayout(this); bar.orientation = LinearLayout.HORIZONTAL; bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(14), dp(12), dp(14), dp(8))
        val back = TextView(this); back.text = "←"; back.textSize = 24f; back.setTextColor(0xFF1E1B4B.toInt())
        back.setPadding(0, 0, dp(12), 0); back.setOnClickListener { finish() }
        title = TextView(this); title.text = "Audio Editor"; title.textSize = 20f; title.setTextColor(0xFF1E1B4B.toInt())
        title.setTypeface(title.typeface, Typeface.BOLD); title.maxLines = 1; title.ellipsize = android.text.TextUtils.TruncateAt.END
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val open = button("Open", 0xFFEDE9FE.toInt(), 0xFF7C3AED.toInt()) { pickAudio { load(it) } }
        bar.addView(back); bar.addView(title); bar.addView(open)
        root.addView(bar)

        val scroll = ScrollView(this)
        scroll.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        val body = LinearLayout(this); body.orientation = LinearLayout.VERTICAL; body.setPadding(dp(14), dp(4), dp(14), dp(24))
        scroll.addView(body); root.addView(scroll)

        // empty state
        empty = LinearLayout(this); empty.orientation = LinearLayout.VERTICAL; empty.gravity = Gravity.CENTER_HORIZONTAL
        empty.setPadding(dp(8), dp(48), dp(8), dp(8))
        val big = TextView(this); big.text = "🎵"; big.textSize = 56f; big.gravity = Gravity.CENTER
        val msg = TextView(this); msg.text = "Open an audio file to start editing.\nYou can also open files from the Files app."
        msg.textSize = 14f; msg.gravity = Gravity.CENTER; msg.setTextColor(0xFF64748B.toInt()); msg.setPadding(0, dp(10), 0, dp(18))
        empty.addView(big); empty.addView(msg)
        empty.addView(row(button("Open audio file", 0xFF7C3AED.toInt(), Color.WHITE) { pickAudio { load(it) } }))
        body.addView(empty)

        // editor
        editArea = LinearLayout(this); editArea.orientation = LinearLayout.VERTICAL; editArea.visibility = View.GONE
        wave = WaveformView(this)
        wave.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190))
        wave.onChange = { updateInfo() }
        editArea.addView(wave)
        info = TextView(this); info.textSize = 12f; info.setTextColor(0xFF475569.toInt()); info.setPadding(dp(4), dp(8), dp(4), 0)
        editArea.addView(info)
        val hint = TextView(this); hint.textSize = 11f; hint.setTextColor(0xFF94A3B8.toInt()); hint.setPadding(dp(4), dp(2), dp(4), 0)
        hint.text = "Drag on the wave to select · drag the orange edges to adjust · pinch to zoom"
        editArea.addView(hint)

        playBtn = button("▶  Play", 0xFF10B981.toInt(), Color.WHITE) { togglePlay() }
        editArea.addView(row(playBtn, button("Select all", Color.WHITE, 0xFF1E1B4B.toInt()) {
            wave.selStart = 0; wave.selEnd = pcm!!.frames; wave.invalidate(); updateInfo() }))
        editArea.addView(row(
            button("Zoom −", Color.WHITE, 0xFF1E1B4B.toInt()) { wave.zoom(0.5f) },
            button("Zoom +", Color.WHITE, 0xFF1E1B4B.toInt()) { wave.zoom(2f) },
            button("Fit", Color.WHITE, 0xFF1E1B4B.toInt()) { wave.showAll() }))

        section(editArea, "Cut")
        editArea.addView(row(
            button("✂ Keep selection", 0xFFFFEDD5.toInt(), 0xFFC2410C.toInt()) { trim() },
            button("🗑 Delete selection", 0xFFFFE4E6.toInt(), 0xFFBE123C.toInt()) { deleteSel() }))
        section(editArea, "Sound")
        editArea.addView(row(
            button("🔊 Volume…", 0xFFDBEAFE.toInt(), 0xFF1D4ED8.toInt()) { volumeDialog() },
            button("➕ Add sound", 0xFFD1FAE5.toInt(), 0xFF047857.toInt()) { insertSound() }))
        editArea.addView(row(
            button("Fade in", Color.WHITE, 0xFF1E1B4B.toInt()) { fade(true) },
            button("Fade out", Color.WHITE, 0xFF1E1B4B.toInt()) { fade(false) }))
        undoBtn = button("↶ Undo", Color.WHITE, 0xFF1E1B4B.toInt()) { doUndo() }
        editArea.addView(row(undoBtn, button("💾 Save", 0xFF7C3AED.toInt(), Color.WHITE) { saveDialog() }))
        body.addView(editArea)
        setContentView(root)

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }

    private fun handleIntent(i: Intent?) {
        val uri: Uri? = when (i?.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> i.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                                  else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null) load(uri)
    }

    private fun section(parent: LinearLayout, t: String) {
        val tv = TextView(this); tv.text = t.uppercase(); tv.textSize = 11f; tv.letterSpacing = 0.1f
        tv.setTextColor(0xFF94A3B8.toInt()); tv.setTypeface(tv.typeface, Typeface.BOLD); tv.setPadding(dp(4), dp(18), 0, 0)
        parent.addView(tv)
    }

    // ---------- choosing a file ----------
    private fun audioPermission() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun pickAudio(then: (Uri) -> Unit) {
        pendingPick = then
        if (checkSelfPermission(audioPermission()) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(audioPermission()), REQ_PERM); return
        }
        showAudioList()
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        if (rc == REQ_PERM) {
            if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) showAudioList() else browse()
        }
    }

    /** List of audio files on the phone (built in, so it works inside the kiosk). */
    private fun showAudioList() {
        val names = ArrayList<String>(); val uris = ArrayList<Uri>()
        try {
            val col = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            contentResolver.query(col, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DURATION),
                null, null, MediaStore.Audio.Media.DATE_ADDED + " DESC")?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0); val dur = c.getLong(2) / 1000.0
                    names.add(c.getString(1) + "   ·  " + fmt(dur))
                    uris.add(Uri.withAppendedPath(col, id.toString()))
                }
            }
        } catch (e: Exception) {}
        val items = (listOf("📁  Browse files…") + names).toTypedArray()
        AlertDialog.Builder(this).setTitle(if (names.isEmpty()) "No audio files found" else "Choose audio")
            .setItems(items) { _, w -> if (w == 0) browse() else pendingPick?.invoke(uris[w - 1]) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun browse() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
            startActivityForResult(i, REQ_BROWSE)
        } catch (e: Exception) { Toast.makeText(this, "Open the file from the Files app instead", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rc: Int, res: Int, data: Intent?) {
        super.onActivityResult(rc, res, data)
        val u = data?.data
        if (rc == REQ_BROWSE && res == RESULT_OK && u != null) pendingPick?.invoke(u)
    }

    private fun nameOf(uri: Uri): String = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null } ?: "Audio"
    } catch (e: Exception) { uri.lastPathSegment ?: "Audio" }

    // ---------- busy dialog ----------
    private fun busy(msg: String, work: (progress: (Int) -> Unit) -> Unit, done: () -> Unit) {
        val tv = TextView(this); tv.text = msg; tv.textSize = 15f; tv.setPadding(dp(24), dp(24), dp(24), dp(24))
        val dlg = AlertDialog.Builder(this).setView(tv).setCancelable(false).show()
        Thread {
            try {
                work { p -> ui.post { tv.text = "$msg  $p%" } }
                ui.post { dlg.dismiss(); done() }
            } catch (e: OutOfMemoryError) {
                ui.post { dlg.dismiss(); Toast.makeText(this, "File is too big for this phone", Toast.LENGTH_LONG).show() }
            } catch (e: Exception) {
                ui.post { dlg.dismiss(); Toast.makeText(this, "Couldn't do that: " + (e.message ?: "error"), Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun load(uri: Uri) {
        stop()
        var p: Pcm? = null
        busy("Opening…", { pr -> p = AudioEngine.decode(this, uri, pr) }) {
            pcm = p; undo.clear(); fileName = nameOf(uri).substringBeforeLast('.')
            title.text = fileName
            wave.pcm = pcm; wave.selStart = 0; wave.selEnd = 0
            empty.visibility = View.GONE; editArea.visibility = View.VISIBLE
            updateInfo()
        }
    }

    private fun updateInfo() {
        val p = pcm ?: return
        val a = min(wave.selStart, wave.selEnd); val b = max(wave.selStart, wave.selEnd)
        val total = "Length " + fmt(p.frames.toDouble() / p.rate)
        info.text = if (b > a) "Selected " + fmt(a.toDouble() / p.rate) + " – " + fmt(b.toDouble() / p.rate) +
            "  (" + fmt((b - a).toDouble() / p.rate) + ")   ·   " + total
        else "Cursor at " + fmt(a.toDouble() / p.rate) + "   ·   " + total
        undoBtn.alpha = if (undo.isEmpty()) 0.4f else 1f
    }

    // ---------- editing ----------
    private fun sel(): Pair<Int, Int>? {
        val a = min(wave.selStart, wave.selEnd); val b = max(wave.selStart, wave.selEnd)
        return if (b > a) Pair(a, b) else null
    }
    private fun needSel(): Pair<Int, Int>? {
        val s = sel(); if (s == null) Toast.makeText(this, "First drag on the wave to select a part", Toast.LENGTH_SHORT).show(); return s
    }
    private fun pushUndo() {
        pcm?.let { undo.addLast(it.copy()); while (undo.size > 4) undo.removeFirst() }
    }
    private fun applied(newData: ShortArray, selA: Int, selB: Int, keepView: Boolean = false) {
        val p = pcm!!
        pcm = Pcm(newData, p.rate, p.channels)
        val vs = wave.viewStart; val ve = wave.viewEnd
        wave.pcm = pcm
        if (keepView) { wave.viewStart = vs; wave.viewEnd = min(ve, pcm!!.frames) }
        wave.selStart = selA.coerceIn(0, pcm!!.frames); wave.selEnd = selB.coerceIn(0, pcm!!.frames)
        wave.invalidate(); updateInfo()
    }

    private fun trim() {
        val (a, b) = needSel() ?: return
        stop(); pushUndo(); val p = pcm!!
        applied(p.data.copyOfRange(a * p.channels, b * p.channels), 0, 0)
    }

    private fun deleteSel() {
        val (a, b) = needSel() ?: return
        stop(); pushUndo(); val p = pcm!!; val ch = p.channels
        val out = ShortArray(p.data.size - (b - a) * ch)
        System.arraycopy(p.data, 0, out, 0, a * ch)
        System.arraycopy(p.data, b * ch, out, a * ch, p.data.size - b * ch)
        applied(out, a, a)
    }

    private fun gainRange(a: Int, b: Int, g: (Int) -> Float) {
        val p = pcm!!; val ch = p.channels
        for (f in a until b) {
            val k = g(f - a)
            for (c in 0 until ch) {
                val i = f * ch + c
                p.data[i] = (p.data[i] * k).toInt().coerceIn(-32768, 32767).toShort()
            }
        }
    }

    private fun volumeDialog() {
        val p = pcm ?: return
        val s = sel()
        val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.setPadding(dp(24), dp(12), dp(24), 0)
        val lbl = TextView(this); lbl.textSize = 16f; lbl.setTextColor(0xFF1E1B4B.toInt())
        val bar = SeekBar(this); bar.max = 300; bar.progress = 100
        lbl.text = "100%"
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, v: Int, u: Boolean) { lbl.text = "$v%" }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        box.addView(lbl); box.addView(bar)
        AlertDialog.Builder(this).setTitle(if (s != null) "Volume of selection" else "Volume of whole file").setView(box)
            .setPositiveButton("Apply") { _, _ ->
                stop(); pushUndo()
                val (a, b) = s ?: Pair(0, p.frames)
                val k = bar.progress / 100f
                gainRange(a, b) { k }
                applied(pcm!!.data, wave.selStart, wave.selEnd, true)
            }.setNegativeButton("Cancel", null).show()
    }

    private fun fade(fadeIn: Boolean) {
        val p = pcm ?: return
        val s = sel() ?: run {
            val n = min(p.frames, p.rate * 3)       // no selection: first / last 3 seconds
            if (fadeIn) Pair(0, n) else Pair(p.frames - n, p.frames)
        }
        stop(); pushUndo()
        val len = (s.second - s.first).toFloat()
        gainRange(s.first, s.second) { i -> if (fadeIn) i / len else 1f - i / len }
        applied(pcm!!.data, wave.selStart, wave.selEnd, true)
    }

    private fun insertSound() {
        val p = pcm ?: return
        val at = min(wave.selStart, wave.selEnd)
        AlertDialog.Builder(this).setTitle("Add a sound")
            .setMessage("The sound will be added at " + fmt(at.toDouble() / p.rate) + " (the cursor). Tap on the wave first to choose a spot.")
            .setPositiveButton("Choose sound") { _, _ ->
                pickAudio { uri ->
                    var clip: ShortArray? = null
                    busy("Adding sound…", { pr -> clip = AudioEngine.conform(AudioEngine.decode(this, uri, pr), p.rate, p.channels) }) {
                        stop(); pushUndo()
                        val c = clip!!; val ch = p.channels; val cur = pcm!!
                        val out = ShortArray(cur.data.size + c.size)
                        System.arraycopy(cur.data, 0, out, 0, at * ch)
                        System.arraycopy(c, 0, out, at * ch, c.size)
                        System.arraycopy(cur.data, at * ch, out, at * ch + c.size, cur.data.size - at * ch)
                        applied(out, at, at + c.size / ch)
                    }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun doUndo() {
        val prev = undo.removeLastOrNull() ?: return
        stop(); pcm = prev; wave.pcm = prev; wave.selStart = 0; wave.selEnd = 0; updateInfo()
    }

    // ---------- playback ----------
    private fun togglePlay() { if (playing) stop() else play() }

    private fun play() {
        val p = pcm ?: return
        val s = sel()
        val from = s?.first ?: min(wave.selStart, p.frames - 1).coerceAtLeast(0)
        val to = s?.second ?: p.frames
        val chMask = if (p.channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(p.rate, chMask, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(p.rate).setChannelMask(chMask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(max(minBuf, p.rate))
            .setTransferMode(AudioTrack.MODE_STREAM).build()
        track = t; playing = true; playBtn.text = "⏸  Stop"
        t.play()
        val data = p.data; val ch = p.channels
        Thread {
            var pos = from * ch; val end = to * ch; val chunk = 4096
            while (playing && pos < end) {
                val n = min(chunk, end - pos)
                val w = t.write(data, pos, n); if (w <= 0) break
                pos += w
            }
            if (playing) try { t.stop() } catch (e: Exception) {}
        }.start()
        val tick = object : Runnable {
            override fun run() {
                if (!playing || track !== t) return
                val head = from + t.playbackHeadPosition
                wave.playhead = head; wave.invalidate()
                if (head >= to || t.playState == AudioTrack.PLAYSTATE_STOPPED) { stop(); return }
                ui.postDelayed(this, 40)
            }
        }
        ui.post(tick)
    }

    private fun stop() {
        playing = false
        track?.let { try { it.pause(); it.flush(); it.release() } catch (e: Exception) {} }
        track = null
        if (::wave.isInitialized) { wave.playhead = -1; wave.invalidate() }
        if (::playBtn.isInitialized) playBtn.text = "▶  Play"
    }

    override fun onPause() { super.onPause(); stop() }

    // ---------- saving ----------
    private fun saveDialog() {
        pcm ?: return
        stop()
        val et = EditText(this); et.setText("$fileName (edited)"); et.setSelectAllOnFocus(true)
        val box = LinearLayout(this); box.setPadding(dp(20), dp(8), dp(20), 0); box.addView(et,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        AlertDialog.Builder(this).setTitle("Save as").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val name = et.text.toString().trim().ifEmpty { "Edited audio" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                save(name)
            }.setNegativeButton("Cancel", null).show()
    }

    private fun save(name: String) {
        val p = pcm!!.copy()
        var where = ""
        busy("Saving…", { pr ->
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.m4a")
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/KosherTech")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cv) ?: throw Exception("can't create file")
                try {
                    contentResolver.openFileDescriptor(uri, "rw")!!.use { AudioEngine.encodeM4a(p, it.fileDescriptor, pr) }
                    cv.clear(); cv.put(MediaStore.Audio.Media.IS_PENDING, 0); contentResolver.update(uri, cv, null, null)
                } catch (e: Exception) { contentResolver.delete(uri, null, null); throw e }
                where = "Music › KosherTech"
            } else {
                val dir = File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "KosherTech").apply { mkdirs() }
                val f = File(dir, "$name.m4a")
                FileOutputStream(f).use { AudioEngine.encodeM4a(p, it.fd, pr) }
                where = f.parent ?: ""
            }
        }) {
            fileName = name; title.text = name
            Toast.makeText(this, "Saved to $where as $name.m4a", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() { stop(); super.onDestroy() }
}
