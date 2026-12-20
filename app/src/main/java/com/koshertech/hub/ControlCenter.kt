package com.koshertech.hub

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Quick settings in the style of Apple's Control Center (pull down on the home screen). */
object ControlCenter {
    private var torchOn = false
    private val BLUE = 0xFF0A84FF.toInt()
    private val GREEN = 0xFF30D158.toInt()
    private val ORANGE = 0xFFFF9F0A.toInt()
    private val PURPLE = 0xFF5E5CE6.toInt()
    private val GLASS = 0x40FFFFFF
    private val GLASS_LINE = 0x33FFFFFF

    fun show(a: Activity, onDismiss: (() -> Unit)? = null, onWallpaper: () -> Unit) {
        val d = a.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val screenW = a.resources.displayMetrics.widthPixels
        val pad = dp(18f); val gap = dp(12f)
        val cell = (screenW - pad * 2 - gap * 3) / 4
        val big = cell * 2 + gap

        val wifi = a.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val audio = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val bt = try { (a.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter } catch (e: Exception) { null }
        val nm = a.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val dlg = Dialog(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val refreshers = mutableListOf<() -> Unit>()
        fun refreshAll() { for (r in refreshers) r() }

        fun glass(radius: Float, color: Int = GLASS) = GradientDrawable().apply {
            setColor(color); cornerRadius = radius; setStroke(dp(1f), GLASS_LINE)
        }
        fun oval(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

        /** A round button: [isOn] decides the color, tap runs [onTap]. */
        fun circle(size: Int, icon: Int, onColor: Int, isOn: () -> Boolean, onTap: () -> Unit, offColor: Int = 0x55FFFFFF): FrameLayout {
            val f = FrameLayout(a)
            val iv = ImageView(a); iv.setImageResource(icon)
            val isz = (size * 0.44f).toInt()
            f.addView(iv, FrameLayout.LayoutParams(isz, isz, Gravity.CENTER))
            val paint = { val on = isOn(); f.background = oval(if (on) onColor else offColor); iv.setColorFilter(Color.WHITE) }
            refreshers.add(paint); paint()
            f.setOnClickListener { onTap(); f.postDelayed({ refreshAll() }, 350) }
            f.layoutParams = LinearLayout.LayoutParams(size, size)
            return f
        }

        /** Tall slider like Apple's (white part = level). */
        @SuppressLint("ClickableViewAccessibility")
        fun slider(w: Int, h: Int, icon: Int, iconColor: Int, max: Int, value: Int, onChange: (Int) -> Unit): FrameLayout {
            val f = FrameLayout(a)
            f.background = glass(dp(26f).toFloat(), 0x55FFFFFF)
            f.clipToOutline = true
            val fill = View(a); fill.setBackgroundColor(0xF2FFFFFF.toInt())
            val fh = (h * value.coerceIn(0, max) / max.toFloat()).toInt()
            f.addView(fill, FrameLayout.LayoutParams(w, fh, Gravity.BOTTOM))
            val iv = ImageView(a); iv.setImageResource(icon); iv.setColorFilter(iconColor)
            f.addView(iv, FrameLayout.LayoutParams(dp(30f), dp(30f), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.bottomMargin = dp(16f) })
            f.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) {
                    val frac = (1f - e.y / h).coerceIn(0f, 1f)
                    val lp = fill.layoutParams; lp.height = (h * frac).toInt(); fill.layoutParams = lp
                    onChange((frac * max).toInt())
                }
                true
            }
            f.layoutParams = LinearLayout.LayoutParams(w, h)
            return f
        }

        // Scrolls when there are many notifications; tap any empty space to close.
        val root = ScrollView(a); root.isFillViewport = true; root.isVerticalScrollBarEnabled = false
        val holder = LinearLayout(a); holder.orientation = LinearLayout.VERTICAL
        holder.setOnClickListener { dlg.dismiss() }
        root.addView(holder, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val col = LinearLayout(a); col.orientation = LinearLayout.VERTICAL
        col.setPadding(pad, dp(46f), pad, pad); col.isClickable = true
        holder.addView(col, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        holder.addView(View(a), LinearLayout.LayoutParams(1, 0, 1f))

        // ---- top line: Wi-Fi + battery, like Apple's ----
        val top = LinearLayout(a); top.orientation = LinearLayout.HORIZONTAL; top.gravity = Gravity.CENTER_VERTICAL or Gravity.END
        val wIcon = ImageView(a); wIcon.setImageResource(R.drawable.ic_q_wifi); wIcon.setColorFilter(Color.WHITE)
        top.addView(wIcon, LinearLayout.LayoutParams(dp(20f), dp(20f)))
        val batt = TextView(a); batt.setTextColor(Color.WHITE); batt.textSize = 15f; batt.setTypeface(batt.typeface, Typeface.BOLD)
        batt.setPadding(dp(12f), 0, dp(4f), 0)
        try {
            val i = a.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1; val sc = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val chg = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            if (lvl >= 0) batt.text = (lvl * 100 / sc).toString() + "%" + if (chg) " ⚡" else ""
        } catch (e: Exception) {}
        top.addView(batt)
        col.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(16f) })

        // ---- row 1: connectivity block + music block ----
        val row1 = LinearLayout(a); row1.orientation = LinearLayout.HORIZONTAL
        val conn = LinearLayout(a); conn.orientation = LinearLayout.VERTICAL; conn.background = glass(dp(30f).toFloat())
        val ip = dp(12f); conn.setPadding(ip, ip, ip, ip); conn.gravity = Gravity.CENTER
        val c = (big - ip * 3) / 2
        fun pairRow(x: View, y: View): LinearLayout {
            val r = LinearLayout(a); r.orientation = LinearLayout.HORIZONTAL
            r.addView(x); (y.layoutParams as LinearLayout.LayoutParams).marginStart = ip; r.addView(y); return r
        }
        val airplane = circle(c, R.drawable.ic_cc_airplane, ORANGE,
            { Settings.Global.getInt(a.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1 },
            { open(a, Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)); dlg.dismiss() })
        val cellular = circle(c, R.drawable.ic_cc_cell, GREEN,
            { try { Settings.Global.getInt(a.contentResolver, "mobile_data", 1) == 1 } catch (e: Exception) { true } },
            { open(a, Intent(Settings.ACTION_WIRELESS_SETTINGS)); dlg.dismiss() })
        val wifiBtn = circle(c, R.drawable.ic_q_wifi, BLUE, { wifi.isWifiEnabled }, {
            @Suppress("DEPRECATION")
            val ok = try { wifi.setWifiEnabled(!wifi.isWifiEnabled) } catch (e: Exception) { false }
            if (!ok) { open(a, if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)); dlg.dismiss() }
        })
        val btBtn = circle(c, R.drawable.ic_q_bt, BLUE, { try { bt?.isEnabled == true } catch (e: Exception) { false } },
            { open(a, Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); dlg.dismiss() })
        conn.addView(pairRow(airplane, cellular))
        conn.addView(pairRow(wifiBtn, btBtn).also { it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { l -> l.topMargin = ip } })
        row1.addView(conn, LinearLayout.LayoutParams(big, big))

        val music = LinearLayout(a); music.orientation = LinearLayout.VERTICAL; music.background = glass(dp(30f).toFloat())
        music.setPadding(dp(16f), dp(16f), dp(16f), dp(14f))
        val np = TextView(a); np.textSize = 15f; np.setTextColor(Color.WHITE); np.setTypeface(np.typeface, Typeface.BOLD)
        val spacer = View(a)
        music.addView(spacer, LinearLayout.LayoutParams(1, 0, 1f))
        music.addView(np)
        val ctr = LinearLayout(a); ctr.orientation = LinearLayout.HORIZONTAL; ctr.gravity = Gravity.CENTER_VERTICAL
        fun mbtn(icon: Int, size: Float, key: Int): ImageView {
            val iv = ImageView(a); iv.setImageResource(icon); iv.setColorFilter(0xCCFFFFFF.toInt())
            iv.layoutParams = LinearLayout.LayoutParams(0, dp(size), 1f)
            iv.setOnClickListener { media(audio, key); iv.postDelayed({ refreshAll() }, 500) }
            return iv
        }
        val playBtn = mbtn(R.drawable.ic_cc_play, 30f, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        ctr.addView(mbtn(R.drawable.ic_cc_prev, 22f, KeyEvent.KEYCODE_MEDIA_PREVIOUS)); ctr.addView(playBtn)
        ctr.addView(mbtn(R.drawable.ic_cc_next, 22f, KeyEvent.KEYCODE_MEDIA_NEXT))
        music.addView(ctr, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(12f) })
        val paintMusic = {
            val playing = audio.isMusicActive
            np.text = if (playing) "Playing" else "Not Playing"
            playBtn.setImageResource(if (playing) R.drawable.ic_cc_pause else R.drawable.ic_cc_play)
        }
        refreshers.add(paintMusic); paintMusic()
        row1.addView(music, LinearLayout.LayoutParams(big, big).also { it.marginStart = gap })
        col.addView(row1)

        // ---- row 2: (rotation + flashlight / Focus) + brightness + volume ----
        val row2 = LinearLayout(a); row2.orientation = LinearLayout.HORIZONTAL
        val left = LinearLayout(a); left.orientation = LinearLayout.VERTICAL
        val rot = circle(cell, R.drawable.ic_cc_rotate, 0xFFFF453A.toInt(),
            { try { Settings.System.getInt(a.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0 } catch (e: Exception) { false } },
            { toggleRotationLock(a) })
        val torch = circle(cell, R.drawable.ic_cc_torch, 0xFFFFD60A.toInt(), { torchOn }, {
            try {
                val cm = a.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                if (id != null) { cm.setTorchMode(id, !torchOn); torchOn = !torchOn }
            } catch (e: Exception) { Toast.makeText(a, "Flashlight not available", Toast.LENGTH_SHORT).show() }
        })
        val r2a = LinearLayout(a); r2a.orientation = LinearLayout.HORIZONTAL
        r2a.addView(rot); r2a.addView(torch, LinearLayout.LayoutParams(cell, cell).also { it.marginStart = gap })
        left.addView(r2a)
        // Focus pill
        val focus = LinearLayout(a); focus.orientation = LinearLayout.HORIZONTAL; focus.gravity = Gravity.CENTER_VERTICAL
        focus.setPadding(dp(14f), 0, dp(12f), 0)
        val fIcon = ImageView(a); fIcon.setImageResource(R.drawable.ic_cc_moon)
        val fText = TextView(a); fText.textSize = 16f; fText.setTypeface(fText.typeface, Typeface.BOLD); fText.setPadding(dp(10f), 0, 0, 0)
        focus.addView(fIcon, LinearLayout.LayoutParams(dp(26f), dp(26f))); focus.addView(fText)
        val paintFocus = {
            val on = dndOn(nm)
            focus.background = glass(dp(30f).toFloat(), if (on) 0xF2FFFFFF.toInt() else GLASS)
            fIcon.setColorFilter(if (on) PURPLE else Color.WHITE)
            fText.setTextColor(if (on) PURPLE else Color.WHITE)
            fText.text = if (on) "Do Not Disturb" else "Focus"
        }
        refreshers.add(paintFocus); paintFocus()
        focus.setOnClickListener {
            if (!nm.isNotificationPolicyAccessGranted) {
                Toast.makeText(a, "Allow KosherTech Hub, then try again", Toast.LENGTH_LONG).show()
                open(a, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); dlg.dismiss()
            } else {
                nm.setInterruptionFilter(if (dndOn(nm)) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                focus.postDelayed({ refreshAll() }, 300)
            }
        }
        left.addView(focus, LinearLayout.LayoutParams(big, cell).also { it.topMargin = gap })
        row2.addView(left)
        row2.addView(slider(cell, big, R.drawable.ic_cc_sun, 0xFFFFB800.toInt(), 255, brightness(a)) { v -> setBrightness(a, v) },
            LinearLayout.LayoutParams(cell, big).also { it.marginStart = gap })
        val vmax = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        row2.addView(slider(cell, big, R.drawable.ic_cc_speaker, BLUE, vmax, audio.getStreamVolume(AudioManager.STREAM_MUSIC)) { v ->
            try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) } catch (e: Exception) {}
        }, LinearLayout.LayoutParams(cell, big).also { it.marginStart = gap })
        col.addView(row2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = gap })

