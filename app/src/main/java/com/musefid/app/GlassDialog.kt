package com.musefid.app

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable

/** Sama seperti show(), tetapi dengan latar kaca dan warna aksen tema. */
fun AlertDialog.Builder.glass(): AlertDialog {
    val dialog = show()
    val context = dialog.context
    val s = Glass.load(context)
    val preset = Glass.presets[s.preset]
    val d = context.resources.displayMetrics.density
    val shape = GradientDrawable()
    shape.setColor((Color.parseColor(preset.top) and 0x00FFFFFF) or (0xF5 shl 24))
    shape.cornerRadius = 22 * d
    shape.setStroke(d.toInt().coerceAtLeast(1), 0x3DFFFFFF)
    dialog.window?.setBackgroundDrawable(InsetDrawable(shape, (20 * d).toInt()))
    listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL).forEach {
        dialog.getButton(it)?.setTextColor(Color.parseColor(preset.accent))
    }
    return dialog
}
