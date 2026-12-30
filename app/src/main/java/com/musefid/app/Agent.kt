package com.musefid.app

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File

class Agent(dir: File, private val pages: () -> Map<String, WebView>) {
    private val room = File(dir, "room").apply { mkdirs() }
    private val handler = Handler(Looper.getMainLooper())
    private val busy = mutableMapOf<String, Pair<WebView, String>>() // halaman, nomor pesan
    private val tick = object : Runnable {
        override fun run() {
            // Halaman yang sudah ditutup tidak akan membalas lagi
            busy.toMap().forEach { (id, job) ->
                if (pages()[id] !== job.first) finish(id, job.first, "!halaman ditutup sebelum balasan selesai")
            }
            pages().forEach { (id, page) ->
                File(room, "alive_$id").writeText("1")
                val job = room.listFiles { f -> f.name.startsWith("in_$id-") }?.minByOrNull { it.name }
                if (job != null && id !in busy) {
                    busy[id] = page to job.name.substringAfter('-')
                    val text = job.readText()
                    job.delete()
                    send(id, page, text)
                }
                val mark = File(room, "busy_$id")
                if (id in busy) mark.writeText("1") else mark.delete()
            }
            handler.postDelayed(this, 1500)
        }
    }

    fun start() { handler.post(tick) }
    fun stop() {
        handler.removeCallbacksAndMessages(null)
        busy.toMap().forEach { (id, job) -> finish(id, job.first, "!akun ditutup sebelum balasan selesai") }
    }

    private fun finish(id: String, page: WebView, result: String) {
        val job = busy[id] ?: return
        if (job.first !== page) return
        busy.remove(id)
        File(room, "busy_$id").delete()
        val tmp = File(room, "tmp_$id")
        tmp.writeText(result)
        tmp.renameTo(File(room, "out_$id-${job.second}"))
    }

    private fun send(id: String, page: WebView, text: String, tries: Int = 0) {
        val script = "(function(m){var t=document.querySelector('textarea[aria-label=\"Kirim pesan\"],textarea[aria-label=\"Send message\"]')," +
            "l=document.querySelector('[role=log]');if(!t||!l)return false;" +
            "l.querySelectorAll('[dir=auto]').forEach(function(e){e.__mfOld=1});" +
            "Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value').set.call(t,m);" +
            "t.dispatchEvent(new Event('input',{bubbles:true}));" +
            "setTimeout(function(){t.focus();t.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true}));" +
            "setTimeout(function(){if(!t.value)return;var b=Array.from(document.querySelectorAll('button[aria-label]')).find(function(x){return /^(kirim|send)/i.test(x.getAttribute('aria-label'))});if(b)b.click()},800)},500);" +
            "return true})(" + JSONObject.quote(text) + ")"
        page.evaluateJavascript(script) {
            if (it == "true") {
                watch(id, page, text, "", 0, 0)
            } else if (tries < 5) {
                handler.postDelayed({ if (busy[id]?.first === page) send(id, page, text, tries + 1) }, 2000)
            } else {
                finish(id, page, "!halaman chat belum terbuka, buka tab Obrolan akun ini")
            }
            Unit
        }
    }

    // Balasan dianggap selesai kalau teksnya tidak berubah selama 8 detik
    private fun watch(id: String, page: WebView, sent: String, last: String, same: Int, count: Int) {
        val script = "(function(m){var l=document.querySelector('[role=log]');if(!l)return '';" +
            "var clean=function(s){return s.replace(/\\s+/g,' ').trim()};" +
            "return Array.from(l.querySelectorAll('[dir=auto]')).filter(function(e){return !e.__mfOld&&!e.parentElement.closest('[dir=auto]')})" +
            ".map(function(e){return e.innerText.trim()}).filter(function(s){return s&&clean(s)!==clean(m)}).join('\\n')})(" + JSONObject.quote(sent) + ")"
        handler.postDelayed({
            if (busy[id]?.first !== page) return@postDelayed
            page.evaluateJavascript(script) { raw ->
                val now = JSONTokener(raw ?: "null").nextValue() as? String ?: ""
                val stable = if (now.isNotEmpty() && now == last) same + 1 else 0
                when {
                    stable >= 4 -> finish(id, page, now)
                    count >= 120 -> finish(id, page, now.ifEmpty { "!tidak ada balasan, cek akunnya" })
                    else -> watch(id, page, sent, now, stable, count + 1)
                }
            }
        }, 2000)
    }
}
