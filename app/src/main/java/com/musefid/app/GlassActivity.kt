package com.musefid.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

class GlassActivity : Activity() {
    private lateinit var style: GlassStyle
    private lateinit var root: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        style = Glass.load(this)
        root = FrameLayout(this)
        root.fitsSystemWindows = true
        setContentView(root)
        render()
    }

    private fun render() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        fun add(v: android.view.View) = list.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2 })
        fun label(text: String) = TextView(this).apply { this.text = text; setTextColor(Color.WHITE) }
        fun button(text: String, action: () -> Unit) = Button(this).apply {
            this.text = text
            Glass.dress(this, style)
            setOnClickListener { action() }
        }
        val preview = label("Pratinjau kartu kaca\n${Glass.presets[style.preset].name}").apply {
            textSize = 18f
            setPadding(pad, pad * 2, pad, pad * 2)
            background = Glass.panel(context, style)
        }
        add(preview)
        Glass.presets.forEachIndexed { i, p ->
            add(button(p.name) { style = style.copy(preset = i); render() }.apply {
                setTextColor(Color.parseColor(p.accent))
            })
        }
        add(button("Foto dari galeri") {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1)
        })
        add(button("Gradient") { style = style.copy(bg = "gradient"); render() })
        add(button("Warna solid") { style = style.copy(bg = "solid"); render() })
        fun slider(name: String, min: Int, max: Int, value: Int, change: (Int) -> Unit) {
            val title = label("$name: $value")
            add(title)
            add(SeekBar(this).apply {
                this.max = max - min
                progress = value - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, p: Int, user: Boolean) {
                        if (!user) return
                        title.text = "$name: ${p + min}"
                        change(p + min)
                        preview.background = Glass.panel(context, style)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) = render()
                })
            })
        }
        slider("Kepekatan kaca (%)", 10, 45, style.opacity) { style = style.copy(opacity = it) }
        slider("Blur foto (Android 12+)", 0, 24, style.blur) { style = style.copy(blur = it) }
        add(button("Terapkan") { Glass.save(this, style); finish() })
        root.removeAllViews()
        root.addView(Glass.backdrop(this, style))
        root.addView(ScrollView(this).apply { addView(list) })
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                Glass.photo(this).outputStream().use { input.copyTo(it) }
            }
            style = style.copy(bg = "photo")
            render()
        }
    }
}
