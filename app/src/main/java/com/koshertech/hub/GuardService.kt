package com.koshertech.hub

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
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

        /** Screens that must never stay hidden behind the black page. */
        val CALLS = setOf("com.android.server.telecom", "com.android.phone", "com.android.incallui",
            "com.google.android.dialer", "com.android.dialer", "com.android.emergency",
            "com.google.android.cellbroadcastreceiver", "com.android.cellbroadcastreceiver",
            "com.google.android.deskclock", "com.android.deskclock")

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

        if (pkg in ESSENTIAL) {
            if (pkg in CALLS) hideOverlay()                // an incoming call or alarm always gets through
            return
        }
        if (pkg in approvedApps()) {
            // The black page never goes away by itself — only its buttons (or a phone call) remove it.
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

    // ===== Instant black cover =====
    // Drawn straight on top of the screen by Guard itself (no app to open), so it appears in a few
    // milliseconds instead of the ~0.5s it takes to open a page. The blocked app is sent home underneath.
    private var overlay: View? = null
    private var overlayAt = 0L
    private var overlayPkg = ""
    private val wm by lazy { getSystemService(Context.WINDOW_SERVICE) as WindowManager }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun block(pkg: String, label: String?, locked: Boolean = false) {
        val name = label ?: try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (ex: Exception) { pkg }
        lastBlock = System.currentTimeMillis()
        if (overlay != null && overlayPkg == pkg) return     // already covered
        try {
            showOverlay(pkg, name, locked)                    // stays until "Go home" / "Request access"
        } catch (e: Exception) {
            // Fallback: the black page as a normal screen.
            startActivity(Intent(this, GuardBlockActivity::class.java)
                .putExtra("pkg", pkg).putExtra("name", name).putExtra("locked", locked)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }

    private fun hideOverlay() {
        val v = overlay ?: return
        overlay = null; overlayPkg = ""
        try { wm.removeView(v) } catch (e: Exception) {}
    }

    private fun pill(text: String, fill: Int, fg: Int, stroke: Int, click: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 17f; gravity = Gravity.CENTER; setTextColor(fg); setTypeface(typeface, Typeface.BOLD)
        background = GradientDrawable().apply { setColor(fill); cornerRadius = dp(28).toFloat(); if (stroke != 0) setStroke(dp(2), stroke) }
        setPadding(dp(16), dp(16), dp(16), dp(16)); isClickable = true; setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(12) }
    }

    private fun showOverlay(pkg: String, name: String, locked: Boolean) {
        hideOverlay()
        val goHome = {
            hideOverlay(); performGlobalAction(GLOBAL_ACTION_HOME)
        }
        val root = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) { if (event.action == KeyEvent.ACTION_UP) goHome(); return true }
                return super.dispatchKeyEvent(event)
            }
        }
        root.setBackgroundColor(Color.BLACK); root.isFocusableInTouchMode = true
        val col = LinearLayout(this); col.orientation = LinearLayout.VERTICAL; col.gravity = Gravity.CENTER
        col.setPadding(dp(28), dp(28), dp(28), dp(28))
        val logo = ImageView(this); logo.setImageResource(R.drawable.ic_logo)
        logo.layoutParams = LinearLayout.LayoutParams(dp(72), dp(72)).also { it.gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(logo)
        val title = TextView(this); title.textSize = 24f; title.setTextColor(Color.WHITE); title.gravity = Gravity.CENTER
        title.setTypeface(title.typeface, Typeface.BOLD); title.setPadding(0, dp(22), 0, dp(8))
        title.text = if (locked) "$name is locked right now" else "This isn't available"
        col.addView(title)
        val sub = TextView(this); sub.textSize = 15f; sub.setTextColor(0xFF94A3B8.toInt()); sub.gravity = Gravity.CENTER
        sub.text = if (locked) "Parental Controls has locked this app for now."
                   else "$name is not approved on your KosherTech phone.\nYou can ask KosherTech to approve it."
        sub.setPadding(0, 0, 0, dp(22)); col.addView(sub)
        col.addView(pill("Go home", Color.WHITE, Color.BLACK, 0) { goHome() })
        if (!locked) col.addView(pill("Request access", Color.BLACK, Color.WHITE, Color.WHITE) {
            hideOverlay()
            startActivity(Intent(this, MainActivity::class.java)
                .putExtra("guard_request_name", name).putExtra("guard_request_pkg", pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        })
        val foot = TextView(this); foot.text = "KosherTech Guard"; foot.textSize = 12f
        foot.setTextColor(0xFF475569.toInt()); foot.gravity = Gravity.CENTER; foot.setPadding(0, dp(30), 0, 0)
        col.addView(foot)
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE)
        lp.gravity = Gravity.TOP or Gravity.START
        wm.addView(root, lp)
        root.requestFocus()
        overlay = root; overlayAt = System.currentTimeMillis(); overlayPkg = pkg
    }

    override fun onDestroy() { hideOverlay(); super.onDestroy() }

    override fun onInterrupt() {}
}
