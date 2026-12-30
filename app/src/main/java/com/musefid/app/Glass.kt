package com.musefid.app

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.os.Build
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import java.io.File

data class GlassStyle(val preset: Int, val bg: String, val opacity: Int, val blur: Int)

class Preset(val name: String, val top: String, val bottom: String, val tint: String, val accent: String)

object Glass {
    val presets = listOf(
        Preset("Ocean Frost", "#041E3A", "#0A4D7C", "#BFE9FF", "#38BDF8"),
        Preset("Midnight Violet", "#120A2E", "#3B1E6D", "#D8C7FF", "#A78BFA"),
        Preset("Emerald Mist", "#052320", "#0F5243", "#B9F6DE", "#34D399"),
        Preset("Sunset Amber", "#2B1410", "#8F3D22", "#FFE0C2", "#FB923C"),
        Preset("Rose Quartz", "#26091A", "#7A244B", "#FFD1E6", "#F472B6"),
    )

    fun photo(c: Context) = File(c.filesDir, "glass_bg")

    fun load(c: Context): GlassStyle {
        val p = runCatching { File(c.filesDir, "glass").readText().split(",") }.getOrDefault(emptyList())
        return GlassStyle(
            (p.getOrNull(0)?.toIntOrNull() ?: 0).coerceIn(0, presets.lastIndex),
            p.getOrNull(1) ?: "gradient",
            p.getOrNull(2)?.toIntOrNull() ?: 22,
            p.getOrNull(3)?.toIntOrNull() ?: 20,
        )
    }

    fun save(c: Context, s: GlassStyle) = File(c.filesDir, "glass").writeText("${s.preset},${s.bg},${s.opacity},${s.blur}")

    private fun alpha(hex: String, percent: Int) = (Color.parseColor(hex) and 0x00FFFFFF) or ((percent * 255 / 100) shl 24)

    fun gradient(s: GlassStyle) = presets[s.preset].let {
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.parseColor(it.top), Color.parseColor(it.bottom)))
    }

    private fun shape(c: Context, color: Int, radius: Int) = GradientDrawable().apply {
        val d = c.resources.displayMetrics.density
        setColor(color)
        cornerRadius = radius * d
        setStroke(d.toInt().coerceAtLeast(1), 0x3DFFFFFF)
    }

    fun panel(c: Context, s: GlassStyle, radius: Int = 18): Drawable {
        val d = c.resources.displayMetrics.density
        val fill = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x29FFFFFF, alpha(presets[s.preset].tint, s.opacity), 0x0AFFFFFF))
        fill.cornerRadius = radius * d
        fill.setStroke(d.toInt().coerceAtLeast(1), 0x2EFFFFFF)
        return fill
    }

    fun accent(c: Context, s: GlassStyle) = ripple(shape(c, Color.parseColor(presets[s.preset].accent), 999))

    fun ripple(content: Drawable?, mask: Drawable? = null) =
        android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF), content, mask)

    fun button(c: Context, s: GlassStyle) = shape(c, alpha(presets[s.preset].bottom, 85), 28)

    fun dress(v: TextView, s: GlassStyle) {
        v.backgroundTintList = null
        v.background = ripple(panel(v.context, s, 999))
        v.setTextColor(Color.WHITE)
    }

    fun photoDrawable(c: Context, s: GlassStyle, radius: Float = 0f): Drawable? {
        val file = photo(c)
        if (s.bg != "photo" || !file.exists()) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, o)
        o.inSampleSize = (o.outWidth / 1080).coerceAtLeast(1)
        o.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(file.path, o)?.let { CropDrawable(it, radius) }
    }

    fun backdrop(c: Context, s: GlassStyle): View = ImageView(c).apply {
        val file = photo(c)
        if (s.bg == "photo" && file.exists()) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, o)
            o.inSampleSize = (o.outWidth / 1080).coerceAtLeast(1)
            o.inJustDecodeBounds = false
            setImageBitmap(BitmapFactory.decodeFile(file.path, o))
            scaleType = ImageView.ScaleType.CENTER_CROP
            setColorFilter(0x66000000, PorterDuff.Mode.SRC_ATOP) // digelapkan agar teks terbaca
            if (Build.VERSION.SDK_INT >= 31 && s.blur > 0) {
                val r = s.blur * resources.displayMetrics.density
                setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
            }
        } else if (s.bg == "solid") {
            setBackgroundColor(Color.parseColor(presets[s.preset].top))
        } else {
            background = gradient(s)
        }
    }
}
