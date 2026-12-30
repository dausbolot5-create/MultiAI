package com.musefid.app

import android.app.Application
import android.os.Build
import android.webkit.WebView

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Wajib dipanggil sebelum WebView apa pun dipakai di proses ini
        if (Build.VERSION.SDK_INT >= 28) {
            val name = getProcessName().substringAfter(':', "")
            if (name.isNotEmpty()) WebView.setDataDirectorySuffix(name)
        }
    }
}

class Slot1Activity : MainActivity() { override val slot = 1 }
class Slot2Activity : MainActivity() { override val slot = 2 }
class Slot3Activity : MainActivity() { override val slot = 3 }
