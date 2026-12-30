package com.musefid.app

import android.app.Activity
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

fun Activity.showCrash(): Boolean {
    val file = File(filesDir, "crash.txt")
    val old = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { t, e ->
        file.writeText(Log.getStackTraceString(e))
        old?.uncaughtException(t, e)
    }
    if (!file.exists()) return false
    val view = TextView(this)
    view.text = file.readText()
    view.setTextIsSelectable(true)
    file.delete()
    val scroll = ScrollView(this)
    scroll.fitsSystemWindows = true
    scroll.addView(view)
    setContentView(scroll)
    return true
}
