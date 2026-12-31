package com.musefid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.widget.Toast
import java.io.File

// Penyimpanan skill Claude: disimpan sekali, dipakai di semua akun
object Skills {
    fun dir(c: Context) = File(c.filesDir, "skills").apply { mkdirs() }
    fun list(c: Context) = dir(c).listFiles().orEmpty().sortedBy { it.name.lowercase() }
    fun uri(c: Context, file: File): Uri =
        Uri.Builder().scheme("content").authority("${c.packageName}.skills").appendPath(file.name).build()

    private fun toast(c: Context, text: String) = Toast.makeText(c, text, Toast.LENGTH_SHORT).show()

    fun add(c: Context, uri: Uri) {
        runCatching {
            var name = c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "skill.md"
            val type = name.substringAfterLast('.').lowercase()
            if (type !in listOf("md", "zip", "skill")) return toast(c, "Pilih file .md, .zip, atau .skill")
            val bytes = c.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            // SKILL.md diberi nama sesuai baris "name:" supaya tidak saling menimpa
            if (type == "md") Regex("(?m)^name:\\s*(.+)$").find(String(bytes))?.let {
                name = it.groupValues[1].trim().trim('"', '\'') + ".md"
            }
            File(dir(c), name.replace('/', '_')).writeBytes(bytes)
            toast(c, "Tersimpan: $name")
        }.onFailure { toast(c, "Gagal menyimpan skill") }
    }

    fun manage(a: Activity, request: Int) {
        val files = list(a)
        val builder = AlertDialog.Builder(a)
            .setTitle(if (files.isEmpty()) "Belum ada skill" else "Skill tersimpan (ketuk untuk hapus)")
            .setPositiveButton("Tambah skill") { _, _ ->
                val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                runCatching { a.startActivityForResult(pick, request) }.onFailure { toast(a, "Tidak ada aplikasi pemilih file") }
            }
            .setNegativeButton("Tutup", null)
        if (files.isNotEmpty()) builder.setItems(files.map { it.name }.toTypedArray()) { _, i ->
            AlertDialog.Builder(a)
                .setTitle("Hapus ${files[i].name}?")
                .setPositiveButton("Hapus") { _, _ -> files[i].delete() }
                .setNegativeButton("Batal", null)
                .glass()
        }
        builder.glass()
    }
}

/** Memberikan file skill ke pemilih file halaman. Tidak diekspor ke aplikasi lain. */
class SkillProvider : ContentProvider() {
    private fun file(uri: Uri) = File(Skills.dir(context!!), File(uri.lastPathSegment.orEmpty()).name)
    override fun onCreate() = true
    override fun getType(uri: Uri) = if (uri.lastPathSegment.orEmpty().endsWith(".md")) "text/markdown" else "application/zip"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?) =
        MatrixCursor(projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
            val f = file(uri)
            addRow(columnNames.map { if (it == OpenableColumns.DISPLAY_NAME) f.name else if (it == OpenableColumns.SIZE) f.length() else null })
        }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
