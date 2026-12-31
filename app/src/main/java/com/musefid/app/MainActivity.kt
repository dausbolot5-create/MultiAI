package com.musefid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.text.InputType
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.os.Build
import android.webkit.RenderProcessGoneDetail
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import android.Manifest
import android.content.pm.PackageManager
import android.webkit.PermissionRequest
import android.widget.PopupMenu
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.ProgressBar
import android.os.Bundle
import android.webkit.HttpAuthHandler
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.webkit.ProfileStore
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.UUID
import java.util.concurrent.Executor


open class MainActivity : Activity() {
    // Tiap slot jalan di proses sendiri, jadi proxy dan halamannya terpisah
    protected open val slot = 0
    companion object {
        private val bridges = HashMap<String, Int>()
        private val token = UUID.randomUUID().toString() // kunci jembatan
    }

    private val prefs by lazy { getSharedPreferences("musefid", MODE_PRIVATE) }
    private val multi by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }
    private val accounts = mutableListOf<Account>()
    private val store by lazy { AccountStore(this) }
    private var web: WebView? = null
    // Halaman yang tetap hidup; semuanya memakai proxy yang sama (activeProxy)
    private val webs = LinkedHashMap<String, WebView>(4, 0.75f, true)
    private var activeProxy: String? = null
    private var activeId = ""
    private fun serviceOf(id: String): Service {
        val list = Services.load(this)
        val wanted = accounts.find { it.id == id }?.service
        return list.find { it.id == wanted } ?: list.first()
    }
    private lateinit var picker: Button
    private lateinit var container: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var retry: Button
    private lateinit var topBar: LinearLayout
    private lateinit var menuButton: Button
    private lateinit var rootView: FrameLayout
    private lateinit var floating: Button
    private val agent by lazy { Agent(filesDir, { key, page -> notifyReply(key, page) }) { webs.toMap() } }
    private val failed = mutableSetOf<WebView>()
    private var upload: ValueCallback<Array<Uri>>? = null
    private val retried = mutableSetOf<WebView>()
    private val healed = mutableSetOf<WebView>() // halaman yang sudah dicoba dipulihkan
    private var lastCrash = 0L
    private val errors = ArrayDeque<String>()
    private fun note(what: String) { errors.addLast(what); if (errors.size > 20) errors.removeFirst() }
    private fun heal(v: WebView) {
        if (v !in webs.values) return
        if (healed.add(v)) v.reload() else if (v === web) retry.visibility = View.VISIBLE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (showCrash()) return
        load()
        if (multi) cleanProfiles()

        picker = button("") { chooseAccount() }.apply { isAllCaps = false }
        val menu = button("\u2630") {}
        menu.setOnClickListener { chooseAccount() }
        val bar = LinearLayout(this).apply {
            addView(picker, LinearLayout.LayoutParams(0, -2, 1f))
            addView(menu, LinearLayout.LayoutParams((56 * resources.displayMetrics.density).toInt(), -2))
        }
        container = FrameLayout(this)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { visibility = View.GONE }
        retry = button("Gagal memuat. Coba lagi") {
            val page = web
            if (page == null) open(activeId) else page.reload()
        }.apply { visibility = View.GONE }
        topBar = bar
        menuButton = menu
        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar)
            addView(progress, LinearLayout.LayoutParams(-1, (4 * resources.displayMetrics.density).toInt()))
            addView(retry)
            addView(container, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        floating = makeFloating()
        rootView = FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(main, FrameLayout.LayoutParams(-1, -1))
            val size = (56 * resources.displayMetrics.density).toInt()
            addView(floating, FrameLayout.LayoutParams(size, size, Gravity.END or Gravity.CENTER_VERTICAL))
        }
        setContentView(rootView)
        agent.start()
        applyLook()
        open(intent.getStringExtra("id") ?: lastActive())
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }

    private fun newId() = store.newId()

    // Pakai file, bukan SharedPreferences, supaya terbaca sama di semua proses
    private fun load() = store.load(accounts)

    private fun save() = store.save(accounts)

    private fun lastActive(): String {
        val file = File(filesDir, "active")
        return if (file.exists()) file.readText() else prefs.getString("active", null) ?: accounts.first().id
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!::picker.isInitialized) return
        load()
        open(intent.getStringExtra("id") ?: lastActive())
    }

    override fun onResume() {
        super.onResume()
        if (::picker.isInitialized) {
            load()
            applyLook()
            if (keepFile().exists()) startKeep()
        }
    }

    private fun cleanProfiles() {
        // Daftar akun pernah rusak: jangan hapus profil, supaya login masih bisa diselamatkan
        if (File(filesDir, "accounts.corrupt").exists()) return
        val store = ProfileStore.getInstance()
        store.allProfileNames
            .filter { n -> n.startsWith("akun_") && accounts.none { it.id == n } }
            .forEach { runCatching { store.deleteProfile(it) } }
    }

    private fun createWeb(id: String): WebView = LiveWebView(this).apply {
        if (multi) WebViewCompat.setProfile(this, id) // harus sebelum memuat halaman
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        if (Build.VERSION.SDK_INT >= 26) setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) runCatching {
            val host = serviceOf(id).host
            val origins = setOf("https://$host", "https://*.$host")
            WebViewCompat.addDocumentStartJavaScript(this, Downloader.KEEP_BLOBS, origins)
            WebViewCompat.addDocumentStartJavaScript(this, LiveWebView.KEEP_FRAMES, origins)
        }
        setDownloadListener { url, agent, disposition, mime, _ ->
            download(this, url, agent, disposition, mime)
        }
        settings.setSupportMultipleWindows(true) // login Google memakai popup
        webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(v: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                if (!isUserGesture || v !== web) return false
                (resultMsg.obj as WebView.WebViewTransport).webView = createPopup(id)
                resultMsg.sendToTarget()
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest) = askMedia(this@apply, request)

            override fun onProgressChanged(v: WebView, value: Int) {
                if (v === web) showProgress(value)
            }

            override fun onShowFileChooser(v: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                upload?.onReceiveValue(null)
                upload = callback
                val skills = Skills.list(this@MainActivity)
                if (skills.isNotEmpty() && Uri.parse(v.url ?: "").host == "claude.ai") {
                    fun give(files: Array<Uri>?) {
                        if (upload === callback) {
                            callback.onReceiveValue(files)
                            upload = null
                        }
                    }
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Pilih file")
                        .setItems((skills.map { "Skill: ${it.name}" } + "Dari HP…").toTypedArray()) { _, i ->
                            if (i < skills.size) give(arrayOf(Skills.uri(this@MainActivity, skills[i]))) else openChooser(params)
                        }
                        .setOnCancelListener { give(null) }
                        .glass()
                    return true
                }
                return openChooser(params)
            }
        }
        webViewClient = object : WebViewClient() {
            override fun onPageStarted(v: WebView, url: String?, favicon: Bitmap?) {
                failed.remove(v)
                if (v === web) retry.visibility = View.GONE
            }

            override fun onPageFinished(v: WebView, url: String?) {
                if (v !in failed) retried.remove(v)
                v.postDelayed({
                    if (v in webs.values && v !in failed) v.evaluateJavascript(
                        "!!document.body&&(document.body.innerText.trim().length>0||!!document.querySelector('textarea,input,[contenteditable],img,svg,canvas,iframe'))"
                    ) { if (it == "false") { note("halaman kosong"); heal(v) } }
                }, 12000)
            }

            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                note("proses halaman mati")
                v.post {
                    if (v in webs.values) {
                        val again = System.currentTimeMillis() - lastCrash < 60_000
                        lastCrash = System.currentTimeMillis()
                        closeWeb()
                        if (again) toast("Halaman mati dua kali. Ketuk nama AI untuk membuka lagi.") else open(activeId)
                    }
                }
                return true
            }

            override fun onReceivedHttpAuthRequest(v: WebView, handler: HttpAuthHandler, host: String, realm: String) {
                // Token hanya diberikan ke jembatan lokal
                if (realm == "musefid" && host.substringBefore(':') == "127.0.0.1") handler.proceed("musefid", token) else handler.cancel()
            }

            override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                if (!request.isForMainFrame) return
                note("HTTP ${response.statusCode}")
                if (response.statusCode >= 500) v.postDelayed({ heal(v) }, 3000)
            }

            override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                failed.add(v)
                note("gagal muat ${error.errorCode}")
                if (retried.add(v)) v.postDelayed({ if (v in webs.values) v.reload() }, 3000)
                if (v === web) retry.visibility = View.VISIBLE
                val detail = Core.lastError()
                if (detail.isNotEmpty()) toast(detail)
            }
        }
    }

    private fun turnOff() {
        val account = accounts.find { it.id == activeId } ?: return
        AlertDialog.Builder(this)
            .setTitle("Matikan (login tetap tersimpan)")
            .setItems(arrayOf("${serviceOf(activeId).name} saja", "Semua AI di ${account.name}")) { _, i ->
                closePopup()
                val keys = if (i == 0) listOf("${account.id}@${account.service}") else webs.keys.filter { it.startsWith("${account.id}@") }
                keys.forEach { key ->
                    webs.remove(key)?.let {
                        if (web === it) web = null
                        container.removeView(it)
                        failed.remove(it)
                        it.destroy()
                    }
                }
                retry.visibility = View.GONE
                showProgress(0)
                toast("Dimatikan. Ketuk nama AI di menu untuk menyalakan lagi.")
            }
            .glass()
    }

    private fun notifyReply(key: String, page: WebView) {
        if (!File(filesDir, "notify").exists()) return
        if (page === web && page.hasWindowFocus()) return
        val account = accounts.find { it.id == key.substringBefore('@') } ?: return
        val service = Services.load(this).find { it.id == key.substringAfter('@') } ?: return
        val manager = getSystemService(android.app.NotificationManager::class.java)
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(android.app.NotificationChannel("balas", "Balasan baru", android.app.NotificationManager.IMPORTANCE_DEFAULT))
            android.app.Notification.Builder(this, "balas")
        } else {
            @Suppress("DEPRECATION") android.app.Notification.Builder(this)
        }
        val tap = android.app.PendingIntent.getActivity(
            this, key.hashCode(), Intent(this, javaClass).putExtra("id", account.id).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        runCatching {
            manager.notify(key.hashCode(), builder.setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("${service.name}: balasan baru").setContentText(account.name)
                .setContentIntent(tap).setAutoCancel(true).build())
        }
    }

    private fun toggleNotify() {
        val file = File(filesDir, "notify")
        if (file.exists()) file.delete() else {
            file.createNewFile()
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
            toast("Nyalakan juga Jaga akun hidup supaya jalan di latar")
        }
    }

    // Tanpa isi chat, cookie, alamat, atau nama akun
    private fun report() {
        val lines = mutableListOf(
            "MultiAI ${packageManager.getPackageInfo(packageName, 0).versionName} (${packageManager.getPackageInfo(packageName, 0).let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else 0L }})",
            "Android ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL}",
            "WebView ${WebViewCompat.getCurrentWebViewPackage(this)?.versionName}",
            "Akun ${accounts.size}, AI ${Services.load(this).size}, multi $multi, slot $slot",
            "Jaga hidup ${keepFile().exists()}, notifikasi ${File(filesDir, "notify").exists()}, proxy ${!activeProxy.isNullOrEmpty()}",
            "Error: ${errors.joinToString().ifEmpty { "tidak ada" }}",
        )
        fun copy() {
            getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("laporan", lines.joinToString("\n")))
            toast("Laporan disalin, tinggal tempel")
        }
        val pages = webs.values.toList()
        var waiting = pages.size
        if (waiting == 0) return copy()
        val script = "(function(){var h=location.hostname;var known=['gemini.google.com','chatgpt.com','claude.ai','chat.deepseek.com','chat.qwen.ai'];" +
            "return (known.indexOf(h)<0?'lain':h)+' kotak='+document.querySelectorAll('textarea,[contenteditable=true]').length+" +
            "' balasan='+document.querySelectorAll(" + agent.answers + ").length+' status='+document.readyState})()"
        pages.forEach { page ->
            page.evaluateJavascript(script) {
                lines.add("Halaman: ${it?.trim('"')}")
                if (--waiting == 0) copy()
            }
        }
    }

    private var popup: WebView? = null

    // Popup harus memakai profil yang sama supaya hasil login sampai ke halaman asalnya
    private fun createPopup(id: String): WebView {
        closePopup()
        val child = WebView(this)
        if (multi) WebViewCompat.setProfile(child, id)
        child.settings.javaScriptEnabled = true
        child.settings.domStorageEnabled = true
        child.settings.allowFileAccess = false
        child.webViewClient = object : WebViewClient() {
            override fun onReceivedHttpAuthRequest(v: WebView, handler: HttpAuthHandler, host: String, realm: String) {
                if (realm == "musefid" && host.substringBefore(':') == "127.0.0.1") handler.proceed("musefid", token) else handler.cancel()
            }
        }
        child.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView) {
                window.post { if (popup === window) closePopup() }
            }
        }
        container.addView(child)
        popup = child
        return child
    }

    private fun closePopup() {
        val child = popup ?: return
        popup = null
        container.removeView(child)
        child.destroy()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private var media: PermissionRequest? = null
    private val mediaNames = mapOf(
        PermissionRequest.RESOURCE_AUDIO_CAPTURE to Manifest.permission.RECORD_AUDIO,
        PermissionRequest.RESOURCE_VIDEO_CAPTURE to Manifest.permission.CAMERA,
    )

    // Hanya situs AI yang sedang dibuka yang boleh meminta mikrofon dan kamera
    private fun askMedia(page: WebView, request: PermissionRequest) {
        val host = request.origin.host ?: ""
        val trusted = request.origin.scheme == "https" && (host == serviceOf(activeId).host || host.endsWith("." + serviceOf(activeId).host))
        val wanted = request.resources.mapNotNull { mediaNames[it] }
        if (page !== web || !trusted || wanted.isEmpty()) return request.deny()
        media?.deny()
        media = request
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) grantMedia() else requestPermissions(missing.toTypedArray(), 2)
    }

    private fun grantMedia() {
        val request = media ?: return
        media = null
        val allowed = request.resources.filter { r ->
            mediaNames[r]?.let { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } == true
        }
        if (allowed.isEmpty()) request.deny() else request.grant(allowed.toTypedArray())
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2) grantMedia()
    }

    private fun download(page: WebView, url: String, agent: String, disposition: String, mime: String) {
        val proxy = activeProxy ?: return
        val port = if (proxy.isEmpty()) 0 else bridges[proxy] ?: return toast("Proxy belum siap")
        val cookies = if (multi) WebViewCompat.getProfile(page).cookieManager else CookieManager.getInstance()
        Downloader(this, page, port, token, cookies, agent).start(url, disposition, mime)
    }

    private fun showProgress(value: Int) {
        progress.progress = value
        progress.visibility = if (value in 1..99) View.VISIBLE else View.GONE
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 4) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) saveAvatar(uri)
            return
        }
        if (requestCode == 5) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) Skills.add(this, uri)
            return
        }
        if (requestCode != 1) return
        val clip = data?.clipData
        val files = if (resultCode == RESULT_OK && clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
            else WebChromeClient.FileChooserParams.parseResult(resultCode, data)
        upload?.onReceiveValue(files)
        upload = null
    }

    private fun openChooser(params: WebChromeClient.FileChooserParams): Boolean {
        val intent = params.createIntent()
        if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        return try {
            startActivityForResult(intent, 1)
            true
        } catch (e: ActivityNotFoundException) {
            upload?.onReceiveValue(null)
            upload = null
            toast("Tidak ada aplikasi pemilih file")
            true
        }
    }

    private fun closeWeb() {
        closePopup()
        upload?.onReceiveValue(null)
        upload = null
        media?.deny()
        media = null
        failed.clear()
        retried.clear()
        healed.clear()
        showProgress(0)
        retry.visibility = View.GONE
        container.removeAllViews()
        webs.values.forEach { it.destroy() }
        webs.clear()
        web = null
        activeProxy = null
    }

    private fun clearCache() {
        web?.clearCache(true) // cookie dan login tidak ikut terhapus
        web?.reload()
        toast("Cache dibersihkan")
    }

    private fun open(id: String) {
        val account = accounts.find { it.id == id } ?: accounts.first()
        File(filesDir, "active").writeText(account.id)
        if (account.slot != slot) {
            val target = listOf(MainActivity::class.java, Slot1Activity::class.java, Slot2Activity::class.java, Slot3Activity::class.java)[account.slot]
            startActivity(Intent(this, target).putExtra("id", account.id).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
            return
        }
        activeId = account.id
        // Proxy WebView berlaku se-aplikasi: kalau proxy berbeda, tutup semua halaman
        if (activeProxy != account.proxy) closeWeb()
        closePopup()
        val info = if (account.proxy.isEmpty()) "tanpa proxy" else Core.parseProxy(account.proxy).ifEmpty { "proxy rusak, isi ulang" }
        picker.text = "${serviceOf(account.id).name}: ${account.name}  •  ${if (account.proxy.isEmpty()) "tanpa proxy" else "Proxy"} ▾"
        showAvatar()
        activeProxy = account.proxy

        val key = "${account.id}@${account.service}"
        val cached = webs[key]
        val page = cached ?: createWeb(account.id).also { webs[key] = it }
        web = page
        if (page.parent == null) container.addView(page) else page.bringToFront()
        page.onResume()
        showProgress(if (cached == null) 0 else page.progress)
        retry.visibility = if (page in failed) View.VISIBLE else View.GONE
        // Simpan paling banyak 5 halaman supaya RAM tidak penuh
        while (webs.size > if (multi) 5 else 1) {
            val oldest = webs.keys.first()
            webs.remove(oldest)?.let { container.removeView(it); it.destroy() }
        }
        if (cached == null) withProxy(account) {
            if (webs[key] === page) page.loadUrl(serviceOf(account.id).url)
        }
    }

    // Halaman baru dimuat setelah proxy terpasang; kalau gagal, tidak dimuat
    private fun withProxy(account: Account, done: () -> Unit) {
        val supported = WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
        val executor = Executor { runOnUiThread(it) }
        if (account.proxy.isEmpty()) {
            if (supported && bridges.isNotEmpty()) ProxyController.getInstance().clearProxyOverride(executor, Runnable(done)) else done()
            return
        }
        val port = if (supported) bridges.getOrPut(account.proxy) { Core.startBridge(account.proxy, token) } else 0
        if (port == 0) {
            bridges.remove(account.proxy)
            closeWeb()
            retry.visibility = View.VISIBLE
            toast("Proxy tidak bisa dipasang, halaman tidak dimuat")
            return
        }
        val config = ProxyConfig.Builder().addProxyRule("127.0.0.1:$port").build()
        ProxyController.getInstance().setProxyOverride(config, executor, Runnable(done))
    }

    private fun editProxy() {
        val account = accounts.first { it.id == activeId }
        val input = EditText(this).apply {
            hint = "socks5://user:pass@host:port"
            setText(account.proxy)
            setSingleLine()
            if (account.proxy.isNotEmpty()) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Proxy ${account.name} (kosong = tanpa)")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val line = input.text.toString().trim()
                if (line.isNotEmpty() && Core.parseProxy(line).isEmpty()) {
                    toast("Format proxy salah")
                } else {
                    accounts[accounts.indexOf(account)] = account.copy(proxy = line)
                    save()
                    open(account.id)
                }
            }
            .setNegativeButton("Batal", null)
            .glass()
    }

    private fun chooseAccount() {
        val current = serviceOf(activeId)
        val actions = listOf<Pair<String, () -> Unit>>(
            "+ Tambah akun" to { addAccount() },
            "Ganti nama" to { renameAccount() },
            "Ganti avatar" to { pickAvatar() },
            "Hapus akun" to { confirmDelete() },
            "Matikan" to { turnOff() },
            "Feed media" to { MediaFeed.show(this) },
            "Skills" to { Skills.manage(this, 5) },
            "Hapus AI" to { confirmDeleteService(current) },
            "Ruang AI" to { startActivity(Intent(this, RoomActivity::class.java)) },
            "Pengaturan" to { showSettings() },
        )
        AccountSheet.show(
            this, accounts.map { it.id to it.name }, activeId, actions,
            Services.load(this), current.id,
            pickService = { openService(it) }, addService = { addService() }, removeService = { confirmDeleteService(it) },
        ) { open(it) }
    }

    private fun freeSlot() =
        if (Build.VERSION.SDK_INT >= 28) (0..3).minByOrNull { s -> accounts.count { it.slot == s } } ?: 0 else 0

    private fun openService(service: Service) {
        val i = accounts.indexOfFirst { it.id == activeId }
        if (i < 0 || (accounts[i].service == service.id && web != null)) return
        accounts[i] = accounts[i].copy(service = service.id)
        save()
        open(activeId)
    }

    private fun addService() {
        val name = EditText(this).apply { hint = "Nama AI, contoh: Perplexity"; setSingleLine() }
        val url = EditText(this).apply {
            hint = "Alamat, contoh: perplexity.ai"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(name)
            addView(url)
        }
        AlertDialog.Builder(this)
            .setTitle("Tambah AI")
            .setView(form)
            .setPositiveButton("Simpan") { _, _ ->
                var address = url.text.toString().trim()
                if (!address.contains("://")) address = "https://$address"
                val uri = Uri.parse(address)
                val label = name.text.toString().trim()
                if (label.isEmpty() || uri.scheme != "https" || uri.host?.contains('.') != true) {
                    toast("Isi nama dan alamat https yang benar")
                } else {
                    val service = Service("ai_${System.currentTimeMillis()}", label, address)
                    Services.save(this, Services.load(this) + service)
                    openService(service)
                }
            }
            .setNegativeButton("Batal", null)
            .glass()
    }

    private fun confirmDeleteService(service: Service) {
        if (Services.load(this).size == 1) return toast("Minimal satu AI")
        AlertDialog.Builder(this)
            .setTitle("Hapus ${service.name}?")
            .setMessage("${service.name} dihapus dari daftar. Akunmu tetap ada.")
            .setPositiveButton("Hapus") { _, _ ->
                closeWeb()
                val rest = Services.load(this).filter { it.id != service.id }
                Services.save(this, rest)
                accounts.replaceAll { if (it.service == service.id) it.copy(service = rest.first().id) else it }
                save()
                open(activeId)
            }
            .setNegativeButton("Batal", null)
            .glass()
    }

    private fun showSettings() {
        SettingsSheet.show(this, listOf(
            Setting("Jaga akun hidup", "Akun tetap aktif di latar, baterai lebih boros", keepFile().exists()) { toggleKeep() },
            Setting("Tombol melayang", "Ganti bar atas dengan tombol", File(filesDir, "floating").exists()) { toggle("floating") },
            Setting("Proxy", "Atur proxy akun aktif") { editProxy() },
            Setting("Cek IP", "Lihat IP yang dipakai akun ini") { web?.loadUrl("https://api.ipify.org") },
            Setting("Bank API key", "Simpan dan salin kunci") { showKeys() },
            Setting("Unduhan", "Lihat log unduhan") { showLog() },
            Setting("Bersihkan cache", "Hapus file sementara") { clearCache() },
            Setting("Tema Liquid Glass", "Warna, background, blur") { startActivity(Intent(this, GlassActivity::class.java)) },
            Setting("Notifikasi balasan", "Beri tahu saat AI selesai menjawab", File(filesDir, "notify").exists()) { toggleNotify() },
            Setting("Laporan diagnostik", "Salin tanpa isi chat dan nama") { report() },
            Setting("Diagnostik chat", "Periksa pembacaan chat") { probeChat() },
        ))
    }

    private fun keepFile() = File(filesDir, "keepalive")
    private val keepServices = listOf(KeepService::class.java, Keep1Service::class.java, Keep2Service::class.java, Keep3Service::class.java)

    private fun startKeep() {
        val intent = Intent(this, keepServices[slot])
        runCatching { if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent) }
    }

    private fun toggleKeep() {
        if (keepFile().exists()) {
            keepFile().delete()
            keepServices.forEach { stopService(Intent(this, it)) }
            toast("Mode jaga akun dimatikan")
        } else {
            keepFile().createNewFile()
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
            startKeep()
            toast("Akun yang dibuka dijaga tetap hidup. Baterai lebih boros.")
        }
    }

    private fun toggle(name: String) {
        val file = File(filesDir, name)
        if (file.exists()) file.delete() else file.createNewFile()
        applyLook()
    }

    private fun applyLook() {
        val s = Glass.load(this)
        rootView.background = Glass.photoDrawable(this, s) ?: Glass.gradient(s)
        listOf(picker, menuButton, retry).forEach { Glass.dress(it, s) }
        // Tombol melayang dibuat lebih pekat supaya terbaca di halaman terang
        Glass.dress(floating, s)
        floating.background = Glass.button(this, s)
        val d = resources.displayMetrics.density
        topBar.setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
        picker.maxLines = 1
        listOf(picker, menuButton).forEach { view ->
            view.minHeight = 0
            view.minimumHeight = 0
            view.layoutParams?.let { it.height = (44 * d).toInt(); view.layoutParams = it }
        }
        // Tombol melayang menggantikan bar atas supaya halaman lebih lega
        val float = File(filesDir, "floating").exists()
        topBar.visibility = if (float) View.GONE else View.VISIBLE
        floating.visibility = if (float) View.VISIBLE else View.GONE
    }

    // Ketuk: pilih akun. Tahan: menu. Seret: pindahkan.
    private fun makeFloating(): Button {
        val view = button("\u21C4") { chooseAccount() }
        view.setOnLongClickListener { showSettings(); true }
        var startX = 0f
        var startY = 0f
        var dragging = false
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX - v.translationX
                    startY = e.rawY - v.translationY
                    dragging = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val x = e.rawX - startX
                    val y = e.rawY - startY
                    if (!dragging && Math.hypot((x - v.translationX).toDouble(), (y - v.translationY).toDouble()) > slop) {
                        dragging = true
                        v.cancelLongPress()
                        v.isPressed = false
                    }
                    if (dragging) {
                        v.translationX = x
                        v.translationY = y
                    }
                    dragging
                }
                else -> dragging
            }
        }
        return view
    }

    private fun avatarFile(id: String) = File(filesDir, "avatar_$id.png")

    private fun showAvatar() {
        val file = avatarFile(activeId)
        val image = if (file.exists()) BitmapFactory.decodeFile(file.path) else null
        val size = (28 * resources.displayMetrics.density).toInt()
        val drawable = image?.let { BitmapDrawable(resources, it).apply { setBounds(0, 0, size, size) } }
        picker.setCompoundDrawables(drawable, null, null, null)
    }

    @Suppress("DEPRECATION")
    private fun pickAvatar() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        runCatching { startActivityForResult(intent, 4) }.onFailure { toast("Tidak ada aplikasi galeri") }
    }

    private fun saveAvatar(uri: Uri) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
            val options = BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / 128) }
            val image = contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, options) }!!
            val side = minOf(image.width, image.height)
            val square = Bitmap.createBitmap(image, (image.width - side) / 2, (image.height - side) / 2, side, side)
            avatarFile(activeId).outputStream().use { square.compress(Bitmap.CompressFormat.PNG, 100, it) }
            showAvatar()
        }.onFailure { toast("Gambar gagal diproses") }
    }

    // Isi file dienkripsi dengan kunci Android Keystore
    private fun readList(name: String): MutableList<Pair<String, String>>? {
        val file = File(filesDir, name)
        if (!file.exists()) return mutableListOf()
        val json = Secret.open(file.readText()) ?: return null
        val arr = JSONArray(json)
        return MutableList(arr.length()) { arr.getJSONObject(it).getString("n") to arr.getJSONObject(it).getString("v") }
    }

    private fun writeList(name: String, list: List<Pair<String, String>>) {
        val arr = JSONArray(list.map { JSONObject().put("n", it.first).put("v", it.second) })
        File(filesDir, name).writeText(Secret.seal(arr.toString()))
    }

    // Ketuk untuk memakai, tahan untuk menghapus
    private fun showList(title: String, name: String, secret: Boolean, use: (String) -> Unit) {
        val list = readList(name) ?: return toast("Data tidak bisa dibuka")
        val dialog = AlertDialog.Builder(this)
            .setTitle("$title (tahan untuk hapus)")
            .setItems(list.map { it.first }.toTypedArray()) { _, i -> use(list[i].second) }
            .setPositiveButton("Tambah") { _, _ -> addItem(title, name, secret, use) }
            .setNegativeButton("Tutup", null)
            .glass()
        dialog.listView.setOnItemLongClickListener { _, _, i, _ ->
            dialog.dismiss()
            AlertDialog.Builder(this)
                .setTitle("Hapus ${list[i].first}?")
                .setPositiveButton("Hapus") { _, _ -> list.removeAt(i); writeList(name, list) }
                .setNegativeButton("Batal", null)
                .glass()
            true
        }
    }

    private fun addItem(title: String, name: String, secret: Boolean, use: (String) -> Unit) {
        val label = EditText(this).apply { hint = "Nama"; setSingleLine() }
        val value = EditText(this).apply {
            hint = if (secret) "API key" else "Isi pesan"
            if (secret) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            addView(value)
        }
        AlertDialog.Builder(this)
            .setTitle("Tambah: $title")
            .setView(form)
            .setPositiveButton("Simpan") { _, _ ->
                val n = label.text.toString().trim()
                val v = value.text.toString().trim()
                val list = readList(name)
                if (n.isNotEmpty() && v.isNotEmpty() && list != null) {
                    list.add(n to v)
                    writeList(name, list)
                    showList(title, name, secret, use)
                }
            }
            .setNegativeButton("Batal", null)
            .glass()
    }

    private fun showKeys() = showList("API key", "apikeys", true) { value ->
        val clip = ClipData.newPlainText("API key", value)
        if (Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        toast("API key disalin")
    }

    // Hanya mengisi kotak pesan; tombol kirim tetap kamu yang tekan
    private fun showMessages() = showList("Pesan cepat", "messages", false) { value ->
        val script = "(function(t){var q='textarea,[contenteditable=true]',e=document.activeElement;" +
            "if(!e||!e.matches(q)){var all=Array.from(document.querySelectorAll(q)).filter(function(x){return x.offsetParent});e=all[all.length-1]}" +
            "if(!e)return false;e.focus();return document.execCommand('insertText',false,t)})(" + JSONObject.quote(value) + ")"
        web?.evaluateJavascript(script) { if (it != "true") toast("Kotak pesan tidak ditemukan") }
    }

    // Menyalin susunan halaman TANPA isi teks, untuk membuat Ruang Muse
    private fun probeChat() {
        val script = "(function(){var out=[];function walk(e,d){if(/^(SCRIPT|STYLE|SVG|PATH)$/i.test(e.tagName))return;" +
            "var a=['role','data-testid','aria-label','placeholder','contenteditable','dir','type'].filter(function(n){return e.hasAttribute(n)})" +
            ".map(function(n){return n+'='+e.getAttribute(n).slice(0,30)});" +
            "var own=Array.from(e.childNodes).filter(function(c){return c.nodeType===3}).map(function(c){return c.textContent}).join('').trim();" +
            "if(own)a.push('teks='+own.length+(own.indexOf('TES123')>=0?' [TES]':''));" +
            "if(a.length||/^(TEXTAREA|INPUT|BUTTON)$/.test(e.tagName))out.push(d+' '+e.tagName.toLowerCase()+' '+a.join('; '));" +
            "Array.from(e.children).forEach(function(c){walk(c,d+1)})}walk(document.body,0);return out.join('\\n').slice(-25000)})()"
        web?.evaluateJavascript(script) { raw ->
            val text = JSONTokener(raw).nextValue() as? String ?: return@evaluateJavascript toast("Gagal membaca halaman")
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("diagnostik", text))
            toast("Disalin. Periksa dulu, lalu tempel ke chat.")
        }
    }

    private fun showLog() {
        val file = File(filesDir, "unduhan.log")
        val text = TextView(this).apply {
            text = if (file.exists()) file.readLines().asReversed().joinToString("\n\n") else "Belum ada unduhan"
            setTextIsSelectable(true)
            setPadding(48, 24, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Log unduhan")
            .setView(ScrollView(this).apply { addView(text) })
            .setPositiveButton("Tutup", null)
            .setNeutralButton("Hapus log") { _, _ -> file.delete() }
            .glass()
    }

    private fun renameAccount() {
        val account = accounts.first { it.id == activeId }
        val input = EditText(this).apply {
            setText(account.name)
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Ganti nama")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    accounts[accounts.indexOf(account)] = account.copy(name = name)
                    save()
                    picker.text = picker.text.toString().replaceFirst(account.name, name)
                }
            }
            .setNegativeButton("Batal", null)
            .glass()
    }

    private fun addAccount() {
        if (!multi) {
            Toast.makeText(this, "Perbarui Android System WebView untuk banyak akun", Toast.LENGTH_LONG).show()
            return
        }
        val input = EditText(this).apply {
            hint = "Nama akun"
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Akun baru")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "Akun ${accounts.size + 1}" }
                val account = Account(newId(), name, slot = freeSlot(), service = serviceOf(activeId).id)
                accounts.add(account)
                save()
                open(account.id)
            }
            .setNegativeButton("Batal", null)
            .glass()
    }

    private fun confirmDelete() {
        if (accounts.size == 1) {
            Toast.makeText(this, "Minimal satu akun", Toast.LENGTH_SHORT).show()
            return
        }
        val account = accounts.first { it.id == activeId }
        AlertDialog.Builder(this)
            .setTitle("Hapus ${account.name}?")
            .setMessage("Login akun ini akan dihapus dari HP.")
            .setPositiveButton("Hapus") { _, _ ->
                if (multi) ProfileStore.getInstance().getProfile(account.id)?.let {
                    it.cookieManager.removeAllCookies(null)
                    it.webStorage.deleteAllData()
                }
                closeWeb()
                accounts.remove(account)
                save()
                open(accounts.first().id)
            }
            .setNegativeButton("Batal", null)
            .glass()
    }

    override fun onPause() {
        if (multi) webs.keys.forEach { ProfileStore.getInstance().getProfile(it.substringBefore('@'))?.cookieManager?.flush() }
        else CookieManager.getInstance().flush()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val child = popup
        if (child != null) {
            if (child.canGoBack()) child.goBack() else closePopup()
            return
        }
        val page = web
        if (page != null && page.canGoBack()) page.goBack() else moveTaskToBack(true) // jangan dihancurkan, biar tidak load ulang
    }

    override fun onDestroy() {
        if (::container.isInitialized) {
            agent.stop()
            closeWeb()
        }
        super.onDestroy()
    }
}