        // ---- row 3: bell (silent) + wallpaper ----
        val row3 = LinearLayout(a); row3.orientation = LinearLayout.HORIZONTAL
        val bellF = FrameLayout(a); val bellI = ImageView(a)
        bellF.addView(bellI, FrameLayout.LayoutParams((cell * .44f).toInt(), (cell * .44f).toInt(), Gravity.CENTER))
        val paintBell = {
            val silent = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL
            bellF.background = oval(if (silent) 0xF2FFFFFF.toInt() else 0x55FFFFFF)
            bellI.setImageResource(if (silent) R.drawable.ic_cc_bell_off else R.drawable.ic_cc_bell)
            if (silent) bellI.clearColorFilter() else bellI.setColorFilter(Color.WHITE)
            if (silent) bellI.setColorFilter(0xFF3A3A3C.toInt())
        }
        refreshers.add(paintBell); paintBell()
        bellF.setOnClickListener {
            try { audio.ringerMode = if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL }
            catch (e: Exception) { Toast.makeText(a, "Couldn't change sound mode", Toast.LENGTH_SHORT).show() }
            bellF.postDelayed({ refreshAll() }, 300)
        }
        row3.addView(bellF, LinearLayout.LayoutParams(cell, cell))
        val wp = circle(cell, R.drawable.ic_cc_image, BLUE, { false }, { dlg.dismiss(); onWallpaper() })
        row3.addView(wp, LinearLayout.LayoutParams(cell, cell).also { it.marginStart = gap })
        col.addView(row3, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = gap })

        addNotifications(a, col, dlg, dp(1f).toFloat(), pad, gap)

        dlg.setOnDismissListener { onDismiss?.invoke() }
        dlg.setContentView(root)
        dlg.window?.let { w ->
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            w.setBackgroundDrawable(ColorDrawable(0x73000000))
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.attributes = w.attributes.apply { dimAmount = 0.35f }
            if (Build.VERSION.SDK_INT >= 31) {
                try { w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND); w.attributes = w.attributes.apply { blurBehindRadius = dp(28f) } } catch (e: Exception) {}
            }
            w.setWindowAnimations(android.R.style.Animation_Toast)
        }
        dlg.show()
    }

    /** Notifications, shown here instead of Android's pull-down shade. */
    private fun addNotifications(a: Activity, col: LinearLayout, dlg: Dialog, d: Float, pad: Int, gap: Int) {
        fun dp(v: Float) = (v * d).toInt()
        fun card() = GradientDrawable().apply { cornerRadius = dp(22f).toFloat(); setColor(0x40FFFFFF); setStroke(1, GLASS_LINE) }
        val head = LinearLayout(a); head.orientation = LinearLayout.HORIZONTAL; head.gravity = Gravity.CENTER_VERTICAL
        head.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        val list = LinearLayout(a); list.orientation = LinearLayout.VERTICAL
        val clear = TextView(a); clear.text = "Clear"; clear.textSize = 15f; clear.setTextColor(0xCCFFFFFF.toInt())
        clear.setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
        clear.background = GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); setColor(0x33FFFFFF) }
        head.addView(clear)
        col.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(20f); it.bottomMargin = dp(8f) })
        col.addView(list)
        val pm = a.packageManager
        fun msg(t: String) {
            val tv = TextView(a); tv.text = t; tv.textSize = 15f; tv.setTextColor(0x99FFFFFF.toInt()); tv.gravity = Gravity.CENTER
            tv.setPadding(0, dp(22f), 0, dp(22f)); list.addView(tv)
        }
        fun paint() {
            list.removeAllViews()
            if (!NotifyService.enabled(a)) {
                clear.visibility = View.GONE
                val tv = TextView(a); tv.text = "Tap to show your notifications here"; tv.textSize = 15f; tv.setTextColor(Color.WHITE)
                tv.gravity = Gravity.CENTER; tv.setPadding(dp(16f), dp(18f), dp(16f), dp(18f)); tv.background = card()
                tv.setOnClickListener {
                    GuardService.allowSettingsFor(a, 3)
                    val i = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, NotifyService.component(a).flattenToString())
                        else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    open(a, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); dlg.dismiss()
                }
                list.addView(tv); return
            }
            val items = NotifyService.current().filter { it.packageName != "android" }
            clear.visibility = if (items.any { it.isClearable }) View.VISIBLE else View.GONE
            if (items.isEmpty()) { msg("No Notifications"); return }
            for (s in items.take(30)) {
                val n = s.notification; val ex = n.extras
                val row = LinearLayout(a); row.orientation = LinearLayout.HORIZONTAL; row.background = card()
                row.setPadding(dp(14f), dp(12f), dp(14f), dp(12f)); row.gravity = Gravity.TOP
                val icon = ImageView(a)
                try { icon.setImageDrawable(pm.getApplicationIcon(s.packageName)) } catch (e: Exception) { icon.setImageResource(R.drawable.ic_logo) }
                row.addView(icon, LinearLayout.LayoutParams(dp(36f), dp(36f)).also { it.marginEnd = dp(12f) })
                val txt = LinearLayout(a); txt.orientation = LinearLayout.VERTICAL
                val top = LinearLayout(a); top.orientation = LinearLayout.HORIZONTAL
                val app = TextView(a); app.textSize = 12f; app.setTextColor(0x99FFFFFF.toInt())
                app.text = try { pm.getApplicationLabel(pm.getApplicationInfo(s.packageName, 0)).toString().uppercase() } catch (e: Exception) { "" }
                top.addView(app, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val time = TextView(a); time.textSize = 12f; time.setTextColor(0x99FFFFFF.toInt())
                time.text = android.text.format.DateUtils.getRelativeTimeSpanString(s.postTime, System.currentTimeMillis(), 60_000L, android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE)
                top.addView(time); txt.addView(top)
                val title = ex?.getCharSequence("android.title")
                if (!title.isNullOrBlank()) { val t = TextView(a); t.text = title; t.textSize = 15f; t.setTextColor(Color.WHITE); t.setTypeface(t.typeface, Typeface.BOLD); t.maxLines = 1; t.ellipsize = android.text.TextUtils.TruncateAt.END; txt.addView(t) }
                val body = ex?.getCharSequence("android.bigText") ?: ex?.getCharSequence("android.text")
                if (!body.isNullOrBlank()) { val t = TextView(a); t.text = body; t.textSize = 14f; t.setTextColor(0xE6FFFFFF.toInt()); t.maxLines = 3; t.ellipsize = android.text.TextUtils.TruncateAt.END; txt.addView(t) }
                row.addView(txt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.setOnClickListener {
                    try { n.contentIntent?.send() } catch (e: Exception) {}
                    if ((n.flags and android.app.Notification.FLAG_AUTO_CANCEL) != 0) NotifyService.dismiss(s.key)
                    dlg.dismiss()
                }
                swipeToClear(row, s.isClearable) { NotifyService.dismiss(s.key); row.postDelayed({ paint() }, 200) }
                list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(8f) })
            }
        }
        clear.setOnClickListener { NotifyService.clearAll(); clear.postDelayed({ paint() }, 300) }
        paint()
    }

    /** Swipe a card sideways to clear it (like iPhone); a tap still opens it. */
    @SuppressLint("ClickableViewAccessibility")
    private fun swipeToClear(v: View, clearable: Boolean, onClear: () -> Unit) {
        val slop = android.view.ViewConfiguration.get(v.context).scaledTouchSlop
        var x0 = 0f; var y0 = 0f; var dragging = false
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; dragging = false; view.isPressed = true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0; val dy = e.rawY - y0
                    if (!dragging && clearable && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                        dragging = true; view.isPressed = false; view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (!dragging && Math.abs(dy) > slop) view.isPressed = false
                    if (dragging) { view.translationX = dx; view.alpha = 1f - Math.min(1f, Math.abs(dx) / view.width) * 0.8f }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dx = e.rawX - x0; val dy = e.rawY - y0
                    view.isPressed = false
                    if (dragging) {
                        if (Math.abs(dx) > view.width * 0.3f) {
                            view.animate().translationX(if (dx > 0) view.width.toFloat() else -view.width.toFloat()).alpha(0f)
                                .setDuration(160).withEndAction { onClear() }.start()
                        } else view.animate().translationX(0f).alpha(1f).setDuration(160).start()
                    } else if (e.actionMasked == MotionEvent.ACTION_UP && Math.abs(dx) < slop && Math.abs(dy) < slop) view.performClick()
                }
            }
            true
        }
    }

    private fun dndOn(nm: NotificationManager) = try { nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL } catch (e: Exception) { false }

    private fun media(audio: AudioManager, key: Int) {
        val t = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, key, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, key, 0))
    }

    private fun open(a: Activity, i: Intent) {
        try { a.startActivity(i) } catch (e: Exception) { Toast.makeText(a, "Not available", Toast.LENGTH_SHORT).show() }
    }

    private fun toggleRotationLock(a: Activity) {
        if (!Settings.System.canWrite(a)) {
            Toast.makeText(a, "Allow KosherTech Hub to change settings, then try again", Toast.LENGTH_LONG).show()
            open(a, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + a.packageName))); return
        }
        try {
            val auto = Settings.System.getInt(a.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1
            Settings.System.putInt(a.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (auto) 0 else 1)
            Toast.makeText(a, if (auto) "Rotation locked" else "Auto-rotate on", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {}
    }

    private fun brightness(a: Activity): Int = try { Settings.System.getInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS) } catch (e: Exception) { 128 }

    private fun setBrightness(a: Activity, v: Int) {
        val value = v.coerceIn(5, 255); var done = false
        if (DeviceOwner.isOwner(a) && Build.VERSION.SDK_INT >= 28) try {
            val dpm = a.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            dpm.setSystemSetting(DeviceOwner.admin(a), Settings.System.SCREEN_BRIGHTNESS_MODE, "0")
            dpm.setSystemSetting(DeviceOwner.admin(a), Settings.System.SCREEN_BRIGHTNESS, value.toString()); done = true
        } catch (e: Exception) {}
        if (!done && Settings.System.canWrite(a)) try {
            Settings.System.putInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
            Settings.System.putInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value); done = true
        } catch (e: Exception) {}
        if (!done) { val lp = a.window.attributes; lp.screenBrightness = value / 255f; a.window.attributes = lp }
    }
}
