package com.musefid.app

import android.app.Activity
import android.app.Dialog
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

object AccountSheet {
    fun show(
        a: Activity,
        accounts: List<Pair<String, String>>, // id, nama
        current: String,
        actions: List<Pair<String, () -> Unit>>,
        services: List<Service>,
        currentService: String,
        pickService: (Service) -> Unit,
        addService: () -> Unit,
        removeService: (Service) -> Unit,
        pick: (String) -> Unit,
    ) {
        val s = Glass.load(a)
        val d = a.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val dialog = Dialog(a)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        fun text(value: String, size: Float) = TextView(a).apply {
            text = value
            textSize = size
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 1
        }

        val tiles = LinearLayout(a)
        val favFile = File(a.filesDir, "favorit")
        fun favorites() = runCatching { favFile.readLines() }.getOrDefault(emptyList())
        val first = favorites()
        accounts.sortedBy { it.first !in first }.forEach { (id, name) ->
            val avatar = ImageView(a).apply {
                background = Glass.panel(a, s.copy(opacity = 45), 999)
                val file = File(a.filesDir, "avatar_$id.png")
                if (file.exists()) setImageBitmap(BitmapFactory.decodeFile(file.path))
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
            }
            val tile = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(px(8), px(12), px(8), px(10))
                background = Glass.panel(a, if (id == current) s.copy(opacity = 45) else s)
                val hasPhoto = File(a.filesDir, "avatar_$id.png").exists()
                // Bintang favorit; urutan berubah saat menu dibuka lagi
                addView(text(if (id in favorites()) "★" else "☆", 18f).apply {
                    contentDescription = "Favorit"
                    gravity = Gravity.END
                    setOnClickListener {
                        val now = favorites()
                        val next = if (id in now) now - id else now + id
                        favFile.writeText(next.joinToString("\n"))
                        text = if (id in next) "★" else "☆"
                    }
                }, LinearLayout.LayoutParams(-1, -2))
                addView(if (hasPhoto) avatar else text(name.take(1).uppercase(), 22f).apply {
                    background = Glass.panel(a, s.copy(opacity = 45), 999)
                }, LinearLayout.LayoutParams(px(56), px(56)))
                addView(text(name, 14f))
                addView(text(if (id == current) "✓ dipakai" else "login lain", 11f))
                setOnClickListener { dialog.dismiss(); pick(id) }
            }
            tiles.addView(tile, LinearLayout.LayoutParams(px(104), -2).apply { marginEnd = px(8) })
        }

        val sheet = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(24))
            background = GradientDrawable().apply {
                val top = Color.parseColor(Glass.presets[s.preset].top)
                setColor((top and 0x00FFFFFF) or (0xF5 shl 24))
                val r = 24 * d
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(px(1), 0x3DFFFFFF)
            }
        }
        Glass.photoDrawable(a, s, 24 * d)?.let { sheet.background = it; sheet.clipToOutline = true }
        // Baris AI: ketuk untuk pindah, tahan untuk hapus, + untuk tambah
        val chips = LinearLayout(a)
        fun chip(label: String, selected: Boolean, tap: () -> Unit) = text(label, 14f).apply {
            setPadding(px(16), px(10), px(16), px(10))
            background = if (selected) Glass.accent(a, s) else Glass.panel(a, s, 999)
            setOnClickListener { dialog.dismiss(); tap() }
            chips.addView(this, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) })
        }
        services.forEach { service ->
            chip(service.name, service.id == currentService) { pickService(service) }
                .setOnLongClickListener { dialog.dismiss(); removeService(service); true }
        }
        chip("+", false, addService).contentDescription = "Tambah AI"
        sheet.addView(HorizontalScrollView(a).apply { addView(chips) },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(16) })
        sheet.addView(text("Profil Login", 18f))
        sheet.addView(text("Ganti AI pakai tombol di atas. Tiap profil login-nya terpisah.", 12f).apply { maxLines = 2; alpha = 0.7f })
        sheet.addView(HorizontalScrollView(a).apply { addView(tiles) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12); bottomMargin = px(8) })
        actions.chunked(2).forEach { pair ->
            val row = LinearLayout(a)
            pair.forEach { (label, action) ->
                val button = Button(a).apply {
                    text = label
                    isAllCaps = false
                    Glass.dress(this, s)
                    text = label.removePrefix("+ ")
                    val icon = a.getDrawable(Icons.of(label))
                    icon?.setBounds(0, 0, px(20), px(20))
                    setCompoundDrawables(icon, null, null, null)
                    compoundDrawablePadding = px(8)
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(16), 0, px(12), 0)
                    setOnClickListener { dialog.dismiss(); action() }
                }
                row.addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(px(4), px(4), px(4), px(4)) })
            }
            sheet.addView(row)
        }

        dialog.setContentView(ScrollView(a).apply { addView(sheet) })
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            // Blur halaman di belakang sheet, kalau HP mendukung
            if (Build.VERSION.SDK_INT >= 31 && s.blur > 0) {
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                attributes = attributes.apply { blurBehindRadius = px(s.blur) }
            }
        }
        dialog.show()
        dialog.window?.setLayout(-1, -2)
    }
}
