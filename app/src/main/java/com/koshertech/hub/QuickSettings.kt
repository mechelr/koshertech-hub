package com.koshertech.hub

import android.app.Activity
import android.app.Dialog
import android.app.admin.DevicePolicyManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/** The pull-down Quick settings sheet inside the Hub. */
object QuickSettings {
    private var torchOn = false

    fun show(a: Activity, onWallpaper: () -> Unit, onAccount: (() -> Unit)? = null) {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val dlg = Dialog(a); dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(a); root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(18), dp(18), dp(18), dp(18))
        root.background = GradientDrawable().apply { setColor(0xF7FFFFFF.toInt()); cornerRadius = dp(30).toFloat() }

        val head = LinearLayout(a); head.orientation = LinearLayout.VERTICAL
        val t = TextView(a); t.text = "Quick settings"; t.textSize = 21f; t.setTextColor(0xFF0F172A.toInt()); t.setTypeface(t.typeface, Typeface.BOLD)
        val sub = TextView(a); sub.text = ZmanimInfo.englishDate() + "  ·  " + ZmanimInfo.hebrewDate(); sub.textSize = 13f; sub.setTextColor(0xFF64748B.toInt())
        head.addView(t); head.addView(sub); root.addView(head)

        val wifi = a.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val audio = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val bt = try { (a.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter } catch (e: Exception) { null }

        lateinit var refresh: () -> Unit
        val tiles = mutableListOf<Pair<TextView, () -> Unit>>()

        fun tile(icon: Int, title: String, state: () -> Pair<Boolean, String>, onTap: () -> Unit): LinearLayout {
            val box = LinearLayout(a); box.orientation = LinearLayout.HORIZONTAL; box.gravity = Gravity.CENTER_VERTICAL
            box.setPadding(dp(14), dp(14), dp(10), dp(14))
            val iv = ImageView(a); iv.setImageResource(icon); iv.layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
            val col = LinearLayout(a); col.orientation = LinearLayout.VERTICAL; col.setPadding(dp(10), 0, 0, 0)
            val tt = TextView(a); tt.text = title; tt.textSize = 14f; tt.setTypeface(tt.typeface, Typeface.BOLD); tt.maxLines = 1
            val st = TextView(a); st.textSize = 11.5f; st.maxLines = 1
            col.addView(tt); col.addView(st); box.addView(iv); box.addView(col)
            val paint = {
                val (on, label) = state()
                box.background = GradientDrawable().apply { setColor(if (on) 0xFF4F46E5.toInt() else 0xFFF1F5F9.toInt()); cornerRadius = dp(20).toFloat() }
                tt.setTextColor(if (on) Color.WHITE else 0xFF0F172A.toInt())
                st.setTextColor(if (on) 0xFFC7D2FE.toInt() else 0xFF64748B.toInt()); st.text = label
                iv.setColorFilter(if (on) Color.WHITE else 0xFF334155.toInt())
            }
            tiles.add(st to paint); paint()
            box.setOnClickListener { onTap(); box.postDelayed({ refresh() }, 400) }
            return box
        }
        fun row(x: View, y: View): LinearLayout {
            val r = LinearLayout(a); r.orientation = LinearLayout.HORIZONTAL
            val lp1 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); lp1.marginEnd = dp(5)
            val lp2 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); lp2.marginStart = dp(5)
            r.addView(x, lp1); r.addView(y, lp2)
            val rl = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); rl.topMargin = dp(10)
            r.layoutParams = rl; return r
        }

        val tWifi = tile(R.drawable.ic_q_wifi, "Wi-Fi", { wifi.isWifiEnabled to (if (wifi.isWifiEnabled) "On" else "Off") }) {
            @Suppress("DEPRECATION")
            val ok = try { wifi.setWifiEnabled(!wifi.isWifiEnabled) } catch (e: Exception) { false }
            if (!ok) openPanel(a, if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        val tTorch = tile(R.drawable.ic_q_torch, "Flashlight", { torchOn to (if (torchOn) "On" else "Off") }) {
            try {
                val cm = a.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                if (id != null) { cm.setTorchMode(id, !torchOn); torchOn = !torchOn }
            } catch (e: Exception) { Toast.makeText(a, "Flashlight not available", Toast.LENGTH_SHORT).show() }
        }
        val tSilent = tile(R.drawable.ic_q_moon, "Silent mode", {
            val on = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL; on to (if (on) "Vibrate only" else "Ring on")
        }) {
            try {
                audio.ringerMode = if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
            } catch (e: Exception) { Toast.makeText(a, "Couldn't change sound mode", Toast.LENGTH_SHORT).show() }
        }
        val tBt = tile(R.drawable.ic_q_bt, "Bluetooth", {
            val on = try { bt?.isEnabled == true } catch (e: Exception) { false }; on to (if (on) "On" else "Off")
        }) { openPanel(a, Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        root.addView(row(tWifi, tTorch)); root.addView(row(tSilent, tBt))
        refresh = { for ((_, p) in tiles) p() }

        // Brightness
        root.addView(slider(a, "Brightness", 255, currentBrightness(a)) { v -> setBrightness(a, v) })
        // Volume (media)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        root.addView(slider(a, "Volume", max, audio.getStreamVolume(AudioManager.STREAM_MUSIC)) { v ->
            try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) } catch (e: Exception) {}
        })

        // Wallpaper + protection status
        val wp = TextView(a); wp.text = "🎨  Change wallpaper"; wp.textSize = 14f; wp.setTypeface(wp.typeface, Typeface.BOLD)
        wp.setTextColor(0xFF4F46E5.toInt()); wp.setPadding(dp(16), dp(15), dp(16), dp(15))
        wp.background = GradientDrawable().apply { setColor(0xFFEEF2FF.toInt()); cornerRadius = dp(18).toFloat() }
        val wlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); wlp.topMargin = dp(12)
        wp.layoutParams = wlp; wp.setOnClickListener { dlg.dismiss(); onWallpaper() }
        root.addView(wp)
        if (onAccount != null) {
            val acc = TextView(a); acc.text = "👤  KosherTech account & support"; acc.textSize = 14f; acc.setTypeface(acc.typeface, Typeface.BOLD)
            acc.setTextColor(0xFF1B1C1F.toInt()); acc.setPadding(dp(16), dp(15), dp(16), dp(15))
            acc.background = GradientDrawable().apply { setColor(0xFFF1F3F4.toInt()); cornerRadius = dp(18).toFloat() }
            val alp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); alp.topMargin = dp(10)
            acc.layoutParams = alp; acc.setOnClickListener { dlg.dismiss(); onAccount() }
            root.addView(acc)
        }

        val guardOn = GuardService.isEnabled(a)
        val prot = TextView(a)
        prot.text = if (guardOn) "🛡  Protected by KosherTech\nGuard is on · all filters active" else "🛡  KosherTech Guard is off"
        prot.textSize = 13.5f; prot.setTypeface(prot.typeface, Typeface.BOLD)
        prot.setTextColor(if (guardOn) 0xFF047857.toInt() else 0xFFB91C1C.toInt()); prot.setPadding(dp(16), dp(14), dp(16), dp(14))
        prot.background = GradientDrawable().apply { setColor(if (guardOn) 0xFFECFDF5.toInt() else 0xFFFEF2F2.toInt()); cornerRadius = dp(18).toFloat() }
        val plp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); plp.topMargin = dp(10)
        prot.layoutParams = plp; root.addView(prot)

        dlg.setContentView(root)
        dlg.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setGravity(Gravity.TOP)
            w.setLayout(a.resources.displayMetrics.widthPixels - dp(16), ViewGroup.LayoutParams.WRAP_CONTENT)
            w.attributes = w.attributes.apply { y = dp(30) }
            w.setWindowAnimations(android.R.style.Animation_Dialog)
        }
        dlg.show()
    }

    private fun openPanel(a: Activity, i: Intent) {
        try { a.startActivity(i) } catch (e: Exception) { Toast.makeText(a, "Not available", Toast.LENGTH_SHORT).show() }
    }

    private fun slider(a: Activity, label: String, max: Int, value: Int, onChange: (Int) -> Unit): View {
        val d = a.resources.displayMetrics.density
        val box = LinearLayout(a); box.orientation = LinearLayout.VERTICAL
        box.setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
        box.background = GradientDrawable().apply { setColor(0xFFF1F5F9.toInt()); cornerRadius = 18 * d }
        val t = TextView(a); t.text = label; t.textSize = 13f; t.setTypeface(t.typeface, Typeface.BOLD); t.setTextColor(0xFF334155.toInt())
        val sb = SeekBar(a); sb.max = max; sb.progress = value.coerceIn(0, max)
        sb.progressTintList = android.content.res.ColorStateList.valueOf(0xFF4F46E5.toInt())
        sb.thumbTintList = android.content.res.ColorStateList.valueOf(0xFF4F46E5.toInt())
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        box.addView(t); box.addView(sb)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); lp.topMargin = (10 * d).toInt()
        box.layoutParams = lp
        return box
    }

    private fun currentBrightness(a: Activity): Int = try {
        Settings.System.getInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    } catch (e: Exception) { 128 }

    private fun setBrightness(a: Activity, v: Int) {
        val value = v.coerceIn(5, 255)
        var done = false
        if (DeviceOwner.isOwner(a) && Build.VERSION.SDK_INT >= 28) {
            try {
                val dpm = a.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                dpm.setSystemSetting(DeviceOwner.admin(a), Settings.System.SCREEN_BRIGHTNESS_MODE, "0")
                dpm.setSystemSetting(DeviceOwner.admin(a), Settings.System.SCREEN_BRIGHTNESS, value.toString())
                done = true
            } catch (e: Exception) {}
        }
        if (!done && Settings.System.canWrite(a)) {
            try {
                Settings.System.putInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                Settings.System.putInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value); done = true
            } catch (e: Exception) {}
        }
        if (!done) { // only this screen
            val lp = a.window.attributes; lp.screenBrightness = value / 255f; a.window.attributes = lp
        }
    }
}
