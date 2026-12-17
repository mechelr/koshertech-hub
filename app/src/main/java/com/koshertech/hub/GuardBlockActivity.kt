package com.koshertech.hub

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** The black page shown over anything KosherTech Guard doesn't allow. */
class GuardBlockActivity : AppCompatActivity() {

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK; window.navigationBarColor = Color.BLACK
        render()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); render() }

    private fun button(text: String, fill: Int, fg: Int, stroke: Int, click: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 17f; gravity = Gravity.CENTER; setTextColor(fg); setTypeface(typeface, Typeface.BOLD)
        background = GradientDrawable().apply { setColor(fill); cornerRadius = dp(28).toFloat(); if (stroke != 0) setStroke(dp(2), stroke) }
        setPadding(dp(16), dp(16), dp(16), dp(16)); isClickable = true; setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(12) }
    }

    private fun render() {
        val name = intent.getStringExtra("name") ?: "This"
        val pkg = intent.getStringExtra("pkg") ?: ""
        val locked = intent.getBooleanExtra("locked", false)

        val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL; root.gravity = Gravity.CENTER
        root.setBackgroundColor(Color.BLACK); root.setPadding(dp(28), dp(28), dp(28), dp(28))

        val logo = ImageView(this); logo.setImageResource(R.drawable.ic_logo)
        logo.layoutParams = LinearLayout.LayoutParams(dp(72), dp(72)).also { it.gravity = Gravity.CENTER_HORIZONTAL }
        root.addView(logo)

        val title = TextView(this); title.textSize = 24f; title.setTextColor(Color.WHITE); title.gravity = Gravity.CENTER
        title.setTypeface(title.typeface, Typeface.BOLD); title.setPadding(0, dp(22), 0, dp(8))
        title.text = if (locked) "$name is locked right now" else "This isn't available"
        root.addView(title)

        val sub = TextView(this); sub.textSize = 15f; sub.setTextColor(0xFF94A3B8.toInt()); sub.gravity = Gravity.CENTER
        sub.text = if (locked) "Parental Controls has locked this app for now."
                   else "$name is not approved on your KosherTech phone.\nYou can ask KosherTech to approve it."
        sub.setPadding(0, 0, 0, dp(22))
        root.addView(sub)

        root.addView(button("Go home", Color.WHITE, Color.BLACK, 0) { goHome() })
        if (!locked) root.addView(button("Request access", Color.BLACK, Color.WHITE, Color.WHITE) {
            startActivity(Intent(this, MainActivity::class.java)
                .putExtra("guard_request_name", name).putExtra("guard_request_pkg", pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
        })

        val foot = TextView(this); foot.text = "KosherTech Guard"; foot.textSize = 12f
        foot.setTextColor(0xFF475569.toInt()); foot.gravity = Gravity.CENTER; foot.setPadding(0, dp(30), 0, 0)
        root.addView(foot)
        setContentView(root)
    }

    private fun goHome() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { goHome() }      // never go "back" into the blocked app
}
