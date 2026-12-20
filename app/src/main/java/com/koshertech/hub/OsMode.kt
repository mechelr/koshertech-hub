package com.koshertech.hub

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * KosherTech OS: the Hub is part of the system. The OS itself has no browser, no other apps,
 * no USB debugging and no Developer options. The Hub only switches OUR things on:
 *  - marks the phone as set up (Android's setup screens aren't in the OS),
 *  - turns KosherTech Guard and our notifications on,
 *  - replaces Android's pull-down with ours.
 * On a regular phone this does nothing.
 */
object OsMode {
    fun isSystemBuilt(ctx: Context) = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ktos", Context.MODE_PRIVATE)
    /** Protection removed from the dashboard. */
    fun removed(ctx: Context) = prefs(ctx).getBoolean("removed", false)
    fun setRemoved(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("removed", v).apply(); enforce(ctx) }

    fun enforce(ctx: Context) {
        if (!isSystemBuilt(ctx)) return
        val cr = ctx.contentResolver
        // 1) The phone is ready to use right away (no Android setup screens in KosherTech OS).
        try {
            if (Settings.Global.getInt(cr, Settings.Global.DEVICE_PROVISIONED, 0) == 0) Settings.Global.putInt(cr, Settings.Global.DEVICE_PROVISIONED, 1)
            if (Settings.Secure.getInt(cr, "user_setup_complete", 0) == 0) Settings.Secure.putInt(cr, "user_setup_complete", 1)
        } catch (e: Exception) {}
        // 1b) Our apps may use Android's system functions (update service, pull-down switch).
        try { if (Settings.Global.getInt(cr, "hidden_api_policy", -1) != 1) Settings.Global.putInt(cr, "hidden_api_policy", 1) } catch (e: Exception) {}
        // 2) Our notifications panel is always connected.
        addTo(ctx, "enabled_notification_listeners", NotifyService.component(ctx))
        // Focus / Do Not Disturb works without asking.
        try {
            val k = "enabled_notification_policy_access_packages"
            val cur = (Settings.Secure.getString(cr, k) ?: "").split(':').filter { it.isNotBlank() }
            if (ctx.packageName !in cur) Settings.Secure.putString(cr, k, (cur + ctx.packageName).joinToString(":"))
        } catch (e: Exception) {}
        // 3) Guard on (unless protection was removed or paused from the dashboard).
        if (!removed(ctx) && !DeviceOwner.inMaintenance(ctx)) {
            if (addTo(ctx, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, ComponentName(ctx, GuardService::class.java))) {
                try { Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1) } catch (e: Exception) {}
            }
            GuardService.setRequired(ctx, true)
        }
        // 4) Android's own pull-down is switched off: ours opens instead.
        systemShade(ctx, enabled = false)
        // 5) The Hub is the only home screen.
        disableOtherHomes(ctx)
    }

    /** Adds our component to a ":"-separated secure setting. Returns true if it was missing. */
    private fun addTo(ctx: Context, key: String, c: ComponentName): Boolean = try {
        val cur = (Settings.Secure.getString(ctx.contentResolver, key) ?: "").split(':').filter { it.isNotBlank() }
        if (cur.none { ComponentName.unflattenFromString(it) == c }) {
            Settings.Secure.putString(ctx.contentResolver, key, (cur + c.flattenToString()).joinToString(":")); true
        } else false
    } catch (e: Exception) { false }

    private var sbm: Any? = null
    /** Android's pull-down shade (needs the system "status bar" permission KosherTech OS gives the Hub). */
    fun systemShade(ctx: Context, enabled: Boolean) {
        try {
            val m = sbm ?: ctx.applicationContext.getSystemService("statusbar").also { sbm = it } ?: return
            val DISABLE_EXPAND = 0x00010000
            m.javaClass.getMethod("disable", Int::class.javaPrimitiveType).invoke(m, if (enabled) 0 else DISABLE_EXPAND)
        } catch (e: Exception) {}
    }

    private var homesDone = false
    private fun disableOtherHomes(ctx: Context) {
        if (homesDone) return
        homesDone = true
        try {
            val pm = ctx.packageManager
            val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_ALL)
            for (ri in homes) {
                val p = ri.activityInfo.packageName
                if (p == ctx.packageName || p == "com.android.settings" || p == "android" || p.contains("provision", true)) continue
                try { pm.setApplicationEnabledSetting(p, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0) } catch (e: Exception) {}
            }
        } catch (e: Exception) {}
    }
}
