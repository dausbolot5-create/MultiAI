package com.musefid.app

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** on = null berarti kartu biasa; selain itu kartu dengan sakelar. */
class Setting(val title: String, val info: String, val on: Boolean? = null, val action: () -> Unit)

object SettingsSheet {
    fun show(a: Activity, items: List<Setting>) {
        val s = Glass.load(a)
        val d = a.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val dialog = Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar)
        fun text(value: String, size: Float) = TextView(a).apply {
            text = value
            textSize = size
            setTextColor(Color.WHITE)
        }

        val list = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(12), px(16), px(24))
        }
        list.addView(text("‹  Pengaturan & Utilitas", 20f).apply {
            setPadding(0, px(8), 0, px(8))
            setOnClickListener { dialog.dismiss() }
        })
        val groups = listOf(
            "AKUN & KONEKSI" to listOf("Jaga akun hidup", "Notifikasi balasan", "Proxy", "Cek IP"),
            "TAMPILAN" to listOf("Tema Liquid Glass", "Tombol melayang"),
            "ALAT & DATA" to listOf("Bank API key", "Unduhan", "Bersihkan cache", "Laporan diagnostik", "Diagnostik chat"),
        )
        val accent = android.graphics.Color.parseColor(Glass.presets[s.preset].accent)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        groups.forEach { (heading, titles) ->
            list.addView(text(heading, 12f).apply { alpha = 0.55f; setPadding(px(4), px(16), 0, px(6)) })
            val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = Glass.panel(a, s); clipToOutline = true }
            titles.mapNotNull { t -> items.find { it.title == t } }.forEachIndexed { i, item ->
                if (i > 0) box.addView(View(a).apply { setBackgroundColor(0x1AFFFFFF) }, LinearLayout.LayoutParams(-1, px(1)))
                val row = LinearLayout(a).apply {
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(px(16), px(12), px(16), px(12))
                }
                val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
                words.addView(text(item.title, 16f))
                words.addView(text(item.info, 12f).apply { alpha = 0.7f })
                row.addView(android.widget.ImageView(a).apply { setImageResource(Icons.of(item.title)) },
                    LinearLayout.LayoutParams(px(20), px(20)).apply { marginEnd = px(14) })
                row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
                val checked = item.on
                if (checked == null) {
                    row.addView(text("›", 24f).apply { alpha = 0.55f })
                    row.setOnClickListener { dialog.dismiss(); item.action() }
                } else {
                    val toggle = Switch(a)
                    toggle.isChecked = checked
                    toggle.thumbTintList = android.content.res.ColorStateList(states, intArrayOf(Color.WHITE, Color.LTGRAY))
                    toggle.trackTintList = android.content.res.ColorStateList(states, intArrayOf(accent, Color.GRAY))
                    toggle.setOnCheckedChangeListener { _, _ -> item.action() }
                    row.addView(toggle)
                    row.setOnClickListener { toggle.toggle() }
                }
                row.background = Glass.ripple(null, android.graphics.drawable.ColorDrawable(Color.WHITE))
                box.addView(row)
            }
            list.addView(box, LinearLayout.LayoutParams(-1, -2))
        }

        val root = FrameLayout(a)
        root.fitsSystemWindows = true
        root.addView(Glass.backdrop(a, s), FrameLayout.LayoutParams(-1, -1))
        root.addView(ScrollView(a).apply {
            addView(list)
            overScrollMode = View.OVER_SCROLL_NEVER
        })
        dialog.setContentView(root)
        dialog.show()
    }
}
