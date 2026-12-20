package com.koshertech.hub

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** An alarm or timer went off (or the phone restarted and alarms need setting again). */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val act = intent.action ?: ""
        if (act == Intent.ACTION_BOOT_COMPLETED || act == Intent.ACTION_MY_PACKAGE_REPLACED || act == "android.intent.action.TIME_SET" ||
            act == Intent.ACTION_TIMEZONE_CHANGED) {
            ClockStore.rescheduleAll(ctx); OsMode.enforce(ctx)
            // Startup routine: look for KosherTech updates and install them silently.
            if (act == Intent.ACTION_BOOT_COMPLETED) {
                val pr = goAsync()
                Thread { try { Thread.sleep(20_000); SelfUpdater.checkAndInstall(ctx.applicationContext, includeHub = true); SystemUpdater.checkAndInstall(ctx.applicationContext) } catch (e: Exception) {} finally { pr.finish() } }.start()
            }
            return
        }

        val id = intent.getIntExtra("id", 0)
        val kind = intent.getStringExtra("kind") ?: "alarm"
        var label = intent.getStringExtra("label") ?: "Alarm"
        if (kind == "timer") {
            ClockStore.cancelTimer(ctx); label = "Timer"
        } else {
            val realId = if (id >= ClockStore.SNOOZE_BASE) id - ClockStore.SNOOZE_BASE else id
            ClockStore.find(ctx, realId)?.let { al ->
                label = al.label
                if (id < ClockStore.SNOOZE_BASE) {
                    if (al.days == 0) { al.enabled = false; ClockStore.upsert(ctx, al) } else ClockStore.schedule(ctx, al)
                }
            }
        }
        ring(ctx, if (id >= ClockStore.SNOOZE_BASE) id - ClockStore.SNOOZE_BASE else id, kind, label)
    }

    companion object {
        fun ring(ctx: Context, id: Int, kind: String, label: String) {
            val open = Intent(ctx, AlarmRingActivity::class.java).putExtra("id", id).putExtra("kind", kind).putExtra("label", label)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            // Full-screen notification (shows over the lock screen) + open the ringing screen right away.
            try {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel("ktalarm") == null) {
                    val ch = NotificationChannel("ktalarm", "Alarms", NotificationManager.IMPORTANCE_HIGH)
                    ch.setSound(null, null); nm.createNotificationChannel(ch)
                }
                val pi = PendingIntent.getActivity(ctx, 77, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                @Suppress("DEPRECATION")
                val b = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(ctx, "ktalarm") else android.app.Notification.Builder(ctx)
                b.setSmallIcon(R.drawable.ic_a_clock).setContentTitle(if (kind == "timer") "Timer" else label)
                    .setContentText(if (kind == "timer") "Time's up" else "Alarm").setCategory(android.app.Notification.CATEGORY_ALARM)
                    .setFullScreenIntent(pi, true).setContentIntent(pi).setOngoing(true)
                nm.notify(4242, b.build())
            } catch (e: Exception) {}
            try { ctx.startActivity(open) } catch (e: Exception) {}
        }
    }
}
