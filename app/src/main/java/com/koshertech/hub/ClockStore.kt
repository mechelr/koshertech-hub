package com.koshertech.hub

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Saved alarms, world clocks, timer and stopwatch for the KosherTech Clock. */
data class Alarm(
    var id: Int, var hour: Int, var minute: Int, var enabled: Boolean = true,
    var days: Int = 0,               // bit 0 = Sunday … bit 6 = Saturday; 0 = once
    var label: String = "Alarm", var snooze: Boolean = true
)

object ClockStore {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ktclock", Context.MODE_PRIVATE)
    const val TIMER_ID = 900_001
    const val SNOOZE_BASE = 500_000

    // ---------------- alarms ----------------
    fun alarms(ctx: Context): MutableList<Alarm> {
        val out = mutableListOf<Alarm>()
        try {
            val a = JSONArray(prefs(ctx).getString("alarms", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Alarm(o.getInt("id"), o.getInt("h"), o.getInt("m"), o.optBoolean("on", true), o.optInt("days", 0),
                    o.optString("label", "Alarm"), o.optBoolean("snooze", true)))
            }
        } catch (e: Exception) {}
        return out.sortedWith(compareBy({ it.hour }, { it.minute })).toMutableList()
    }

    fun saveAlarms(ctx: Context, list: List<Alarm>) {
        val a = JSONArray()
        for (x in list) a.put(JSONObject().put("id", x.id).put("h", x.hour).put("m", x.minute).put("on", x.enabled)
            .put("days", x.days).put("label", x.label).put("snooze", x.snooze))
        prefs(ctx).edit().putString("alarms", a.toString()).apply()
    }

    fun newId(ctx: Context): Int {
        val n = prefs(ctx).getInt("next_id", 1); prefs(ctx).edit().putInt("next_id", n + 1).apply(); return n
    }

    fun find(ctx: Context, id: Int) = alarms(ctx).firstOrNull { it.id == id }

    fun upsert(ctx: Context, al: Alarm) {
        val l = alarms(ctx); l.removeAll { it.id == al.id }; l.add(al); saveAlarms(ctx, l); schedule(ctx, al)
    }

    fun delete(ctx: Context, id: Int) {
        val l = alarms(ctx); l.removeAll { it.id == id }; saveAlarms(ctx, l); cancel(ctx, id)
    }

    /** Next time this alarm should ring. */
    fun nextTime(al: Alarm, from: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance(); c.timeInMillis = from
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        c.set(Calendar.HOUR_OF_DAY, al.hour); c.set(Calendar.MINUTE, al.minute)
        if (c.timeInMillis <= from) c.add(Calendar.DAY_OF_YEAR, 1)
        if (al.days != 0) {
            for (i in 0 until 8) {
                val dow = c.get(Calendar.DAY_OF_WEEK) - 1   // 0 = Sunday
                if (al.days and (1 shl dow) != 0) break
                c.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return c.timeInMillis
    }

    private fun pending(ctx: Context, id: Int, kind: String, label: String = ""): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).setAction("com.koshertech.hub.ALARM_" + id)
            .putExtra("id", id).putExtra("kind", kind).putExtra("label", label)
        val f = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        return PendingIntent.getBroadcast(ctx, id, i, f)
    }

    private fun setAt(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val show = PendingIntent.getActivity(ctx, 1, Intent(ctx, ClockActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try { am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi) }
        catch (e: SecurityException) {
            try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } catch (x: Exception) { am.set(AlarmManager.RTC_WAKEUP, at, pi) }
        }
    }

    fun schedule(ctx: Context, al: Alarm) {
        cancel(ctx, al.id)
        if (al.enabled) setAt(ctx, nextTime(al), pending(ctx, al.id, "alarm", al.label))
    }

    fun cancel(ctx: Context, id: Int) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pending(ctx, id, "alarm"))
        am.cancel(pending(ctx, SNOOZE_BASE + id, "alarm"))
    }

    fun rescheduleAll(ctx: Context) { for (a in alarms(ctx)) schedule(ctx, a); restoreTimer(ctx) }

    fun snooze(ctx: Context, id: Int, label: String) {
        setAt(ctx, System.currentTimeMillis() + 9 * 60_000L, pending(ctx, SNOOZE_BASE + id, "alarm", label))
    }

    // ---------------- timer ----------------
    fun timerEnd(ctx: Context) = prefs(ctx).getLong("timer_end", 0)
    fun timerPausedLeft(ctx: Context) = prefs(ctx).getLong("timer_left", 0)
    fun timerTotal(ctx: Context) = prefs(ctx).getLong("timer_total", 0)

    fun startTimer(ctx: Context, ms: Long, total: Long = ms) {
        val end = System.currentTimeMillis() + ms
        prefs(ctx).edit().putLong("timer_end", end).putLong("timer_left", 0).putLong("timer_total", total).apply()
        setAt(ctx, end, pending(ctx, TIMER_ID, "timer", "Timer"))
    }
    fun pauseTimer(ctx: Context) {
        val left = (timerEnd(ctx) - System.currentTimeMillis()).coerceAtLeast(0)
        prefs(ctx).edit().putLong("timer_end", 0).putLong("timer_left", left).apply()
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(ctx, TIMER_ID, "timer"))
    }
    fun cancelTimer(ctx: Context) {
        prefs(ctx).edit().putLong("timer_end", 0).putLong("timer_left", 0).putLong("timer_total", 0).apply()
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(ctx, TIMER_ID, "timer"))
    }
    private fun restoreTimer(ctx: Context) {
        val end = timerEnd(ctx)
        if (end > System.currentTimeMillis()) setAt(ctx, end, pending(ctx, TIMER_ID, "timer", "Timer"))
    }

    // ---------------- stopwatch ----------------
    fun swStart(ctx: Context) = prefs(ctx).getLong("sw_start", 0)          // 0 = not running
    fun swAccum(ctx: Context) = prefs(ctx).getLong("sw_acc", 0)
    fun swElapsed(ctx: Context): Long { val s = swStart(ctx); return swAccum(ctx) + if (s > 0) System.currentTimeMillis() - s else 0 }
    fun swLaps(ctx: Context): MutableList<Long> {
        val out = mutableListOf<Long>()
        try { val a = JSONArray(prefs(ctx).getString("sw_laps", "[]")); for (i in 0 until a.length()) out.add(a.getLong(i)) } catch (e: Exception) {}
        return out
    }
    fun swSet(ctx: Context, start: Long, acc: Long, laps: List<Long>) {
        prefs(ctx).edit().putLong("sw_start", start).putLong("sw_acc", acc).putString("sw_laps", JSONArray(laps).toString()).apply()
    }

    // ---------------- world clock ----------------
    fun zones(ctx: Context): MutableList<String> {
        val s = prefs(ctx).getString("zones", null) ?: return mutableListOf("America/New_York", "Asia/Jerusalem")
        return s.split("|").filter { it.isNotBlank() }.toMutableList()
    }
    fun saveZones(ctx: Context, z: List<String>) = prefs(ctx).edit().putString("zones", z.joinToString("|")).apply()
}
