package com.koshertech.hub

import android.app.NotificationManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The ringing screen: big time, label, Snooze and Stop (Apple style). */
class AlarmRingActivity : AppCompatActivity() {
    private var player: MediaPlayer? = null
    private var vib: Vibrator? = null
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.statusBarColor = Color.BLACK; window.navigationBarColor = Color.BLACK

        val id = intent.getIntExtra("id", 0)
        val kind = intent.getStringExtra("kind") ?: "alarm"
        val label = intent.getStringExtra("label") ?: "Alarm"

        val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL; root.gravity = Gravity.CENTER_HORIZONTAL
        root.setBackgroundColor(Color.BLACK); root.setPadding(dp(24), dp(90), dp(24), dp(48))
        val t = TextView(this); t.text = SimpleDateFormat("h:mm", Locale.US).format(Date()); t.textSize = 86f
        t.setTextColor(Color.WHITE); t.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        root.addView(t)
        val l = TextView(this); l.text = if (kind == "timer") "Timer" else label; l.textSize = 24f; l.setTextColor(0xFFEBEBF5.toInt())
        l.setPadding(0, dp(6), 0, 0); root.addView(l)
        root.addView(android.view.View(this), LinearLayout.LayoutParams(1, 0, 1f))

        fun pill(text: String, fill: Int, fg: Int, click: () -> Unit) = TextView(this).apply {
            this.text = text; textSize = 22f; gravity = Gravity.CENTER; setTextColor(fg); setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply { setColor(fill); cornerRadius = dp(40).toFloat() }
            setPadding(0, dp(22), 0, dp(22)); setOnClickListener { click() }
        }
        val snoozeOk = kind != "timer" && (ClockStore.find(this, id)?.snooze ?: true)
        if (snoozeOk) root.addView(pill("Snooze", 0xFFFF9F0A.toInt(), Color.BLACK) {
            ClockStore.snooze(this, id, label); finishRinging()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(pill("Stop", 0xFF2C2C2E.toInt(), Color.WHITE) { finishRinging() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(16) })
        setContentView(root)
        startSound()
    }

    private fun startSound() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@AlarmRingActivity, uri); isLooping = true; prepare(); start()
            }
        } catch (e: Exception) {}
        try {
            vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            val pattern = longArrayOf(0, 600, 600)
            if (Build.VERSION.SDK_INT >= 26) vib?.vibrate(VibrationEffect.createWaveform(pattern, 0)) else @Suppress("DEPRECATION") vib?.vibrate(pattern, 0)
        } catch (e: Exception) {}
    }

    private fun finishRinging() {
        try { player?.stop(); player?.release() } catch (e: Exception) {}
        player = null
        try { vib?.cancel() } catch (e: Exception) {}
        try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(4242) } catch (e: Exception) {}
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { /* use Stop or Snooze */ }

    override fun onDestroy() {
        try { player?.release() } catch (e: Exception) {}
        try { vib?.cancel() } catch (e: Exception) {}
        super.onDestroy()
    }
}
