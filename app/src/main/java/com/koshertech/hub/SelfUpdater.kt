package com.koshertech.hub

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates the KosherTech apps straight from GitHub, without Miradore.
 * The Hub updates itself silently (no tap needed on Android 12+).
 * It also keeps KosherTech Settings up to date: the first update of Settings may ask once,
 * after that the Hub owns it and updates it silently too.
 */
object SelfUpdater {

    const val HUB_VERSION = "https://github.com/mechelr/koshertech-hub/releases/download/latest/version.json"
    const val SETTINGS_VERSION = "https://github.com/mechelr/koshertech-hub/releases/download/settings/settings-version.json"
    const val SETTINGS_PKG = "com.koshertech.settings"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ktupdate", Context.MODE_PRIVATE)

    fun installedCode(ctx: Context, pkg: String): Long = try {
        val pi = ctx.packageManager.getPackageInfo(pkg, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (e: Exception) { -1L }

    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || DeviceOwner.isOwner(ctx) ||
            ctx.checkSelfPermission("android.permission.INSTALL_PACKAGES") == android.content.pm.PackageManager.PERMISSION_GRANTED || ctx.packageManager.canRequestPackageInstalls()

    private fun get(url: String): String {
        val c = URL(url + (if (url.contains("?")) "&" else "?") + "t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection
        c.useCaches = false
        c.connectTimeout = 15000; c.readTimeout = 15000; c.instanceFollowRedirects = true
        return c.inputStream.bufferedReader().use { it.readText() }.also { c.disconnect() }
    }

    private fun download(ctx: Context, url: String, name: String): File {
        val c = URL(url + (if (url.contains("?")) "&" else "?") + "t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection
        c.useCaches = false
        c.connectTimeout = 15000; c.readTimeout = 60000; c.instanceFollowRedirects = true
        val f = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, name)
        c.inputStream.use { i -> FileOutputStream(f).use { o -> i.copyTo(o) } }
        c.disconnect()
        return f
    }

    /** Don't retry the same version more than once every 30 minutes (avoids loops if something fails). */
    private fun mayTry(ctx: Context, key: String, code: Long): Boolean {
        val p = prefs(ctx)
        val lastCode = p.getLong("${key}_code", -1); val lastAt = p.getLong("${key}_at", 0)
        if (lastCode == code && System.currentTimeMillis() - lastAt < 30 * 60_000) return false
        p.edit().putLong("${key}_code", code).putLong("${key}_at", System.currentTimeMillis()).apply()
        return true
    }

    /** Checks both apps and installs whatever is newer. Runs in the background. */
    fun checkAndInstall(ctx: Context, includeHub: Boolean = true) {
        val app = ctx.applicationContext
        Thread {
            if (!canInstall(app)) return@Thread
            if (includeHub) try {
                val o = JSONObject(get(HUB_VERSION))
                val code = o.optLong("versionCode", 0); val url = o.optString("url", "")
                if (code > installedCode(app, app.packageName) && url.isNotBlank() && mayTry(app, "hub", code)) {
                    val f = download(app, url, "hub-update.apk")
                    // Make sure we really got the new version (not an old cached copy) before installing.
                    val got = try { app.packageManager.getPackageArchiveInfo(f.path, 0)?.let { if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() } ?: -1L } catch (e: Exception) { -1L }
                    if (got in 0 until code) { prefs(app).edit().remove("hub_at").apply(); return@Thread }
                    install(app, f, app.packageName)
                    return@Thread            // the Hub restarts after its own update; Settings is checked next time
                }
            } catch (e: Exception) {}
            try {
                if (installedCode(app, SETTINGS_PKG) < 0) return@Thread   // Settings not on this phone
                val o = JSONObject(get(SETTINGS_VERSION))
                val code = o.optLong("versionCode", 0); val url = o.optString("url", "")
                if (code > installedCode(app, SETTINGS_PKG) && url.isNotBlank() && mayTry(app, "settings", code)) {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        android.widget.Toast.makeText(app, "Updating KosherTech Settings…", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    install(app, download(app, url, "settings-update.apk"), SETTINGS_PKG)
                }
            } catch (e: Exception) {}
        }.start()
    }

    /** Install with Android's package installer; on Android 12+ this needs no tap for apps the Hub owns. */
    fun install(ctx: Context, apk: File, pkg: String) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(pkg)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            apk.inputStream().use { i -> s.openWrite("base.apk", 0, apk.length()).use { o -> i.copyTo(o); s.fsync(o) } }
            val intent = Intent(ctx, InstallReceiver::class.java).putExtra("pkg", pkg)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(ctx, id, intent, flags).intentSender)
        }
    }
}

/** Gets the result of an install. If Android insists on a confirmation, it shows the "Update" screen. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (intent.getBooleanExtra("uninstall", false)) {      // removing an app: quiet unless Android asks to confirm
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) try { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
            }
            return
        }
        val name = if (intent.getStringExtra("pkg") == SelfUpdater.SETTINGS_PKG) "KosherTech Settings" else "KosherTech Hub"
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) try { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
            }
            PackageInstaller.STATUS_SUCCESS -> Toast.makeText(ctx, "$name was updated", Toast.LENGTH_SHORT).show()
            else -> Toast.makeText(ctx, "$name update failed: " + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""), Toast.LENGTH_LONG).show()
        }
    }
}
