package com.koshertech.hub

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/** Lets the Hub become the phone's device owner (set once by ADB right after a factory reset). */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) { DeviceOwner.apply(context) }
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) { DeviceOwner.apply(context) }
}
