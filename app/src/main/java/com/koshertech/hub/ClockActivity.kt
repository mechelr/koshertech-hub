package com.koshertech.hub

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** KosherTech Clock — World Clock, Alarms, Stopwatch, Timers (in the style of Apple's Clock app). */
class ClockActivity : AppCompatActivity() {
    private val BG = Color.BLACK
    private val CARD = 0xFF1C1C1E.toInt()
    private val LINE = 0xFF38383A.toInt()
    private val GRAY = 0xFF8E8E93.toInt()
    private val ORANGE = 0xFFFF9F0A.toInt()
    private val GREEN = 0xFF30D158.toInt()
    private val RED = 0xFFFF453A.toInt()

    private lateinit var content: FrameLayout
    private val tabViews = mutableListOf<Pair<ImageView, TextView>>()
    private var tab = 1
    private val ui = Handler(Looper.getMainLooper())
    private var ticker: Runnable? = null
    private var editMode = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val thin: Typeface get() = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val light: Typeface get() = Typeface.create("sans-serif-light", Typeface.NORMAL)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG; window.navigationBarColor = 0xFF121212.toInt()
        @Suppress("DEPRECATION") window.decorView.systemUiVisibility = 0
        tab = getSharedPreferences("ktclock", MODE_PRIVATE).getInt("tab", 1)

        val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL; root.setBackgroundColor(BG)
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val bar = LinearLayout(this); bar.orientation = LinearLayout.HORIZONTAL; bar.setBackgroundColor(0xFF121212.toInt())
        bar.setPadding(0, dp(6), 0, dp(8))
        val names = listOf("World Clock" to R.drawable.ic_t_globe, "Alarms" to R.drawable.ic_t_alarm,
            "Stopwatch" to R.drawable.ic_t_stopwatch, "Timers" to R.drawable.ic_t_timer)
        for ((i, n) in names.withIndex()) {
            val col = LinearLayout(this); col.orientation = LinearLayout.VERTICAL; col.gravity = Gravity.CENTER
            val iv = ImageView(this); iv.setImageResource(n.second)
            val tv = TextView(this); tv.text = n.first; tv.textSize = 10.5f; tv.gravity = Gravity.CENTER
            col.addView(iv, LinearLayout.LayoutParams(dp(26), dp(26))); col.addView(tv)
            col.setOnClickListener { show(i) }
            bar.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            tabViews.add(iv to tv)
        }
        val sep = View(this); sep.setBackgroundColor(LINE)
        root.addView(sep, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        root.addView(bar)
        setContentView(root)
        show(tab)
    }

    override fun onResume() { super.onResume(); show(tab) }
    override fun onPause() { super.onPause(); ticker?.let { ui.removeCallbacks(it) } }

    private fun show(i: Int) {
        tab = i; editMode = false
        getSharedPreferences("ktclock", MODE_PRIVATE).edit().putInt("tab", i).apply()
        for ((k, p) in tabViews.withIndex()) { val c = if (k == i) ORANGE else GRAY; p.first.setColorFilter(c); p.second.setTextColor(c) }
        ticker?.let { ui.removeCallbacks(it) }; ticker = null
        content.removeAllViews()
        when (i) { 0 -> worldClock(); 1 -> alarmsTab(); 2 -> stopwatchTab(); else -> timersTab() }
    }

    private fun every(ms: Long, f: () -> Unit) {
        val r = object : Runnable { override fun run() { f(); ui.postDelayed(this, ms) } }
        ticker = r; ui.post(r)
    }

    // ---------- common pieces ----------
    private fun header(title: String, left: String?, onLeft: (() -> Unit)?, plus: (() -> Unit)?): LinearLayout {
        val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.setPadding(dp(18), dp(14), dp(18), dp(6))
        val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL; row.gravity = Gravity.CENTER_VERTICAL
        val l = TextView(this); l.text = left ?: ""; l.textSize = 17f; l.setTextColor(ORANGE)
        if (onLeft != null) l.setOnClickListener { onLeft() }
        row.addView(l, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (plus != null) {
            val p = TextView(this); p.text = "+"; p.textSize = 30f; p.setTextColor(ORANGE); p.setPadding(dp(10), 0, 0, 0)
            p.setOnClickListener { plus() }; row.addView(p)
        }
        box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
        val t = TextView(this); t.text = title; t.textSize = 34f; t.setTextColor(Color.WHITE); t.setTypeface(t.typeface, Typeface.BOLD)
        box.addView(t)
        return box
    }

    private fun line(): View = View(this).apply {
        setBackgroundColor(LINE); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).also { it.marginStart = dp(18) }
    }

    private fun page(): Pair<LinearLayout, LinearLayout> {
        val outer = LinearLayout(this); outer.orientation = LinearLayout.VERTICAL
        val sv = ScrollView(this); val list = LinearLayout(this); list.orientation = LinearLayout.VERTICAL
        sv.addView(list); outer.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(outer)
        return outer to list
    }

    private fun round(text: String, bg: Int, fg: Int, size: Int, click: () -> Unit): FrameLayout {
        val f = FrameLayout(this)
        f.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
        val inner = TextView(this); inner.text = text; inner.setTextColor(fg); inner.textSize = 17f; inner.gravity = Gravity.CENTER
        inner.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0); setStroke(dp(2), BG) }
        f.addView(inner, FrameLayout.LayoutParams(size - dp(6), size - dp(6), Gravity.CENTER))
        f.setOnClickListener { click() }
        f.layoutParams = LinearLayout.LayoutParams(size, size)
        return f
    }

    // ---------- World Clock ----------
    private val CITIES = linkedMapOf(
        "New York" to "America/New_York", "Lakewood" to "America/New_York", "Monsey" to "America/New_York",
        "Chicago" to "America/Chicago", "Denver" to "America/Denver", "Los Angeles" to "America/Los_Angeles",
        "Toronto" to "America/Toronto", "Montreal" to "America/Montreal", "Miami" to "America/New_York",
        "Jerusalem" to "Asia/Jerusalem", "Bnei Brak" to "Asia/Jerusalem", "London" to "Europe/London",
        "Manchester" to "Europe/London", "Antwerp" to "Europe/Brussels", "Paris" to "Europe/Paris",
        "Zurich" to "Europe/Zurich", "Johannesburg" to "Africa/Johannesburg", "Melbourne" to "Australia/Melbourne",
        "Buenos Aires" to "America/Argentina/Buenos_Aires", "Mexico City" to "America/Mexico_City", "Honolulu" to "Pacific/Honolulu"
    )
    private fun cityName(z: String) = getSharedPreferences("ktclock", MODE_PRIVATE).getString("city_$z", null)
        ?: CITIES.entries.firstOrNull { it.value == z }?.key ?: z.substringAfterLast('/').replace('_', ' ')

    private fun worldClock() {
        val (outer, list) = page()
        outer.addView(header("World Clock", if (editMode) "Done" else "Edit", { editMode = !editMode; content.removeAllViews(); worldClock() }) {
            val names = CITIES.keys.toTypedArray()
            AlertDialog.Builder(this).setTitle("Choose a city").setItems(names) { _, w ->
                val z = CITIES[names[w]]!!
                getSharedPreferences("ktclock", MODE_PRIVATE).edit().putString("city_$z", names[w]).apply()
                val zs = ClockStore.zones(this); if (z !in zs) { zs.add(z); ClockStore.saveZones(this, zs) }
                show(0)
            }.show()
        }, 0)
        val rows = mutableListOf<Triple<String, TextView, TextView>>()
        for (z in ClockStore.zones(this)) {
            val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(18), dp(14), dp(18), dp(14))
            if (editMode) {
                val del = TextView(this); del.text = "⊖"; del.textSize = 24f; del.setTextColor(RED); del.setPadding(0, 0, dp(14), 0)
                del.setOnClickListener { val zs = ClockStore.zones(this); zs.remove(z); ClockStore.saveZones(this, zs); content.removeAllViews(); worldClock() }
                r.addView(del)
            }
            val left = LinearLayout(this); left.orientation = LinearLayout.VERTICAL
            val diff = TextView(this); diff.textSize = 14f; diff.setTextColor(GRAY)
            val city = TextView(this); city.text = cityName(z); city.textSize = 24f; city.setTextColor(Color.WHITE)
            left.addView(diff); left.addView(city)
            r.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val time = TextView(this); time.textSize = 50f; time.setTextColor(Color.WHITE); time.typeface = thin
            r.addView(time)
            list.addView(r); list.addView(line())
            rows.add(Triple(z, diff, time))
        }
        every(1000) {
            val now = Date(); val here = TimeZone.getDefault()
            for ((z, diff, time) in rows) {
                val tz = TimeZone.getTimeZone(z)
                val f = SimpleDateFormat("h:mm", Locale.US); f.timeZone = tz
                val ap = SimpleDateFormat("a", Locale.US); ap.timeZone = tz
                time.text = f.format(now) + " " + ap.format(now)
                val hrs = (tz.getOffset(now.time) - here.getOffset(now.time)) / 3_600_000.0
                val dayF = SimpleDateFormat("yyyyMMdd", Locale.US); dayF.timeZone = tz
                val d0 = SimpleDateFormat("yyyyMMdd", Locale.US).format(now); val d1 = dayF.format(now)
                val day = when { d1 > d0 -> "Tomorrow"; d1 < d0 -> "Yesterday"; else -> "Today" }
                val h = if (hrs == Math.floor(hrs)) hrs.toInt().toString() else String.format(Locale.US, "%.1f", hrs)
                diff.text = "$day, ${if (hrs >= 0) "+" else ""}${h}HRS"
            }
        }
    }

    // ---------- Alarms ----------
    private fun daysText(d: Int): String {
        if (d == 0) return ""
        if (d == 0b1111111) return "every day"
        if (d == 0b0111110) return "weekdays"
        if (d == 0b1000001) return "weekends"
        val n = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        return (0..6).filter { d and (1 shl it) != 0 }.joinToString(" ") { n[it] }
    }

    private fun alarmsTab() {
        val (outer, list) = page()
        outer.addView(header("Alarms", if (editMode) "Done" else "Edit", { editMode = !editMode; content.removeAllViews(); alarmsTab() }) {
            editAlarm(null)
        }, 0)
        val alarms = ClockStore.alarms(this)
        if (alarms.isEmpty()) {
            val e = TextView(this); e.text = "No Alarms"; e.textSize = 22f; e.setTextColor(GRAY); e.gravity = Gravity.CENTER
            e.setPadding(0, dp(80), 0, 0); list.addView(e)
        }
        for (al in alarms) {
            val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(18), dp(10), dp(18), dp(12))
            if (editMode) {
                val del = TextView(this); del.text = "⊖"; del.textSize = 24f; del.setTextColor(RED); del.setPadding(0, 0, dp(14), 0)
                del.setOnClickListener { ClockStore.delete(this, al.id); content.removeAllViews(); alarmsTab() }
                r.addView(del)
            }
            val left = LinearLayout(this); left.orientation = LinearLayout.VERTICAL
            val tRow = LinearLayout(this); tRow.orientation = LinearLayout.HORIZONTAL; tRow.gravity = Gravity.BOTTOM
            val h12 = if (al.hour % 12 == 0) 12 else al.hour % 12
            val t = TextView(this); t.text = String.format(Locale.US, "%d:%02d", h12, al.minute); t.textSize = 54f; t.typeface = thin
            val ap = TextView(this); ap.text = if (al.hour < 12) "AM" else "PM"; ap.textSize = 24f; ap.typeface = light
            ap.setPadding(dp(4), 0, 0, dp(9))
            tRow.addView(t); tRow.addView(ap)
            val sub = TextView(this); sub.textSize = 15f
            sub.text = al.label + (daysText(al.days).let { if (it.isEmpty()) "" else ", $it" })
            val c = if (al.enabled) Color.WHITE else GRAY
            t.setTextColor(c); ap.setTextColor(c); sub.setTextColor(c)
            left.addView(tRow); left.addView(sub)
            r.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (!editMode) {
                val sw = SwitchCompat(this); sw.isChecked = al.enabled
                sw.thumbTintList = ColorStateList.valueOf(Color.WHITE)
                sw.trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(GREEN, 0xFF39393D.toInt()))
                sw.setOnCheckedChangeListener { _, on -> al.enabled = on; ClockStore.upsert(this, al); content.removeAllViews(); alarmsTab() }
                r.addView(sw)
            } else {
                val chev = TextView(this); chev.text = "›"; chev.textSize = 26f; chev.setTextColor(GRAY); r.addView(chev)
            }
            r.setOnClickListener { editAlarm(al) }
            list.addView(r); list.addView(line())
        }
    }

    private fun wheel(min: Int, max: Int, value: Int, labels: Array<String>? = null): NumberPicker {
        val np = NumberPicker(ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault))
        np.minValue = min; np.maxValue = max; if (labels != null) np.displayedValues = labels
        np.value = value.coerceIn(min, max); np.wrapSelectorWheel = labels == null
        if (Build.VERSION.SDK_INT >= 29) { np.textColor = Color.WHITE; np.textSize = 26f * resources.displayMetrics.scaledDensity }
        return np
    }

    private fun editAlarm(existing: Alarm?) {
        val al = existing?.copy() ?: run {
            val c = Calendar.getInstance()
            Alarm(ClockStore.newId(this), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        }
        val dlg = Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar); dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.setBackgroundColor(CARD)
        val top = LinearLayout(this); top.orientation = LinearLayout.HORIZONTAL; top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(16), dp(16), dp(16), dp(10))
        val cancel = TextView(this); cancel.text = "Cancel"; cancel.textSize = 17f; cancel.setTextColor(ORANGE)
        val title = TextView(this); title.text = if (existing == null) "Add Alarm" else "Edit Alarm"; title.textSize = 17f
        title.setTextColor(Color.WHITE); title.setTypeface(title.typeface, Typeface.BOLD); title.gravity = Gravity.CENTER
        val save = TextView(this); save.text = "Save"; save.textSize = 17f; save.setTextColor(ORANGE); save.setTypeface(save.typeface, Typeface.BOLD)
        top.addView(cancel); top.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)); top.addView(save)
        box.addView(top)

        val sv = ScrollView(this); val inner = LinearLayout(this); inner.orientation = LinearLayout.VERTICAL; sv.addView(inner)
        box.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // time wheels
        val wheels = LinearLayout(this); wheels.orientation = LinearLayout.HORIZONTAL; wheels.gravity = Gravity.CENTER
        val h12 = if (al.hour % 12 == 0) 12 else al.hour % 12
        val hp = wheel(1, 12, h12)
        val mp = wheel(0, 59, al.minute, Array(60) { String.format(Locale.US, "%02d", it) })
        mp.wrapSelectorWheel = true
        val ap = wheel(0, 1, if (al.hour < 12) 0 else 1, arrayOf("AM", "PM"))
        wheels.addView(hp); wheels.addView(mp, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.marginStart = dp(18); it.marginEnd = dp(18) })
        wheels.addView(ap)
        inner.addView(wheels, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(18) })

        fun group(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xFF2C2C2E.toInt()); cornerRadius = dp(12).toFloat() }
        }
        val g = group()
        // repeat days
        val rptLbl = TextView(this); rptLbl.text = "Repeat"; rptLbl.textSize = 17f; rptLbl.setTextColor(Color.WHITE)
        rptLbl.setPadding(dp(16), dp(14), dp(16), dp(8)); g.addView(rptLbl)
        val dayRow = LinearLayout(this); dayRow.orientation = LinearLayout.HORIZONTAL; dayRow.setPadding(dp(12), 0, dp(12), dp(14))
        val dayLetters = listOf("S", "M", "T", "W", "T", "F", "S")
        val dayViews = mutableListOf<TextView>()
        fun paintDays() {
            for ((i, v) in dayViews.withIndex()) {
                val on = al.days and (1 shl i) != 0
                v.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) ORANGE else 0xFF3A3A3C.toInt()) }
                v.setTextColor(if (on) Color.BLACK else Color.WHITE)
            }
        }
        for ((i, d) in dayLetters.withIndex()) {
            val v = TextView(this); v.text = d; v.gravity = Gravity.CENTER; v.textSize = 15f; v.setTypeface(v.typeface, Typeface.BOLD)
            v.setOnClickListener { al.days = al.days xor (1 shl i); paintDays() }
            dayRow.addView(v, LinearLayout.LayoutParams(0, dp(38), 1f).also { it.marginStart = dp(3); it.marginEnd = dp(3) })
            dayViews.add(v)
        }
        paintDays(); g.addView(dayRow)
        g.addView(View(this).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).also { it.marginStart = dp(16) })
        // label
        val lRow = LinearLayout(this); lRow.orientation = LinearLayout.HORIZONTAL; lRow.gravity = Gravity.CENTER_VERTICAL
        lRow.setPadding(dp(16), dp(4), dp(16), dp(4))
        val ll = TextView(this); ll.text = "Label"; ll.textSize = 17f; ll.setTextColor(Color.WHITE)
        val le = EditText(this); le.setText(al.label); le.setTextColor(GRAY); le.textSize = 17f; le.gravity = Gravity.END
        le.background = null; le.setSingleLine()
        lRow.addView(ll); lRow.addView(le, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        g.addView(lRow)
        g.addView(View(this).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).also { it.marginStart = dp(16) })
        // snooze
        val sRow = LinearLayout(this); sRow.orientation = LinearLayout.HORIZONTAL; sRow.gravity = Gravity.CENTER_VERTICAL
        sRow.setPadding(dp(16), dp(10), dp(16), dp(10))
        val sl = TextView(this); sl.text = "Snooze"; sl.textSize = 17f; sl.setTextColor(Color.WHITE)
        val ss = SwitchCompat(this); ss.isChecked = al.snooze
        ss.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        ss.trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(GREEN, 0xFF39393D.toInt()))
        sRow.addView(sl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)); sRow.addView(ss)
        g.addView(sRow)
        inner.addView(g, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.marginStart = dp(16); it.marginEnd = dp(16) })

        if (existing != null) {
            val del = TextView(this); del.text = "Delete Alarm"; del.textSize = 17f; del.setTextColor(RED); del.gravity = Gravity.CENTER
            del.setPadding(0, dp(14), 0, dp(14))
            del.background = GradientDrawable().apply { setColor(0xFF2C2C2E.toInt()); cornerRadius = dp(12).toFloat() }
            del.setOnClickListener { ClockStore.delete(this, al.id); dlg.dismiss(); show(1) }
            inner.addView(del, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.setMargins(dp(16), dp(24), dp(16), dp(24)) })
        }

        cancel.setOnClickListener { dlg.dismiss() }
        save.setOnClickListener {
            val h = hp.value % 12 + if (ap.value == 1) 12 else 0
            al.hour = h; al.minute = mp.value; al.label = le.text.toString().ifBlank { "Alarm" }; al.snooze = ss.isChecked; al.enabled = true
            ClockStore.upsert(this, al)
            val mins = ((ClockStore.nextTime(al) - System.currentTimeMillis()) / 60_000L).toInt() + 1
            android.widget.Toast.makeText(this, "Alarm set for " + (if (mins >= 60) "${mins / 60} hr ${mins % 60} min" else "$mins min") + " from now",
                android.widget.Toast.LENGTH_SHORT).show()
            dlg.dismiss(); show(1)
        }
        dlg.setContentView(box)
        dlg.window?.setBackgroundDrawable(ColorDrawable(CARD))
        dlg.show()
    }

    // ---------- Stopwatch ----------
    private fun fmtSw(ms: Long): String {
        val cs = (ms / 10) % 100; val s = (ms / 1000) % 60; val m = ms / 60000
        return String.format(Locale.US, "%02d:%02d.%02d", m, s, cs)
    }

    private fun stopwatchTab() {
        val outer = LinearLayout(this); outer.orientation = LinearLayout.VERTICAL; outer.gravity = Gravity.CENTER_HORIZONTAL
        content.addView(outer)
        val big = TextView(this); big.textSize = 70f; big.setTextColor(Color.WHITE); big.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        big.fontFeatureSettings = "tnum"; big.gravity = Gravity.CENTER
        outer.addView(big, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val btns = LinearLayout(this); btns.orientation = LinearLayout.HORIZONTAL; btns.setPadding(dp(18), 0, dp(18), dp(10))
        outer.addView(btns, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val lapsBox = LinearLayout(this); lapsBox.orientation = LinearLayout.VERTICAL
        val lapsSv = ScrollView(this); lapsSv.addView(lapsBox)
        outer.addView(lapsSv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun render() {
            btns.removeAllViews()
            val running = ClockStore.swStart(this) > 0
            val elapsed = ClockStore.swElapsed(this)
            val left = if (running) round("Lap", 0xFF333333.toInt(), Color.WHITE, dp(82)) {
                val laps = ClockStore.swLaps(this); laps.add(0, ClockStore.swElapsed(this))
                ClockStore.swSet(this, ClockStore.swStart(this), ClockStore.swAccum(this), laps); renderLaps(lapsBox)
            } else round(if (elapsed > 0) "Reset" else "Lap", 0xFF333333.toInt(), if (elapsed > 0) Color.WHITE else GRAY, dp(82)) {
                if (elapsed > 0) { ClockStore.swSet(this, 0, 0, emptyList()); renderLaps(lapsBox); render() }
            }
            val right = if (running) round("Stop", 0xFF330E0C.toInt(), RED, dp(82)) {
                ClockStore.swSet(this, 0, ClockStore.swElapsed(this), ClockStore.swLaps(this)); render()
            } else round("Start", 0xFF0A2A12.toInt(), GREEN, dp(82)) {
                ClockStore.swSet(this, System.currentTimeMillis(), ClockStore.swAccum(this), ClockStore.swLaps(this)); render()
            }
            btns.addView(left); btns.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)); btns.addView(right)
        }
        render(); renderLaps(lapsBox)
        every(40) { big.text = fmtSw(ClockStore.swElapsed(this)) }
    }

    private fun renderLaps(box: LinearLayout) {
        box.removeAllViews()
        val laps = ClockStore.swLaps(this)   // newest first, each = total time at that lap
        val splits = laps.mapIndexed { i, t -> t - (laps.getOrNull(i + 1) ?: 0L) }
        val best = splits.minOrNull(); val worst = splits.maxOrNull()
        for ((i, s) in splits.withIndex()) {
            box.addView(line())
            val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.setPadding(dp(18), dp(12), dp(18), dp(12))
            val c = when { splits.size > 1 && s == best -> GREEN; splits.size > 1 && s == worst -> RED; else -> Color.WHITE }
            val a = TextView(this); a.text = "Lap ${splits.size - i}"; a.textSize = 17f; a.setTextColor(c)
            val b = TextView(this); b.text = fmtSw(s); b.textSize = 17f; b.setTextColor(c); b.fontFeatureSettings = "tnum"
            r.addView(a, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)); r.addView(b)
            box.addView(r)
        }
    }

    // ---------- Timers ----------
    private class Ring(ctx: Context) : View(ctx) {
        var frac = 1f
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF333333.toInt() }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFF9F0A.toInt(); strokeCap = Paint.Cap.ROUND }
        override fun onDraw(c: Canvas) {
            val sw = width * 0.03f; track.strokeWidth = sw; arc.strokeWidth = sw
            val r = RectF(sw, sw, width - sw, height - sw)
            c.drawOval(r, track); c.drawArc(r, -90f, 360f * frac, false, arc)
        }
    }

    private fun fmtTimer(ms: Long): String {
        val s = (ms + 999) / 1000; val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%02d:%02d", m, sec)
    }

    private fun timersTab() {
        val outer = LinearLayout(this); outer.orientation = LinearLayout.VERTICAL; outer.gravity = Gravity.CENTER_HORIZONTAL
        outer.setPadding(dp(18), dp(24), dp(18), dp(18))
        content.addView(outer)
        val head = TextView(this); head.text = "Timers"; head.textSize = 34f; head.setTextColor(Color.WHITE); head.setTypeface(head.typeface, Typeface.BOLD)
        outer.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val active = ClockStore.timerEnd(this) > System.currentTimeMillis() || ClockStore.timerPausedLeft(this) > 0
        val btns = LinearLayout(this); btns.orientation = LinearLayout.HORIZONTAL
        if (!active) {
            val wheels = LinearLayout(this); wheels.orientation = LinearLayout.HORIZONTAL; wheels.gravity = Gravity.CENTER
            val last = getSharedPreferences("ktclock", MODE_PRIVATE).getLong("timer_last", 15 * 60_000L)
            val hp = wheel(0, 23, (last / 3_600_000).toInt()); val mp = wheel(0, 59, ((last / 60_000) % 60).toInt()); val sp = wheel(0, 59, ((last / 1000) % 60).toInt())
            fun lab(t: String) = TextView(this).apply { text = t; textSize = 16f; setTextColor(Color.WHITE); setPadding(dp(4), 0, dp(10), 0) }
            wheels.addView(hp); wheels.addView(lab("hours")); wheels.addView(mp); wheels.addView(lab("min")); wheels.addView(sp); wheels.addView(lab("sec"))
            outer.addView(wheels, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            btns.addView(round("Cancel", 0xFF333333.toInt(), GRAY, dp(82)) {})
            btns.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            btns.addView(round("Start", 0xFF0A2A12.toInt(), GREEN, dp(82)) {
                val ms = (hp.value * 3600L + mp.value * 60L + sp.value) * 1000L
                if (ms > 0) {
                    getSharedPreferences("ktclock", MODE_PRIVATE).edit().putLong("timer_last", ms).apply()
                    ClockStore.startTimer(this, ms); show(3)
                }
            })
            outer.addView(btns)
            return
        }
        val ringBox = FrameLayout(this)
        val ring = Ring(this); ringBox.addView(ring)
        val big = TextView(this); big.textSize = 56f; big.setTextColor(Color.WHITE); big.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        big.gravity = Gravity.CENTER; big.fontFeatureSettings = "tnum"
        ringBox.addView(big, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val size = resources.displayMetrics.widthPixels - dp(70)
        outer.addView(ringBox, LinearLayout.LayoutParams(size, size).also { it.topMargin = dp(18); it.bottomMargin = dp(18) })
        outer.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        val paused = ClockStore.timerEnd(this) <= System.currentTimeMillis()
        btns.addView(round("Cancel", 0xFF333333.toInt(), Color.WHITE, dp(82)) { ClockStore.cancelTimer(this); show(3) })
        btns.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        btns.addView(if (paused) round("Resume", 0xFF0A2A12.toInt(), GREEN, dp(82)) {
            ClockStore.startTimer(this, ClockStore.timerPausedLeft(this), ClockStore.timerTotal(this)); show(3)
        } else round("Pause", 0xFF3A2400.toInt(), ORANGE, dp(82)) { ClockStore.pauseTimer(this); show(3) })
        outer.addView(btns)
        every(200) {
            val left = if (ClockStore.timerEnd(this) > 0) (ClockStore.timerEnd(this) - System.currentTimeMillis()).coerceAtLeast(0) else ClockStore.timerPausedLeft(this)
            big.text = fmtTimer(left)
            val tot = ClockStore.timerTotal(this).coerceAtLeast(1)
            ring.frac = (left.toFloat() / tot).coerceIn(0f, 1f); ring.invalidate()
            if (ClockStore.timerEnd(this) == 0L && ClockStore.timerPausedLeft(this) == 0L) show(3)
        }
    }
}
