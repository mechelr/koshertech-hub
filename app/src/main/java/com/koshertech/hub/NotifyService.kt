package com.koshertech.hub

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Gives KosherTech's own pull-down panel the phone's notifications (instead of Android's shade). */
class NotifyService : NotificationListenerService() {
    companion object {
        @Volatile var instance: NotifyService? = null
        fun component(ctx: Context) = ComponentName(ctx, NotifyService::class.java)
        fun enabled(ctx: Context): Boolean = try {
            (Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: "")
                .split(':').any { ComponentName.unflattenFromString(it) == component(ctx) }
        } catch (e: Exception) { false }
        fun current(): List<StatusBarNotification> = try {
            (instance?.activeNotifications ?: emptyArray()).filter { s ->
                val n = s.notification
                (n.flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0 &&
                    (n.extras?.getCharSequence("android.title") != null || n.extras?.getCharSequence("android.text") != null)
            }.sortedByDescending { it.postTime }
        } catch (e: Exception) { emptyList() }
        fun dismiss(key: String) { try { instance?.cancelNotification(key) } catch (e: Exception) {} }
        fun clearAll() { try { instance?.cancelAllNotifications() } catch (e: Exception) {} }
    }
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { if (instance === this) instance = null }
}
