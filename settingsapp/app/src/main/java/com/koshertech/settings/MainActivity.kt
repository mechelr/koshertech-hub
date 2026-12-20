package com.koshertech.settings

import android.app.Dialog
import android.app.UiModeManager
import android.content.res.Configuration
import android.os.BatteryManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // On KosherTech OS every page is our own (Android's Settings is never opened).
        val own = isSystemApp()
        findViewById<View>(R.id.tileWifi).setOnClickListener { if (own) Pages.wifi(this) else openWifi() }
        findViewById<View>(R.id.tileBluetooth).setOnClickListener { if (own) Pages.bluetooth(this) else open(Settings.ACTION_BLUETOOTH_SETTINGS) }
        findViewById<View>(R.id.tileMobile).setOnClickListener { if (own) Pages.mobile(this) else openMobile() }
        findViewById<View>(R.id.tileApn).setOnClickListener { if (own) Pages.apn(this) else openApn() }
        findViewById<View>(R.id.tileDisplay).setOnClickListener { if (own) Pages.display(this) else showDisplayDialog() }
        findViewById<View>(R.id.tileSound).setOnClickListener { if (own) Pages.sounds(this) else openVolume() }
        findViewById<View>(R.id.tileSecurity).setOnClickListener { openScreenLock() }
        findViewById<View>(R.id.tileFlash).setOnClickListener { toggleFlash() }
        findViewById<View>(R.id.tileRotate).setOnClickListener { toggleRotate() }
        findViewById<View>(R.id.tileLed).setOnClickListener { openLed() }
        findViewById<View>(R.id.tileBattery).setOnClickListener { if (own) Pages.battery(this) else openBattery() }
        findViewById<View>(R.id.tileKeyboard).setOnClickListener { if (own) Pages.keyboard(this) else openKeyboardLanguages() }
        if (own) addGeneralRows()
        findViewById<View>(R.id.tileParental).setOnClickListener { openHub("parental") }
        setupSearch()
        findViewById<View>(R.id.tileWallpaper).setOnClickListener { openHub("wallpaper") }
        findViewById<View>(R.id.ktBubble).setOnClickListener { openHub("panel") }

        initFlash()
        paintRotate()

        findViewById<TextView>(R.id.deviceModel).text = Build.MANUFACTURER + " " + Build.MODEL
    }

    private fun isSystemApp() = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0

    /** General: Date & Time and About (KosherTech OS). */
    private fun addGeneralRows() {
        val list = findViewById<LinearLayout>(R.id.settingsList)
        val g = Ui.group(this, list, 28)
        Ui.row(this, g, R.drawable.ic_s_globe, 0xFF007AFF.toInt(), "Date & Time") { Pages.dateTime(this) }.tag = "row:date time clock"
        Ui.row(this, g, R.drawable.ic_s_shield, 0xFF8E8E93.toInt(), "About", last = true) { Pages.about(this) }.tag = "row:about version storage"
        g.tag = "group"
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == Pages.REQ_RINGTONE) { Pages.onResult?.invoke(resultCode, data); Pages.onResult = null }
    }

    /** Search: shows only the rows whose name matches (like iPhone Settings). */
    private fun setupSearch() {
        val list = findViewById<LinearLayout>(R.id.settingsList)
        findViewById<android.widget.EditText>(R.id.searchBox).addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString()?.trim()?.lowercase() ?: ""
                for (i in 0 until list.childCount) {
                    val v = list.getChildAt(i); val tag = v.tag as? String ?: continue
                    when {
                        tag.startsWith("row:") -> v.visibility = if (q.isEmpty() || tag.lowercase().contains(q)) View.VISIBLE else View.GONE
                        tag == "note" -> v.visibility = if (q.isEmpty()) View.VISIBLE else View.GONE
                        tag == "group" && v is ViewGroup -> {
                            var any = false
                            for (j in 0 until v.childCount) {
                                val r = v.getChildAt(j); val t = r.tag as? String
                                if (t != null && t.startsWith("row:")) {
                                    val show = q.isEmpty() || t.lowercase().contains(q); r.visibility = if (show) View.VISIBLE else View.GONE; if (show) any = true
                                } else r.visibility = if (q.isEmpty()) View.VISIBLE else View.GONE   // separators
                            }
                            v.visibility = if (any) View.VISIBLE else View.GONE
                        }
                    }
                }
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
    }

    private fun paintWifi() {
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
            findViewById<TextView>(R.id.wifiState).text = if (wm.isWifiEnabled) "On" else "Off"
        } catch (e: Exception) {}
    }

    /** Parental controls and the KosherTech account panel live in the KosherTech Hub. */
    private fun openHub(what: String) {
        try {
            startActivity(Intent().setClassName("com.koshertech.hub", "com.koshertech.hub.MainActivity")
                .putExtra("kt_open", what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        } catch (e: Exception) {
            Toast.makeText(this, "Please update KosherTech Hub", Toast.LENGTH_LONG).show()
        }
    }

    // ---- Flashlight (LED torch) ----
    private var torchOn = false
    private var cameraManager: CameraManager? = null
    private var torchCamId: String? = null

    private fun initFlash() {
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        try {
            torchCamId = cameraManager?.cameraIdList?.firstOrNull { id ->
                cameraManager?.getCameraCharacteristics(id)?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (e: Exception) {}
    }

    private fun toggleFlash() {
        val cm = cameraManager; val id = torchCamId
        if (cm == null || id == null) { Toast.makeText(this, "No flashlight on this device.", Toast.LENGTH_SHORT).show(); return }
        try {
            torchOn = !torchOn
            cm.setTorchMode(id, torchOn)
            val tv = findViewById<TextView>(R.id.flashState)
            tv.text = if (torchOn) "On" else "Off"
            tv.setTextColor(if (torchOn) 0xFF8E8E93.toInt() else 0xFF8E8E93.toInt())
        } catch (e: Exception) { Toast.makeText(this, "Couldn't toggle the flashlight.", Toast.LENGTH_SHORT).show() }
    }

    // ---- Auto-rotate ----
    private fun isAutoRotate(): Boolean =
        try { Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION) == 1 } catch (e: Exception) { false }

    private fun paintRotate() {
        val tv = findViewById<TextView>(R.id.rotateState)
        val on = isAutoRotate()
        tv.text = if (on) "On" else "Off"
        tv.setTextColor(if (on) 0xFF8E8E93.toInt() else 0xFF8E8E93.toInt())
    }

    private fun toggleRotate() {
        if (!canWrite()) {
            Toast.makeText(this, "Allow 'Modify system settings' for KosherTech Settings, then try again.", Toast.LENGTH_LONG).show()
            try {
                val i = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS); i.data = Uri.parse("package:" + packageName); startActivity(i)
            } catch (e: Exception) {}
            return
        }
        try {
            Settings.System.putInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (isAutoRotate()) 0 else 1)
            paintRotate()
        } catch (e: Exception) { Toast.makeText(this, "Couldn't change auto-rotate.", Toast.LENGTH_SHORT).show() }
    }

    private fun open(action: String) {
        try { startActivity(Intent(action)) }
        catch (e: Exception) { Toast.makeText(this, "Not available on this device.", Toast.LENGTH_SHORT).show() }
    }

    private fun openWifi() {
        // Open the full Wi-Fi settings page (same approach as Bluetooth, which works in kiosk).
        // The floating Wi-Fi "panel" silently fails to show on locked/kiosk devices, so we skip it.
        try { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)); return } catch (e: Exception) {}
        try { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)); return } catch (e: Exception) {}
        Toast.makeText(this, "Wi-Fi settings not available on this device.", Toast.LENGTH_SHORT).show()
    }

    // Show every reachable light/LED settings screen and let the user pick the LED one.
    private fun openLed() {
        try {
            val pm = packageManager
            val list = pm.queryIntentActivities(Intent().setPackage("com.android.settings"), 0)
            val labels = ArrayList<String>()
            val comps = ArrayList<Pair<String, String>>()
            for (ri in list) {
                val label = ri.loadLabel(pm).toString()
                val l = label.lowercase()
                if (l.contains("led") || l.contains("light") || l.contains("breathing") || l.contains("glow") || l.contains("led")) {
                    if (!labels.contains(label)) { labels.add(label); comps.add(Pair(ri.activityInfo.packageName, ri.activityInfo.name)) }
                }
            }
            if (labels.isEmpty()) {
                Toast.makeText(this, "No LED/Light screen is reachable here. Set it once during setup (it stays off).", Toast.LENGTH_LONG).show()
                return
            }
            AlertDialog.Builder(this)
                .setTitle("Pick the LED / light screen")
                .setItems(labels.toTypedArray()) { _, which ->
                    try {
                        val c = comps[which]
                        startActivity(Intent().setClassName(c.first, c.second).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Exception) {
                        Toast.makeText(this, "Android blocked that screen.", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel", null).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't look up the LED setting.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openMobile() {
        // Try the cellular/mobile-network pages in order (device makers vary).
        val tries = listOf(
            "android.settings.NETWORK_OPERATOR_SETTINGS",
            Settings.ACTION_DATA_ROAMING_SETTINGS,
            "android.settings.MOBILE_DATA_SETTINGS",
            Settings.ACTION_WIRELESS_SETTINGS
        )
        for (a in tries) { try { startActivity(Intent(a)); return } catch (e: Exception) {} }
        Toast.makeText(this, "Mobile network settings not available on this device.", Toast.LENGTH_SHORT).show()
    }

    private fun openApn() {
        try { startActivity(Intent(Settings.ACTION_APN_SETTINGS)); return } catch (e: Exception) {}
        Toast.makeText(this, "APN settings not available on this device.", Toast.LENGTH_SHORT).show()
    }

    private fun openVolume() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try { startActivity(Intent(Settings.Panel.ACTION_VOLUME)); return } catch (e: Exception) {}
        }
        open(Settings.ACTION_SOUND_SETTINGS)
    }

    private fun openScreenLock() {
        try { startActivity(Intent("android.app.action.SET_NEW_PASSWORD")); return } catch (e: Exception) {}
        open(Settings.ACTION_SECURITY_SETTINGS)
    }

    // ---- Native Display control (brightness + screen timeout) — no system page ----
    private fun customDialog(view: View): Dialog {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(view)
        d.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val w = (resources.displayMetrics.widthPixels * 0.90).toInt()
        d.window?.setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        return d
    }

    private fun canWrite(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.System.canWrite(this) else true
    }

    private fun showDisplayDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_display, null)
        val dialog = customDialog(view)

        val grantBanner = view.findViewById<View>(R.id.grantBanner)
        grantBanner.visibility = if (canWrite()) View.GONE else View.VISIBLE
        view.findViewById<View>(R.id.grantBtn).setOnClickListener {
            try {
                val i = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)
                i.data = Uri.parse("package:" + packageName)
                startActivity(i)
            } catch (e: Exception) {
                open(Settings.ACTION_MANAGE_WRITE_SETTINGS)
            }
        }

        // Brightness
        val slider = view.findViewById<SeekBar>(R.id.brightnessSlider)
        val pct = view.findViewById<TextView>(R.id.brightnessPct)
        val cur = try { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) } catch (e: Exception) { 128 }
        slider.progress = cur
        pct.text = (cur * 100 / 255).toString() + "%"
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                pct.text = (p * 100 / 255).toString() + "%"
                if (!fromUser) return
                if (canWrite()) {
                    try {
                        Settings.System.putInt(contentResolver,
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                        Settings.System.putInt(contentResolver,
                            Settings.System.SCREEN_BRIGHTNESS, if (p < 10) 10 else p)
                    } catch (e: Exception) {}
                } else {
                    grantBanner.visibility = View.VISIBLE
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        // Screen timeout chips
        val row = view.findViewById<LinearLayout>(R.id.timeoutRow)
        val labels = arrayOf("15s", "30s", "1m", "5m", "10m")
        val values = intArrayOf(15000, 30000, 60000, 300000, 600000)
        val curTimeout = try { Settings.System.getInt(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT) } catch (e: Exception) { 30000 }
        val chips = ArrayList<TextView>()
        fun paint(selectedIndex: Int) {
            for (i in chips.indices) {
                val chip = chips[i]
                if (i == selectedIndex) {
                    chip.setBackgroundResource(R.drawable.bg_request)
                    chip.setTextColor(0xFF04121C.toInt())
                } else {
                    chip.setBackgroundResource(R.drawable.bg_ghost)
                    chip.setTextColor(0xFF8599C0.toInt())
                }
            }
        }
        for (i in labels.indices) {
            val chip = TextView(this)
            chip.text = labels[i]
            chip.textSize = 12f
            chip.gravity = Gravity.CENTER
            chip.setPadding(0, dp(9), 0, dp(9))
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (i > 0) lp.marginStart = dp(7)
            chip.layoutParams = lp
            chip.isClickable = true
            val idx = i
            chip.setOnClickListener {
                if (canWrite()) {
                    try {
                        Settings.System.putInt(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, values[idx])
                        paint(idx)
                    } catch (e: Exception) {}
                } else {
                    grantBanner.visibility = View.VISIBLE
                }
            }
            chips.add(chip)
            row.addView(chip)
        }
        var sel = 1
        for (i in values.indices) { if (values[i] == curTimeout) sel = i }
        paint(sel)

        buildThemeRow(view)

        view.findViewById<View>(R.id.closeX).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    // ===== BATTERY =====
    override fun onResume() {
        paintWifi()
        super.onResume()
        try {
            val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val charging = bm.isCharging
            findViewById<TextView>(R.id.batteryState).text = if (pct in 0..100) (if (charging) "⚡$pct%" else "$pct%") else ""
        } catch (e: Exception) {}
    }

    // In kiosk (lock task) mode Android silently ignores apps that aren't on the kiosk's allowed list.
    private fun kioskAllows(pkg: String): Boolean = try {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        if (am.lockTaskModeState == android.app.ActivityManager.LOCK_TASK_MODE_NONE) true
        else (getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager).isLockTaskPermitted(pkg)
    } catch (e: Exception) { true }

    // ===== KEYBOARD LANGUAGES =====
    // Opens ONLY the language list of the keyboard (not the full keyboard / input settings).
    private fun openKeyboardLanguages() {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val list = imm.enabledInputMethodList
            val kb = list.firstOrNull { it.packageName == "com.google.android.inputmethod.latin" } ?: list.firstOrNull()
            if (kb != null) {
                // 1) The keyboard's own Languages page (Gboard: Languages -> Add keyboard)
                val sa = kb.settingsActivity
                if (!sa.isNullOrBlank() && kioskAllows(kb.packageName)) {
                    try {
                        startActivity(Intent(Intent.ACTION_MAIN).setClassName(kb.packageName, sa)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        Toast.makeText(this, "Tap Languages → Add keyboard", Toast.LENGTH_LONG).show()
                        return
                    } catch (e: Exception) {}
                }
                // 2) Android's language list for that keyboard
                try {
                    startActivity(Intent(Settings.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS)
                        .putExtra(Settings.EXTRA_INPUT_METHOD_ID, kb.id)
                        .putExtra(Intent.EXTRA_TITLE, "Keyboard languages"))
                    return
                } catch (e: Exception) {}
            }
        } catch (e: Exception) {}
        // 3) Last resort: on-screen keyboard settings
        try { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)); return } catch (e: Exception) {}
        Toast.makeText(this, "Keyboard languages aren't available on this phone", Toast.LENGTH_SHORT).show()
    }

    private fun openBattery() {
        val actions = arrayOf(Settings.ACTION_BATTERY_SAVER_SETTINGS, Intent.ACTION_POWER_USAGE_SUMMARY,
            "android.settings.BATTERY_SAVER_SETTINGS")
        for (a in actions) {
            try { startActivity(Intent(a)); return } catch (e: Exception) {}
        }
        Toast.makeText(this, "Battery settings aren't available on this phone", Toast.LENGTH_SHORT).show()
    }

    // ===== DARK / LIGHT THEME =====
    private fun isDarkNow(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun setDark(dark: Boolean) {
        val um = getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        val want = if (dark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
        try { um.nightMode = want } catch (e: Exception) {}
        if (um.nightMode == want) {
            Toast.makeText(this, if (dark) "Dark mode on" else "Light mode on", Toast.LENGTH_SHORT).show()
            return
        }
        // Android didn't let us switch it directly: open the phone's own Dark theme switch.
        Toast.makeText(this, "Turn Dark theme " + (if (dark) "ON" else "OFF") + " here", Toast.LENGTH_LONG).show()
        try { startActivity(Intent("android.settings.DARK_THEME_SETTINGS")); return } catch (e: Exception) {}
        try { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) } catch (e: Exception) {}
    }

    private fun buildThemeRow(view: View) {
        val row = view.findViewById<LinearLayout>(R.id.themeRow)
        val chips = ArrayList<TextView>()
        fun paint(darkSel: Boolean) {
            for (i in chips.indices) {
                val on = (i == 0) == darkSel
                chips[i].setBackgroundResource(if (on) R.drawable.bg_request else R.drawable.bg_ghost)
                chips[i].setTextColor(if (on) 0xFF04121C.toInt() else 0xFF8599C0.toInt())
            }
        }
        for ((i, label) in arrayOf("🌙  Dark", "☀  Light").withIndex()) {
            val chip = TextView(this)
            chip.text = label; chip.textSize = 13f; chip.gravity = Gravity.CENTER
            chip.setPadding(0, dp(10), 0, dp(10))
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (i > 0) lp.marginStart = dp(8)
            chip.layoutParams = lp; chip.isClickable = true
            chip.setOnClickListener { setDark(i == 0); paint(i == 0) }
            chips.add(chip); row.addView(chip)
        }
        paint(isDarkNow())
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
