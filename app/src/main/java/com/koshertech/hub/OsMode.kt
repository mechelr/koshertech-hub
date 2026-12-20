package com.koshertech.hub

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * When KosherTech is built into the phone's system (KosherTech OS), the Hub is a privileged
 * system app and may change secure settings. Then it protects itself:
 *  - KosherTech Guard is always switched on (turned back on if someone turns it off),
 *  - USB debugging and Developer options stay off.
 * On a regular phone this does nothing (the permission isn't granted).
 */
object OsMode {
    fun isSystemBuilt(ctx: Context) =
        ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    fun enforce(ctx: Context) {
        // Only once the phone is set up (Hub is device owner) and not paused / removed from the dashboard.
        if (!isSystemBuilt(ctx) || !DeviceOwner.isOwner(ctx) || DeviceOwner.inMaintenance(ctx)) return
        val cr = ctx.contentResolver
        try {
            val me = ComponentName(ctx, GuardService::class.java).flattenToString()
            val list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            val parts = list.split(':').filter { it.isNotBlank() }
            if (parts.none { ComponentName.unflattenFromString(it) == ComponentName(ctx, GuardService::class.java) }) {
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (parts + me).joinToString(":"))
            }
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            GuardService.setRequired(ctx, true)
        } catch (e: Exception) {}
        try {
            val me = NotifyService.component(ctx)
            val cur = (Settings.Secure.getString(cr, "enabled_notification_listeners") ?: "").split(':').filter { it.isNotBlank() }
            if (cur.none { ComponentName.unflattenFromString(it) == me })
                Settings.Secure.putString(cr, "enabled_notification_listeners", (cur + me.flattenToString()).joinToString(":"))
        } catch (e: Exception) {}
        try {
            Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 0)
            Settings.Global.putInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0)
        } catch (e: Exception) {}
    }
}
