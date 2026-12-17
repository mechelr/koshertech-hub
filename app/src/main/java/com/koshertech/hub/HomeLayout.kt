package com.koshertech.hub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The home-screen arrangement: tile order and folders, saved on the phone.
 * A folder is shown as an AppItem with internal = "folder" and packageName = "folder:<name>".
 */
object HomeLayout {
    const val FOLDER = "folder"
    private const val PFX = "folder:"
    private val DEFAULT_TOOLS = setOf("Clock", "Calculator", "Files", "Audio Editor")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("kthome", Context.MODE_PRIVATE)
    fun isFolder(a: AppItem) = a.internal == FOLDER
    fun folderName(a: AppItem) = a.packageName.removePrefix(PFX)
    fun folderItem(name: String) = AppItem(name, "Folder", PFX + name, 0, "", FOLDER)

    private fun loadOrder(ctx: Context): MutableList<String> {
        val out = mutableListOf<String>()
        try { val a = JSONArray(prefs(ctx).getString("order", "[]")); for (i in 0 until a.length()) out.add(a.getString(i)) } catch (e: Exception) {}
        return out
    }
    private fun loadFolders(ctx: Context): LinkedHashMap<String, MutableList<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        try {
            val o = JSONObject(prefs(ctx).getString("folders", "{}"))
            for (k in o.keys()) { val a = o.getJSONArray(k); out[k] = MutableList(a.length()) { a.getString(it) } }
        } catch (e: Exception) {}
        return out
    }
    private fun save(ctx: Context, order: List<String>, folders: Map<String, List<String>>) {
        val fo = JSONObject(); for ((k, v) in folders) fo.put(k, JSONArray(v))
        prefs(ctx).edit().putString("order", JSONArray(order).toString()).putString("folders", fo.toString()).apply()
    }

    /** Turns the plain app list into what the home screen shows (in saved order, with folders). */
    fun arrange(ctx: Context, apps: List<AppItem>): List<AppItem> {
        val byKey = LinkedHashMap<String, AppItem>(); for (a in apps) byKey[a.packageName] = a
        var order = loadOrder(ctx); var folders = loadFolders(ctx)
        if (!prefs(ctx).contains("order")) {
            // First run: put the small tools in a "Tools" folder.
            val tools = apps.filter { it.name in DEFAULT_TOOLS }.map { it.packageName }
            folders = LinkedHashMap(); order = mutableListOf()
            if (tools.size >= 2) folders["Tools"] = tools.toMutableList()
            var placed = false
            for (a in apps) {
                if (a.packageName in tools && tools.size >= 2) { if (!placed) { order.add(PFX + "Tools"); placed = true } }
                else order.add(a.packageName)
            }
            save(ctx, order, folders)
        }
        val inFolders = folders.values.flatten().toHashSet()
        val out = mutableListOf<AppItem>(); val used = HashSet<String>()
        for (k in order) {
            if (k.startsWith(PFX)) {
                val name = k.removePrefix(PFX)
                val members = folders[name]?.filter { byKey.containsKey(it) } ?: emptyList()
                if (members.isEmpty() || !used.add(k)) continue
                out.add(folderItem(name))
            } else if (k !in inFolders) byKey[k]?.let { if (used.add(k)) out.add(it) }
        }
        for ((k, a) in byKey) if (k !in used && k !in inFolders) out.add(a)   // new apps go at the end
        return out
    }

    fun members(ctx: Context, name: String, apps: List<AppItem>): List<AppItem> {
        val keys = loadFolders(ctx)[name] ?: return emptyList()
        val byKey = apps.associateBy { it.packageName }
        return keys.mapNotNull { byKey[it] }
    }

    fun folderNames(ctx: Context): List<String> = loadFolders(ctx).keys.toList()

    /** Saves the order exactly as shown (after dragging). */
    fun saveShown(ctx: Context, shown: List<AppItem>) = save(ctx, shown.map { it.packageName }, loadFolders(ctx))

    fun addToFolder(ctx: Context, key: String, folder: String) {
        val order = loadOrder(ctx); val folders = loadFolders(ctx)
        for (v in folders.values) v.remove(key)
        val isNew = !folders.containsKey(folder)
        folders.getOrPut(folder) { mutableListOf() }.add(key)
        val idx = order.indexOf(key)
        if (isNew) { if (idx >= 0) order[idx] = PFX + folder else order.add(PFX + folder) } else order.remove(key)
        folders.entries.removeAll { it.value.isEmpty() }
        order.removeAll { it.startsWith(PFX) && !folders.containsKey(it.removePrefix(PFX)) }
        save(ctx, order, folders)
    }

    fun removeFromFolder(ctx: Context, key: String) {
        val order = loadOrder(ctx); val folders = loadFolders(ctx)
        var from: String? = null
        for ((k, v) in folders) if (v.remove(key)) from = k
        val at = if (from != null) order.indexOf(PFX + from) else -1
        if (at >= 0) order.add(at + 1, key) else order.add(key)
        folders.entries.removeAll { it.value.isEmpty() }
        order.removeAll { it.startsWith(PFX) && !folders.containsKey(it.removePrefix(PFX)) }
        save(ctx, order, folders)
    }

    fun renameFolder(ctx: Context, old: String, new: String) {
        val n = new.trim(); if (n.isEmpty() || n == old) return
        val order = loadOrder(ctx); val folders = loadFolders(ctx)
        val v = folders.remove(old) ?: return
        val merged = folders.getOrPut(n) { mutableListOf() }; merged.addAll(v)
        val i = order.indexOf(PFX + old)
        if (i >= 0) { if (order.contains(PFX + n)) order.removeAt(i) else order[i] = PFX + n }
        save(ctx, order, folders)
    }
}
