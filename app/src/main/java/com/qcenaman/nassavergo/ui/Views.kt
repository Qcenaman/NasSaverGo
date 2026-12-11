package com.qcenaman.nassavergo.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.TextView

/** The colours of NasSaver's dark pages. */
object Ui {
    val BG = Color.parseColor("#0F1115")
    val FG = Color.parseColor("#E5E7EB")
    val MUTED = Color.parseColor("#9CA3AF")
    val ACCENT = Color.parseColor("#2563EB")
    val BAD = Color.parseColor("#F87171")
}

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

/** Keeps [this] clear of the status bar, the navigation bar and the keyboard (apps draw edge to edge on Android 15). */
fun View.clearOfSystemBars(extra: Int = 0) = setOnApplyWindowInsetsListener { v, insets ->
    val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
    v.setPadding(b.left + extra, b.top + extra, b.right + extra, b.bottom + extra)
    insets
}

fun Context.text(s: String, size: Float = 16f, color: Int = Ui.FG) = TextView(this).apply {
    text = s
    textSize = size
    setTextColor(color)
}

fun Context.button(s: String, primary: Boolean = true) = Button(this).apply {
    text = s
    isAllCaps = false
    setTextColor(if (primary) Color.WHITE else Ui.FG)
    background = GradientDrawable().apply {
        cornerRadius = dp(8).toFloat()
        if (primary) setColor(Ui.ACCENT) else setStroke(dp(1), Ui.MUTED)
    }
}
