package com.musefid.app

import android.app.Activity
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebView
import android.widget.Toast
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

// Unduhan tidak memakai DownloadManager karena itu melewati proxy
class Downloader(
    private val activity: Activity,
    private val page: WebView,
    private val port: Int, // 0 = tanpa proxy
    private val token: String,
    private val cookies: CookieManager,
    private val agent: String,
) {
    companion object {
        const val KEEP_BLOBS = "(function(){var m=new Map(),make=URL.createObjectURL.bind(URL);" +
            "URL.createObjectURL=function(o){var u=make(o);if(o instanceof Blob){m.set(u,o);" +
            "if(m.size>40)m.delete(m.keys().next().value)}return u};window.__mfBlobs=m;" +
            "var n=new Map(),keep=function(a){if(a&&a.download&&/^(blob|data):/.test(a.href))n.set(a.href,a.download)};" +
            "document.addEventListener('click',function(e){keep(e.target.closest&&e.target.closest('a[download]'))},true);" +
            "var c=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){keep(this);return c.apply(this,arguments)};window.__mfNames=n})();"
    }

    fun start(url: String, disposition: String, mime: String) {
        val guess = nameRapi(URLUtil.guessFileName(url, disposition, mime))
        if (!url.startsWith("blob:") && !url.startsWith("data:")) return fetch(url, guess, mime)
        page.evaluateJavascript("(window.__mfNames&&window.__mfNames.get(${JSONObject.quote(url)}))||''") { raw ->
            val real = (JSONTokener(raw ?: "null").nextValue() as? String).orEmpty().replace(Regex("[\\\\/:*?\"<>|]"), "_").takeLast(120)
            // MIME dikosongkan supaya Android tidak menambah ekstensi lain ke nama asli
            if (real.isEmpty()) fetch(url, guess, mime) else fetch(url, nameRapi(real), "")
        }
    }

    private fun fetch(url: String, name: String, mime: String) {
        toast("Mengunduh $name")
        when {
            url.startsWith("blob:") -> blob(url, name, mime)
            url.startsWith("data:") -> background {
                val head = url.substringBefore(',')
                val body = url.substringAfter(',')
                val bytes = if (head.endsWith(";base64")) Base64.decode(body, Base64.DEFAULT)
                    else android.net.Uri.decode(body).toByteArray()
                save(name, mime, bytes.inputStream())
            }
            else -> background { http(url, name, mime) }
        }
    }

    /** Nama acak (UUID) dari muse.ai diganti tanggal dan jam. */
    private fun nameRapi(name: String): String {
        val match = Regex("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{8}([0-9a-fA-F]{4})(\\..*)?$").find(name) ?: return name
        val time = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        return "MultiAI_${time}_${match.groupValues[2]}${match.groupValues[3]}"
    }

    private fun toast(text: String) = activity.runOnUiThread {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
        val file = java.io.File(activity.filesDir, "unduhan.log")
        val old = if (file.exists()) file.readLines() else emptyList()
        val time = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US).format(java.util.Date())
        file.writeText((old + "$time  ${text.replace('\n', ' ')}").takeLast(30).joinToString("\n"))
    }

    private fun background(job: () -> Unit) {
        Thread {
            try { job() } catch (e: Exception) { toast("Gagal mengunduh: ${e.message}") }
        }.start()
    }

    private fun http(start: String, name: String, mime: String) {
        var url = URL(start)
        repeat(6) {
            if (url.protocol != "https") error("hanya https")
            val proxy = if (port == 0) Proxy.NO_PROXY else Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port))
            val c = url.openConnection(proxy) as HttpURLConnection
            c.instanceFollowRedirects = false // cookie dihitung ulang tiap alamat
            c.connectTimeout = 30000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", agent)
            cookies.getCookie(url.toString())?.let { c.setRequestProperty("Cookie", it) }
            if (port != 0) {
                val key = Base64.encodeToString("musefid:$token".toByteArray(), Base64.NO_WRAP)
                c.setRequestProperty("Proxy-Authorization", "Basic $key")
            }
            val code = c.responseCode
            if (code in 300..399) {
                url = URL(url, c.getHeaderField("Location") ?: error("redirect kosong"))
                c.disconnect()
            } else {
                if (code != 200) error("HTTP $code")
                c.inputStream.use { save(name, mime, it) }
                return
            }
        }
        error("terlalu banyak redirect")
    }

    // File blob hanya bisa dibaca dari dalam halaman
    private fun blob(url: String, name: String, mime: String) {
        val key = "__mf${System.nanoTime()}"
        val link = JSONObject.quote(url)
        page.evaluateJavascript(
            "(function(){var fail=function(m){window.$key='!'+m};" +
                "var kept=window.__mfBlobs&&window.__mfBlobs.get($link);" +
                "(kept?Promise.resolve(kept):fetch($link).then(function(r){return r.blob()})).then(function(b){" +
                "if(b.size>50e6)return fail('ukuran lebih dari 50 MB');" +
                "var f=new FileReader();f.onload=function(){window.$key=f.result.split(',')[1]||''};" +
                "f.onerror=function(){fail('file tidak terbaca')};f.readAsDataURL(b)})" +
                ".catch(function(e){fail(String(e))})})()", null)
        var tries = 0
        fun poll() {
            page.evaluateJavascript("window.$key===undefined?null:window.$key") { raw ->
                val value = JSONTokener(raw ?: "null").nextValue()
                if (value !is String) {
                    if (++tries < 120) page.postDelayed({ poll() }, 500) else toast("Gagal mengunduh $name")
                } else {
                    page.evaluateJavascript("delete window.$key", null)
                    if (value.startsWith("!")) toast("Gagal mengunduh: ${value.drop(1)}")
                    else background { save(name, mime, Base64.decode(value, Base64.DEFAULT).inputStream()) }
                }
            }
        }
        poll()
    }

    private fun save(name: String, mime: String, input: InputStream) {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = activity.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                if (mime.isNotEmpty()) put(MediaStore.Downloads.MIME_TYPE, mime)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("tidak bisa membuat file")
            try {
                resolver.openOutputStream(uri)!!.use { input.copyTo(it) }
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            MediaFeed.record(activity, name, uri)
            toast("Tersimpan di Download: $name")
        } else {
            val file = File(activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "${System.currentTimeMillis()}_$name")
            file.outputStream().use { input.copyTo(it) }
            toast("Tersimpan: ${file.absolutePath}")
        }
    }
}
