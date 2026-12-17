package com.koshertech.hub

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.UserManager

/**
 * Phone protection when the Hub is the device owner. No kiosk mode — the phone works normally;
 * these only block the ways around the filter. A parent (PIN) can lift them for 15 minutes
 * ("maintenance") or remove protection completely.
 */
object DeviceOwner {
    val RESTRICTIONS = listOf(
        UserManager.DISALLOW_SAFE_BOOT,               // safe mode (would switch off the Hub and Guard)
        UserManager.DISALLOW_FACTORY_RESET,           // reset from Settings
        UserManager.DISALLOW_UNINSTALL_APPS,          // uninstalling any app
        UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES, // other apps installing APKs (the Hub still can)
        UserManager.DISALLOW_DEBUGGING_FEATURES,      // USB debugging / Developer options
        UserManager.DISALLOW_ADD_USER,                // extra users / guest
        UserManager.DISALLOW_REMOVE_USER
    )

    fun admin(ctx: Context) = ComponentName(ctx, AdminReceiver::class.java)
    private fun dpm(ctx: Context) = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    fun isOwner(ctx: Context) = try { dpm(ctx).isDeviceOwnerApp(ctx.packageName) } catch (e: Exception) { false }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ktowner", Context.MODE_PRIVATE)
    fun maintenanceUntil(ctx: Context) = prefs(ctx).getLong("maint_until", 0)
    fun inMaintenance(ctx: Context) = System.currentTimeMillis() < maintenanceUntil(ctx)

    /** Turn protection on (safe to call often). */
    fun apply(ctx: Context) {
        if (!isOwner(ctx)) return
        val d = dpm(ctx); val a = admin(ctx)
        try {
            for (r in RESTRICTIONS) d.addUserRestriction(a, r)
            d.setUninstallBlocked(a, ctx.packageName, true)
            d.setUninstallBlocked(a, GuardService.SETTINGS_APP, true)
            // The Hub is always the home screen.
            val f = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) }
            d.addPersistentPreferredActivity(a, f, ComponentName(ctx, MainActivity::class.java))
            prefs(ctx).edit().putBoolean("applied", true).apply()
        } catch (e: Exception) {}
    }

    /** Dashboard pause: lift the restrictions (and pause Guard) for [ms]. They come back on their own. */
    fun pauseFor(ctx: Context, ms: Long) {
        prefs(ctx).edit().putLong("maint_until", System.currentTimeMillis() + ms).putBoolean("applied", false).apply()
        if (!isOwner(ctx)) return
        val d = dpm(ctx); val a = admin(ctx)
        try { for (r in RESTRICTIONS) d.clearUserRestriction(a, r) } catch (e: Exception) {}
    }

    /** Dashboard "turn back on": end a pause right away. */
    fun endPause(ctx: Context) {
        prefs(ctx).edit().putLong("maint_until", 0).putBoolean("applied", false).apply()
        tick(ctx)
    }

    /** Called often (Hub resume, Guard events): re-applies protection once maintenance is over. */
    fun tick(ctx: Context) {
        if (!isOwner(ctx) || inMaintenance(ctx)) return
        if (!prefs(ctx).getBoolean("applied", false)) apply(ctx)
    }

    /** Parent removes protection completely (Hub stops being device owner). */
    fun release(ctx: Context) {
        if (!isOwner(ctx)) return
        val d = dpm(ctx); val a = admin(ctx)
        try {
            for (r in RESTRICTIONS) d.clearUserRestriction(a, r)
            d.setUninstallBlocked(a, ctx.packageName, false)
            d.setUninstallBlocked(a, GuardService.SETTINGS_APP, false)
            d.clearPackagePersistentPreferredActivities(a, ctx.packageName)
            d.clearDeviceOwnerApp(ctx.packageName)
        } catch (e: Exception) {}
        prefs(ctx).edit().clear().apply()
    }
}
