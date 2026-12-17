package com.koshertech.hub

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager

/**
 * KosherTech Guard: an approved-list filter.
 * Every time a new screen opens, it checks the app (and, for the phone's Settings, the screen).
 * Anything that isn't approved is covered right away by the black KosherTech page.
 * Approved = the apps on the Hub's home screen (including apps pushed from the dashboard)
 *            + the phone parts a phone needs to work (calls, keyboard, system pop-ups).
 */
class GuardService : AccessibilityService() {

    companion object {
        const val SETTINGS_APP = "com.koshertech.settings"
        const val ANDROID_SETTINGS = "com.android.settings"

        /** Phone parts that always stay usable. */
        val ESSENTIAL = setOf(
            "android", "com.android.systemui",
            "com.android.server.telecom", "com.android.phone", "com.android.incallui",
            "com.google.android.dialer", "com.android.dialer",
            "com.google.android.contacts", "com.android.contacts",
            "com.google.android.permissioncontroller", "com.android.permissioncontroller",
            "com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.android.bluetooth", "com.android.emergency",
            "com.google.android.cellbroadcastreceiver", "com.android.cellbroadcastreceiver",
            "com.google.android.deskclock", "com.android.deskclock",       // alarms ringing
            "com.android.stk", "com.android.simappdialog"
        )

        /** Phone-Settings screens that are never allowed, even when opened from KosherTech Settings. */
        val BLOCKED_SETTINGS_PHRASES = listOf(
            "reset options", "erase all data", "factory reset", "developer options", "usb debugging",
            "accessibility", "passwords & accounts", "passwords, passkeys", "add account", "accounts for",
            "install unknown apps", "special app access", "device admin", "build number",
            "usage access", "multiple users", "restricted settings", "all apps", "app info",
            "default apps", "system update", "home app", "default home", "uninstall", "force stop",
            "clear storage", "clear data", "reset app preferences", "reset wi-fi, mobile", "date & time", "set time"
        )

        fun isEnabled(ctx: Context): Boolean {
            val want = ComponentName(ctx, GuardService::class.java)
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            return list.split(':').any { ComponentName.unflattenFromString(it) == want }
        }

        fun prefs(ctx: Context) = ctx.getSharedPreferences("ktguard", Context.MODE_PRIVATE)
        fun isRequired(ctx: Context) = prefs(ctx).getBoolean("required", false)
        fun setRequired(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("required", v).apply()
        /** A parent (after the PIN) can open phone Settings for a few minutes, e.g. for a one-time setup step. */
        fun allowSettingsFor(ctx: Context, minutes: Int) =
            prefs(ctx).edit().putLong("settings_pass_until", System.currentTimeMillis() + minutes * 60_000L).apply()
        fun settingsPass(ctx: Context) = System.currentTimeMillis() < prefs(ctx).getLong("settings_pass_until", 0)
    }

    private var lastFront = ""
    private var prevEvent = ""             // previous window event from any app, including the pull-down shade             // last app that was really in front (not pop-ups/keyboard)
    private var settingsOk = false         // phone Settings were opened from KosherTech Settings / the Hub
    private var lastBlock = 0L
    private var lastTick = 0L
    private var keyboards: Set<String> = emptySet()

    override fun onServiceConnected() {
        super.onServiceConnected()
        setRequired(this, true)            // once Guard has been on, the Hub insists it stays on
        refreshKeyboards()
    }

    private fun refreshKeyboards() {
        keyboards = try {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).enabledInputMethodList.map { it.packageName }.toSet()
        } catch (e: Exception) { emptySet() }
    }

    private fun approvedApps(): Set<String> {
        val s = HashSet<String>()
        s.add(packageName); s.add(SETTINGS_APP)
        for (e in ParentalRules.apps(this)) if (!e.pkg.startsWith("http")) s.add(e.pkg)
        return s
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        val cls = e.className?.toString() ?: ""
        if (cls.contains("Toast")) return
        val now0 = System.currentTimeMillis()
        if (now0 - lastTick > 60_000) { lastTick = now0; DeviceOwner.tick(this) }
        if (DeviceOwner.inMaintenance(this)) return   // parent maintenance: Guard pauses too
        val prev = prevEvent
        prevEvent = pkg

        // Uninstall pop-ups are never allowed (from anywhere).
        if ((pkg.endsWith("packageinstaller") || pkg == "android") && cls.contains("Uninstall", true)) { block(pkg, "Uninstalling apps"); return }

        // Pop-ups that sit on top of an app don't change what's "in front".
        if (pkg == "com.android.systemui" || pkg in keyboards || pkg == "android") return
        if (pkg.startsWith("com.miradore")) { lastFront = pkg; return }

        if (pkg == ANDROID_SETTINGS && settingsPass(this)) { lastFront = pkg; return }
        if (pkg == ANDROID_SETTINGS) {
            // Only when opened straight from KosherTech Settings / the Hub — not from the pull-down shade gear.
            if (prev == SETTINGS_APP || prev == packageName) settingsOk = true
            else if (prev != ANDROID_SETTINGS && prev !in keyboards) settingsOk = false
            val ok = settingsOk && !screenHasBlockedPhrase()
            lastFront = pkg
            if (!ok) block(pkg, "Phone settings")
            return
        }
        settingsOk = false
        lastFront = pkg

        if (pkg in ESSENTIAL) return
        if (pkg in approvedApps()) {
            // Approved apps are still subject to Parental Controls hours / bedtime.
            if (pkg != packageName && pkg != SETTINGS_APP && !ParentalRules.state(this, pkg).allowed) block(pkg, null, locked = true)
            return
        }
        refreshKeyboards()
        if (pkg in keyboards) return
        block(pkg, null)
    }

    private fun screenHasBlockedPhrase(): Boolean {
        val root = rootInActiveWindow ?: return false
        val sb = StringBuilder()
        var count = 0
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || count > 400) return
            count++
            n.text?.let { sb.append(it).append('\n') }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        val text = sb.toString().lowercase()
        return BLOCKED_SETTINGS_PHRASES.any { text.contains(it) }
    }

    private fun block(pkg: String, label: String?, locked: Boolean = false) {
        val now = System.currentTimeMillis()
        if (now - lastBlock < 400) return
        lastBlock = now
        val name = label ?: try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (ex: Exception) { pkg }
        startActivity(Intent(this, GuardBlockActivity::class.java)
            .putExtra("pkg", pkg).putExtra("name", name).putExtra("locked", locked)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION))
    }

    override fun onInterrupt() {}
}
