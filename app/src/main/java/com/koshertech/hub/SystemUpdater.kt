package com.koshertech.hub

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.UpdateEngine
import android.os.UpdateEngineCallback
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Full KosherTech OS updates.
 * The cloud publishes a signed Android update (payload) + ota.json. The Hub hands it to Android's own
 * update service, which installs it into the phone's other system slot in the background while the
 * phone keeps working. On the next restart the phone switches to the new system; if it doesn't start,
 * the phone goes back to the old one by itself.
 * Android only accepts updates signed with the KosherTech key that's built into the OS.
 */
object SystemUpdater {
    private const val TAG = "KTSystemUpdate"
    const val OTA_JSON = "https://github.com/mechelr/koshertech-hub/releases/download/os/ota.json"
    private const val CH = "kt_system_update"

    @Volatile var state = "idle"        // idle, checking, downloading, ready, error, uptodate
    @Volatile var percent = 0
    @Volatile var available: Int = 0
    @Volatile var lastError = ""
    private var engine: UpdateEngine? = null

    private fun prefs(c: Context) = c.getSharedPreferences("ktsysupdate", Context.MODE_PRIVATE)
    fun installedBuild(): Int = try {
        (Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, "ro.koshertech.os_build") as String).toIntOrNull() ?: 0
    } catch (e: Exception) { 0 }
    fun supported(c: Context) = OsMode.isSystemBuilt(c) && installedBuild() > 0

    /** Checks the server; if a newer KosherTech OS exists and conditions are OK, installs it in the background. */
    fun checkAndInstall(c: Context, manual: Boolean = false) {
        if (!supported(c) || state == "downloading" || state == "ready") return
        state = "checking"; lastError = ""
        try {
            val j = try { JSONObject(get(OTA_JSON)) } catch (e: Exception) {
                lastError = "no connection to the update server (" + e.javaClass.simpleName + ")"; state = "error"; return
            }
            val build = j.optInt("build", 0)
            available = build
            if (build <= installedBuild()) { state = "uptodate"; return }
            if (prefs(c).getInt("applied_build", 0) == build) { state = "ready"; notifyReady(c); return }
            if (!manual && !goodConditions(c)) { state = "idle"; return }
            val url = j.getString("url")
            val size = j.getLong("size")
            val props = j.getJSONArray("properties")
            val headers = Array(props.length()) { props.getString(it) }
            apply(c, build, url, size, headers)
        } catch (e: Throwable) {
            Log.w(TAG, "check failed", e); state = "error"
            if (lastError.isEmpty()) lastError = e.javaClass.simpleName + ": " + (e.message ?: "")
        }
    }


    /** Wi-Fi (not mobile data) and enough battery. */
    private fun goodConditions(c: Context): Boolean {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val unmetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = (b?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0) * 100 / (b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100)
        val plugged = (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        return unmetered && (plugged || lvl >= 40)
    }

    private fun apply(c: Context, build: Int, url: String, size: Long, headers: Array<String>) {
        val app = c.applicationContext
        val e = engine ?: try { UpdateEngine().also { engine = it } } catch (x: Throwable) {
            lastError = "update service: " + x.javaClass.simpleName + " " + (x.message ?: "") + " [" + diag() + "]"; state = "error"; return
        }
        bindIfNeeded(app, e)
        if (state == "downloading") return          // already downloading (picked up after the Hub restarted)
        pendingBuild = build
        state = "downloading"; percent = 0; phase = "Downloading"
        notifyProgress(app)
        try { e.resetStatus() } catch (x: Throwable) {}
        try { e.applyPayload(url, 0, size, headers) } catch (x: Throwable) {
            if ((x.message ?: "").contains("progress", true)) { state = "downloading"; return }   // one is already running
            lastError = "start: " + x.javaClass.simpleName + " " + (x.message ?: ""); state = "error"; cancelProgress(app)
        }
    }

    @Volatile var phase = ""
    @Volatile private var pendingBuild = 0
    private var bound = false
    private var lastShown = -1

    /** Listens to Android's update service; it reports the current status right away, so progress resumes after a Hub restart. */
    private fun bindIfNeeded(app: Context, e: UpdateEngine) {
        if (bound) return
        bound = try {
            e.bind(object : UpdateEngineCallback() {
                override fun onStatusUpdate(status: Int, p: Float) {
                    percent = (p * 100).toInt().coerceIn(0, 100)
                    when (status) {
                        UpdateEngine.UpdateStatusConstants.DOWNLOADING -> { state = "downloading"; phase = "Downloading" }
                        UpdateEngine.UpdateStatusConstants.VERIFYING -> { state = "downloading"; phase = "Checking the update" }
                        UpdateEngine.UpdateStatusConstants.FINALIZING -> { state = "downloading"; phase = "Finishing up" }
                        UpdateEngine.UpdateStatusConstants.UPDATED_NEED_REBOOT -> { markReady(app); return }
                        else -> return
                    }
                    if (percent != lastShown) { lastShown = percent; notifyProgress(app) }
                }
                override fun onPayloadApplicationComplete(errorCode: Int) {
                    if (errorCode == 0 || errorCode == 52 /* already applied, needs restart */) markReady(app)
                    else {
                        state = "error"; lastError = "update failed (code $errorCode)"; Log.w(TAG, "update failed: $errorCode")
                        cancelProgress(app); notifyFailed(app)
                    }
                }
            })
            true
        } catch (x: Throwable) { Log.w(TAG, "bind failed", x); false }
    }

    private fun markReady(app: Context) {
        state = "ready"; percent = 100
        val b = if (pendingBuild > 0) pendingBuild else prefs(app).getInt("applied_build", 0)
        if (b > 0) prefs(app).edit().putInt("applied_build", b).apply()
        cancelProgress(app); notifyReady(app)
    }

    /** At Hub start: if Android is already installing a KosherTech update, show its progress again. */
    fun resume(c: Context) {
        if (!supported(c)) return
        val app = c.applicationContext
        try { bindIfNeeded(app, engine ?: UpdateEngine().also { engine = it }) } catch (x: Throwable) {}
    }

    private const val CH_PROGRESS = "kt_os_progress"
    private const val ID_PROGRESS = 9302

    private fun notifyProgress(c: Context) {
        try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
                NotificationChannel(CH_PROGRESS, "System update progress", NotificationManager.IMPORTANCE_LOW))
            val n = (if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, CH_PROGRESS) else android.app.Notification.Builder(c))
                .setSmallIcon(R.drawable.ic_logo)
                .setContentTitle("KosherTech OS update · $percent%")
                .setContentText(if (phase == "Downloading") "Downloading in the background. You can keep using your phone." else "$phase…")
                .setProgress(100, percent, false)
                .setOngoing(true).setOnlyAlertOnce(true).build()
            nm.notify(ID_PROGRESS, n)
        } catch (e: Exception) {}
    }

    private fun cancelProgress(c: Context) {
        try { (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID_PROGRESS) } catch (e: Exception) {}
    }

    private fun notifyFailed(c: Context) {
        try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "System updates", NotificationManager.IMPORTANCE_DEFAULT))
            val n = (if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, CH) else android.app.Notification.Builder(c))
                .setSmallIcon(R.drawable.ic_logo).setContentTitle("KosherTech update didn't finish")
                .setContentText("It will try again later. ($lastError)").build()
            nm.notify(9303, n)
        } catch (e: Exception) {}
    }

    private fun notifyReady(c: Context) {
        try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "System updates", NotificationManager.IMPORTANCE_DEFAULT))
            val pi = PendingIntent.getBroadcast(c, 9301, Intent(c, RestartReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = (if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, CH) else android.app.Notification.Builder(c))
                .setSmallIcon(R.drawable.ic_logo).setContentTitle("KosherTech update ready")
                .setContentText("Restart your phone to finish the update.")
                .addAction(android.app.Notification.Action.Builder(null, "Restart now", pi).build())
                .setOngoing(false).build()
            nm.notify(9301, n)
        } catch (e: Exception) {}
    }

    /** Restarts into fastbootd (KosherTech's update mode for installing system software from a computer). */
    fun restartToUpdateMode(c: Context) {
        try { (c.getSystemService(Context.POWER_SERVICE) as PowerManager).reboot("fastboot") } catch (e: Exception) { Log.w(TAG, "reboot fastboot failed", e) }
    }

    /** Short facts for support: security domain of the Hub and whether the OS has KosherTech's update rule. */
    private fun diag(): String {
        val dom = try { java.io.File("/proc/self/attr/current").readText().trim().trimEnd('\u0000') } catch (e: Exception) { "?" }
        val rule = try { if (java.io.File("/system_ext/etc/selinux/system_ext_sepolicy.cil").readText().contains("KosherTech")) "rule:yes" else "rule:no" } catch (e: Exception) { "rule:?" }
        return dom.substringAfter(":r:").substringBefore(":") + " " + rule + " os:" + installedBuild()
    }

    fun restart(c: Context) {
        try { (c.getSystemService(Context.POWER_SERVICE) as PowerManager).reboot(null) } catch (e: Exception) { Log.w(TAG, "reboot failed", e) }
    }

    private fun get(url: String): String {
        val conn = URL(url + "?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection
        conn.useCaches = false; conn.connectTimeout = 15000; conn.readTimeout = 15000; conn.instanceFollowRedirects = true
        return conn.inputStream.bufferedReader().use { it.readText() }
    }
}

/** "Restart now" on the update notification. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { SystemUpdater.restart(c) }
}
