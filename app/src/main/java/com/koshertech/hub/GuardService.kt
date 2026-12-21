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
import android.view.MotionEvent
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
        /** System pop-ups that are always fine (permissions, installer, SIM/emergency alerts). Apps are NOT here. */
        val ESSENTIAL = setOf(
            "android", "com.android.systemui",
            "com.google.android.permissioncontroller", "com.android.permissioncontroller",
            "com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.android.bluetooth", "com.android.emergency",
            "com.google.android.cellbroadcastreceiver", "com.android.cellbroadcastreceiver",
            "com.android.stk", "com.android.simappdialog",
            "com.android.soundpicker", "com.android.providers.media.module", "com.google.android.providers.media.module"
        )
        /** Phone-call screens: allowed only while a call is ringing or going on. */
        val CALL_APPS = setOf("com.android.server.telecom", "com.android.phone", "com.android.incallui",
            "com.google.android.dialer", "com.android.dialer")
        /** Clock apps: only the alarm / timer ringing screen is allowed. */
        val CLOCKS = setOf("com.google.android.deskclock", "com.android.deskclock")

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
        /** The Hub opened one app's page in the Play Store: allow the store for a few minutes. */
        val STORE_PKGS = setOf("com.android.vending", "com.google.android.gms", "com.google.android.gsf.login")
        fun allowStoreFor(ctx: Context, minutes: Int) =
            prefs(ctx).edit().putLong("store_pass_until", System.currentTimeMillis() + minutes * 60_000L).apply()
        fun storePass(ctx: Context) = System.currentTimeMillis() < prefs(ctx).getLong("store_pass_until", 0)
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
        try { prepareOverlay() } catch (e: Exception) {}   // ready and waiting, so blocking is instant
        try { prepareTopStrip() } catch (e: Exception) {}  // pull down from the top -> KosherTech panel
        OsMode.enforce(this)
    }

    private fun refreshKeyboards() {
        keyboards = try {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).enabledInputMethodList.map { it.packageName }.toSet()
        } catch (e: Exception) { emptySet() }
    }

    private var approvedCache: Set<String> = emptySet()
    private var approvedAt = 0L
    private fun inCall(): Boolean = try {
        val m = (getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).mode
        m == android.media.AudioManager.MODE_RINGTONE || m == android.media.AudioManager.MODE_IN_CALL || m == android.media.AudioManager.MODE_IN_COMMUNICATION
    } catch (e: Exception) { false }

    private fun approvedApps(): Set<String> {
        val now = System.currentTimeMillis()
        if (now - approvedAt < 5000 && approvedCache.isNotEmpty()) return if (storePass(this)) approvedCache + STORE_PKGS else approvedCache
        approvedAt = now
        val s = HashSet<String>()
        s.add(packageName); s.add(SETTINGS_APP)
        for (e in ParentalRules.apps(this)) if (!e.pkg.startsWith("http")) s.add(e.pkg)
        approvedCache = s
        return if (storePass(this)) s + STORE_PKGS else s
    }

    // ===== Early warning =====
    // An app's window (even its splash screen) shows up in the window list before the app has
    // finished drawing. Checking it there lets the black page come up before the app is visible.
    private var fastPkg = ""
    private var fastAt = 0L
    private fun topAppPackage(): String? {
        return try {
            for (w in windows) {
                if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val r = w.root ?: continue
                val p = r.packageName?.toString()
                return p
            }
            null
        } catch (e: Exception) { null }
    }
    private fun fastCheck() {
        if (overlay != null || leaving || DeviceOwner.inMaintenance(this)) return
        val p = topAppPackage() ?: return
        val now = System.currentTimeMillis()
        if (p == fastPkg && now - fastAt < 400) return
        fastPkg = p; fastAt = now
        if (p == ANDROID_SETTINGS) {
            if (now < btPopupUntil || isBluetoothPopup()) { btPopupUntil = now + 5_000; return }
            // Settings coming up without KosherTech Settings / the Hub opening it (e.g. from the pull-down) → block now.
            if (!settingsPass(this) && prevEvent != SETTINGS_APP && prevEvent != packageName && prevEvent != ANDROID_SETTINGS)
                block(ANDROID_SETTINGS, "Phone settings")
            return
        }
        if (p == packageName || p == SETTINGS_APP || p == "android" || p == "com.android.systemui") return
        if (p in ESSENTIAL || p in keyboards || p.startsWith("com.miradore") || p in CLOCKS) return
        if (p in CALL_APPS && inCall()) return
        if (p in approvedApps()) return
        block(p, null)
    }

    /** Tapping the gear (or anything "Settings") in the pull-down: cover the screen before Settings even opens. */
    private fun shadeClick(e: AccessibilityEvent) {
        if (overlay != null || DeviceOwner.inMaintenance(this) || settingsPass(this)) return
        val src = try { e.source } catch (x: Exception) { null }
        val words = buildString {
            append(e.contentDescription ?: ""); append(' '); append(e.text?.joinToString(" ") ?: "")
            if (src != null) { append(' '); append(src.contentDescription ?: ""); append(' '); append(src.viewIdResourceName ?: "") }
        }.lowercase()
        if (!words.contains("setting")) return
        block(ANDROID_SETTINGS, "Phone settings")
        if (android.os.Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) { fastCheck(); checkSystemShade(); return }
        if (e.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED || e.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
            if (e.packageName?.toString() == "com.android.systemui") shadeClick(e)
            return
        }
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        val cls = e.className?.toString() ?: ""
        if (cls.contains("Toast")) return
        val now0 = System.currentTimeMillis()
        if (now0 - lastTick > 60_000) { lastTick = now0; DeviceOwner.tick(this); OsMode.enforce(this); refreshKeyboards(); refreshTopStrip() }
        if (DeviceOwner.inMaintenance(this)) return   // parent maintenance: Guard pauses too
        val prev = prevEvent
        prevEvent = pkg
        if (leaving) { onLeavingEvent(pkg, cls); return }

        // Uninstall pop-ups are never allowed (from anywhere).
        if ((pkg.endsWith("packageinstaller") || pkg == "android") && cls.contains("Uninstall", true)) { block(pkg, "Uninstalling apps"); return }

        // Pop-ups that sit on top of an app don't change what's "in front".
        if (pkg == "com.android.systemui") { checkSystemShade(); return }
        if (pkg in keyboards || pkg == "android") return
        if (pkg.startsWith("com.miradore")) { lastFront = pkg; return }

        if (pkg == ANDROID_SETTINGS && settingsPass(this)) { lastFront = pkg; return }
        if (pkg == ANDROID_SETTINGS && isBluetoothPopup(cls)) { btPopupUntil = System.currentTimeMillis() + 5_000; return }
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
        // Calls and alarms always get through (and clear the black page).
        if (pkg in CALL_APPS && (inCall() || pkg == "com.android.server.telecom")) { hideOverlay(); return }
        if (pkg in CLOCKS && (cls.contains("Alarm", true) || cls.contains("Timer", true) || cls.contains("Ringing", true))) { hideOverlay(); return }
        if (pkg in approvedApps()) {
            // The black page never goes away by itself — only its buttons (or a phone call) remove it.
            // Approved apps are still subject to Parental Controls hours / bedtime.
            if (pkg != packageName && pkg != SETTINGS_APP && !ParentalRules.state(this, pkg).allowed) block(pkg, null, locked = true)
            return
        }
        if (pkg in keyboards) return
        block(pkg, null)
    }

    /** Android's Bluetooth pop-ups (pairing code, "allow access to contacts" for a car) live in the Settings app.
     *  They are small dialogs, not settings pages, so they always stay usable. */
    @Volatile private var btPopupUntil = 0L
    private fun isBluetoothPopup(cls: String = ""): Boolean {
        if (cls.contains("BluetoothPairing", true) || cls.contains("BluetoothPermission", true) ||
            cls.contains("bluetooth.RequestPermission", true) || cls.contains("BluetoothPin", true)) return true
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != ANDROID_SETTINGS) return false
        val sb = StringBuilder(); var count = 0
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || count > 120) return
            count++; n.text?.let { sb.append(it).append('\n') }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        val t = sb.toString().lowercase()
        // a pairing request / phonebook access request, and nothing that looks like a settings page
        return (t.contains("pair") || t.contains("bluetooth")) && t.length < 1500 &&
            !BLOCKED_SETTINGS_PHRASES.any { t.contains(it) }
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
    // The black page is built once and kept ready (invisible, letting touches through).
    // Blocking just switches it on, so it shows within a frame — no new window, no app to open.
    private var overlay: View? = null          // non-null while showing
    private var cover: FrameLayout? = null
    private var coverLp: WindowManager.LayoutParams? = null
    private var coverTitle: TextView? = null
    private var coverSub: TextView? = null
    private var coverRequest: TextView? = null
    private var overlayAt = 0L
    private var overlayPkg = ""
    private var overlayName = ""
    private val wm by lazy { getSystemService(Context.WINDOW_SERVICE) as WindowManager }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val HIDDEN_FLAGS = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    private val SHOWN_FLAGS = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    private fun block(pkg: String, label: String?, locked: Boolean = false) {
        lastBlock = System.currentTimeMillis()
        if (overlay != null && overlayPkg == pkg) return     // already covered
        if (leaving) { leaving = false; ui.removeCallbacks(finishLeave); ui.removeCallbacks(leaveTimeout) }
        try {
            showOverlay(pkg, label, locked)                   // stays until "Go home" / "Request access"
        } catch (e: Exception) {
            val name = label ?: appName(pkg)
            startActivity(Intent(this, GuardBlockActivity::class.java)
                .putExtra("pkg", pkg).putExtra("name", name).putExtra("locked", locked)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }

    private fun appName(pkg: String) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (ex: Exception) { pkg }

    private fun pill(text: String, fill: Int, fg: Int, stroke: Int, click: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 17f; gravity = Gravity.CENTER; setTextColor(fg); setTypeface(typeface, Typeface.BOLD)
        background = GradientDrawable().apply { setColor(fill); cornerRadius = dp(28).toFloat(); if (stroke != 0) setStroke(dp(2), stroke) }
        setPadding(dp(16), dp(16), dp(16), dp(16)); isClickable = true; setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(12) }
    }

    // Go back: the blocked screen is closed (like pressing Back) while the black page stays up,
    // so you land where you were before — and the app opens normally next time.
    // If Back doesn't get away from blocked screens after a few tries, it goes Home instead.
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private var leaving = false
    private var backTries = 0
    private var afterLeave: (() -> Unit)? = null
    private val finishLeave = Runnable {
        leaving = false; hideOverlay()
        val a = afterLeave; afterLeave = null; a?.invoke()
    }
    private val leaveTimeout = Runnable {
        if (!leaving) return@Runnable
        // Nothing allowed came up in time: make sure we end somewhere safe.
        if (topIsBlocked()) { performGlobalAction(GLOBAL_ACTION_HOME); ui.postDelayed(finishLeave, 400) } else finishLeave.run()
    }

    private fun setCoverFocusable(f: Boolean) {
        val root = cover ?: return; val lp = coverLp ?: return
        lp.flags = if (f) SHOWN_FLAGS else (SHOWN_FLAGS or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        try { wm.updateViewLayout(root, lp) } catch (e: Exception) {}
    }

    private fun goBack(after: (() -> Unit)? = null) {
        if (leaving) return
        leaving = true; backTries = 0; afterLeave = after
        setCoverFocusable(false)                  // so Back goes to the app underneath, not to this page
        performGlobalAction(GLOBAL_ACTION_BACK)
        ui.removeCallbacks(finishLeave); ui.removeCallbacks(leaveTimeout)
        ui.postDelayed(leaveTimeout, 1300)
    }

    /** Is this screen OK to show (used while leaving)? */
    private fun allowedNow(pkg: String, cls: String): Boolean {
        if (pkg == packageName || pkg == SETTINGS_APP || pkg in ESSENTIAL || pkg in keyboards || pkg.startsWith("com.miradore")) return true
        if (pkg in CALL_APPS && inCall()) return true
        if (pkg == ANDROID_SETTINGS) return false
        if (pkg in approvedApps()) return ParentalRules.state(this, pkg).allowed
        return false
    }
    private fun topIsBlocked(): Boolean { val p = topAppPackage() ?: return false; return !allowedNow(p, "") }

    private fun onLeavingEvent(pkg: String, cls: String) {
        if (pkg == "com.android.systemui" || pkg == "android" || pkg in keyboards) return
        if (allowedNow(pkg, cls)) {
            ui.removeCallbacks(leaveTimeout); ui.removeCallbacks(finishLeave); ui.postDelayed(finishLeave, 120)
        } else if (backTries < 3) {
            backTries++; performGlobalAction(GLOBAL_ACTION_BACK)
        } else {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    // ---------- KosherTech pull-down (replaces Android's notification shade) ----------
    private var topStrip: View? = null
    private var topStripLp: WindowManager.LayoutParams? = null
    private var lastPanel = 0L

    private fun stripWanted() = !DeviceOwner.inMaintenance(this)

    /** An invisible strip over the status bar: it catches the swipe down and opens our panel instead. */
    private fun prepareTopStrip() {
        if (topStrip != null) return
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        val h = maxOf(if (id > 0) resources.getDimensionPixelSize(id) else 0, dp(24)) + dp(6)
        val v = View(this)
        var downY = 0f; var fired = false
        v.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = ev.rawY; fired = false }
                MotionEvent.ACTION_MOVE -> if (!fired && ev.rawY - downY > dp(14)) { fired = true; openPanel() }
            }
            true
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        if (android.os.Build.VERSION.SDK_INT >= 28)
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        wm.addView(v, lp)
        topStrip = v; topStripLp = lp
        refreshTopStrip()
    }

    private fun refreshTopStrip() {
        val v = topStrip ?: return; val lp = topStripLp ?: return
        val want = stripWanted()
        val off = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val newFlags = if (want) lp.flags and off.inv() else lp.flags or off
        if (newFlags != lp.flags) { lp.flags = newFlags; try { wm.updateViewLayout(v, lp) } catch (e: Exception) {} }
    }

    private fun openPanel() {
        val now = System.currentTimeMillis()
        if (now - lastPanel < 800 || overlay != null) return
        lastPanel = now
        try {
            startActivity(Intent(this, ControlActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (e: Exception) {}
    }

    /** If Android's own shade still opens some other way, close it and show ours. */
    private fun checkSystemShade() {
        if (!stripWanted()) return
        val locked = try { (getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked } catch (e: Exception) { true }
        if (locked) return
        val open = try {
            windows.any { w ->
                val t = (w.title ?: "").toString().lowercase()
                w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM &&
                    (t.contains("shade") || t.contains("quick settings") || t.contains("notification"))
            }
        } catch (e: Exception) { false }
        if (!open) return
        if (android.os.Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else performGlobalAction(GLOBAL_ACTION_BACK)
        ui.postDelayed({ openPanel() }, 120)
    }

    private fun prepareOverlay() {
        if (cover != null) return
        val root = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (overlay != null && event.keyCode == KeyEvent.KEYCODE_BACK) { if (event.action == KeyEvent.ACTION_UP) goBack(); return true }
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
        col.addView(title)
        val sub = TextView(this); sub.textSize = 15f; sub.setTextColor(0xFF94A3B8.toInt()); sub.gravity = Gravity.CENTER
        sub.setPadding(0, 0, 0, dp(22)); col.addView(sub)
        col.addView(pill("Go back", Color.WHITE, Color.BLACK, 0) { goBack() })
        val req = pill("Request access", Color.BLACK, Color.WHITE, Color.WHITE) {
            val name = overlayName; val pkg = overlayPkg
            goBack {
                startActivity(Intent(this, MainActivity::class.java)
                    .putExtra("guard_request_name", name).putExtra("guard_request_pkg", pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            }
        }
        col.addView(req)
        val foot = TextView(this); foot.text = "KosherTech Guard"; foot.textSize = 12f
        foot.setTextColor(0xFF475569.toInt()); foot.gravity = Gravity.CENTER; foot.setPadding(0, dp(30), 0, 0)
        col.addView(foot)
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.visibility = View.INVISIBLE

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, HIDDEN_FLAGS, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        wm.addView(root, lp)
        cover = root; coverLp = lp; coverTitle = title; coverSub = sub; coverRequest = req
    }

    private fun showOverlay(pkg: String, label: String?, locked: Boolean) {
        prepareOverlay()
        val root = cover!!; val lp = coverLp!!
        overlayPkg = pkg; overlayAt = System.currentTimeMillis()
        // Switch the cover on first (instant), then fill in the app's name.
        coverTitle?.text = if (locked) "This app is locked right now" else "This isn't available"
        coverSub?.text = if (locked) "Parental Controls has locked this app for now." else "This is not approved on your KosherTech phone."
        coverRequest?.visibility = if (locked) View.GONE else View.VISIBLE
        root.visibility = View.VISIBLE
        leaving = false; ui.removeCallbacks(finishLeave); ui.removeCallbacks(leaveTimeout)
        lp.flags = SHOWN_FLAGS
        wm.updateViewLayout(root, lp)
        root.requestFocus()
        overlay = root
        root.post {
            val name = label ?: appName(pkg)
            overlayName = name
            if (overlay != null && overlayPkg == pkg) {
                coverTitle?.text = if (locked) "$name is locked right now" else "This isn't available"
                coverSub?.text = if (locked) "Parental Controls has locked this app for now."
                                 else "$name is not approved on your KosherTech phone.\nYou can ask KosherTech to approve it."
            }
        }
    }

    private fun hideOverlay() {
        val root = cover ?: return
        if (overlay == null) return
        overlay = null; overlayPkg = ""
        try {
            root.visibility = View.INVISIBLE
            coverLp?.let { it.flags = HIDDEN_FLAGS; wm.updateViewLayout(root, it) }
        } catch (e: Exception) {}
    }

    override fun onDestroy() {
        try { cover?.let { wm.removeView(it) } } catch (e: Exception) {}
        cover = null; overlay = null
        super.onDestroy()
    }

    override fun onInterrupt() {}
}
