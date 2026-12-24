package com.koshertech.hub

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.Settings
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.text.InputType
import androidx.appcompat.app.AlertDialog
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RatingBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.ItemTouchHelper
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MainActivity : AppCompatActivity() {

    // Feedback (requests / loopholes / ratings) is emailed here via FormSubmit.
    // The address is never shown anywhere in the app.
    private val FEEDBACK_ENDPOINT = "https://script.google.com/macros/s/AKfycbzeh0yW4sqHXuJZXsg31xZFDXm4q7crX-MIWBCE4bEDyLg7l-yY4askgSfZd9II7_wG/exec"

    // ===== YOUR APPS =====
    // apkUrl: a KosherTech-hosted link to the approved APK. When set, Install downloads
    // and installs it directly (no Play Store). Add the real Zemer/24Six/Zing links here.
    private fun firstInstalled(vararg pkgs: String): String =
        pkgs.firstOrNull { packageManager.getLaunchIntentForPackage(it) != null } ?: pkgs[0]

    private val allApps: List<AppItem> by lazy { listOf(
        // Claude and Zing as locked web apps for now (only their own sites open), until their app files are added.
        AppItem("Claude", "AI assistant", "https://claude.ai/", 0xFFF97316.toInt(), "", "web"),
        AppItem("Zing", "Music · Streaming", "https://home.zingmusic.app/", 0xFF8B5CF6.toInt(), "", "web"),
        AppItem("Chess", "Chess.com · Play & learn", "https://www.chess.com/", 0xFF81B64C.toInt(), "", "web"),
        AppItem("Zemer", "Music · Jewish songs", "com.jtech.zemer", 0xFFF59E0B.toInt(),
            "https://github.com/mechelr/koshertech-hub/releases/download/latest/zemer.apk"),
        AppItem("24Six", "Music · Jewish streaming", "app.tfs.prod", 0xFFE11D48.toInt(), ""),
        AppItem("Shulert", "Shuls · Siddur · Zmanim", "com.shulert", 0xFF0D9488.toInt(), ""),
        // Blick Live as a locked web app: only ahblicklive.com (no Play Store app).
        AppItem("Blick Live", "Ah Blick Live", "https://ahblicklive.com/", 0xFF3F3A2E.toInt(), "", "web"),
        AppItem("Calendar", "Hebrew calendar", "com.koshertech.hub.calendar", 0xFFEC4899.toInt(), "", "calendar"),
        AppItem("Clock", "Alarms & timers", "com.koshertech.hub.clock", 0xFFFF9F0A.toInt(), "", "clock"),
        AppItem("Settings", "Controlled settings app", "com.koshertech.settings", 0xFF64748B.toInt(),
            "https://github.com/mechelr/koshertech-hub/releases/download/settings/KosherTechSettings.apk"),
        AppItem("Audio Editor", "Cut & edit audio", "com.koshertech.hub.audio", 0xFF8B5CF6.toInt(), "", "audio")
    ) }

    // ===== PLANS (demo pricing — edit freely) =====
    data class Plan(
        val name: String,
        val price: String,
        val period: String,
        val features: String,
        val popular: Boolean,
        val accent: Int
    )

    private val plans = listOf(
        Plan("Basic", "$14.99", "/mo",
            "1 device  ·  approved apps  ·  email support", false, 0xFF2563EB.toInt()),
        Plan("Family", "$24.99", "/mo",
            "Up to 4 devices  ·  remote management  ·  priority support", true, 0xFF7C3AED.toInt()),
        Plan("Premium", "$34.99", "/mo",
            "Unlimited devices  ·  custom app approvals  ·  24/7 support", false, 0xFFF97316.toInt()),
        Plan("Yearly", "$299", "/yr",
            "All Premium features  ·  2 months free", false, 0xFF10B981.toInt())
    )

    private lateinit var adapter: AppAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { SystemUpdater.resume(applicationContext) } catch (e: Throwable) {}
        setContentView(R.layout.activity_main)

        ZmanimInfo.load(this)

        applyWallpaper()
        val recycler = findViewById<RecyclerView>(R.id.appList)
        recycler.layoutManager = GridLayoutManager(this, 2)
        rawApps = allApps
        adapter = AppAdapter(HomeLayout.arrange(this, rawApps)) { app -> openOrInstall(app) }
        adapter.big = true
        recycler.adapter = adapter
        ParentalRules.saveApps(this, allApps)
        setupHomeGrid(recycler)
        buildDock()
        findViewById<View>(R.id.quickBtn).setOnClickListener { openQuick() }
        findViewById<View>(R.id.searchPill).setOnClickListener { openDrawer(true) }
        findViewById<View>(R.id.drawerHandle).setOnClickListener { openDrawer(false) }
        findViewById<View>(R.id.seeAll).setOnClickListener { openDrawer(false) }
        applyWallpaper()
        findViewById<View>(R.id.glanceDot).visibility = View.GONE
        setupDrawer()
        setupPullDown()

        findViewById<EditText>(R.id.searchBox).addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { adapter.filter(s?.toString() ?: "") }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        findViewById<View>(R.id.requestButton).setOnClickListener { showAccessRequest(null, null) }
        findViewById<View>(R.id.loopholeButton).setOnClickListener { showLoopholeDialog() }
        findViewById<View>(R.id.rateButton).setOnClickListener { showRateDialog() }
        findViewById<View>(R.id.buyPlanButton).setOnClickListener { showBuyPlanDialog() }
        findViewById<View>(R.id.updatePaymentButton).setOnClickListener { showPaymentDialog(null) }
        findViewById<View>(R.id.tileChat).setOnClickListener { startActivity(Intent(this, ChatActivity::class.java)) }
        findViewById<View>(R.id.versionLine).setOnClickListener { setChecking(); checkForUpdate() }
        findViewById<View>(R.id.tileUpdates).setOnClickListener {
            val url = pendingApkUrl
            if (url != null) downloadAndInstall(url) else { setChecking(); checkForUpdate() }
            Toast.makeText(this, if (url != null) "Downloading update…" else "Checking for updates…", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.tileSettings).setOnClickListener {
            val settings = allApps.firstOrNull { it.packageName == "com.koshertech.settings" }
            if (settings != null) openOrInstall(settings)
        }

        setupPager()
        setupParentalPage()

        findViewById<View>(R.id.tileAutomations).setOnClickListener { startActivity(Intent(this, AutomationsActivity::class.java)) }
        findViewById<View>(R.id.tileHelp).setOnClickListener { showHelp() }
        findViewById<View>(R.id.tileMirror).setOnClickListener { startActivity(Intent(this, MirrorActivity::class.java)) }
        findViewById<View>(R.id.tileAppLock).setOnClickListener { showAppLock() }
        findViewById<View>(R.id.tileGuard).setOnClickListener { guardTapped() }
        findViewById<View>(R.id.tileProtect).setOnClickListener {
            Toast.makeText(this, "Phone protection is managed by KosherTech", Toast.LENGTH_SHORT).show()
        }
        DeviceOwner.tick(this)
        DeviceOwner.removeOnce(this, "fossify_v1", listOf("org.fossify.camera", "org.fossify.clock", "org.fossify.math",
            "org.fossify.gallery", "org.fossify.filemanager"))
        handleGuardRequest(intent)

        maybeShowMirror()

        populateZmanim()
        fetchWeather()
        initUpdateBar()
        startClock()

        // Tap the location label (on the zmanim card) to change city for BOTH zmanim and weather.
        findViewById<View>(R.id.zmanimLocRow).setOnClickListener { showLocationDialog() }
        findViewById<TextView>(R.id.zmanimLoc).setOnClickListener { showLocationDialog() }
        findViewById<TextView>(R.id.zmanimDay).setOnClickListener {
            zmanimOffset = if (zmanimOffset == 0) 1 else 0; zmanimManual = true; populateZmanim()
        }

        deviceId = ensureDeviceId()
        syncBackend()
        handleKtOpen(intent)
    }

    // ===== MORNING MIRROR: pop up on first launch and once a day =====
    private fun maybeShowMirror() {
        val p = getSharedPreferences("ktmirror", Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        if (p.getString("lastShown", "") != today) {
            p.edit().putString("lastShown", today).apply()
            findViewById<View>(android.R.id.content).post {
                startActivity(Intent(this, MirrorActivity::class.java))
            }
        }
    }

    // ===== APP LOCK: require the parent PIN to open chosen apps =====
    private fun isLocked(pkg: String): Boolean {
        val locked = getSharedPreferences("ktlock", Context.MODE_PRIVATE).getStringSet("locked", emptySet()) ?: emptySet()
        return locked.contains(pkg)
    }

    private fun pinField(): EditText {
        val et = EditText(this)
        et.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        return et
    }

    // ===== KOSHERTECH GUARD =====
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent); handleGuardRequest(intent)
        if (intent.getStringExtra("kt_open") != null) handleKtOpen(intent)
        else if (intent.hasCategory(Intent.CATEGORY_HOME)) {   // Home button: back to the apps
            if (drawerOpen) closeDrawer()
            findViewById<SwipePager>(R.id.pager).goTo(0)
        }
    }

    private fun handleGuardRequest(i: Intent?) {
        val name = i?.getStringExtra("guard_request_name") ?: return
        val pkg = i.getStringExtra("guard_request_pkg") ?: ""
        i.removeExtra("guard_request_name")
        showAccessRequest(name, pkg)
    }

    private fun refreshGuardRow() {
        val on = GuardService.isEnabled(this)
        findViewById<View>(R.id.tileGuard).visibility = if (on) View.GONE else View.VISIBLE
        findViewById<View>(R.id.protectedPill).visibility = if (on) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.glanceStatus).text = if (on) "Protected" else "Guard off"
        findViewById<TextView>(R.id.guardSub).text = if (on) "On — only approved apps can open" else "Off — tap to turn on"
        val badge = findViewById<TextView>(R.id.guardBadge)
        badge.text = if (on) "ON" else "OFF"
        badge.setTextColor(if (on) 0xFF047857.toInt() else 0xFFBE123C.toInt())
        badge.text = if (on) "On" else "Off"; badge.setTextColor(0xFF8E8E93.toInt())
    }

    private fun openAccessibility() {
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        catch (e: Exception) { Toast.makeText(this, "Couldn't open Accessibility settings", Toast.LENGTH_LONG).show() }
    }

    private fun guardTapped() {
        AlertDialog.Builder(this).setTitle("Turn on KosherTech Guard")
            .setMessage("On the next screen tap \"KosherTech Guard\" (it may be under \"Downloaded apps\" or \"Installed apps\"), turn it on and tap Allow. Then come back.")
            .setPositiveButton("Open") { _, _ -> openAccessibility() }
            .setNegativeButton("Later", null).show()
    }

    /** Opens a phone-Settings screen; with Guard on, a parent PIN unlocks Settings for 3 minutes first. */
    private fun openPhoneSetting(intent: Intent) {
        val go = { try { startActivity(intent) } catch (e: Exception) { Toast.makeText(this, "Couldn't open that setting", Toast.LENGTH_LONG).show() } }
        if (!GuardService.isEnabled(this) || DeviceOwner.inMaintenance(this)) { go(); return }
        AlertDialog.Builder(this).setTitle("Managed by KosherTech")
            .setMessage("This setting is locked. Contact KosherTech to change it.")
            .setPositiveButton("OK", null).show()
    }

    private fun refreshProtectRow() {
        val owner = DeviceOwner.isOwner(this); val maint = DeviceOwner.inMaintenance(this)
        findViewById<View>(R.id.tileProtect).visibility = if (maint) View.VISIBLE else View.GONE
        val sub = findViewById<TextView>(R.id.protectSub); val badge = findViewById<TextView>(R.id.protectBadge)
        when {
            !owner -> { sub.text = "Not set up (needs setup after a reset)"; badge.text = "Off"; badge.setTextColor(0xFF8E8E93.toInt()) }
            maint -> {
                val min = ((DeviceOwner.maintenanceUntil(this) - System.currentTimeMillis()) / 60000 + 1)
                sub.text = "Paused for maintenance — back on in $min min"; badge.text = "Paused"
                badge.setTextColor(0xFFFF9500.toInt())
            }
            else -> { sub.text = "Safe mode, reset and uninstalling are blocked"; badge.text = "On"; badge.setTextColor(0xFF8E8E93.toInt()) }
        }
    }

    private var guardDialog: AlertDialog? = null
    /** Guard was on before and is now off: the phone stays locked until it's back on. */
    private fun guardLockCheck(): Boolean {
        val off = GuardService.isRequired(this) && !GuardService.isEnabled(this) && !DeviceOwner.inMaintenance(this)
        if (!off) { guardDialog?.dismiss(); guardDialog = null; return false }
        if (guardDialog?.isShowing == true) return true
        guardDialog = AlertDialog.Builder(this).setTitle("KosherTech Guard is off")
            .setMessage("This phone is locked until KosherTech Guard is turned back on.\n\nTap Turn on, then turn on \"KosherTech Guard\" and tap Allow.")
            .setCancelable(false)
            .setPositiveButton("Turn on") { _, _ -> guardDialog = null; openAccessibility() }
            .show()
        return true
    }

    // ===================== NEW HOME (wallpaper · grid · folders · dock · quick settings) =====================
    private var rawApps: List<AppItem> = emptyList()

    private fun applyWallpaper() {
        val root = findViewById<View>(R.id.root)
        Wallpapers.init(this)
        val sel = Wallpapers.selected(this)
        root.background = Wallpapers.drawable(sel, resources.displayMetrics.widthPixels)
        root.invalidate()
        // The wallpaper runs behind the status bar and the bottom bar, like a phone's home screen.
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            (if (Wallpapers.isDark(sel)) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
    }

    private fun pastNetz(today: List<Zman>): Boolean = try {
        val t = today.firstOrNull { it.label == "Netz" }?.time ?: ""
        val f = java.text.SimpleDateFormat("h:mm a", Locale.US).parse(t)
        val c = java.util.Calendar.getInstance(); val n = java.util.Calendar.getInstance(); n.time = f!!
        c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE) >
            n.get(java.util.Calendar.HOUR_OF_DAY) * 60 + n.get(java.util.Calendar.MINUTE)
    } catch (e: Exception) { false }

    private fun refreshGrid() { adapter.setApps(HomeLayout.arrange(this, rawApps)); if (adapter.editMode) adapter.editMode = true; refreshDrawer() }

    private fun setupHomeGrid(recycler: RecyclerView) {
        adapter.folderMembers = { name -> HomeLayout.members(this, name, rawApps) }
        adapter.onLongPress = { if (!adapter.editMode) enterEdit() }
        adapter.onEditTap = { app -> editMenu(app) }
        val ith = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0) {
            override fun isLongPressDragEnabled() = adapter.editMode
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                adapter.move(vh.adapterPosition, target.adapterPosition); return true
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
            override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, state: Int) {
                super.onSelectedChanged(vh, state)
                if (state == ItemTouchHelper.ACTION_STATE_DRAG) vh?.itemView?.animate()?.scaleX(1.12f)?.scaleY(1.12f)?.setDuration(120)?.start()
            }
            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                vh.itemView.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                HomeLayout.saveShown(this@MainActivity, adapter.shownItems())
            }
        })
        ith.attachToRecyclerView(recycler)
        findViewById<View>(R.id.editDone).setOnClickListener { exitEdit() }
        findViewById<View>(R.id.editWallpaper).setOnClickListener { Wallpapers.showPicker(this) { applyWallpaper(); Toast.makeText(this, "Wallpaper changed", Toast.LENGTH_SHORT).show() } }
    }

    private fun enterEdit() {
        val pager = findViewById<SwipePager>(R.id.pager)
        if (pager.page != 0) return
        adapter.editMode = true; pager.locked = true
        findViewById<View>(R.id.editBar).visibility = View.VISIBLE
        findViewById<View>(R.id.editHint).visibility = View.GONE
        Toast.makeText(this, "Hold and drag apps to move them", Toast.LENGTH_SHORT).show()
    }

    private fun exitEdit() {
        adapter.editMode = false
        findViewById<View>(R.id.editBar).visibility = View.GONE
        findViewById<View>(R.id.editHint).visibility = View.VISIBLE
        HomeLayout.saveShown(this, adapter.shownItems())
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (drawerOpen) { closeDrawer(); return }
        if (adapter.editMode) { exitEdit(); return }
        findViewById<SwipePager>(R.id.pager).let { if (it.page != 0) { closeParental(); return } }
        // Home screen: Back does nothing.
    }

    private fun editMenu(app: AppItem) {
        if (HomeLayout.isFolder(app)) {
            val name = HomeLayout.folderName(app)
            AlertDialog.Builder(this).setTitle(name).setItems(arrayOf("Open folder", "Rename folder")) { _, w ->
                if (w == 0) showFolder(name) else renameFolder(name)
            }.show(); return
        }
        AlertDialog.Builder(this).setTitle(app.name).setItems(arrayOf("Add to a folder…")) { _, _ -> chooseFolder(app) }.show()
    }

    private fun chooseFolder(app: AppItem) {
        val names = HomeLayout.folderNames(this)
        val items = (names + "➕  New folder…").toTypedArray()
        AlertDialog.Builder(this).setTitle("Add " + app.name + " to").setItems(items) { _, w ->
            if (w < names.size) { HomeLayout.addToFolder(this, app.packageName, names[w]); refreshGrid() }
            else askText("New folder", "Folder name", "") { n -> HomeLayout.addToFolder(this, app.packageName, n); refreshGrid() }
        }.show()
    }

    private fun renameFolder(name: String) {
        askText("Rename folder", "Folder name", name) { n -> HomeLayout.renameFolder(this, name, n); refreshGrid() }
    }

    private fun askText(title: String, hint: String, value: String, onOk: (String) -> Unit) {
        val et = EditText(this); et.hint = hint; et.setText(value); et.setSingleLine()
        val box = FrameLayout(this); box.setPadding(dp(22), dp(8), dp(22), 0); box.addView(et)
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("Save") { _, _ -> val t = et.text.toString().trim(); if (t.isNotEmpty()) onOk(t) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showFolder(name: String) {
        val members = HomeLayout.members(this, name, rawApps)
        val dlg = Dialog(this); dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.setPadding(dp(20), dp(20), dp(20), dp(16))
        box.background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = dp(30).toFloat() }
        val head = LinearLayout(this); head.orientation = LinearLayout.HORIZONTAL; head.gravity = Gravity.CENTER_VERTICAL
        val t = TextView(this); t.text = name; t.textSize = 22f; t.setTextColor(0xFF0F172A.toInt()); t.setTypeface(t.typeface, Typeface.BOLD)
        t.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val rn = TextView(this); rn.text = "Rename"; rn.textSize = 14f; rn.setTextColor(0xFF4F46E5.toInt()); rn.setTypeface(rn.typeface, Typeface.BOLD)
        rn.setPadding(dp(8), dp(6), dp(4), dp(6)); rn.setOnClickListener { dlg.dismiss(); renameFolder(name) }
        head.addView(t); head.addView(rn); box.addView(head)
        val rv = RecyclerView(this); rv.layoutManager = GridLayoutManager(this, 3)
        val fa = AppAdapter(members) { a -> dlg.dismiss(); openOrInstall(a) }
        fa.onLongPress = { a ->
            AlertDialog.Builder(this).setTitle(a.name).setItems(arrayOf("Take out of folder")) { _, _ ->
                HomeLayout.removeFromFolder(this, a.packageName); dlg.dismiss(); refreshGrid()
            }.show()
        }
        rv.adapter = fa
        val rlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); rlp.topMargin = dp(12)
        box.addView(rv, rlp)
        val hint = TextView(this); hint.text = "Hold an app to take it out"; hint.textSize = 12f; hint.setTextColor(0xFF94A3B8.toInt())
        hint.gravity = Gravity.CENTER; hint.setPadding(0, dp(8), 0, 0); box.addView(hint)
        dlg.setContentView(box)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        dlg.window?.setLayout(resources.displayMetrics.widthPixels - dp(40), ViewGroup.LayoutParams.WRAP_CONTENT)
        dlg.show()
    }

    private fun buildDock() {
        val dock = findViewById<LinearLayout>(R.id.dock); dock.removeAllViews()
        val picks = mutableListOf<AppItem>()
        for (n in listOf("Claude", "Zing", "Camera", "Gallery")) rawApps.firstOrNull { it.name == n }?.let { picks.add(it) }
        for (a in picks) {
            val cell = FrameLayout(this)
            cell.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            val ic = FrameLayout(this)
            val lp = FrameLayout.LayoutParams(dp(54), dp(54)); lp.gravity = Gravity.CENTER; ic.layoutParams = lp
            val real = try { packageManager.getApplicationIcon(a.packageName) } catch (e: Exception) { null }
            val iv = ImageView(this)
            if (real != null && a.internal.isEmpty()) { iv.setImageDrawable(real); ic.addView(iv, FrameLayout.LayoutParams(dp(54), dp(54))) }
            else {
                ic.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(AppStyle.tone(AppStyle.color(a))) }
                val res = AppStyle.icon(a.packageName).let { if (it == 0 && a.name == "Phone") R.drawable.ic_a_phone else it }
                if (res != 0) { iv.setImageResource(res); iv.setColorFilter(AppStyle.color(a)) }
                val il = FrameLayout.LayoutParams(dp(28), dp(28)); il.gravity = Gravity.CENTER; ic.addView(iv, il)
            }
            cell.addView(ic)
            cell.setOnClickListener {
                if (a.name == "Phone") {
                    val li = packageManager.getLaunchIntentForPackage(a.packageName)
                    if (li != null) startActivity(li) else Toast.makeText(this, "Phone app not found", Toast.LENGTH_SHORT).show()
                } else openOrInstall(a)
            }
            dock.addView(cell)
        }
    }

    // ===== Opened from KosherTech Settings =====
    private var parentalFromSettings = false
    private fun handleKtOpen(i: Intent?) {
        val what = i?.getStringExtra("kt_open") ?: return
        i.removeExtra("kt_open")
        when (what) {
            "parental" -> openParental(true)
            "panel" -> showKtPanel(true)
            "wallpaper" -> Wallpapers.showPicker(this, { backToSettings() }) {
                applyWallpaper(); Toast.makeText(this, "Wallpaper changed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openParental(fromSettings: Boolean) {
        if (drawerOpen) closeDrawer()
        parentalFromSettings = fromSettings
        refreshParentalRows(); refreshGuardRow(); refreshProtectRow()
        findViewById<SwipePager>(R.id.pager).goTo(1, false)
    }

    private fun closeParental() {
        findViewById<SwipePager>(R.id.pager).goTo(0, false)
        if (parentalFromSettings) {
            parentalFromSettings = false
            backToSettings()
        }
    }

    /** Short KosherTech ID to read out on the phone (matches the dashboard search). */
    private fun ktId(): String = (if (::deviceId.isInitialized) deviceId else ensureDeviceId()).replace("-", "").take(8).uppercase()

    /** The KosherTech account panel: ID, support, plan, payment, chat. */
    private fun backToSettings() {
        packageManager.getLaunchIntentForPackage("com.koshertech.settings")?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); try { startActivity(it) } catch (e: Exception) {}
        }
    }

    private fun showKtPanel(fromSettings: Boolean = false) {
        var chosen = false
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val BG = if (night) 0xFF000000.toInt() else 0xFFF2F2F7.toInt()
        val CARD = if (night) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt()
        val TEXT = if (night) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        val SUB = 0xFF8E8E93.toInt()
        val LINE = if (night) 0xFF38383A.toInt() else 0xFFD1D1D6.toInt()
        val BLUE = 0xFF007AFF.toInt()

        val dlg = Dialog(this, android.R.style.Theme_Material_Light_NoActionBar)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val outer = LinearLayout(this); outer.orientation = LinearLayout.VERTICAL; outer.setBackgroundColor(BG)

        // nav bar: ‹ Settings
        val nav = LinearLayout(this); nav.orientation = LinearLayout.HORIZONTAL; nav.gravity = Gravity.CENTER_VERTICAL
        nav.setPadding(dp(8), dp(40), dp(16), dp(6))
        val back = TextView(this); back.text = "‹  " + (if (fromSettings) "Settings" else "Back"); back.textSize = 17f; back.setTextColor(BLUE)
        back.setPadding(dp(8), dp(8), dp(8), dp(8)); back.setOnClickListener { dlg.dismiss() }
        nav.addView(back); outer.addView(nav)

        val sv = ScrollView(this); val col = LinearLayout(this); col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(4), dp(16), dp(40)); sv.addView(col)
        outer.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // header: avatar, name, ID (like the Apple Account page)
        val av = FrameLayout(this)
        av.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF8E9EF0.toInt(), 0xFF5E6AD2.toInt())).apply { shape = GradientDrawable.OVAL }
        val avI = ImageView(this); avI.setImageResource(R.drawable.ic_x_shield); avI.setColorFilter(0xFFFFFFFF.toInt())
        av.addView(avI, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
        col.addView(av, LinearLayout.LayoutParams(dp(92), dp(92)).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.topMargin = dp(6) })
        val nm = TextView(this); nm.text = "KosherTech"; nm.textSize = 26f; nm.setTextColor(TEXT); nm.setTypeface(nm.typeface, Typeface.BOLD)
        nm.gravity = Gravity.CENTER; nm.setPadding(0, dp(10), 0, 0); col.addView(nm)
        val nmSub = TextView(this); nmSub.text = Build.MANUFACTURER + " " + Build.MODEL; nmSub.textSize = 15f; nmSub.setTextColor(SUB)
        nmSub.gravity = Gravity.CENTER; col.addView(nmSub)

        fun group(): LinearLayout { val g = LinearLayout(this); g.orientation = LinearLayout.VERTICAL
            g.background = GradientDrawable().apply { setColor(CARD); cornerRadius = dp(26).toFloat() }; g.setPadding(0, dp(4), 0, dp(4))
            g.clipToOutline = true
            col.addView(g, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(24) })
            return g }
        fun footer(t: String) { val f = TextView(this); f.text = t; f.textSize = 13f; f.setTextColor(SUB); f.setPadding(dp(16), dp(7), dp(16), 0); col.addView(f) }
        fun row(g: LinearLayout, icon: Int, color: Int, title: String, value: String = "", last: Boolean = false, go: () -> Unit) {
            val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(16), 0, dp(16), 0); r.isClickable = true
            r.background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22000000), android.graphics.drawable.ColorDrawable(CARD), null)
            val ic = FrameLayout(this); ic.background = GradientDrawable().apply { setColor(color); cornerRadius = dp(8).toFloat() }
            val iv = ImageView(this); iv.setImageResource(icon); iv.setColorFilter(0xFFFFFFFF.toInt())
            ic.addView(iv, FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
            r.addView(ic, LinearLayout.LayoutParams(dp(31), dp(31)))
            val t = TextView(this); t.text = title; t.textSize = 17f; t.setTextColor(TEXT); t.maxLines = 1
            r.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.marginStart = dp(15) })
            if (value.isNotEmpty()) { val v = TextView(this); v.text = value; v.textSize = 17f; v.setTextColor(SUB); v.setPadding(0, 0, dp(8), 0); r.addView(v) }
            val ch = TextView(this); ch.text = "›"; ch.textSize = 22f; ch.setTextColor(if (night) 0xFF5A5A5E.toInt() else 0xFFC4C4C7.toInt()); r.addView(ch)
            r.setOnClickListener { go() }
            g.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
            if (!last) g.addView(View(this).apply { setBackgroundColor(LINE) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)).also { it.marginStart = dp(62) })
        }
        fun pick(f: () -> Unit) { chosen = true; dlg.dismiss(); f() }

        val idText = ktId().chunked(4).joinToString(" ")
        val g1 = group()
        row(g1, R.drawable.ic_x_key, 0xFF5856D6.toInt(), "KosherTech ID", idText, true) {
            try {
                (getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("KosherTech ID", ktId()))
                Toast.makeText(this, "ID copied: $idText", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {}
        }
        footer("Tell this ID to KosherTech when you call for help.")

        val g2 = group()
        row(g2, R.drawable.ic_x_chat, 0xFF34C759.toInt(), "Live Chat") { pick { startActivity(Intent(this, ChatActivity::class.java)) } }
        row(g2, R.drawable.ic_x_help, 0xFF007AFF.toInt(), "Help & Support", last = true) { pick { showHelp() } }

        val g3 = group()
        row(g3, R.drawable.ic_x_star, 0xFFFF9500.toInt(), "Buy a Plan") { pick { showBuyPlanDialog() } }
        row(g3, R.drawable.ic_x_card, 0xFF30B0C7.toInt(), "Update Payment", last = true) { pick { showPaymentDialog(null) } }

        val g4 = group()
        row(g4, R.drawable.ic_x_flag, 0xFFFF3B30.toInt(), "Report a Loophole") { pick { showLoopholeDialog() } }
        row(g4, R.drawable.ic_x_star, 0xFFFFCC00.toInt(), "Rate Us", last = true) { pick { showRateDialog() } }

        val g5 = group()
        row(g5, R.drawable.ic_x_download, 0xFF8E8E93.toInt(), "Check for Updates", installedVersionName()) {
            val url = pendingApkUrl
            if (url != null) downloadAndInstall(url) else { manualCheck = true; setChecking(); checkForUpdate(); checkSystemUpdate() }
            Toast.makeText(this, if (url != null) "Downloading update…" else "Checking for updates…", Toast.LENGTH_SHORT).show()
        }
        row(g5, R.drawable.ic_x_mirror, 0xFF5E5CE6.toInt(), "Morning Mirror") { pick { startActivity(Intent(this, MirrorActivity::class.java)) } }
        row(g5, R.drawable.ic_x_download, 0xFF636366.toInt(), "Restart to Update Mode", last = true) {
            pick { requirePin {
                AlertDialog.Builder(this).setTitle("Restart to update mode?")
                    .setMessage("The phone restarts into fastbootd so KosherTech system software can be installed from a computer. Choose \"Reboot system now\" on the phone to come back.")
                    .setPositiveButton("Restart") { _, _ -> SystemUpdater.restartToUpdateMode(this) }
                    .setNegativeButton("Cancel", null).show()
            } }
        }
        footer("KosherTech Hub " + installedVersionName() + (if (SystemUpdater.installedBuild() > 0) " · KosherTech OS build " + SystemUpdater.installedBuild() else ""))

        dlg.setContentView(outer)
        dlg.window?.let { w ->
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            w.statusBarColor = BG
            @Suppress("DEPRECATION")
            w.decorView.systemUiVisibility = if (night) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            w.setWindowAnimations(android.R.style.Animation_Activity)
        }
        dlg.setOnDismissListener { if (fromSettings && !chosen) backToSettings() }
        dlg.show()
    }

    // ===== All apps drawer =====
    private lateinit var drawerAdapter: AppAdapter
    private var drawerOpen = false
    private fun sortedApps() = rawApps.sortedBy { it.name.lowercase() }

    private fun setupDrawer() {
        val rv = findViewById<RecyclerView>(R.id.drawerList)
        rv.layoutManager = GridLayoutManager(this, 4)
        drawerAdapter = AppAdapter(sortedApps()) { a -> closeDrawer(); openOrInstall(a) }
        drawerAdapter.onLongPress = { a -> drawerMenu(a) }
        rv.adapter = drawerAdapter
        findViewById<EditText>(R.id.drawerSearch).addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { drawerAdapter.filter(s?.toString() ?: "") }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        findViewById<View>(R.id.drawerRequest).setOnClickListener { closeDrawer(); showAccessRequest(null, null) }
        findViewById<View>(R.id.drawerGrab).setOnClickListener { closeDrawer() }
        // Pull down at the top of the list to close.
        var y0 = -1f
        rv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> y0 = if (!rv.canScrollVertically(-1)) e.rawY else -1f
                MotionEvent.ACTION_MOVE -> if (y0 >= 0 && e.rawY - y0 > dp(120)) { y0 = -1f; closeDrawer() }
            }
            false
        }
    }

    private fun refreshDrawer() { if (::drawerAdapter.isInitialized) drawerAdapter.setApps(sortedApps()) }

    private fun drawerMenu(a: AppItem) {
        val onHome = HomeLayout.isOnHome(this, a.packageName)
        val items = arrayOf(if (onHome) "Remove from Home" else "Add to Home screen")
        AlertDialog.Builder(this).setTitle(a.name).setItems(items) { _, _ ->
            if (onHome) HomeLayout.removeFromHome(this, a.packageName) else HomeLayout.addToHome(this, a.packageName)
            refreshGrid()
            Toast.makeText(this, if (onHome) "Removed from Home" else "Added to Home", Toast.LENGTH_SHORT).show()
        }.show()
    }

    private fun openDrawer(focusSearch: Boolean) {
        if (drawerOpen || adapter.editMode) return
        drawerOpen = true
        val d = findViewById<View>(R.id.drawer)
        val search = findViewById<EditText>(R.id.drawerSearch)
        search.setText("")
        d.visibility = View.VISIBLE
        d.translationY = resources.displayMetrics.heightPixels.toFloat()
        d.animate().translationY(0f).setDuration(260).setInterpolator(android.view.animation.DecelerateInterpolator(2f)).withEndAction {
            if (focusSearch) {
                search.requestFocus()
                (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .showSoftInput(search, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }.start()
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        val d = findViewById<View>(R.id.drawer)
        val search = findViewById<EditText>(R.id.drawerSearch)
        (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
        d.animate().translationY(resources.displayMetrics.heightPixels.toFloat()).setDuration(220)
            .setInterpolator(android.view.animation.AccelerateInterpolator()).withEndAction { d.visibility = View.GONE }.start()
    }

    private fun openQuick() { ControlCenter.show(this) { Wallpapers.showPicker(this) { applyWallpaper(); Toast.makeText(this, "Wallpaper changed", Toast.LENGTH_SHORT).show() } } }

    /** Pull down at the top of the Home page to open Quick settings. */
    private fun setupPullDown() {
        val sv = findViewById<androidx.core.widget.NestedScrollView>(R.id.pageHome)
        var downY = -1f; var fired = false
        var startY = 0f
        sv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startY = e.rawY; downY = if (sv.scrollY == 0) e.rawY else -1f; fired = false }
                MotionEvent.ACTION_MOVE -> {
                    if (!fired && !adapter.editMode) {
                        if (downY >= 0 && e.rawY - downY > dp(110)) { fired = true; openQuick() }
                    }
                }
            }
            false
        }
    }

    // ===== Request access: reason + permanent / temporary =====
    private fun showAccessRequest(name: String?, pkg: String?) {
        val dlg = Dialog(this); dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.setPadding(dp(22), dp(22), dp(22), dp(20))
        box.background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = dp(28).toFloat() }
        val t = TextView(this); t.text = if (name != null) "Request $name" else "Request an app"
        t.textSize = 21f; t.setTextColor(0xFF0F172A.toInt()); t.setTypeface(t.typeface, Typeface.BOLD); box.addView(t)
        val s = TextView(this); s.text = "KosherTech will review your request."; s.textSize = 13f; s.setTextColor(0xFF64748B.toInt())
        s.setPadding(0, dp(2), 0, dp(14)); box.addView(s)
        fun field(hint: String, lines: Int): EditText {
            val et = EditText(this); et.hint = hint; et.textSize = 15f; et.setTextColor(0xFF0F172A.toInt())
            et.background = GradientDrawable().apply { setColor(0xFFF1F5F9.toInt()); cornerRadius = dp(14).toFloat() }
            et.setPadding(dp(14), dp(12), dp(14), dp(12)); et.minLines = lines; et.gravity = Gravity.TOP or Gravity.START
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); lp.bottomMargin = dp(10)
            et.layoutParams = lp; return et
        }
        val appField = field("App or website name", 1)
        if (name == null) box.addView(appField)
        val reason = field("Why do you need it?", 3); box.addView(reason)
        val lbl = TextView(this); lbl.text = "How long?"; lbl.textSize = 14f; lbl.setTextColor(0xFF334155.toInt())
        lbl.setTypeface(lbl.typeface, Typeface.BOLD); lbl.setPadding(0, dp(4), 0, dp(8)); box.addView(lbl)

        var permanent = true; var dur = "1 day"
        val durations = listOf("1 hour", "1 day", "1 week", "1 month")
        fun pill(text: String): TextView {
            val p = TextView(this); p.text = text; p.textSize = 14f; p.gravity = Gravity.CENTER; p.setTypeface(p.typeface, Typeface.BOLD)
            p.setPadding(dp(10), dp(10), dp(10), dp(10)); return p
        }
        fun style(p: TextView, on: Boolean) {
            p.background = GradientDrawable().apply { setColor(if (on) 0xFF4F46E5.toInt() else 0xFFF1F5F9.toInt()); cornerRadius = dp(14).toFloat() }
            p.setTextColor(if (on) 0xFFFFFFFF.toInt() else 0xFF334155.toInt())
        }
        val modeRow = LinearLayout(this); modeRow.orientation = LinearLayout.HORIZONTAL
        val pPerm = pill("Permanent"); val pTemp = pill("Temporary")
        modeRow.addView(pPerm, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.marginEnd = dp(5) })
        modeRow.addView(pTemp, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.marginStart = dp(5) })
        box.addView(modeRow)
        val durRow = LinearLayout(this); durRow.orientation = LinearLayout.HORIZONTAL
        val durPills = durations.map { pill(it) }
        for ((i, p) in durPills.withIndex()) durRow.addView(p, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { if (i > 0) it.marginStart = dp(6) })
        box.addView(durRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(8) })
        fun paint() {
            style(pPerm, permanent); style(pTemp, !permanent)
            durRow.visibility = if (permanent) View.GONE else View.VISIBLE
            for ((i, p) in durPills.withIndex()) { style(p, durations[i] == dur); p.textSize = 12.5f }
        }
        pPerm.setOnClickListener { permanent = true; paint() }
        pTemp.setOnClickListener { permanent = false; paint() }
        for ((i, p) in durPills.withIndex()) p.setOnClickListener { dur = durations[i]; paint() }
        paint()

        val send = TextView(this); send.text = "Send request"; send.gravity = Gravity.CENTER; send.textSize = 16f
        send.setTextColor(0xFFFFFFFF.toInt()); send.setTypeface(send.typeface, Typeface.BOLD); send.setPadding(0, dp(15), 0, dp(15))
        send.background = GradientDrawable().apply { setColor(0xFF4F46E5.toInt()); cornerRadius = dp(18).toFloat() }
        box.addView(send, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(18) })
        val cancel = TextView(this); cancel.text = "Cancel"; cancel.gravity = Gravity.CENTER; cancel.textSize = 14f
        cancel.setTextColor(0xFF64748B.toInt()); cancel.setPadding(0, dp(12), 0, 0); cancel.setOnClickListener { dlg.dismiss() }
        box.addView(cancel)
        send.setOnClickListener {
            val app = name ?: appField.text.toString().trim()
            val why = reason.text.toString().trim()
            if (app.isEmpty()) { Toast.makeText(this, "Write the app name", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            if (why.isEmpty()) { Toast.makeText(this, "Please write a reason", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            val howLong = if (permanent) "Permanent" else "Temporary · $dur"
            sendToInbox("App request", app + (if (!pkg.isNullOrBlank()) " ($pkg)" else "") + " — " + howLong + " — Reason: " + why)
            dlg.dismiss()
        }
        dlg.setContentView(box)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        dlg.window?.setLayout(resources.displayMetrics.widthPixels - dp(32), ViewGroup.LayoutParams.WRAP_CONTENT)
        dlg.show()
    }

    private fun promptPin(onOk: () -> Unit) {
        val pin = getSharedPreferences("ktparental", Context.MODE_PRIVATE).getString("pin", null)
        if (pin == null) { onOk(); return }  // no PIN set -> nothing to enforce
        val et = pinField()
        AlertDialog.Builder(this).setTitle("Enter PIN to open")
            .setView(et)
            .setPositiveButton("Open") { _, _ ->
                if (et.text.toString() == pin) onOk()
                else Toast.makeText(this, "Wrong PIN", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showAppLock() {
        val pp = getSharedPreferences("ktparental", Context.MODE_PRIVATE)
        if (pp.getString("pin", null) == null) {
            val et = pinField()
            AlertDialog.Builder(this).setTitle("Create a 4-digit PIN for App Lock")
                .setView(et)
                .setPositiveButton("Save") { _, _ ->
                    val p = et.text.toString()
                    if (p.length >= 4) { pp.edit().putString("pin", p).apply(); openLockChooser() }
                    else Toast.makeText(this, "Use at least 4 digits", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null).show()
            return
        }
        promptPin { openLockChooser() }
    }

    private fun openLockChooser() {
        val list = rawApps
        val names = list.map { it.name }.toTypedArray()
        val pkgs = list.map { it.packageName }
        val lp = getSharedPreferences("ktlock", Context.MODE_PRIVATE)
        val locked = HashSet(lp.getStringSet("locked", emptySet()) ?: emptySet())
        val checked = BooleanArray(pkgs.size) { locked.contains(pkgs[it]) }
        AlertDialog.Builder(this)
            .setTitle("Lock apps (ask PIN to open)")
            .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                if (isChecked) locked.add(pkgs[which]) else locked.remove(pkgs[which])
            }
            .setPositiveButton("Save") { _, _ ->
                lp.edit().putStringSet("locked", locked).apply()
                Toast.makeText(this, "App lock saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null).show()
    }

    // ===== BACKEND SYNC (device identity, remote app push, request status, announcements) =====
    private lateinit var deviceId: String

    private fun ensureDeviceId(): String {
        val p = getSharedPreferences("ktdevice", Context.MODE_PRIVATE)
        var id = p.getString("deviceId", null)
        if (id == null) { id = java.util.UUID.randomUUID().toString(); p.edit().putString("deviceId", id).apply() }
        return id
    }

    private fun syncBackend() {
        val ep = FEEDBACK_ENDPOINT
        if (ep.isBlank() || ep.contains("PLACEHOLDER")) return
        Thread {
            try {
                val reg = JSONObject().apply { put("action", "register"); put("deviceId", deviceId); put("name", Build.MODEL); put("model", Build.MODEL) }
                val c = URL(ep).openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.setRequestProperty("Content-Type", "application/json")
                c.connectTimeout = 15000; c.readTimeout = 15000; c.instanceFollowRedirects = true; c.doOutput = true
                c.outputStream.use { it.write(reg.toString().toByteArray(Charsets.UTF_8)) }; c.responseCode; c.disconnect()
            } catch (e: Exception) {}
            try {
                val conn = URL(ep + "?action=sync&deviceId=" + deviceId).openConnection() as HttpURLConnection
                conn.connectTimeout = 10000; conn.readTimeout = 10000; conn.instanceFollowRedirects = true
                val text = conn.inputStream.bufferedReader().readText(); conn.disconnect()
                val o = JSONObject(text)
                runOnUiThread {
                    applyControl(o.optJSONObject("control"))
                    applySync(o.optJSONArray("apps"), o.optJSONArray("requests"), o.optJSONArray("announcements"))
                }
            } catch (e: Exception) { /* offline / blocked — keep the built-in apps */ }
        }.start()
    }

    /** Phone protection + Guard are controlled only from the KosherTech dashboard. */
    private fun applyControl(c: JSONObject?) {
        if (c == null) return
        val left = c.optLong("pauseLeftMs", 0)
        when {
            c.optBoolean("remove", false) -> {
                if (DeviceOwner.isOwner(this)) DeviceOwner.release(this)
                if (OsMode.isSystemBuilt(this) && !OsMode.removed(this)) OsMode.setRemoved(this, true)
                GuardService.setRequired(this, false)
            }
            OsMode.removed(this) -> OsMode.setRemoved(this, false)   // dashboard turned protection back on
            left > 0 -> DeviceOwner.pauseFor(this, left)
            DeviceOwner.inMaintenance(this) -> DeviceOwner.endPause(this)
        }
        refreshProtectRow(); refreshGuardRow(); guardLockCheck()
    }

    private fun applySync(apps: JSONArray?, reqs: JSONArray?, anns: JSONArray?) {
        if (apps != null) {
            val merged = allApps.toMutableList()
            val have = merged.map { it.packageName }.toHashSet()
            for (i in 0 until apps.length()) {
                val a = apps.getJSONObject(i)
                val pkg = a.optString("packageName", "")
                if (pkg.isBlank() || have.contains(pkg)) continue
                var cs = a.optString("color", "#FFFFFF"); if (!cs.startsWith("#")) cs = "#$cs"
                val color = try { android.graphics.Color.parseColor(cs) } catch (e: Exception) { 0xFFFFFFFF.toInt() }
                val appName = a.optString("name", "App")
                if (pkg.startsWith("http://", true) || pkg.startsWith("https://", true)) {
                    // A website pushed from the dashboard: shown as a locked web app.
                    // If it has the same name as a built-in tile (e.g. "Blick Live"), it replaces that tile.
                    merged.removeAll { it.name.equals(appName, true) }
                    merged.add(AppItem(appName, a.optString("category", "Website"), pkg.trim(), color, "", "web"))
                } else {
                    merged.add(AppItem(appName, a.optString("category", ""), pkg, color, a.optString("apkUrl", "")))
                }
                have.add(pkg)
            }
            rawApps = merged
            adapter.setApps(HomeLayout.arrange(this, merged)); buildDock(); refreshDrawer()
            ParentalRules.saveApps(this, merged)   // new pushed apps show up in Parental Controls
        }
        val dp = getSharedPreferences("ktdismiss", Context.MODE_PRIVATE)

        // ----- request statuses (each row dismissible by the customer) -----
        val dreq = HashSet(dp.getStringSet("req", emptySet()) ?: emptySet())
        val title = findViewById<TextView>(R.id.requestStatusTitle)
        val list = findViewById<LinearLayout>(R.id.requestStatusList)
        list.removeAllViews()
        var shownReq = 0
        var waiting = 0
        lastRequests = reqs
        if (reqs != null) {
            for (i in 0 until reqs.length()) {
                val r = reqs.getJSONObject(i)
                val status = r.optString("status", "Pending")
                val name = r.optString("appName", "")
                if (status.equals("Pending", true)) waiting++
                val key = name + "||" + status
                if (dreq.contains(key)) continue
                val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL; row.gravity = Gravity.CENTER_VERTICAL
                val tv = TextView(this)
                tv.text = name + "   ·   " + statusLabel(status)
                tv.setTextColor(0xFF1E1B4B.toInt()); tv.setTypeface(tv.typeface, Typeface.BOLD)
                tv.textSize = 14f
                row.setBackgroundResource(R.drawable.bg_card); row.setPadding(dpx(16), dpx(12), dpx(10), dpx(12))
                tv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                val x = TextView(this); x.text = "✕"; x.setTextColor(0xFF64748B.toInt()); x.textSize = 15f
                x.setPadding(dpx(12), dpx(4), dpx(2), dpx(4))
                x.setOnClickListener {
                    dreq.add(key); dp.edit().putStringSet("req", dreq).apply()
                    list.removeView(row); if (list.childCount == 0) title.visibility = View.GONE
                }
                row.addView(tv); row.addView(x)
                val rlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); rlp.topMargin = dpx(8); row.layoutParams = rlp
                list.addView(row); shownReq++
            }
        }
        title.visibility = if (shownReq > 0) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.reqCount).text = waiting.toString()

        // ----- announcements (each dismissible by the customer) -----
        val dann = HashSet(dp.getStringSet("ann", emptySet()) ?: emptySet())
        val annBox = findViewById<LinearLayout>(R.id.announcementList)
        annBox.removeAllViews()
        var shownAnn = 0
        if (anns != null) {
            for (i in 0 until anns.length()) {
                val msg = anns.getString(i)
                if (dann.contains(msg)) continue
                val card = LinearLayout(this); card.orientation = LinearLayout.HORIZONTAL; card.gravity = Gravity.CENTER_VERTICAL
                card.setBackgroundResource(R.drawable.bg_update); card.setPadding(dpx(14), dpx(12), dpx(12), dpx(12))
                val clp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); clp.bottomMargin = dpx(8); card.layoutParams = clp
                val tv = TextView(this); tv.text = "📢  " + msg; tv.setTextColor(0xFF1E1B4B.toInt()); tv.textSize = 14f; tv.setTypeface(tv.typeface, Typeface.BOLD)
                tv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                val x = TextView(this); x.text = "✕"; x.setTextColor(0xFF64748B.toInt()); x.textSize = 15f
                x.setPadding(dpx(12), 0, dpx(2), 0)
                x.setOnClickListener {
                    dann.add(msg); dp.edit().putStringSet("ann", dann).apply()
                    annBox.removeView(card); if (annBox.childCount == 0) annBox.visibility = View.GONE
                }
                card.addView(tv); card.addView(x)
                annBox.addView(card); shownAnn++
            }
        }
        annBox.visibility = if (shownAnn > 0) View.VISIBLE else View.GONE
    }

    // ===== LOCATION PICKER (shared by zmanim + weather) =====
    private fun showLocationDialog() {
        val input = EditText(this)
        input.hint = "City or 5-digit ZIP (e.g. Lakewood or 08701)"
        input.setPadding(dpx(16), dpx(16), dpx(16), dpx(16))
        AlertDialog.Builder(this)
            .setTitle("Set location")
            .setMessage("Used for both the Zmanim and the Weather.\nCurrently: " + ZmanimInfo.locationName())
            .setView(input)
            .setPositiveButton("Search") { _, _ ->
                val q = input.text.toString().trim()
                if (q.isNotEmpty()) resolveAndSaveLocation(q)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun httpGet(urlStr: String): String {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000; conn.readTimeout = 10000; conn.instanceFollowRedirects = true
        val t = conn.inputStream.bufferedReader().readText(); conn.disconnect(); return t
    }

    private fun resolveTz(lat: Double, lng: Double): String {
        return try {
            val o = JSONObject(httpGet("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lng&timezone=auto&forecast_days=1"))
            o.optString("timezone", "")
        } catch (e: Exception) { "" }
    }

    private fun resolveAndSaveLocation(query: String) {
        Toast.makeText(this, "Looking up \"$query\"…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                var name = ""; var lat = 0.0; var lng = 0.0; var tz = ""
                val q = query.trim()
                // 1) Open-Meteo geocoding (cities, towns worldwide; returns timezone)
                val gurl = "https://geocoding-api.open-meteo.com/v1/search?name=" +
                    URLEncoder.encode(q, "UTF-8") + "&count=1&language=en&format=json"
                val arr = JSONObject(httpGet(gurl)).optJSONArray("results")
                if (arr != null && arr.length() > 0) {
                    val r = arr.getJSONObject(0)
                    lat = r.getDouble("latitude"); lng = r.getDouble("longitude")
                    tz = r.optString("timezone", "")
                    val base = r.optString("name", ""); val admin1 = r.optString("admin1", "")
                    name = if (admin1.isNotBlank()) "$base, $admin1" else base
                } else if (q.matches(Regex("\\d{5}"))) {
                    // 2) US ZIP fallback via Zippopotam
                    val places = JSONObject(httpGet("https://api.zippopotam.us/us/$q")).getJSONArray("places").getJSONObject(0)
                    lat = places.getString("latitude").toDouble()
                    lng = places.getString("longitude").toDouble()
                    name = places.getString("place name") + ", " + places.getString("state abbreviation")
                } else throw Exception("not found")

                if (tz.isBlank()) tz = resolveTz(lat, lng)
                if (tz.isBlank()) tz = "America/New_York"

                ZmanimInfo.setLocation(this, name, lat, lng, tz)
                runOnUiThread {
                    Toast.makeText(this, "Location set to " + name, Toast.LENGTH_LONG).show()
                    populateZmanim()
                    fetchWeather()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Couldn't find that. Try a city name or a 5-digit ZIP.", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    // ===== WEATHER (display only — no taps, goes nowhere) =====
    // Uses the free Open-Meteo API (no key). Same location as the zmanim card.
    private fun fetchWeather() = fetchWeather(0)

    private fun fetchWeather(attempt: Int) {
        if (attempt == 0) {
            findViewById<TextView>(R.id.weatherDesc).text = "Loading weather…"
            findViewById<TextView>(R.id.weatherIcon).text = "⏳"
        }
        Thread {
            try {
                val url = "https://api.open-meteo.com/v1/forecast?latitude=" + ZmanimInfo.lat() +
                    "&longitude=" + ZmanimInfo.lng() +
                    "&current=temperature_2m,weather_code" +
                    "&hourly=temperature_2m&forecast_hours=6" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
                    "&temperature_unit=fahrenheit&timezone=auto&forecast_days=4"
                val o = JSONObject(httpGet(url))
                val cur = o.getJSONObject("current")
                val nowTemp = Math.round(cur.getDouble("temperature_2m")).toInt()
                val nowCode = cur.optInt("weather_code", 0)
                val daily = o.getJSONObject("daily")
                val times = daily.getJSONArray("time")
                val codes = daily.getJSONArray("weather_code")
                val maxs = daily.getJSONArray("temperature_2m_max")
                val mins = daily.getJSONArray("temperature_2m_min")
                val hiToday = Math.round(maxs.getDouble(0)).toInt(); val loToday = Math.round(mins.getDouble(0)).toInt()
                val days = ArrayList<Triple<String, String, String>>()
                var i = 1
                while (i < times.length() && days.size < 3) {
                    val d = LocalDate.parse(times.getString(i))
                    days.add(Triple(d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), emojiFor(codes.getInt(i)),
                        Math.round(maxs.getDouble(i)).toString() + "° / " + Math.round(mins.getDouble(i)) + "°"))
                    i++
                }
                val hours = ArrayList<Pair<String, String>>()
                val hourly = o.optJSONObject("hourly")
                if (hourly != null) {
                    val ht = hourly.getJSONArray("time"); val hv = hourly.getJSONArray("temperature_2m")
                    var k = 1
                    while (k < ht.length() && hours.size < 4) {
                        val hr = ht.getString(k).substringAfter("T").substringBefore(":").toIntOrNull() ?: 0
                        val label = when { hr == 0 -> "12 AM"; hr < 12 -> "$hr AM"; hr == 12 -> "12 PM"; else -> "${hr - 12} PM" }
                        hours.add(Pair(label, Math.round(hv.getDouble(k)).toString() + "°")); k++
                    }
                }
                runOnUiThread { showWeather(nowTemp, nowCode, hiToday, loToday, hours, days) }
            } catch (e: Exception) {
                // No connection or blocked by the device filter — retry a couple of times, then say so.
                if (attempt < 2) {
                    findViewById<View>(R.id.weatherCard).postDelayed({ fetchWeather(attempt + 1) }, 6000)
                } else {
                    runOnUiThread {
                        findViewById<TextView>(R.id.weatherNow).text = "—"
                        findViewById<TextView>(R.id.weatherIcon).text = "🌡️"
                        findViewById<TextView>(R.id.weatherDesc).text = "Weather unavailable — no connection"
                        findViewById<LinearLayout>(R.id.weatherHours).removeAllViews()
                        findViewById<LinearLayout>(R.id.weatherDays).removeAllViews()
                    }
                }
            }
        }.start()
    }

    private fun showWeather(nowTemp: Int, nowCode: Int, hi: Int, lo: Int,
                            hours: List<Pair<String, String>>, days: List<Triple<String, String, String>>) {
        findViewById<TextView>(R.id.weatherNow).text = "$nowTemp°"
        findViewById<TextView>(R.id.weatherDesc).text = descFor(nowCode) + " · H $hi° L $lo°"
        findViewById<TextView>(R.id.weatherIcon).text = emojiFor(nowCode)
        findViewById<TextView>(R.id.heroWeatherIcon).text = emojiFor(nowCode)
        findViewById<TextView>(R.id.heroTemp).text = "$nowTemp°"
        findViewById<TextView>(R.id.heroDesc).text = descFor(nowCode)
        findViewById<View>(R.id.glanceDot).visibility = View.VISIBLE
        val hrow = findViewById<LinearLayout>(R.id.weatherHours); hrow.removeAllViews()
        for ((k, h) in hours.withIndex()) {
            val cell = LinearLayout(this); cell.orientation = LinearLayout.VERTICAL; cell.gravity = Gravity.CENTER
            cell.setBackgroundResource(R.drawable.bg_hour); cell.setPadding(0, dpx(9), 0, dpx(9))
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); if (k > 0) lp.marginStart = dpx(6); cell.layoutParams = lp
            val t1 = TextView(this); t1.text = h.first; t1.setTextColor(0xFFFFFFFF.toInt()); t1.textSize = 13f; t1.setTypeface(t1.typeface, Typeface.BOLD); t1.gravity = Gravity.CENTER
            val t2 = TextView(this); t2.text = h.second; t2.setTextColor(0xFFFFFFFF.toInt()); t2.textSize = 15f; t2.setTypeface(t2.typeface, Typeface.BOLD); t2.gravity = Gravity.CENTER
            cell.addView(t1); cell.addView(t2); hrow.addView(cell)
        }
        val drow = findViewById<LinearLayout>(R.id.weatherDays); drow.removeAllViews()
        for (d in days) {
            val tv = TextView(this); tv.text = d.first + " " + d.second + "\n" + d.third
            tv.setTextColor(0xFFDBEAFE.toInt()); tv.textSize = 12f; tv.setTypeface(tv.typeface, Typeface.BOLD); tv.gravity = Gravity.CENTER
            tv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            drow.addView(tv)
        }
        findViewById<View>(R.id.weatherCard).visibility = View.VISIBLE
    }

    // In kiosk (lock task) mode, Android only opens apps on the kiosk allow-list.
    private fun kioskAllows(pkg: String): Boolean = try {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        if (am.lockTaskModeState == android.app.ActivityManager.LOCK_TASK_MODE_NONE) true
        else (getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager).isLockTaskPermitted(pkg)
    } catch (e: Exception) { true }

    private fun dpx(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun emojiFor(code: Int): String = when (code) {
        0 -> "☀️"; 1, 2 -> "🌤️"; 3 -> "☁️"; 45, 48 -> "🌫️"
        in 51..57 -> "🌦️"; in 61..67 -> "🌧️"; in 71..77 -> "🌨️"
        in 80..82 -> "🌧️"; in 85..86 -> "🌨️"; in 95..99 -> "⛈️"; else -> "🌡️"
    }

    private fun descFor(code: Int): String = when (code) {
        0 -> "Clear"; 1, 2 -> "Partly cloudy"; 3 -> "Cloudy"; 45, 48 -> "Foggy"
        in 51..57 -> "Drizzle"; in 61..67 -> "Rain"; in 71..77 -> "Snow"
        in 80..82 -> "Showers"; in 85..86 -> "Snow showers"; in 95..99 -> "Thunderstorm"; else -> "—"
    }

    // ===== UPDATE CHECKER =====
    // On launch, check version.json published with each release. If a newer build
    // exists, show the banner; tapping it downloads and installs the new APK.
    private val VERSION_URL = "https://github.com/mechelr/koshertech-hub/releases/download/latest/version.json"
    private var pendingApkUrl: String? = null

    private fun installedVersionCode(): Int {
        return try {
            val pi = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
        } catch (e: Exception) { 1 }
    }

    private fun installedVersionName(): String {
        return try { packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0" } catch (e: Exception) { "1.0" }
    }

    private fun initUpdateBar() {
        findViewById<TextView>(R.id.updateSub).text = "Version " + installedVersionName()
        findViewById<TextView>(R.id.versionLine).text = "Version " + installedVersionName() + "  ·  Check for updates"
        findViewById<View>(R.id.updateBanner).setOnClickListener {
            val url = pendingApkUrl
            if (url != null) downloadAndInstall(url)
            else { setChecking(); checkForUpdate() }
        }
        checkForUpdate()
        SelfUpdater.checkAndInstall(this, includeHub = false)   // keep KosherTech Settings up to date too
        val up = getSharedPreferences("ktupdate", Context.MODE_PRIVATE)
        if (!SelfUpdater.canInstall(this) && !up.getBoolean("asked_perm", false)) {
            up.edit().putBoolean("asked_perm", true).apply(); askInstallPermission()
        }
    }

    private fun setChecking() {
        findViewById<TextView>(R.id.versionLine).text = "Checking for updates…"
        findViewById<TextView>(R.id.updateIcon).text = "↻"
        findViewById<TextView>(R.id.updateTitle).text = "Checking for updates…"
        findViewById<View>(R.id.updateAction).visibility = View.GONE
    }

    private fun checkForUpdate() {
        Thread {
            try {
                val conn = URL(VERSION_URL + "?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection
                conn.useCaches = false
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                conn.instanceFollowRedirects = true
                val text = conn.inputStream.bufferedReader().readText()
                conn.disconnect()
                val obj = JSONObject(text)
                val remoteCode = obj.optInt("versionCode", 0)
                val remoteName = obj.optString("versionName", "")
                val apkUrl = obj.optString("url", "")
                val notes = obj.optString("notes", "")
                runOnUiThread {
                    if (remoteCode > installedVersionCode() && apkUrl.isNotBlank()) setUpdateAvailable(remoteName, apkUrl, notes)
                    else { setUpToDate(); maybeShowWhatsNew(remoteCode, notes) }
                }
            } catch (e: Exception) {
                runOnUiThread { setCheckError() }
            }
        }.start()
    }

    private fun setUpdateAvailable(versionName: String, apkUrl: String, notes: String) {
        pendingApkUrl = apkUrl
        findViewById<TextView>(R.id.updateIcon).text = "↑"
        findViewById<TextView>(R.id.updateTitle).text = "Update available — tap to install"
        findViewById<TextView>(R.id.updateSub).text = when {
            notes.isNotBlank() -> notes
            versionName.isBlank() -> "Tap to update now"
            else -> "Version " + versionName + " — tap to update"
        }
        findViewById<View>(R.id.updateAction).visibility = View.VISIBLE
        findViewById<View>(R.id.updateBanner).visibility = View.VISIBLE
        // Forced update: install by itself, no tap needed.
        if (SelfUpdater.canInstall(this)) {
            findViewById<TextView>(R.id.updateTitle).text = "Updating automatically…"
            SelfUpdater.checkAndInstall(this)
        } else {
            findViewById<TextView>(R.id.updateTitle).text = "Update ready — allow KosherTech to install updates"
        }
    }

    // After the user updates and opens the app, show once what the new version improved.
    private fun maybeShowWhatsNew(remoteCode: Int, notes: String) {
        if (notes.isBlank() || remoteCode != installedVersionCode()) return
        val p = getSharedPreferences("ktmain", Context.MODE_PRIVATE)
        if (installedVersionCode() > p.getInt("whatsnewShown", 0)) {
            p.edit().putInt("whatsnewShown", installedVersionCode()).apply()
            AlertDialog.Builder(this)
                .setTitle("What's new in v" + installedVersionName())
                .setMessage(notes)
                .setPositiveButton("Got it", null)
                .show()
        }
    }

    /** Full KosherTech OS update (only on KosherTech OS). */
    private fun checkSystemUpdate() {
        if (!SystemUpdater.supported(this)) return
        if (SystemUpdater.state == "ready") {
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle("KosherTech update ready")
                .setMessage("Restart your phone to finish the system update.")
                .setPositiveButton("Restart now") { _, _ -> SystemUpdater.restart(this) }
                .setNegativeButton("Later", null).show(); return
        }
        if (SystemUpdater.state == "downloading") { showUpdateProgress(); return }
        Thread {
            SystemUpdater.checkAndInstall(applicationContext, manual = true)
            runOnUiThread {
                if (SystemUpdater.state == "downloading") { showUpdateProgress(); return@runOnUiThread }
                val msg = when (SystemUpdater.state) {
                    "downloading" -> "Downloading KosherTech OS update in the background…"
                    "ready" -> "KosherTech OS update ready — restart to finish."
                    "uptodate" -> "KosherTech OS is up to date."
                    "error" -> "Couldn't check for a system update: " + SystemUpdater.lastError
                    else -> null
                }
                if (SystemUpdater.state == "error") {
                    androidx.appcompat.app.AlertDialog.Builder(this).setTitle("System update")
                        .setMessage("Couldn't check for a system update.\n\n" + SystemUpdater.lastError)
                        .setPositiveButton("OK", null).show()
                } else if (msg != null) Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    /** A box with a live progress bar while KosherTech OS updates. */
    private fun showUpdateProgress() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        val pct = TextView(this).apply { textSize = 28f; setTypeface(typeface, android.graphics.Typeface.BOLD) }
        val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val info = TextView(this).apply { textSize = 14f; setPadding(0, pad / 2, 0, 0) }
        box.addView(pct); box.addView(bar); box.addView(info)
        val dlg = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("KosherTech OS update").setView(box)
            .setPositiveButton("Hide", null).show()
        val h = android.os.Handler(mainLooper)
        val tick = object : Runnable {
            override fun run() {
                if (!dlg.isShowing) return
                when (SystemUpdater.state) {
                    "ready" -> { dlg.dismiss(); checkSystemUpdate(); return }
                    "error" -> { pct.text = "Stopped"; info.text = SystemUpdater.lastError; bar.progress = 0; return }
                }
                pct.text = "${SystemUpdater.percent}%"
                bar.progress = SystemUpdater.percent
                info.text = (SystemUpdater.phase.ifEmpty { "Downloading" }) + "… You can keep using your phone; this keeps going in the background."
                h.postDelayed(this, 1000)
            }
        }
        tick.run()
    }

    private var manualCheck = false

    private fun setUpToDate() {
        pendingApkUrl = null
        // The Hub is current — now make sure KosherTech Settings is current too.
        SelfUpdater.checkAndInstall(this, includeHub = false)
        if (manualCheck) {
            manualCheck = false
            Toast.makeText(this, "Hub " + installedVersionName() + " is up to date. Checking KosherTech Settings…", Toast.LENGTH_LONG).show()
        }
        findViewById<View>(R.id.updateBanner).visibility = View.GONE
        findViewById<TextView>(R.id.versionLine).text = "Version " + installedVersionName() + "  ·  You're up to date ✓"
        findViewById<TextView>(R.id.updateIcon).text = "✓"
        findViewById<TextView>(R.id.updateTitle).text = "You're on the latest version"
        findViewById<TextView>(R.id.updateSub).text = "Version " + installedVersionName() + " · tap to check again"
        findViewById<View>(R.id.updateAction).visibility = View.GONE
    }

    private fun setCheckError() {
        pendingApkUrl = null
        findViewById<View>(R.id.updateBanner).visibility = View.GONE
        findViewById<TextView>(R.id.versionLine).text = "Version " + installedVersionName() + "  ·  Check for updates"
        findViewById<TextView>(R.id.updateIcon).text = "↻"
        findViewById<TextView>(R.id.updateTitle).text = "Tap to check for updates"
        findViewById<TextView>(R.id.updateSub).text = "Version " + installedVersionName()
        findViewById<View>(R.id.updateAction).visibility = View.GONE
    }

    private fun downloadAndInstall(apkUrl: String, targetPkg: String = packageName) {
        Toast.makeText(this, if (targetPkg == packageName) "Downloading update…" else "Downloading…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val conn = URL(apkUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.instanceFollowRedirects = true
                val apk = File(getExternalFilesDir(null), targetPkg + ".apk")
                conn.inputStream.use { input -> FileOutputStream(apk).use { out -> input.copyTo(out) } }
                conn.disconnect()
                runOnUiThread {
                    if (!SelfUpdater.canInstall(this)) askInstallPermission()
                    else try {
                        SelfUpdater.install(this, apk, targetPkg)
                        Toast.makeText(this, "Installing…", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) { launchInstall(apk) }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Update failed: " + e.message, Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    // One-time: allow the Hub to install its own updates.
    private fun askInstallPermission() {
        AlertDialog.Builder(this).setTitle("Allow automatic updates")
            .setMessage("To update by itself, KosherTech needs permission to install updates. Turn on \"Allow from this source\" on the next screen, then come back.")
            .setPositiveButton("Open") { _, _ ->
                openPhoneSetting(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + packageName)))
            }.setNegativeButton("Later", null).show()
    }

    private var lastUpdateCheck = 0L

    private fun launchInstall(apk: File) {
        try {
            val uri = FileProvider.getUriForFile(this, packageName + ".fileprovider", apk)
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, "application/vnd.android.package-archive")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't open installer: " + e.message, Toast.LENGTH_LONG).show()
        }
    }

    // Re-check parental time windows every 30s so tiles gray out / unlock on time.
    private val parentalTick = android.os.Handler(android.os.Looper.getMainLooper())
    private val parentalRun = object : Runnable {
        override fun run() { adapter.notifyDataSetChanged(); refreshScreenTime(); parentalTick.postDelayed(this, 30_000) }
    }

    override fun onPause() {
        super.onPause()
        parentalTick.removeCallbacks(parentalRun)
    }

    override fun onResume() {
        super.onResume()
        adapter.notifyDataSetChanged()
        refreshScreenTime(); refreshParentalRows(); tickClock()
        DeviceOwner.tick(this); OsMode.enforce(this); applyWallpaper(); refreshProtectRow()
        refreshGuardRow(); guardLockCheck()
        if (System.currentTimeMillis() - lastUpdateCheck > 60 * 60_000) {
            lastUpdateCheck = System.currentTimeMillis()
            if (SelfUpdater.canInstall(this)) SelfUpdater.checkAndInstall(this) else checkForUpdate()
        }
        parentalTick.removeCallbacks(parentalRun)
        parentalTick.postDelayed(parentalRun, 30_000)
        // Re-sync on every foreground so dashboard changes (approved requests,
        // pushed apps, announcements) show up without a full restart.
        if (::deviceId.isInitialized) syncBackend()
    }

    private var zmanimOffset = 0
    private var zmanimManual = false

    private fun populateZmanim() {
        if (!zmanimManual) zmanimOffset = if (ZmanimInfo.afterTzeis()) 1 else 0
        findViewById<TextView>(R.id.hebrewDate).text = ZmanimInfo.hebrewDate()
        findViewById<TextView>(R.id.englishDate).text = ZmanimInfo.englishDate()
        findViewById<TextView>(R.id.zmanimLoc).text = ZmanimInfo.locationName() + "  ✎"
        findViewById<TextView>(R.id.zmanimDay).text = if (zmanimOffset == 1) "Tomorrow" else "Today"
        findViewById<TextView>(R.id.candleVal).text = ZmanimInfo.candleLighting()
        val today = ZmanimInfo.zmanimFor(0)
        updateGlanceChip()
        findViewById<TextView>(R.id.heroShkiah).text = today.firstOrNull { it.label == "Shkiah" }?.time ?: "—"
        val netzDay = if (ZmanimInfo.afterTzeis() || pastNetz(today)) 1 else 0
        findViewById<TextView>(R.id.heroNetz).text = ZmanimInfo.zmanimFor(netzDay).firstOrNull { it.label == "Netz" }?.time ?: "—"
        findViewById<TextView>(R.id.heroNetzLabel).text = if (netzDay == 1) "Netz · tomorrow" else "Netz"

        val styles = listOf(0xFFEDE9FE to 0xFF6D28D9, 0xFFFEF3C7 to 0xFFB45309, 0xFFDBEAFE to 0xFF1D4ED8,
                            0xFFD1FAE5 to 0xFF047857, 0xFFFFE4E6 to 0xFFBE123C, 0xFFCCFBF1 to 0xFF0F766E)
        val grid = findViewById<LinearLayout>(R.id.zmanimGrid)
        grid.removeAllViews()
        val list = ZmanimInfo.zmanimFor(zmanimOffset)
        var i = 0
        while (i < list.size) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(10)
            row.layoutParams = lp
            row.addView(zmanCell(list[i], styles[i % 6]))
            val sp = View(this); sp.layoutParams = LinearLayout.LayoutParams(dp(10), 1); row.addView(sp)
            if (i + 1 < list.size) row.addView(zmanCell(list[i + 1], styles[(i + 1) % 6]))
            else { val f = View(this); f.layoutParams = LinearLayout.LayoutParams(0, 1, 1f); row.addView(f) }
            grid.addView(row)
            i += 2
        }
    }

    private fun zmanCell(z: Zman, style: Pair<Long, Long>): View {
        val cell = LinearLayout(this)
        cell.orientation = LinearLayout.VERTICAL
        cell.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val bg = GradientDrawable(); bg.cornerRadius = dp(22).toFloat(); bg.setColor(style.first.toInt()); cell.background = bg
        cell.setPadding(dp(12), dp(10), dp(8), dp(10))
        val label = TextView(this); label.text = z.label; label.textSize = 13f
        label.setTextColor(style.second.toInt()); label.setTypeface(label.typeface, Typeface.BOLD)
        label.maxLines = 2
        val value = TextView(this); value.text = z.time; value.textSize = 18f
        value.setTextColor(0xFF1E1B4B.toInt())
        try { value.typeface = androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter_black) } catch (e: Exception) {}
        cell.addView(label); cell.addView(value)
        return cell
    }

    // ===== BIG CLOCK =====
    private val clockHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val clockRun = object : Runnable { override fun run() { tickClock(); clockHandler.postDelayed(this, 10_000) } }
    private fun startClock() { clockHandler.removeCallbacks(clockRun); clockHandler.post(clockRun) }
    private var lastDay = -1
    private fun minutesOf(t: String): Int = try {
        val c = java.util.Calendar.getInstance(); c.time = java.text.SimpleDateFormat("h:mm a", Locale.US).parse(t)!!
        c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
    } catch (e: Exception) { -1 }

    /** At-a-glance chip shows the next zman: Shkiah → Tzeis → tomorrow's Netz. */
    private fun updateGlanceChip() {
        val chip = findViewById<TextView>(R.id.glanceChip)
        val today = ZmanimInfo.zmanimFor(0)
        val c = java.util.Calendar.getInstance(); val now = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
        val netz = today.firstOrNull { it.label == "Netz" }?.time ?: ""
        val shk = today.firstOrNull { it.label == "Shkiah" }?.time ?: ""
        val tz = today.firstOrNull { it.label == "Tzeis" }?.time ?: ""
        chip.text = when {
            shk.isEmpty() -> ""
            now < minutesOf(netz) -> "🌅  Netz $netz"
            now < minutesOf(shk) -> "🌇  Shkiah $shk"
            now < minutesOf(tz) -> "✨  Tzeis $tz"
            else -> "🌅  Netz " + (ZmanimInfo.zmanimFor(1).firstOrNull { it.label == "Netz" }?.time ?: "") + " · tomorrow"
        }
        chip.visibility = if (chip.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun tickClock() {
        if (::adapter.isInitialized) updateGlanceChip()
        val c = java.util.Calendar.getInstance()
        var h = c.get(java.util.Calendar.HOUR); if (h == 0) h = 12
        findViewById<TextView>(R.id.clockTime).text = String.format(Locale.US, "%d:%02d", h, c.get(java.util.Calendar.MINUTE))
        findViewById<TextView>(R.id.clockAmPm).text = if (c.get(java.util.Calendar.AM_PM) == java.util.Calendar.AM) "AM" else "PM"
        val day = c.get(java.util.Calendar.DAY_OF_YEAR)
        if (day != lastDay || (!zmanimManual && ZmanimInfo.afterTzeis() != (zmanimOffset == 1))) { lastDay = day; populateZmanim() }
    }

    // ===== SWIPE PAGES: Home · My Apps · Parental Controls =====
    private val hints = arrayOf("Swipe for your apps →", "← Home  ·  Parental controls →", "← Swipe back to apps")
    private val dotColors = intArrayOf(0xFF4F46E5.toInt(), 0xFF4F46E5.toInt(), 0xFF4F46E5.toInt())
    private val dotSoft = intArrayOf(0xFFCBD5E1.toInt(), 0xFFCBD5E1.toInt(), 0xFFCBD5E1.toInt())
    private fun setupPager() {
        val pager = findViewById<SwipePager>(R.id.pager)
        pager.locked = true   // one page: just the apps (Parental Controls opens from KosherTech Settings)
        findViewById<View>(R.id.parentalBack).setOnClickListener { closeParental() }
        pager.onPage = { paintDots(it) }
        paintDots(0)
        findViewById<View>(R.id.pagerHint).setOnClickListener {
            pager.goTo(if (pager.page == 2) 1 else pager.page + 1)
        }
    }
    private fun paintDots(page: Int) {
        findViewById<TextView>(R.id.pagerHint).text = hints[page]
        val row = findViewById<LinearLayout>(R.id.dots); row.removeAllViews()
        for (i in 0 until 3) {
            val v = View(this)
            val lp = LinearLayout.LayoutParams(dp(if (i == page) 28 else 8), dp(8)); if (i > 0) lp.marginStart = dp(8)
            v.layoutParams = lp
            val g = GradientDrawable(); g.cornerRadius = dp(5).toFloat(); g.setColor(if (i == page) dotColors[page] else dotSoft[page])
            v.background = g; row.addView(v)
        }
    }

    // ===== PARENTAL CONTROLS PAGE =====
    private var lastRequests: JSONArray? = null
    private var paintingRows = false

    private fun statusLabel(st: String): String = when {
        st.equals("Approved", true) -> "✓ Approved"
        st.equals("Declined", true) -> "✕ Declined"
        else -> "⏳ Waiting"
    }

    private fun styleSwitch(sw: androidx.appcompat.widget.SwitchCompat, on: Int) {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.trackTintList = android.content.res.ColorStateList(states, intArrayOf(0xFF34C759.toInt(), 0xFFE9E9EA.toInt()))
        sw.thumbTintList = android.content.res.ColorStateList(states, intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()))
    }

    private fun setupParentalPage() {
        val swBed = findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.swBedtime)
        val swInst = findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.swInstalls)
        styleSwitch(swBed, 0xFF7C3AED.toInt()); styleSwitch(swInst, 0xFFF97316.toInt())
        refreshParentalRows()
        swBed.setOnCheckedChangeListener { _, checked ->
            if (paintingRows) return@setOnCheckedChangeListener
            refreshParentalRows()   // put it back until the PIN is entered
            requirePin { ParentalRules.setBedtime(this, checked); refreshParentalRows(); adapter.notifyDataSetChanged() }
        }
        swInst.setOnCheckedChangeListener { _, checked ->
            if (paintingRows) return@setOnCheckedChangeListener
            refreshParentalRows()
            requirePin { ParentalRules.setBlockInstalls(this, checked); refreshParentalRows() }
        }
        findViewById<View>(R.id.bedtimeText).setOnClickListener { requirePin { pickBedtime() } }
        findViewById<View>(R.id.tileAppHours).setOnClickListener { startActivity(Intent(this, ParentalActivity::class.java)) }
        findViewById<View>(R.id.tileChangePin).setOnClickListener { requirePin { createPin("Set a new PIN") {} } }
        findViewById<View>(R.id.tileRequests).setOnClickListener { showRequestsList() }
        findViewById<View>(R.id.screenCard).setOnClickListener {
            if (!ParentalRules.hasUsageAccess(this)) {
                Toast.makeText(this, "Turn on Usage access for KosherTech Hub", Toast.LENGTH_LONG).show()
                openPhoneSetting(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } else requirePin { pickLimit() }
        }
        refreshScreenTime()
    }

    private fun refreshParentalRows() {
        paintingRows = true
        findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.swBedtime).isChecked = ParentalRules.bedtimeOn(this)
        findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.swInstalls).isChecked = ParentalRules.blockInstalls(this)
        paintingRows = false
        findViewById<TextView>(R.id.bedtimeSub).text =
            ParentalRules.fmt(ParentalRules.bedStart(this)) + " – " + ParentalRules.fmt(ParentalRules.bedEnd(this))
    }

    private fun pickBedtime() {
        val s0 = ParentalRules.bedStart(this); val e0 = ParentalRules.bedEnd(this)
        android.app.TimePickerDialog(this, { _, sh, sm ->
            android.app.TimePickerDialog(this, { _, eh, em ->
                ParentalRules.setBedTimes(this, sh * 60 + sm, eh * 60 + em)
                refreshParentalRows(); adapter.notifyDataSetChanged()
            }, e0 / 60, e0 % 60, false).also { it.setTitle("Bedtime ends (morning)"); it.show() }
        }, s0 / 60, s0 % 60, false).also { it.setTitle("Bedtime starts"); it.show() }
    }

    private fun pickLimit() {
        val labels = arrayOf("No limit", "1 hour", "2 hours", "3 hours", "4 hours", "5 hours")
        val mins = intArrayOf(0, 60, 120, 180, 240, 300)
        AlertDialog.Builder(this).setTitle("Daily screen-time limit")
            .setItems(labels) { _, w -> ParentalRules.setDailyLimit(this, mins[w]); refreshScreenTime(); adapter.notifyDataSetChanged() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun fmtMins(m: Int): String = if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"

    private fun refreshScreenTime() {
        val bar = findViewById<LinearLayout>(R.id.screenBar)
        val lim = ParentalRules.dailyLimit(this)
        findViewById<TextView>(R.id.screenLimit).text = if (lim > 0) "Limit ${lim / 60}h" else "No limit"
        if (!ParentalRules.hasUsageAccess(this)) {
            findViewById<TextView>(R.id.screenTotal).text = "—"
            findViewById<View>(R.id.screenHint).visibility = View.VISIBLE
            bar.removeAllViews(); return
        }
        findViewById<View>(R.id.screenHint).visibility = View.GONE
        val u = ParentalRules.usageToday(this)
        val music = setOf("com.jtech.zemer", "app.tfs.prod", "fm.jewishmusic.application")
        var claude = 0L; var mus = 0L; var other = 0L
        for (e in ParentalRules.apps(this)) {
            val ms = u[e.pkg] ?: 0L
            when { e.pkg == "com.anthropic.claude" -> claude += ms; e.pkg in music -> mus += ms; else -> other += ms }
        }
        val total = ((claude + mus + other) / 60000L).toInt()
        findViewById<TextView>(R.id.screenTotal).text = fmtMins(total)
        // Bar is scaled to the limit (or 3 hours when there is no limit).
        val scale = (if (lim > 0) lim else 180).toLong() * 60000L
        bar.removeAllViews()
        val parts = listOf(claude to 0xFFF97316.toInt(), mus to 0xFFFACC15.toInt(), other to 0xFF34D399.toInt())
        var used = 0f
        for ((ms, col) in parts) {
            val w = (ms.toFloat() / scale).coerceAtMost(1f - used); if (w <= 0f) continue
            used += w
            val v = View(this); v.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w)
            val g = GradientDrawable(); g.setColor(col); g.cornerRadius = dp(8).toFloat(); v.background = g
            bar.addView(v)
        }
        if (used < 1f) { val rest = View(this); rest.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - used); bar.addView(rest) }
    }

    private fun showRequestsList() {
        val reqs = lastRequests
        val lines = ArrayList<String>()
        if (reqs != null) for (i in 0 until reqs.length()) {
            val r = reqs.getJSONObject(i); lines.add(r.optString("appName", "") + "  ·  " + statusLabel(r.optString("status", "Pending")))
        }
        AlertDialog.Builder(this).setTitle("App requests")
            .setMessage(if (lines.isEmpty()) "No app requests yet." else lines.joinToString("\n"))
            .setPositiveButton("OK", null).show()
    }

    // PIN gate for every parental change. No PIN yet → make one first.
    private fun requirePin(onOk: () -> Unit) {
        val pin = getSharedPreferences("ktparental", Context.MODE_PRIVATE).getString("pin", null)
        if (pin == null) { createPin("Create a parent PIN (4+ digits)", onOk); return }
        promptPin(onOk)
    }

    private fun createPin(title: String, then: () -> Unit) {
        val et = pinField()
        AlertDialog.Builder(this).setTitle(title).setView(et)
            .setPositiveButton("Save") { _, _ ->
                val p = et.text.toString()
                if (p.length >= 4) {
                    getSharedPreferences("ktparental", Context.MODE_PRIVATE).edit().putString("pin", p).apply()
                    Toast.makeText(this, "PIN saved", Toast.LENGTH_SHORT).show(); then()
                } else Toast.makeText(this, "Use at least 4 digits", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun showHelp() {
        IosUi.sheet(this, "Help & Support", "Done", { it.dismiss() }) { col, dlg ->
            IosUi.hero(this, col, R.drawable.ic_x_help, 0xFF007AFF.toInt(), "We're here to help", "Reach KosherTech any time.")
            val g = IosUi.group(this, col)
            IosUi.row(this, g, R.drawable.ic_x_chat, 0xFF34C759.toInt(), "Live Chat", sub = "Usually replies fast") {
                dlg.dismiss(); startActivity(Intent(this, ChatActivity::class.java))
            }
            fun copy(label: String, v: String) {
                try { (getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText(label, v)); Toast.makeText(this, "$label copied", Toast.LENGTH_SHORT).show() } catch (e: Exception) {}
            }
            IosUi.row(this, g, R.drawable.ic_x_pin, 0xFF34C759.toInt(), "Call Us", "(000) 000-0000") { copy("Phone number", "(000) 000-0000") }
            IosUi.row(this, g, R.drawable.ic_x_chat, 0xFF25D366.toInt(), "WhatsApp", "(000) 000-0000") { copy("WhatsApp number", "(000) 000-0000") }
            IosUi.row(this, g, R.drawable.ic_x_help, 0xFF007AFF.toInt(), "Email", "support@koshertech.com", last = true) { copy("Email", "support@koshertech.com") }
            IosUi.footer(this, col, "Your KosherTech ID: " + ktId().chunked(4).joinToString(" ") + " — have it ready when you call.")
        }.show()
    }

    // Installed -> open it. NOT installed -> ask KosherTech to add it.
    // IMPORTANT: this never opens the Play Store or any app store. Approved apps
    // are installed by KosherTech (via MDM), so the customer can never browse a store.
    private fun openOrInstall(app: AppItem) {
        if (HomeLayout.isFolder(app)) { showFolder(HomeLayout.folderName(app)); return }
        // Locked app? Require the parent PIN before opening.
        if (isLocked(app.packageName)) {
            promptPin { doOpenOrInstall(app) }
            return
        }
        doOpenOrInstall(app)
    }

    private fun doOpenOrInstall(app: AppItem) {
        if (guardLockCheck()) return
        if (!ParentalRules.state(this, app.packageName).allowed) {
            Toast.makeText(this, app.name + " is locked by Parental Controls", Toast.LENGTH_SHORT).show()
            return
        }
        if (app.internal == "calendar") { startActivity(Intent(this, CalendarActivity::class.java)); return }
        if (app.internal == "audio") { startActivity(Intent(this, AudioEditorActivity::class.java)); return }
        if (app.internal == "clock") { startActivity(Intent(this, ClockActivity::class.java)); return }
        if (app.internal == "web") {
            startActivity(Intent(this, WebAppActivity::class.java).putExtra("url", app.packageName).putExtra("title", app.name)); return
        }
        if (!kioskAllows(app.packageName) && packageManager.getLaunchIntentForPackage(app.packageName) != null) {
            AlertDialog.Builder(this).setTitle(app.name + " is installed but blocked")
                .setMessage("The kiosk settings don't allow this app yet.\n\nIn Miradore, add this package to the kiosk's allowed apps:\n\n" + app.packageName)
                .setPositiveButton("OK", null).show()
            return
        }
        val launch = packageManager.getLaunchIntentForPackage(app.packageName)
        if (launch != null) {
            startActivity(launch)   // already installed -> just open it
            return
        }
        // Play Store app not installed yet: open only that app's page in the Play Store
        // (the store stays blocked everywhere else; Guard lets it through for a few minutes).
        if (!OsMode.isSystemBuilt(this) && app.apkUrl.isBlank() && !ParentalRules.blockInstalls(this) && !app.packageName.startsWith("http") &&
            packageManager.getLaunchIntentForPackage("com.android.vending") != null) {
            try {
                GuardService.allowStoreFor(this, 3)
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + app.packageName))
                    .setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Toast.makeText(this, "Tap Install, then come back to KosherTech", Toast.LENGTH_LONG).show()
                return
            } catch (e: Exception) {}
        }
        if (app.apkUrl.isNotBlank() && !ParentalRules.blockInstalls(this)) {
            // Approved APK hosted by KosherTech -> install it directly, no Play Store.
            Toast.makeText(this, "Installing " + app.name + "…", Toast.LENGTH_SHORT).show()
            downloadAndInstall(app.apkUrl, app.packageName)
        } else {
            showInstallRequestDialog(app)   // no hosted APK yet -> safe request, no store
        }
    }

    private fun showInstallRequestDialog(app: AppItem) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_install, null)
        val dialog = customDialog(view)
        view.findViewById<TextView>(R.id.installTitle).text = "Add " + app.name
        view.findViewById<View>(R.id.closeX).setOnClickListener { dialog.dismiss() }
        view.findViewById<TextView>(R.id.primaryBtn).setOnClickListener {
            sendToInbox("Install request", app.name + " — customer asked to install it")
            Toast.makeText(this, app.name + " requested — KosherTech will add it to your device.",
                Toast.LENGTH_LONG).show()
            dialog.dismiss()
        }
        dialog.show()
    }

    // ---- Custom popup: rounded card, its own X and buttons (no default Submit/Cancel) ----
    private fun customDialog(view: View): Dialog {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(view)
        d.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val w = (resources.displayMetrics.widthPixels * 0.90).toInt()
        d.window?.setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        return d
    }

    private fun showRequestDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_request, null)
        val dialog = customDialog(view)
        view.findViewById<View>(R.id.closeX).setOnClickListener { dialog.dismiss() }
        view.findViewById<TextView>(R.id.primaryBtn).setOnClickListener {
            val appName = view.findViewById<EditText>(R.id.reqAppName).text.toString()
            val reason = view.findViewById<EditText>(R.id.reqReason).text.toString()
            sendToInbox("App request", appName + " — " + reason)
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun showLoopholeDialog() {
        var desc: EditText? = null
        IosUi.sheet(this, "Report a Loophole", "Send", { d ->
            val t = desc?.text?.toString()?.trim() ?: ""
            if (t.isEmpty()) { Toast.makeText(this, "Please describe what you found", Toast.LENGTH_SHORT).show() }
            else { sendToInbox("Loophole report", t); d.dismiss() }
        }) { col, _ ->
            IosUi.hero(this, col, R.drawable.ic_x_flag, 0xFFFF3B30.toInt(), "Found a way around the filter?", "Tell us so we can close it. Thank you for helping keep KosherTech safe.")
            IosUi.header(this, col, "What happened")
            desc = IosUi.field(this, IosUi.group(this, col, 0), "Describe the loophole…", lines = 6, last = true)
            IosUi.footer(this, col, "Include the app and the steps, if you can.")
        }.show()
    }

    private fun showRateDialog() {
        var stars = 0
        var comment: EditText? = null
        IosUi.sheet(this, "Rate KosherTech", "Send", { d ->
            if (stars == 0) Toast.makeText(this, "Tap a star to rate", Toast.LENGTH_SHORT).show()
            else { sendToInbox("Rating", "$stars stars — " + (comment?.text?.toString() ?: "")); d.dismiss() }
        }) { col, _ ->
            IosUi.hero(this, col, R.drawable.ic_x_star, 0xFFFFCC00.toInt(), "Enjoying KosherTech?", "Tap a star to rate it.")
            val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL; row.gravity = Gravity.CENTER
            val views = mutableListOf<TextView>()
            fun paint() { for ((i, v) in views.withIndex()) v.setTextColor(if (i < stars) 0xFFFF9500.toInt() else 0xFFD1D1D6.toInt()) }
            for (i in 1..5) {
                val s = TextView(this); s.text = "★"; s.textSize = 42f; s.setPadding(dp(6), 0, dp(6), 0)
                s.setOnClickListener { stars = i; paint() }; views.add(s); row.addView(s)
            }
            paint()
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(18) })
            IosUi.header(this, col, "Comments")
            comment = IosUi.field(this, IosUi.group(this, col, 0), "Anything to add? (optional)", lines = 4, last = true)
        }.show()
    }

    private fun showBuyPlanDialog() {
        IosUi.sheet(this, "Choose a Plan", null, null) { col, dlg ->
            IosUi.hero(this, col, R.drawable.ic_x_star, 0xFFFF9500.toInt(), "KosherTech Plans", "Pick the plan that fits your family.")
            val g = IosUi.group(this, col)
            for ((i, plan) in plans.withIndex()) {
                IosUi.row(this, g, R.drawable.ic_x_shield, plan.accent, plan.name + if (plan.popular) "  ·  Most Popular" else "",
                    plan.price + plan.period, sub = plan.features, last = i == plans.size - 1) {
                    dlg.dismiss(); showPaymentDialog(plan.name + " — " + plan.price + plan.period)
                }
            }
            IosUi.footer(this, col, "You can change or cancel your plan any time.")
        }.show()
    }

    // Demo card entry. Submit just shows a confirmation — no real payment happens.
    private fun showPaymentDialog(plan: String?) {
        IosUi.sheet(this, "Payment", "Submit", { d ->
            Toast.makeText(this, "Payment submitted ✓  Thank you!", Toast.LENGTH_LONG).show(); d.dismiss()
        }) { col, _ ->
            IosUi.hero(this, col, R.drawable.ic_x_card, 0xFF30B0C7.toInt(), plan ?: "Update Payment", "Enter your card details.")
            IosUi.header(this, col, "Card")
            val g = IosUi.group(this, col, 0)
            IosUi.field(this, g, "Name on card", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS)
            IosUi.field(this, g, "Card number", android.text.InputType.TYPE_CLASS_NUMBER)
            IosUi.field(this, g, "MM / YY", android.text.InputType.TYPE_CLASS_DATETIME)
            IosUi.field(this, g, "CVC", android.text.InputType.TYPE_CLASS_NUMBER, last = true)
        }.show()
    }

    // Emails the request/loophole/rating to you.
    private fun sendToInbox(kind: String, body: String) {
        val endpoint = FEEDBACK_ENDPOINT
        if (endpoint.isBlank() || endpoint.contains("PLACEHOLDER")) {
            Toast.makeText(this, "Saved. (Email delivery isn't switched on yet.)", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Sending…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val conn = URL(endpoint).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "application/json")
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                conn.instanceFollowRedirects = true
                conn.doOutput = true
                val payload = JSONObject()
                payload.put("_subject", "KosherTech Hub: " + kind)
                payload.put("type", kind)
                payload.put("message", body)
                payload.put("deviceId", if (::deviceId.isInitialized) deviceId else "")
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val ok = code in 200..399
                conn.disconnect()
                runOnUiThread {
                    Toast.makeText(this,
                        if (ok) "Sent — thank you!" else "Couldn't send (error " + code + ")",
                        Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Couldn't send: " + e.message, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
