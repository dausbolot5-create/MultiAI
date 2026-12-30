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

    // Pemilih balasan per situs; bisa berubah kalau tampilan situs diubah
    private val answers = "({'gemini.google.com':'model-response message-content'," +
        "'chatgpt.com':'[role=region] [dir=auto]:not([contenteditable=true]):not([contenteditable=true] *)'," +
        "'claude.ai':'[data-testid=assistant-message] p:not([data-testid=TurnStatus] *),[data-testid=assistant-message] pre:not([data-testid=TurnStatus] *),[data-testid=assistant-message] ul:not([data-testid=TurnStatus] *),[data-testid=assistant-message] ol:not([data-testid=TurnStatus] *),[data-testid=assistant-message] table:not([data-testid=TurnStatus] *),[data-testid=assistant-message] h1:not([data-testid=TurnStatus] *),[data-testid=assistant-message] h2:not([data-testid=TurnStatus] *),[data-testid=assistant-message] h4:not([data-testid=TurnStatus] *),[data-testid=assistant-message] blockquote:not([data-testid=TurnStatus] *)'," +
        "'chat.deepseek.com':'.ds-markdown'," +
        "'chat.qwen.ai':'.qwen-markdown,.response-message-content'}[location.hostname]||'.markdown,.prose,[class*=markdown]')"

    private fun send(id: String, page: WebView, text: String, tries: Int = 0) {
        val script = "(function(m){var all=Array.from(document.querySelectorAll('textarea,[contenteditable=true]')).filter(function(x){return x.offsetWidth>0});" +
            "var t=all[all.length-1];if(!t)return false;" +
            "document.querySelectorAll(" + answers + ").forEach(function(e){e.__mfOld=1});t.focus();" +
            "if(t.tagName==='TEXTAREA'){Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value').set.call(t,m);t.dispatchEvent(new Event('input',{bubbles:true}))}" +
            "else{document.execCommand('selectAll');document.execCommand('insertText',false,m)}" +
            "setTimeout(function(){var b=null;if(location.hostname==='chat.deepseek.com'){var p=t;while(p&&!p.querySelector('input[type=file]'))p=p.parentElement;" +
            "if(p){var r=p.querySelectorAll('[role=button]');b=r[r.length-1]}}" +
            "else b=document.querySelector('[data-testid=chat-input-send],[data-testid=send-button],button[aria-label=Kirim]');" +
            "if(!b)b=Array.from(document.querySelectorAll('button')).find(function(x){" +
            "return !x.disabled&&x.offsetWidth>0&&/send|kirim|submit/i.test((x.getAttribute('aria-label')||'')+' '+(x.getAttribute('data-testid')||'')+' '+x.className)});" +
            "if(b)b.click();else t.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true}))},800);" +
            "return true})(" + JSONObject.quote(text) + ")"
        page.evaluateJavascript(script) {
            if (it == "true") {
                watch(id, page, text, "", 0, 0)
            } else if (tries < 5) {
                handler.postDelayed({ if (busy[id]?.first === page) send(id, page, text, tries + 1) }, 2000)
            } else {
                finish(id, page, "!kotak pesan tidak ditemukan, cek halaman AI ini")
            }
            Unit
        }
    }

    // Balasan dianggap selesai kalau teksnya tidak berubah selama 8 detik
    private fun watch(id: String, page: WebView, sent: String, last: String, same: Int, count: Int) {
        val script = "(function(m){var clean=function(s){return s.replace(/\\s+/g,' ').trim()};var q=" + answers + ";return Array.from(document.querySelectorAll(q))" +
            ".filter(function(e){return !e.__mfOld&&!(e.parentElement&&e.parentElement.closest(q))})" +
            ".map(function(e){return e.innerText.trim()}).filter(function(s){return s&&clean(s)!==clean(m)}).join('\\n')})(" + JSONObject.quote(sent) + ")"
        handler.postDelayed({
            if (busy[id]?.first !== page) return@postDelayed
            page.evaluateJavascript(script) { raw ->
                val now = JSONTokener(raw ?: "null").nextValue() as? String ?: ""
                val stable = if (now.isNotEmpty() && now == last) same + 1 else 0
                when {
                    stable >= 4 -> finish(id, page, now)
                    count >= 120 -> finish(id, page, now.ifEmpty { "!balasan tidak terbaca, cek halaman AI ini" })
                    else -> watch(id, page, sent, now, stable, count + 1)
                }
            }
        }, 2000)
    }
}
