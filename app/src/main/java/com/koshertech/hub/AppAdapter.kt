package com.koshertech.hub

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class AppAdapter(
    initial: List<AppItem>,
    private val onOpen: (AppItem) -> Unit
) : RecyclerView.Adapter<AppAdapter.VH>() {

    private var all = initial.toMutableList()
    private var shown = all.toMutableList()

    /** Big white two-across tiles (home screen) instead of small icons. */
    var big = false

    /** Edit mode: tiles wiggle, can be dragged, and a tap opens the tile menu. */
    var editMode = false
        set(v) { field = v; notifyDataSetChanged() }
    var onLongPress: ((AppItem) -> Unit)? = null
    var onEditTap: ((AppItem) -> Unit)? = null
    /** Apps inside a folder (for its 2×2 preview). */
    var folderMembers: ((String) -> List<AppItem>)? = null

    fun shownItems(): List<AppItem> = shown
    fun move(from: Int, to: Int) {
        if (from !in shown.indices || to !in shown.indices) return
        val it = shown.removeAt(from); shown.add(to, it); all = shown.toMutableList()
        notifyItemMoved(from, to)
    }

    // Replace the whole app list (used when the backend pushes apps).
    fun setApps(newList: List<AppItem>) {
        all = newList.toMutableList()
        shown = all.toMutableList()
        notifyDataSetChanged()
    }

    fun allApps(): List<AppItem> = all

    fun filter(query: String) {
        val q = query.trim().lowercase()
        shown = if (q.isEmpty()) all.toMutableList()
        else all.filter {
            it.name.lowercase().contains(q) || it.category.lowercase().contains(q)
        }.toMutableList()
        notifyDataSetChanged()
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val folderGrid: android.widget.GridLayout = view.findViewById(R.id.folderGrid)
        val icon: View = view.findViewById(R.id.icon)
        val appIcon: android.widget.ImageView = view.findViewById(R.id.appIcon)
        val iconLetter: TextView = view.findViewById(R.id.iconLetter)
        val name: TextView = view.findViewById(R.id.name)
        val category: TextView = view.findViewById(R.id.category)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(if (big) R.layout.item_app_big else R.layout.item_app_grid, parent, false)
        // Gentle press animation.
        val sla = android.animation.StateListAnimator()
        fun anim(sc: Float) = android.animation.AnimatorSet().apply {
            playTogether(android.animation.ObjectAnimator.ofFloat(view, "scaleX", sc), android.animation.ObjectAnimator.ofFloat(view, "scaleY", sc))
            duration = 110
        }
        sla.addState(intArrayOf(android.R.attr.state_pressed), anim(0.9f))
        sla.addState(intArrayOf(), anim(1f))
        view.stateListAnimator = sla
        return VH(view)
    }

    private fun miniIcon(ctx: android.content.Context, a: AppItem, px: Int): View {
        val real = if (a.internal.isEmpty()) try { ctx.packageManager.getApplicationIcon(a.packageName) } catch (e: Exception) { null } else null
        val iv = android.widget.ImageView(ctx)
        val lp = android.widget.GridLayout.LayoutParams(); lp.width = px; lp.height = px
        val m = (2 * ctx.resources.displayMetrics.density).toInt(); lp.setMargins(m, m, m, m); iv.layoutParams = lp
        if (real != null) iv.setImageDrawable(real)
        else {
            iv.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(AppStyle.tone(AppStyle.color(a))) }
            val ic = AppStyle.icon(a); if (ic != 0) { iv.setImageResource(ic); iv.setColorFilter(AppStyle.color(a)); val p = px / 5; iv.setPadding(p, p, p, p) }
        }
        return iv
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val app = shown[position]
        val ctx = holder.itemView.context
        holder.name.text = app.name
        holder.itemView.rotation = if (editMode) (if (position % 2 == 0) -1.6f else 1.6f) else 0f
        holder.itemView.setOnLongClickListener { onLongPress?.invoke(app); true }

        // ----- folder tile: white square with a 2x2 preview of its apps -----
        if (HomeLayout.isFolder(app)) {
            val d0 = holder.icon.background.mutate() as GradientDrawable
            d0.setColor(0xFFF1F3F4.toInt())
            holder.appIcon.visibility = View.GONE; holder.iconLetter.visibility = View.GONE
            holder.folderGrid.visibility = View.VISIBLE; holder.folderGrid.removeAllViews()
            val px = ((if (big) 26 else 17) * ctx.resources.displayMetrics.density).toInt()
            for (m in (folderMembers?.invoke(HomeLayout.folderName(app)) ?: emptyList()).take(4)) holder.folderGrid.addView(miniIcon(ctx, m, px))
            holder.category.visibility = View.GONE
            holder.itemView.alpha = 1f
            holder.itemView.setOnClickListener { if (editMode) onEditTap?.invoke(app) else onOpen(app) }
            return
        }
        holder.folderGrid.visibility = View.GONE
        val d = holder.icon.background.mutate() as GradientDrawable
        val installed = app.internal.isNotEmpty() || ctx.packageManager.getLaunchIntentForPackage(app.packageName) != null
        // The app's REAL icon, read from the phone (same icon the normal launcher shows).
        val real = if (app.internal.isEmpty() && installed)
            try { ctx.packageManager.getApplicationIcon(app.packageName) } catch (e: Exception) { null } else null
        val lp = holder.appIcon.layoutParams
        holder.appIcon.clearColorFilter()
        if (real != null) {
            d.setColor(0x00000000)
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT; lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            holder.appIcon.layoutParams = lp
            holder.appIcon.setImageDrawable(real); holder.appIcon.visibility = View.VISIBLE
            holder.iconLetter.visibility = View.GONE
        } else {
            // Not installed yet (or built into the Hub): Google-style tonal circle with a colored icon.
            d.setColor(AppStyle.tone(AppStyle.color(app)))
            val px = ((if (big) 38 else 28) * ctx.resources.displayMetrics.density).toInt()
            lp.width = px; lp.height = px; holder.appIcon.layoutParams = lp
            val ic = AppStyle.icon(app)
            if (ic != 0) {
                holder.appIcon.setImageResource(ic); holder.appIcon.visibility = View.VISIBLE
                holder.appIcon.setColorFilter(AppStyle.color(app))
                holder.iconLetter.visibility = View.GONE
            } else {
                holder.appIcon.visibility = View.GONE
                holder.iconLetter.visibility = View.VISIBLE; holder.iconLetter.text = app.name.take(1)
                holder.iconLetter.setTextColor(AppStyle.color(app))
            }
        }

        // Small line under the name only when it matters: not installed yet, or locked.
        holder.category.visibility = if (installed) View.GONE else View.VISIBLE
        holder.category.text = "INSTALL"
        holder.category.setTextColor(0xFF7C3AED.toInt())

        // Parental Controls: locked apps turn gray and can't be opened.
        val st = ParentalRules.state(ctx, app.packageName)
        if (!st.allowed) {
            holder.itemView.alpha = 0.6f
            if (real != null) {
                val cm = android.graphics.ColorMatrix(); cm.setSaturation(0f)
                holder.appIcon.colorFilter = android.graphics.ColorMatrixColorFilter(cm)   // gray out the real icon
            } else d.setColor(0xFFCBD5E1.toInt())
            holder.category.visibility = View.VISIBLE
            holder.category.text = "\uD83D\uDD12 " + (if (st.label == "Blocked") "LOCKED" else st.label.uppercase())
            holder.category.setTextColor(0xFF64748B.toInt())
            holder.itemView.setOnClickListener {
                if (editMode) { onEditTap?.invoke(app); return@setOnClickListener }
                val extra = if (st.label.startsWith("Opens")) " · " + st.label.lowercase() else ""
                android.widget.Toast.makeText(ctx, app.name + " is locked by Parental Controls" + extra,
                    android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        holder.itemView.alpha = 1f

        // The whole tile opens (or installs) the app; in edit mode it opens the tile menu.
        holder.itemView.setOnClickListener { if (editMode) onEditTap?.invoke(app) else onOpen(app) }
    }

    override fun getItemCount() = shown.size
}

// Colors and line icons for app tiles (also used by Parental Controls).
object AppStyle {
    private val icons = mapOf(
        "com.anthropic.claude" to R.drawable.ic_a_claude,
        "fm.jewishmusic.application" to R.drawable.ic_a_music,
        "com.jtech.zemer" to R.drawable.ic_a_pulse,
        "app.tfs.prod" to R.drawable.ic_a_play,
        "com.shulert" to R.drawable.ic_a_shul,
        "com.google.android.dialer" to R.drawable.ic_a_phone,
        "org.fossify.camera" to R.drawable.ic_a_camera,
        "org.fossify.gallery" to R.drawable.ic_a_gallery,
        "org.fossify.filemanager" to R.drawable.ic_a_folder,
        "com.koshertech.hub.audio" to R.drawable.ic_a_wave,
        "com.google.android.contacts" to R.drawable.ic_a_contacts,
        "com.koshertech.settings" to R.drawable.ic_a_settings,
        "com.koshertech.hub.calendar" to R.drawable.ic_a_calendar,
        "com.koshertech.hub.clock" to R.drawable.ic_a_clock,
        "org.fossify.clock" to R.drawable.ic_a_clock, "com.google.android.deskclock" to R.drawable.ic_a_clock, "com.android.deskclock" to R.drawable.ic_a_clock,
        "org.fossify.math" to R.drawable.ic_a_calc, "com.google.android.calculator" to R.drawable.ic_a_calc, "com.android.calculator2" to R.drawable.ic_a_calc
    )
    fun icon(app: AppItem): Int = icons[app.packageName] ?: 0
    fun icon(pkg: String): Int = icons[pkg] ?: 0
    /** Light tonal version of a color (Google style backgrounds). */
    fun tone(c: Int): Int {
        val r = (c shr 16 and 0xFF); val g = (c shr 8 and 0xFF); val b = (c and 0xFF)
        fun mix(x: Int) = (x + (255 - x) * 0.84).toInt()
        return (0xFF shl 24) or (mix(r) shl 16) or (mix(g) shl 8) or mix(b)
    }
    fun color(app: AppItem): Int = if (app.color == 0xFFFFFFFF.toInt() || app.color == 0) 0xFF64748B.toInt() else app.color
}
