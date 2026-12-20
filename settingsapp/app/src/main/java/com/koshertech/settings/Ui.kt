package com.koshertech.settings

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat

/** Small helpers that build screens in the style of Apple's Settings (sheets, groups, rows, fields). */
object Ui {
    const val BG = 0xFFF2F2F7.toInt()
    const val CARD = 0xFFFFFFFF.toInt()
    const val TEXT = 0xFF000000.toInt()
    const val SUB = 0xFF8E8E93.toInt()
    const val LINE = 0xFFD1D1D6.toInt()
    const val BLUE = 0xFF007AFF.toInt()

    private fun dp(a: Activity, v: Int) = (v * a.resources.displayMetrics.density).toInt()

    /** A sheet that slides up: Cancel · Title · Action. Build its content into the given column. */
    fun sheet(a: Activity, title: String, action: String?, onAction: ((Dialog) -> Unit)?, build: (LinearLayout, Dialog) -> Unit): Dialog {
        val dlg = Dialog(a); dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val outer = LinearLayout(a); outer.orientation = LinearLayout.VERTICAL
        outer.background = GradientDrawable().apply {
            setColor(BG); val r = dp(a, 14).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        val grab = View(a); grab.background = GradientDrawable().apply { setColor(0x40000000); cornerRadius = dp(a, 3).toFloat() }
        outer.addView(grab, LinearLayout.LayoutParams(dp(a, 36), dp(a, 5)).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.topMargin = dp(a, 7) })
        val nav = FrameLayout(a); nav.setPadding(dp(a, 16), dp(a, 8), dp(a, 16), dp(a, 8))
        val cancel = TextView(a); cancel.text = "Cancel"; cancel.textSize = 17f; cancel.setTextColor(BLUE)
        cancel.setOnClickListener { dlg.dismiss() }
        nav.addView(cancel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL))
        val t = TextView(a); t.text = title; t.textSize = 17f; t.setTextColor(TEXT); t.setTypeface(t.typeface, Typeface.BOLD)
        nav.addView(t, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        if (action != null) {
            val act = TextView(a); act.text = action; act.textSize = 17f; act.setTextColor(BLUE); act.setTypeface(act.typeface, Typeface.BOLD)
            act.setOnClickListener { onAction?.invoke(dlg) }
            nav.addView(act, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
        }
        outer.addView(nav, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 48)))
        val sv = ScrollView(a); val col = LinearLayout(a); col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(a, 16), dp(a, 4), dp(a, 16), dp(a, 36)); sv.addView(col)
        outer.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        build(col, dlg)
        dlg.setContentView(outer)
        dlg.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setGravity(Gravity.BOTTOM)
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (a.resources.displayMetrics.heightPixels * 0.92f).toInt())
            w.setWindowAnimations(android.R.style.Animation_InputMethod)
            w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        return dlg
    }

    /** Big centered icon + title + text at the top of a sheet. */
    fun hero(a: Activity, col: LinearLayout, iconRes: Int, color: Int, title: String, text: String) {
        val f = FrameLayout(a); f.background = GradientDrawable().apply { setColor(color); cornerRadius = dp(a, 18).toFloat() }
        val iv = ImageView(a); iv.setImageResource(iconRes); iv.setColorFilter(Color.WHITE)
        f.addView(iv, FrameLayout.LayoutParams(dp(a, 38), dp(a, 38), Gravity.CENTER))
        col.addView(f, LinearLayout.LayoutParams(dp(a, 72), dp(a, 72)).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.topMargin = dp(a, 14) })
        val t = TextView(a); t.text = title; t.textSize = 24f; t.setTextColor(TEXT); t.setTypeface(t.typeface, Typeface.BOLD); t.gravity = Gravity.CENTER
        t.setPadding(0, dp(a, 12), 0, dp(a, 4)); col.addView(t)
        val s = TextView(a); s.text = text; s.textSize = 15f; s.setTextColor(SUB); s.gravity = Gravity.CENTER
        s.setPadding(dp(a, 12), 0, dp(a, 12), 0); col.addView(s)
    }

    fun header(a: Activity, col: LinearLayout, text: String) {
        val h = TextView(a); h.text = text.uppercase(); h.textSize = 13f; h.setTextColor(SUB)
        h.setPadding(dp(a, 16), dp(a, 24), dp(a, 16), dp(a, 7)); col.addView(h)
    }

    fun footer(a: Activity, col: LinearLayout, text: String) {
        val f = TextView(a); f.text = text; f.textSize = 13f; f.setTextColor(SUB)
        f.setPadding(dp(a, 16), dp(a, 7), dp(a, 16), 0); col.addView(f)
    }

    fun group(a: Activity, col: LinearLayout, topMargin: Int = 24): LinearLayout {
        val g = LinearLayout(a); g.orientation = LinearLayout.VERTICAL
        g.background = GradientDrawable().apply { setColor(CARD); cornerRadius = dp(a, 26).toFloat() }
        g.setPadding(0, dp(a, 4), 0, dp(a, 4)); g.clipToOutline = true
        col.addView(g, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(a, topMargin) })
        return g
    }

    private fun sep(a: Activity, g: LinearLayout, inset: Int) {
        g.addView(View(a).apply { setBackgroundColor(LINE) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1) / 2)).also { it.marginStart = dp(a, inset) })
    }

    /** A Settings row: colored square icon, title, optional small text under it, value, chevron. */
    fun row(a: Activity, g: LinearLayout, iconRes: Int?, color: Int, title: String, value: String = "", sub: String? = null,
            chevron: Boolean = true, last: Boolean = false, titleColor: Int = TEXT, onClick: (() -> Unit)? = null): LinearLayout {
        val r = LinearLayout(a); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(a, 16), dp(a, 9), dp(a, 16), dp(a, 9)); r.minimumHeight = dp(a, 52)
        r.background = RippleDrawable(ColorStateList.valueOf(0x22000000), ColorDrawable(CARD), null)
        if (iconRes != null) {
            val ic = FrameLayout(a); ic.background = GradientDrawable().apply { setColor(color); cornerRadius = dp(a, 8).toFloat() }
            val iv = ImageView(a); iv.setImageResource(iconRes); iv.setColorFilter(Color.WHITE)
            ic.addView(iv, FrameLayout.LayoutParams(dp(a, 19), dp(a, 19), Gravity.CENTER))
            r.addView(ic, LinearLayout.LayoutParams(dp(a, 31), dp(a, 31)).also { it.marginEnd = dp(a, 15) })
        }
        val tc = LinearLayout(a); tc.orientation = LinearLayout.VERTICAL
        val t = TextView(a); t.text = title; t.textSize = 17f; t.setTextColor(titleColor); tc.addView(t)
        if (sub != null) { val s = TextView(a); s.text = sub; s.textSize = 13f; s.setTextColor(SUB); tc.addView(s) }
        r.addView(tc, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (value.isNotEmpty()) { val v = TextView(a); v.text = value; v.textSize = 17f; v.setTextColor(SUB); v.setPadding(dp(a, 8), 0, dp(a, 6), 0); r.addView(v) }
        if (chevron) { val c = TextView(a); c.text = "›"; c.textSize = 24f; c.setTextColor(0xFFC4C4C7.toInt()); r.addView(c) }
        if (onClick != null) r.setOnClickListener { onClick() }
        g.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (!last) sep(a, g, if (iconRes != null) 62 else 16)
        return r
    }

    /** A text field row inside a group (like Apple's forms). */
    fun field(a: Activity, g: LinearLayout, hint: String, type: Int = InputType.TYPE_CLASS_TEXT, lines: Int = 1, last: Boolean = false): EditText {
        val e = EditText(a); e.hint = hint; e.textSize = 17f; e.setTextColor(TEXT); e.setHintTextColor(0xFFC7C7CC.toInt())
        e.background = null; e.inputType = type; e.setPadding(dp(a, 16), dp(a, 14), dp(a, 16), dp(a, 14))
        if (lines > 1) { e.minLines = lines; e.gravity = Gravity.TOP or Gravity.START; e.inputType = type or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        else e.isSingleLine = true
        g.addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (!last) sep(a, g, 16)
        return e
    }

    /** A big filled button (like "Continue" in Apple's setup screens). */
    fun button(a: Activity, col: LinearLayout, text: String, color: Int = BLUE, onClick: () -> Unit): TextView {
        val b = TextView(a); b.text = text; b.textSize = 17f; b.setTextColor(Color.WHITE); b.setTypeface(b.typeface, Typeface.BOLD)
        b.gravity = Gravity.CENTER; b.setPadding(0, dp(a, 15), 0, dp(a, 15))
        b.background = GradientDrawable().apply { setColor(color); cornerRadius = dp(a, 14).toFloat() }
        b.setOnClickListener { onClick() }
        col.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(a, 28) })
        return b
    }

    /** A full-screen page like a level of iPhone Settings: "‹ Settings" back, big title, scrolling content. */
    fun page(a: Activity, title: String, build: (LinearLayout, Dialog) -> Unit): Dialog {
        val dlg = Dialog(a, android.R.style.Theme_Material_Light_NoActionBar)
        val outer = LinearLayout(a); outer.orientation = LinearLayout.VERTICAL; outer.setBackgroundColor(BG)
        val nav = FrameLayout(a); nav.setPadding(dp(a, 8), dp(a, 8), dp(a, 16), 0)
        val back = TextView(a); back.text = "‹ Settings"; back.textSize = 17f; back.setTextColor(BLUE)
        back.setPadding(dp(a, 8), dp(a, 8), dp(a, 8), dp(a, 8)); back.setOnClickListener { dlg.dismiss() }
        nav.addView(back, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START))
        outer.addView(nav)
        val sv = ScrollView(a); val col = LinearLayout(a); col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(a, 16), 0, dp(a, 16), dp(a, 40)); sv.addView(col)
        val t = TextView(a); t.text = title; t.textSize = 32f; t.setTextColor(TEXT); t.setTypeface(t.typeface, Typeface.BOLD)
        t.setPadding(dp(a, 4), dp(a, 2), 0, dp(a, 4)); col.addView(t)
        outer.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        build(col, dlg)
        dlg.setContentView(outer)
        dlg.window?.let { w ->
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            w.statusBarColor = BG
            w.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            w.setWindowAnimations(android.R.style.Animation_Activity)
        }
        dlg.show()
        return dlg
    }

    /** A row with an iOS switch on the right. */
    fun switchRow(a: Activity, g: LinearLayout, iconRes: Int?, color: Int, title: String, on: Boolean, sub: String? = null,
                  last: Boolean = false, onChange: (Boolean) -> Unit): SwitchCompat {
        val r = row(a, g, iconRes, color, title, sub = sub, chevron = false, last = last)
        val sw = SwitchCompat(a); sw.isChecked = on
        sw.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        sw.trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(0xFF34C759.toInt(), 0xFFE9E9EA.toInt()))
        sw.setOnCheckedChangeListener { _, v -> onChange(v) }
        r.addView(sw); r.setOnClickListener { sw.toggle() }
        return sw
    }

    /** A slider row (volume, brightness). */
    fun sliderRow(a: Activity, g: LinearLayout, label: String, max: Int, value: Int, last: Boolean = false, onChange: (Int) -> Unit): SeekBar {
        val c = LinearLayout(a); c.orientation = LinearLayout.VERTICAL; c.setPadding(dp(a, 16), dp(a, 10), dp(a, 16), dp(a, 8))
        val t = TextView(a); t.text = label; t.textSize = 15f; t.setTextColor(SUB); c.addView(t)
        val sb = SeekBar(a); sb.max = max; sb.progress = value
        sb.progressTintList = ColorStateList.valueOf(BLUE); sb.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        c.addView(sb)
        g.addView(c)
        if (!last) sep(a, g, 16)
        return sb
    }

    /** A gray note line inside a group. */
    fun note(a: Activity, g: LinearLayout, text: String) {
        val t = TextView(a); t.text = text; t.textSize = 15f; t.setTextColor(SUB); t.gravity = Gravity.CENTER
        t.setPadding(dp(a, 16), dp(a, 16), dp(a, 16), dp(a, 16)); g.addView(t)
    }
}
