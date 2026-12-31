package com.musefid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.util.Size
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

// Daftar gambar, video, dan audio yang diunduh lewat aplikasi (Android 10 ke atas)
object MediaFeed {
    private val types = mapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "gif" to "image/gif",
        "mp4" to "video/mp4", "webm" to "video/webm", "mov" to "video/quicktime",
        "mp3" to "audio/mpeg", "wav" to "audio/wav", "m4a" to "audio/mp4", "ogg" to "audio/ogg",
    )

    fun record(a: Activity, name: String, uri: Uri) {
        if (name.substringAfterLast('.').lowercase() !in types) return
        runCatching { File(a.filesDir, "media.tsv").appendText("${name.replace('\t', ' ')}\t$uri\n") }
    }

    fun show(a: Activity) {
        val d = a.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val items = runCatching { File(a.filesDir, "media.tsv").readLines() }.getOrDefault(emptyList()).takeLast(50).reversed()
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(8), px(16), px(8)) }
        if (items.isEmpty()) list.addView(TextView(a).apply { text = "Belum ada media yang diunduh"; setTextColor(Color.WHITE) })
        items.forEach { line ->
            val name = line.substringBefore('\t')
            val uri = Uri.parse(line.substringAfter('\t'))
            val mime = types[name.substringAfterLast('.').lowercase()] ?: return@forEach
            val picture = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageResource(android.R.drawable.ic_media_play) }
            if (Build.VERSION.SDK_INT >= 29 && !mime.startsWith("audio")) Thread {
                runCatching { a.contentResolver.loadThumbnail(uri, Size(256, 256), null) }
                    .onSuccess { a.runOnUiThread { picture.setImageBitmap(it) } }
            }.start()
            val row = LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(6), 0, px(6))
                addView(picture, LinearLayout.LayoutParams(px(72), px(72)))
                addView(TextView(a).apply { text = name; setTextColor(Color.WHITE); maxLines = 2; setPadding(px(12), 0, 0, 0) })
                setOnClickListener {
                    val open = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { a.startActivity(open) }.onFailure { Toast.makeText(a, "File tidak bisa dibuka", Toast.LENGTH_SHORT).show() }
                }
            }
            list.addView(row)
        }
        AlertDialog.Builder(a)
            .setTitle("Feed media")
            .setView(ScrollView(a).apply { addView(list) })
            .setPositiveButton("Tutup", null)
            .glass()
    }
}
