package com.koshertech.settings

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.app.UiModeManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.telephony.TelephonyManager
import android.text.InputType
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.Toast

/**
 * KosherTech's own settings pages. They change the phone's settings directly,
 * so Android's Settings app is never opened (except Android's own PIN screen).
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
object Pages {
    private const val BLUE = 0xFF007AFF.toInt()
    private const val GREEN = 0xFF34C759.toInt()
    private const val ORANGE = 0xFFFF9500.toInt()
    private const val INDIGO = 0xFF5856D6.toInt()
    private const val GRAY = 0xFF8E8E93.toInt()
    private const val RED = 0xFFFF3B30.toInt()

    var onResult: ((Int, Intent?) -> Unit)? = null
    const val REQ_RINGTONE = 4401

    private fun toast(a: Activity, t: String) = Toast.makeText(a, t, Toast.LENGTH_SHORT).show()
    private fun has(a: Activity, p: String) = a.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun ask(a: Activity, vararg p: String) {
        // KosherTech OS gives these from the first start: never show a permission pop-up there.
        if ((a.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) return
        val need = p.filter { !has(a, it) }
        if (need.isNotEmpty() && Build.VERSION.SDK_INT >= 23) a.requestPermissions(need.toTypedArray(), 77)
    }
    private fun canSecure(a: Activity) = has(a, "android.permission.WRITE_SECURE_SETTINGS")

    // ================= Wi-Fi =================
    fun wifi(a: Activity) {
        val wm = a.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        ask(a, Manifest.permission.ACCESS_FINE_LOCATION)
        turnOnLocation(a)
        var receiver: BroadcastReceiver? = null
        val dlg = Ui.page(a, "Wi-Fi") { col, d ->
            val top = Ui.group(a, col, 16)
            Ui.switchRow(a, top, R.drawable.ic_s_wifi, BLUE, "Wi-Fi", wm.isWifiEnabled, last = true) { on ->
                val ok = try { wm.setWifiEnabled(on) } catch (e: Exception) { false }
                if (!ok) toast(a, "Couldn't change Wi-Fi")
            }
            val connected = LinearLayout(a); connected.orientation = LinearLayout.VERTICAL; col.addView(connected)
            Ui.header(a, col, "Networks")
            val list = Ui.group(a, col, 0)
            fun ssidNow(): String? = try {
                val s = wm.connectionInfo?.ssid?.trim('"'); if (s.isNullOrBlank() || s == "<unknown ssid>") null else s
            } catch (e: Exception) { null }
            fun paint() {
                connected.removeAllViews(); list.removeAllViews()
                val cur = ssidNow()
                if (cur != null) {
                    val g = Ui.group(a, connected, 24)
                    Ui.row(a, g, null, 0, "✓  $cur", value = "Connected", chevron = true, last = true) { forgetSheet(a, wm, cur) }
                }
                if (!wm.isWifiEnabled) { Ui.note(a, list, "Wi-Fi is off"); return }
                val seen = HashSet<String>()
                val results = try { wm.scanResults.sortedByDescending { it.level } } catch (e: Exception) { emptyList() }
                var n = 0
                for (r in results) {
                    val name = r.SSID ?: continue
                    if (name.isBlank() || name == cur || !seen.add(name)) continue
                    val secure = r.capabilities.contains("WPA") || r.capabilities.contains("WEP") || r.capabilities.contains("SAE") || r.capabilities.contains("EAP")
                    val bars = when (WifiManager.calculateSignalLevel(r.level, 4)) { 3 -> "▂▄▆█"; 2 -> "▂▄▆"; 1 -> "▂▄"; else -> "▂" }
                    Ui.row(a, list, null, 0, name, value = (if (secure) "🔒 " else "") + bars, chevron = false) {
                        if (!secure) connect(a, wm, name, null, r.capabilities)
                        else passwordSheet(a, name) { pw -> connect(a, wm, name, pw, r.capabilities) }
                    }
                    n++
                }
                if (n == 0) Ui.note(a, list, "Looking for networks…")
            }
            paint()
            receiver = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { paint() } }
            val f = IntentFilter().apply {
                addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION); addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            }
            if (Build.VERSION.SDK_INT >= 33) a.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED) else a.registerReceiver(receiver, f)
            try { wm.startScan() } catch (e: Exception) {}
            Ui.footer(a, col, "Tap a network to join it.")
        }
        dlg.setOnDismissListener { try { a.unregisterReceiver(receiver) } catch (e: Exception) {} }
    }

    private fun passwordSheet(a: Activity, ssid: String, onJoin: (String) -> Unit) {
        var field: android.widget.EditText? = null
        Ui.sheet(a, "Enter Password", "Join", { d ->
            val pw = field?.text?.toString() ?: ""
            if (pw.length < 8) toast(a, "Password must be at least 8 characters") else { d.dismiss(); onJoin(pw) }
        }) { col, _ ->
            Ui.header(a, col, ssid)
            val g = Ui.group(a, col, 0)
            field = Ui.field(a, g, "Password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, last = true)
        }.show()
    }

    private fun connect(a: Activity, wm: WifiManager, ssid: String, pw: String?, caps: String) {
        val c = WifiConfiguration()
        c.SSID = "\"" + ssid + "\""
        when {
            pw == null -> c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
            caps.contains("SAE") && !caps.contains("PSK") && Build.VERSION.SDK_INT >= 30 -> {
                c.setSecurityParams(WifiConfiguration.SECURITY_TYPE_SAE); c.preSharedKey = "\"" + pw + "\""
            }
            caps.contains("WEP") -> {
                c.wepKeys[0] = "\"" + pw + "\""; c.wepTxKeyIndex = 0
                c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                c.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED)
            }
            else -> c.preSharedKey = "\"" + pw + "\""
        }
        val id = try { wm.addNetwork(c) } catch (e: Exception) { -1 }
        if (id == -1) { toast(a, "Couldn't join $ssid"); return }
        try { wm.disconnect(); wm.enableNetwork(id, true); wm.reconnect() } catch (e: Exception) {}
        toast(a, "Joining $ssid…")
    }

    private fun forgetSheet(a: Activity, wm: WifiManager, ssid: String) {
        Ui.sheet(a, ssid, null, null) { col, d ->
            val g = Ui.group(a, col, 16)
            Ui.row(a, g, null, 0, "Forget This Network", chevron = false, last = true, titleColor = RED) {
                try {
                    for (n in wm.configuredNetworks ?: emptyList()) if (n.SSID?.trim('"') == ssid) wm.removeNetwork(n.networkId)
                    wm.disconnect()
                    toast(a, "Forgot $ssid")
                } catch (e: Exception) { toast(a, "Couldn't forget this network") }
                d.dismiss()
            }
        }.show()
    }

    private fun turnOnLocation(a: Activity) {
        if (!canSecure(a)) return
        try {
            val lm = a.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
            if (Build.VERSION.SDK_INT >= 28 && lm.isLocationEnabled) return
            val m = lm.javaClass.getMethod("setLocationEnabledForUser", Boolean::class.javaPrimitiveType, android.os.UserHandle::class.java)
            m.invoke(lm, true, android.os.Process.myUserHandle())
        } catch (e: Exception) {
            try { Settings.Secure.putInt(a.contentResolver, "location_mode", 3) } catch (x: Exception) {}
        }
    }

    // ================= Bluetooth =================
    fun bluetooth(a: Activity) {
        val bt: BluetoothAdapter? = try { (a.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter } catch (e: Exception) { null }
        if (bt == null) { toast(a, "Bluetooth isn't available"); return }
        if (Build.VERSION.SDK_INT >= 31) ask(a, "android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_SCAN")
        else ask(a, Manifest.permission.ACCESS_FINE_LOCATION)
        var receiver: BroadcastReceiver? = null
        val found = LinkedHashMap<String, BluetoothDevice>()
        val dlg = Ui.page(a, "Bluetooth") { col, _ ->
            val top = Ui.group(a, col, 16)
            Ui.switchRow(a, top, R.drawable.ic_s_bt, BLUE, "Bluetooth", bt.isEnabled, last = true) { on ->
                val ok = try { if (on) bt.enable() else bt.disable() } catch (e: Exception) { false }
                if (!ok) toast(a, "Couldn't change Bluetooth")
            }
            Ui.header(a, col, "My Devices")
            val mine = Ui.group(a, col, 0)
            Ui.header(a, col, "Other Devices")
            val other = Ui.group(a, col, 0)
            fun paint() {
                mine.removeAllViews(); other.removeAllViews()
                if (!bt.isEnabled) { Ui.note(a, mine, "Bluetooth is off"); Ui.note(a, other, "—"); return }
                val bonded = try { bt.bondedDevices?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }
                if (bonded.isEmpty()) Ui.note(a, mine, "No devices yet")
                for (dev in bonded) {
                    val name = try { dev.name } catch (e: Exception) { null } ?: dev.address
                    Ui.row(a, mine, null, 0, name, value = "Paired") { unpairSheet(a, dev, name) }
                }
                val others = found.values.filter { d -> bonded.none { it.address == d.address } }
                if (others.isEmpty()) Ui.note(a, other, "Searching…")
                for (dev in others) {
                    val name = try { dev.name } catch (e: Exception) { null } ?: continue
                    Ui.row(a, other, null, 0, name, chevron = false) {
                        try { bt.cancelDiscovery(); dev.createBond(); toast(a, "Pairing with $name…") } catch (e: Exception) { toast(a, "Couldn't pair") }
                    }
                }
            }
            paint()
            receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    if (i?.action == BluetoothDevice.ACTION_FOUND) {
                        val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                            else i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        if (dev != null) found[dev.address] = dev
                    }
                    if (i?.action == BluetoothAdapter.ACTION_STATE_CHANGED && bt.isEnabled) try { bt.startDiscovery() } catch (e: Exception) {}
                    paint()
                }
            }
            val f = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND); addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            }
            if (Build.VERSION.SDK_INT >= 33) a.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED) else a.registerReceiver(receiver, f)
            try { if (bt.isEnabled) bt.startDiscovery() } catch (e: Exception) {}
        }
        dlg.setOnDismissListener { try { bt.cancelDiscovery() } catch (e: Exception) {}; try { a.unregisterReceiver(receiver) } catch (e: Exception) {} }
    }

    private fun unpairSheet(a: Activity, dev: BluetoothDevice, name: String) {
        Ui.sheet(a, name, null, null) { col, d ->
            val g = Ui.group(a, col, 16)
            Ui.row(a, g, null, 0, "Forget This Device", chevron = false, last = true, titleColor = RED) {
                try { dev.javaClass.getMethod("removeBond").invoke(dev); toast(a, "Forgot $name") } catch (e: Exception) { toast(a, "Couldn't forget this device") }
                d.dismiss()
            }
        }.show()
    }

    // ================= Mobile network + APN =================
    fun mobile(a: Activity) {
        val tm = a.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        ask(a, Manifest.permission.READ_PHONE_STATE)
        Ui.page(a, "Mobile Network") { col, _ ->
            val g = Ui.group(a, col, 16)
            val carrier = try { tm.networkOperatorName } catch (e: Exception) { "" }
            Ui.row(a, g, R.drawable.ic_s_signal, GREEN, "Carrier", value = carrier.ifBlank { "No service" }, chevron = false)
            val dataOn = try { tm.isDataEnabled } catch (e: Exception) { true }
            Ui.switchRow(a, g, null, 0, "Mobile Data", dataOn) { on ->
                try { tm.javaClass.getMethod("setDataEnabled", Boolean::class.javaPrimitiveType).invoke(tm, on) }
                catch (e: Exception) { toast(a, "Couldn't change mobile data") }
            }
            val roam = try { Settings.Global.getInt(a.contentResolver, "data_roaming", 0) == 1 } catch (e: Exception) { false }
            Ui.switchRow(a, g, null, 0, "Data Roaming", roam, last = true) { on ->
                try { Settings.Global.putInt(a.contentResolver, "data_roaming", if (on) 1 else 0) } catch (e: Exception) { toast(a, "Couldn't change roaming") }
            }
            val g2 = Ui.group(a, col)
            Ui.row(a, g2, null, 0, "Access Point Names (APN)", last = true) { apn(a) }
        }
    }

    private val CARRIERS: Uri = Uri.parse("content://telephony/carriers")
    private val PREFER: Uri = Uri.parse("content://telephony/carriers/preferapn")

    fun apn(a: Activity) {
        val tm = a.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val numeric = try { tm.simOperator ?: "" } catch (e: Exception) { "" }
        Ui.page(a, "APN") { col, _ ->
            val g = Ui.group(a, col, 16)
            fun paint() {
                g.removeAllViews()
                var pref = -1L
                try { a.contentResolver.query(PREFER, arrayOf("_id"), null, null, null)?.use { if (it.moveToFirst()) pref = it.getLong(0) } } catch (e: Exception) {}
                var n = 0
                try {
                    a.contentResolver.query(CARRIERS, arrayOf("_id", "name", "apn", "type"), "numeric=?", arrayOf(numeric), "name")?.use { c ->
                        while (c.moveToNext()) {
                            val id = c.getLong(0); val name = c.getString(1) ?: "APN"; val ap = c.getString(2) ?: ""
                            val type = c.getString(3) ?: ""
                            if (type.isNotBlank() && !type.contains("default") && !type.contains("*")) continue
                            val r = Ui.row(a, g, null, 0, (if (id == pref) "✓  " else "") + name, sub = ap, chevron = false) {
                                try {
                                    a.contentResolver.update(PREFER, ContentValues().apply { put("apn_id", id) }, null, null)
                                    toast(a, "Using $name"); paint()
                                } catch (e: Exception) { toast(a, "Couldn't switch APN") }
                            }
                            r.setOnLongClickListener {
                                try { a.contentResolver.delete(Uri.withAppendedPath(CARRIERS, id.toString()), null, null); paint() } catch (e: Exception) {}
                                true
                            }
                            n++
                        }
                    }
                } catch (e: SecurityException) { Ui.note(a, g, "APNs can't be changed on this phone"); return }
                  catch (e: Exception) {}
                if (n == 0) Ui.note(a, g, "No APNs yet")
            }
            paint()
            Ui.button(a, col, "Add APN") { addApnSheet(a, numeric) { paint() } }
            Ui.footer(a, col, "Tap an APN to use it. Touch and hold to delete it.")
        }
    }

    private fun addApnSheet(a: Activity, numeric: String, done: () -> Unit) {
        val f = HashMap<String, android.widget.EditText>()
        Ui.sheet(a, "Add APN", "Save", { d ->
            val name = f["name"]!!.text.toString().trim(); val ap = f["apn"]!!.text.toString().trim()
            if (name.isEmpty() || ap.isEmpty()) { toast(a, "Name and APN are needed"); return@sheet }
            try {
                val v = ContentValues().apply {
                    put("name", name); put("apn", ap); put("numeric", numeric)
                    if (numeric.length >= 5) { put("mcc", numeric.substring(0, 3)); put("mnc", numeric.substring(3)) }
                    put("user", f["user"]!!.text.toString()); put("password", f["pass"]!!.text.toString())
                    put("mmsc", f["mmsc"]!!.text.toString()); put("mmsproxy", f["mmsproxy"]!!.text.toString())
                    put("mmsport", f["mmsport"]!!.text.toString())
                    put("type", f["type"]!!.text.toString().ifBlank { "default,supl,mms" })
                    put("protocol", "IPV4V6"); put("roaming_protocol", "IPV4V6"); put("carrier_enabled", 1)
                }
                val uri = a.contentResolver.insert(CARRIERS, v)
                if (uri != null) a.contentResolver.update(PREFER, ContentValues().apply { put("apn_id", uri.lastPathSegment?.toLongOrNull() ?: -1) }, null, null)
                toast(a, "APN saved"); d.dismiss(); done()
            } catch (e: Exception) { toast(a, "Couldn't save the APN") }
        }) { col, _ ->
            val g = Ui.group(a, col, 16)
            f["name"] = Ui.field(a, g, "Name (e.g. My Carrier)")
            f["apn"] = Ui.field(a, g, "APN")
            f["user"] = Ui.field(a, g, "Username (optional)")
            f["pass"] = Ui.field(a, g, "Password (optional)", last = true)
            Ui.header(a, col, "Picture messages (optional)")
            val g2 = Ui.group(a, col, 0)
            f["mmsc"] = Ui.field(a, g2, "MMSC")
            f["mmsproxy"] = Ui.field(a, g2, "MMS proxy")
            f["mmsport"] = Ui.field(a, g2, "MMS port", InputType.TYPE_CLASS_NUMBER)
            f["type"] = Ui.field(a, g2, "APN type (default,supl,mms)", last = true)
        }.show()
    }

    // ================= Sounds =================
    fun sounds(a: Activity) {
        val am = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        Ui.page(a, "Sounds") { col, _ ->
            Ui.header(a, col, "Volume")
            val g = Ui.group(a, col, 0)
            fun vol(label: String, s: Int, last: Boolean = false) =
                Ui.sliderRow(a, g, label, am.getStreamMaxVolume(s), am.getStreamVolume(s), last) { v -> try { am.setStreamVolume(s, v, 0) } catch (e: Exception) {} }
            vol("Ringtone", AudioManager.STREAM_RING); vol("Notifications", AudioManager.STREAM_NOTIFICATION)
            vol("Media", AudioManager.STREAM_MUSIC); vol("Alarms", AudioManager.STREAM_ALARM, true)
            val g2 = Ui.group(a, col)
            Ui.switchRow(a, g2, null, 0, "Silent (vibrate only)", am.ringerMode != AudioManager.RINGER_MODE_NORMAL) { on ->
                try { am.ringerMode = if (on) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL } catch (e: Exception) { toast(a, "Couldn't change") }
            }
            val vib = try { Settings.System.getInt(a.contentResolver, "vibrate_when_ringing", 0) == 1 } catch (e: Exception) { false }
            Ui.switchRow(a, g2, null, 0, "Vibrate when ringing", vib) { on -> putSystem(a, "vibrate_when_ringing", if (on) 1 else 0) }
            val touch = try { Settings.System.getInt(a.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) == 1 } catch (e: Exception) { true }
            Ui.switchRow(a, g2, null, 0, "Touch sounds", touch, last = true) { on -> putSystem(a, Settings.System.SOUND_EFFECTS_ENABLED, if (on) 1 else 0) }
            val g3 = Ui.group(a, col)
            val cur = try { RingtoneManager.getRingtone(a, RingtoneManager.getActualDefaultRingtoneUri(a, RingtoneManager.TYPE_RINGTONE))?.getTitle(a) } catch (e: Exception) { null }
            Ui.row(a, g3, R.drawable.ic_s_volume, RED, "Ringtone", value = cur ?: "", last = true) {
                onResult = { code, data ->
                    if (code == Activity.RESULT_OK) {
                        val u: Uri? = if (Build.VERSION.SDK_INT >= 33) data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
                            else data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
                        try { RingtoneManager.setActualDefaultRingtoneUri(a, RingtoneManager.TYPE_RINGTONE, u); toast(a, "Ringtone changed") } catch (e: Exception) { toast(a, "Couldn't change ringtone") }
                    }
                }
                try {
                    a.startActivityForResult(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false), REQ_RINGTONE)
                } catch (e: Exception) { toast(a, "Not available") }
            }
        }
    }

    private fun putSystem(a: Activity, key: String, v: Int) {
        try { Settings.System.putInt(a.contentResolver, key, v) } catch (e: Exception) { toast(a, "Couldn't change") }
    }

    // ================= Display =================
    fun display(a: Activity) {
        val cr = a.contentResolver
        Ui.page(a, "Display & Brightness") { col, _ ->
            Ui.header(a, col, "Brightness")
            val g = Ui.group(a, col, 0)
            val br = try { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) } catch (e: Exception) { 128 }
            Ui.sliderRow(a, g, "Brightness", 255, br) { v ->
                putSystem(a, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                putSystem(a, Settings.System.SCREEN_BRIGHTNESS, maxOf(5, v))
            }
            val auto = try { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE) == 1 } catch (e: Exception) { false }
            Ui.switchRow(a, g, null, 0, "Auto-Brightness", auto, last = true) { on -> putSystem(a, Settings.System.SCREEN_BRIGHTNESS_MODE, if (on) 1 else 0) }

            Ui.header(a, col, "Appearance")
            val g2 = Ui.group(a, col, 0)
            val um = a.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
            Ui.switchRow(a, g2, null, 0, "Dark Mode", um.nightMode == UiModeManager.MODE_NIGHT_YES, last = true) { on ->
                try { um.nightMode = if (on) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO } catch (e: Exception) { toast(a, "Couldn't change") }
            }

            // ----- Jelly Star back light (the LED strip on the back) -----
            val ledPkg = "org.lineageos.jellystar.ledbelt"
            val hasLed = try { a.packageManager.getPackageInfo(ledPkg, 0); true } catch (e: Exception) { false }
            if (hasLed) {
                fun ledLevel(): Int = try {
                    (Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
                        .invoke(null, "persist.sys.jellystar.ledbelt") as String).trim().toIntOrNull() ?: 0
                } catch (e: Exception) { 0 }
                Ui.header(a, col, "Back Light (LED)")
                val gl = Ui.group(a, col, 0)
                Ui.switchRow(a, gl, null, 0, "Back Light", ledLevel() > 0) { on ->
                    if ((ledLevel() > 0) == on) return@switchRow
                    try {
                        a.sendBroadcast(Intent("$ledPkg.action.TOGGLE").setClassName(ledPkg, "$ledPkg.LedBeltToggleReceiver"))
                        toast(a, if (on) "Back light on" else "Back light off")
                    } catch (e: Exception) { toast(a, "Couldn't change") }
                }
                Ui.row(a, gl, null, 0, "Light Effects", sub = "Brightness, notification pulse, charging and call lights", last = true) {
                    try { a.startActivity(Intent().setClassName(ledPkg, "$ledPkg.LedBeltActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    catch (e: Exception) { toast(a, "Not available") }
                }
                Ui.footer(a, col, "Turns the light strip on the back of the phone on or off. To stop it lighting up for notifications, charging or calls, turn those off in Light Effects.")
            }

            Ui.header(a, col, "Text Size")
            val g3 = Ui.group(a, col, 0)
            val scales = listOf("Small" to 0.85f, "Default" to 1.0f, "Large" to 1.15f, "Largest" to 1.3f)
            val now = try { Settings.System.getFloat(cr, Settings.System.FONT_SCALE, 1f) } catch (e: Exception) { 1f }
            scales.forEachIndexed { i, (name, s) ->
                Ui.row(a, g3, null, 0, name, value = if (Math.abs(now - s) < 0.03f) "✓" else "", chevron = false, last = i == scales.size - 1) {
                    try { Settings.System.putFloat(cr, Settings.System.FONT_SCALE, s); toast(a, "Text size: $name") } catch (e: Exception) { toast(a, "Couldn't change") }
                }
            }

            Ui.header(a, col, "Auto-Lock")
            val g4 = Ui.group(a, col, 0)
            val opts = listOf("30 seconds" to 30_000, "1 minute" to 60_000, "2 minutes" to 120_000, "5 minutes" to 300_000, "10 minutes" to 600_000)
            val t = try { Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT) } catch (e: Exception) { 60_000 }
            opts.forEachIndexed { i, (name, ms) ->
                Ui.row(a, g4, null, 0, name, value = if (t == ms) "✓" else "", chevron = false, last = i == opts.size - 1) {
                    putSystem(a, Settings.System.SCREEN_OFF_TIMEOUT, ms); toast(a, "Auto-Lock: $name")
                }
            }
        }
    }

    // ================= Keyboard =================
    fun keyboard(a: Activity) {
        val imm = a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val cr = a.contentResolver
        Ui.page(a, "Keyboard") { col, _ ->
            Ui.header(a, col, "Keyboards")
            val g = Ui.group(a, col, 0)
            val all = imm.inputMethodList
            val def = Settings.Secure.getString(cr, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
            all.forEachIndexed { i, im ->
                val name = im.loadLabel(a.packageManager).toString()
                Ui.row(a, g, R.drawable.ic_s_keyboard, GRAY, name, value = if (im.id == def) "✓" else "", chevron = false, last = i == all.size - 1) {
                    try {
                        val en = (Settings.Secure.getString(cr, Settings.Secure.ENABLED_INPUT_METHODS) ?: "").split(':').filter { it.isNotBlank() }.toMutableList()
                        if (en.none { it.startsWith(im.id) }) { en.add(im.id); Settings.Secure.putString(cr, Settings.Secure.ENABLED_INPUT_METHODS, en.joinToString(":")) }
                        Settings.Secure.putString(cr, Settings.Secure.DEFAULT_INPUT_METHOD, im.id)
                        toast(a, "Keyboard: $name")
                    } catch (e: Exception) { try { imm.showInputMethodPicker() } catch (x: Exception) {} }
                }
            }
            Ui.footer(a, col, "Tap a keyboard to use it.")

            // ----- Languages of the keyboard in use (Hebrew letters for Yiddish, English, ...) -----
            // The typing keyboard in use; if the default is a voice keyboard, take the first real typing keyboard.
            fun hasTyping(im: android.view.inputmethod.InputMethodInfo) =
                (0 until im.subtypeCount).any { im.getSubtypeAt(it).mode.let { m -> m == "keyboard" || m.isNullOrEmpty() } }
            val cur = all.firstOrNull { it.id == def && hasTyping(it) } ?: all.firstOrNull { hasTyping(it) }
            if (cur != null) {
                Ui.header(a, col, "Languages")
                val g2 = Ui.group(a, col, 0)
                fun enabledHashes(): MutableSet<Int> {
                    val entry = (Settings.Secure.getString(cr, Settings.Secure.ENABLED_INPUT_METHODS) ?: "")
                        .split(':').firstOrNull { it.startsWith(cur.id) } ?: return mutableSetOf()
                    return entry.split(';').drop(1).mapNotNull { it.toIntOrNull() }.toMutableSet()
                }
                fun saveHashes(h: Set<Int>) {
                    val parts = (Settings.Secure.getString(cr, Settings.Secure.ENABLED_INPUT_METHODS) ?: "")
                        .split(':').filter { it.isNotBlank() && !it.startsWith(cur.id) }.toMutableList()
                    parts.add(0, (listOf(cur.id) + h.map { it.toString() }).joinToString(";"))
                    Settings.Secure.putString(cr, Settings.Secure.ENABLED_INPUT_METHODS, parts.joinToString(":"))
                }
                val subs = (0 until cur.subtypeCount).map { cur.getSubtypeAt(it) }
                    .filter { it.mode == "keyboard" || it.mode.isNullOrEmpty() }
                    .distinctBy { it.hashCode() }
                    .sortedBy { st -> st.getDisplayName(a, cur.packageName, cur.serviceInfo.applicationInfo).toString() }
                val on = enabledHashes()
                if (on.isEmpty()) try { imm.getEnabledInputMethodSubtypeList(cur, true).forEach { on.add(it.hashCode()) } } catch (e: Exception) {}
                subs.forEachIndexed { i, st ->
                    var name = st.getDisplayName(a, cur.packageName, cur.serviceInfo.applicationInfo).toString()
                    val loc = st.languageTag.ifEmpty { @Suppress("DEPRECATION") st.locale }
                    if (loc.startsWith("iw") || loc.startsWith("he")) name = "$name  ·  for Yiddish too (אבג)"
                    if (loc.startsWith("yi")) name = "Yiddish (ייִדיש)"
                    Ui.switchRow(a, g2, null, 0, name, st.hashCode() in on, last = i == subs.size - 1) { checked ->
                        val h = enabledHashes().ifEmpty { on.toMutableSet() }
                        if (checked) h.add(st.hashCode()) else h.remove(st.hashCode())
                        if (h.isEmpty()) { toast(a, "Keep at least one language"); return@switchRow }
                        try { saveHashes(h); toast(a, if (checked) "Added: $name" else "Removed: $name") }
                        catch (e: Exception) { toast(a, "Couldn't change") }
                    }
                }
                Ui.footer(a, col, "Turn on the languages you type in. On the keyboard, hold the space bar or tap 🌐 to switch.")
            }
        }
    }

    // ================= Battery =================
    fun battery(a: Activity) {
        val i = a.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val sc = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plug = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val temp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val health = when (i?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) { BatteryManager.BATTERY_HEALTH_GOOD -> "Good"; BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Too hot"; else -> "Normal" }
        val pm = a.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        Ui.page(a, "Battery") { col, _ ->
            val g = Ui.group(a, col, 16)
            Ui.row(a, g, R.drawable.ic_s_battery, GREEN, "Battery Level", value = if (lvl >= 0) "${lvl * 100 / sc}%" else "—", chevron = false)
            Ui.row(a, g, null, 0, "Charging", value = if (plug) "Yes" else "No", chevron = false)
            Ui.row(a, g, null, 0, "Battery Health", value = health, chevron = false)
            Ui.row(a, g, null, 0, "Temperature", value = "%.1f°C".format(temp), chevron = false, last = true)
            val g2 = Ui.group(a, col)
            Ui.switchRow(a, g2, null, 0, "Low Power Mode", pm.isPowerSaveMode, last = true) { on ->
                val ok = try { pm.javaClass.getMethod("setPowerSaveModeEnabled", Boolean::class.javaPrimitiveType).invoke(pm, on) as Boolean } catch (e: Exception) { false }
                if (!ok) try { Settings.Global.putInt(a.contentResolver, "low_power", if (on) 1 else 0) } catch (e: Exception) { toast(a, "Couldn't change") }
            }
            Ui.footer(a, col, "Low Power Mode saves battery by slowing background activity.")
        }
    }

    // ================= Date & Time =================
    fun dateTime(a: Activity) {
        val cr = a.contentResolver
        Ui.page(a, "Date & Time") { col, _ ->
            val g = Ui.group(a, col, 16)
            val h24 = android.text.format.DateFormat.is24HourFormat(a)
            Ui.switchRow(a, g, null, 0, "24-Hour Time", h24) { on -> try { Settings.System.putString(cr, Settings.System.TIME_12_24, if (on) "24" else "12") } catch (e: Exception) { toast(a, "Couldn't change") } }
            val auto = try { Settings.Global.getInt(cr, Settings.Global.AUTO_TIME) == 1 } catch (e: Exception) { true }
            Ui.switchRow(a, g, null, 0, "Set Automatically", auto) { on -> try { Settings.Global.putInt(cr, Settings.Global.AUTO_TIME, if (on) 1 else 0) } catch (e: Exception) { toast(a, "Couldn't change") } }
            val zone = try { Settings.Global.getInt(cr, Settings.Global.AUTO_TIME_ZONE) == 1 } catch (e: Exception) { true }
            Ui.switchRow(a, g, null, 0, "Time Zone Automatically", zone, last = true) { on -> try { Settings.Global.putInt(cr, Settings.Global.AUTO_TIME_ZONE, if (on) 1 else 0) } catch (e: Exception) { toast(a, "Couldn't change") } }
            val g2 = Ui.group(a, col)
            Ui.row(a, g2, null, 0, "Time Zone", value = java.util.TimeZone.getDefault().id.substringAfter('/').replace('_', ' '), chevron = false, last = true)
        }
    }

    // ================= About =================
    fun about(a: Activity) {
        fun prop(k: String) = try { Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, k) as String } catch (e: Exception) { "" }
        fun ver(p: String) = try { a.packageManager.getPackageInfo(p, 0).versionName ?: "" } catch (e: Exception) { "—" }
        val st = StatFs(Environment.getDataDirectory().path)
        val total = st.totalBytes / 1_000_000_000.0; val free = st.availableBytes / 1_000_000_000.0
        Ui.page(a, "About") { col, _ ->
            val g = Ui.group(a, col, 16)
            Ui.row(a, g, null, 0, "Model", value = Build.MODEL, chevron = false)
            Ui.row(a, g, null, 0, "System", value = if (prop("ro.koshertech.os") == "1") "KosherTech OS" else "Android " + Build.VERSION.RELEASE, chevron = false)
            Ui.row(a, g, null, 0, "Android Version", value = Build.VERSION.RELEASE, chevron = false)
            Ui.row(a, g, null, 0, "KosherTech Hub", value = ver("com.koshertech.hub"), chevron = false)
            Ui.row(a, g, null, 0, "KosherTech Settings", value = ver(a.packageName), chevron = false, last = true)
            val g2 = Ui.group(a, col)
            Ui.row(a, g2, null, 0, "Storage", value = "%.1f GB free of %.0f GB".format(free, total), chevron = false, last = true)
        }
    }
}
