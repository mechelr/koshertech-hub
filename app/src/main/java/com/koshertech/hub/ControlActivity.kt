package com.koshertech.hub

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/** KosherTech's pull-down panel, opened from the top of the screen anywhere on the phone. */
class ControlActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        overridePendingTransition(0, 0)
        ControlCenter.show(this, onWallpaper = {
            pickingWallpaper = true
            Wallpapers.showPicker(this, onClose = { finishQuiet() }) {
                Toast.makeText(this, "Wallpaper changed", Toast.LENGTH_SHORT).show()
            }
        }, onDismiss = { if (!pickingWallpaper) finishQuiet() })
    }
    private var pickingWallpaper = false
    private fun finishQuiet() { finish(); overridePendingTransition(0, 0) }
    override fun onPause() { super.onPause(); if (isFinishing) overridePendingTransition(0, 0) }
}
