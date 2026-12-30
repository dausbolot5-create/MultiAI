package com.musefid.app

object Icons {
    fun of(title: String): Int = when (title) {
        "Jaga akun hidup" -> R.drawable.ic_s_keep
        "Tombol melayang" -> R.drawable.ic_s_float
        "Proxy" -> R.drawable.ic_s_globe
        "Cek IP" -> R.drawable.ic_s_pin
        "Bank API key" -> R.drawable.ic_s_key
        "Unduhan" -> R.drawable.ic_s_download
        "Bersihkan cache", "Hapus akun", "Hapus AI" -> R.drawable.ic_s_trash
        "Tema Liquid Glass" -> R.drawable.ic_s_theme
        "Diagnostik chat" -> R.drawable.ic_s_chat
        "+ Tambah akun" -> R.drawable.ic_s_plus
        "Ganti nama" -> R.drawable.ic_s_edit
        "Ganti avatar" -> R.drawable.ic_s_image
        "Reset sesi" -> R.drawable.ic_s_reset
        "Ruang Muse" -> R.drawable.ic_s_room
        "Pengaturan" -> R.drawable.ic_s_sliders
        else -> R.drawable.ic_s_sliders
    }
}
