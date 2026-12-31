package com.musefid.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class RoomActivity : Activity() {
    private val room by lazy { File(filesDir, "room").apply { mkdirs() } }
    private val chat by lazy { File(room, "chat.jsonl") }
    private val handler = Handler(Looper.getMainLooper())
    private val names = LinkedHashMap<String, String>()
    private val colors = listOf("#2E5E4E", "#5B3F7A", "#7A4A2B", "#2B5C74", "#6E3048", "#55602A")
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private var shown = -1L
    private lateinit var status: TextView
    private lateinit var chip: TextView
    private lateinit var halt: Button

    private lateinit var box: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val arr = runCatching { JSONArray(File(filesDir, "accounts.json").readText()) }.getOrDefault(JSONArray())
        val services = Services.load(this)
        for (i in 0 until arr.length()) arr.getJSONObject(i).let { o ->
            services.forEach { s ->
                val id = "${o.getString("id")}@${s.id}"
                if (System.currentTimeMillis() - File(room, "alive_$id").lastModified() < 6000) names[id] = "${s.name} · ${o.getString("name")}"
            }
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        scroll = ScrollView(this).apply { addView(list) }
        val pickFile = File(room, "pick")
        val picked = runCatching { pickFile.readLines() }.getOrDefault(emptyList()).filter { it in names }.toMutableSet()
        if (picked.isEmpty()) picked.addAll(names.keys)
        fun summary() = if (picked.size == names.size) "Semua AI ▾" else "${picked.size} dipilih ▾"
        val target = Button(this).apply { text = summary() }
        target.setOnClickListener { choose(picked) { pickFile.writeText(picked.joinToString("\n")); target.text = summary() } }
        val turns = listOf(2, 4, 6, 10, 20)
        var rounds = 6
        val count = Button(this).apply { text = "$rounds giliran ▾" }
        count.setOnClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle("Jumlah giliran diskusi")
                .setItems(turns.map { "$it giliran" }.toTypedArray()) { _, i -> rounds = turns[i]; count.text = "$rounds giliran ▾" }
                .glass()
        }
        val styles = listOf("Singkat", "Detail", "Bebas")
        val styleFile = File(room, "style")
        Talk.style = runCatching { styleFile.readText() }.getOrDefault("Singkat")
        val mode = Button(this).apply { text = "${Talk.style} ▾" }
        mode.setOnClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle("Gaya jawaban AI")
                .setItems(arrayOf("Singkat (maks 80 kata)", "Detail (maks 300 kata)", "Bebas (tanpa aturan)")) { _, i ->
                    Talk.style = styles[i]
                    styleFile.writeText(styles[i])
                    mode.text = "${styles[i]} ▾"
                }
                .glass()
        }
        val input = EditText(this).apply {
            hint = "Pesan atau topik diskusi"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        fun button(label: String, action: () -> Unit) = Button(this).apply { text = label; setOnClickListener { action() } }
        val send = button("Kirim") {
            val text = input.text.toString().trim()
            val ids = active().filter { it in picked }
            if (ids.isEmpty()) toast("AI yang dicentang belum aktif. Buka dulu halamannya.")
            else if (text.isNotEmpty()) {
                Talk.add("Kamu", text)
                ids.forEach { Talk.post(it, if (Talk.style == "Bebas") text else "$text\n\n(${Talk.rules()})") }
                input.setText("")
            }
        }
        val talk = button("Diskusi") {
            val text = input.text.toString().trim()
            val ids = active().filter { it in picked }
            if (ids.size < 2) toast("Centang minimal 2 AI yang aktif")
            else if (text.isNotEmpty()) {
                val n = rounds
                // Urutan mengikuti nama yang disebut; "nama: tugas" (2 atau lebih) jadi alur
                fun ai(id: String) = names[id].orEmpty().substringBefore(" · ")
                val known = active().sortedBy { it !in picked }
                val regex = Regex("\\b(" + known.map { Regex.escape(ai(it)) }.distinct().joinToString("|") + ")\\s*:", RegexOption.IGNORE_CASE)
                val hits = regex.findAll(text).toList()
                val steps = hits.mapIndexed { i, hit ->
                    val end = hits.getOrNull(i + 1)?.range?.first ?: text.length
                    known.first { ai(it).equals(hit.groupValues[1], true) } to text.substring(hit.range.last + 1, end).trim()
                }.filter { it.second.isNotEmpty() }
                if (steps.size >= 2) {
                    Talk.group = steps.map { it.first }
                    Talk.tasks = steps.map { it.second }
                    Talk.topic = text.substring(0, hits[0].range.first).trim()
                } else {
                    Talk.tasks = emptyList()
                    Talk.group = ids.sortedBy { text.indexOf(ai(it), ignoreCase = true).let { at -> if (at < 0) text.length else at } }
                    Talk.topic = text
                }
                Talk.turn = 0; Talk.left = if (steps.size >= 2) steps.size else n
                Talk.add("Sistem", (if (steps.size >= 2) "Alur otomatis: " else "Diskusi $n giliran: ") + text)
                Talk.ask(Talk.group[0], Talk.prompt(Talk.group[0]))
                input.setText("")
            }
        }
        box = input
        val polish = button("Rapikan") {
            val text = input.text.toString().trim()
            val ids = active().filter { it in picked }
            if (text.isEmpty()) toast("Ketik idemu dulu")
            else if (ids.isEmpty()) toast("Centang AI yang aktif dulu")
            else android.app.AlertDialog.Builder(this)
                .setTitle("AI mana yang merapikan?")
                .setItems(ids.map { names[it].orEmpty() }.toTypedArray()) { _, i ->
                    val team = ids.joinToString { names[it].orEmpty().substringBefore(" · ") }
                    Talk.add("Sistem", "Merapikan: $text")
                    Talk.polishing = Talk.post(ids[i], "Kamu ahli prompt. Ubah ide di bawah menjadi satu prompt siap pakai untuk tim AI: $team. " +
                        "Sebutkan tugas tiap AI secara berurutan, format hasil, batasan, dan kriteria selesai. Jangan kerjakan idenya. " +
                        "Balas HANYA isi prompt, maksimal 150 kata.\nIde: $text")
                }
                .glass()
        }
        val preset = button("Preset") { presets() }
        val flow = button("Alur") { editFlow(input.text.toString().trim()) }
        val stop = button("Stop") {
            Talk.stop()
            Talk.add("Sistem", "Diskusi dihentikan")
        }
        val clear = button("Hapus") { chat.delete() }
        val share = button("Bagikan") {
            val lines = runCatching { chat.readLines() }.getOrDefault(emptyList()).mapNotNull { line ->
                runCatching { JSONObject(line) }.getOrNull()?.let { "${it.optString("w")}: ${it.optString("t")}" }
            }
            if (lines.isEmpty()) {
                Toast.makeText(this, "Obrolan masih kosong", Toast.LENGTH_SHORT).show()
            } else {
                val kirim = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n\n").takeLast(100_000))
                startActivity(Intent.createChooser(kirim, "Bagikan obrolan"))
            }
        }
        fun row(vararg views: android.view.View) = LinearLayout(this).apply {
            views.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }
        status = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        val style = Glass.load(this)
        chip = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        halt = stop
        fun label(value: String, size: Float) = TextView(this).apply { text = value; textSize = size; setTextColor(Color.WHITE) }
        fun lp(w: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, -2, weight).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
        listOf(send, talk, stop, clear, share, target, count, mode, polish, flow, preset).forEach {
            Glass.dress(it, style)
            it.isAllCaps = false
            it.minWidth = 0
            it.minimumWidth = 0
        }
        listOf(send, talk).forEach {
            it.background = Glass.accent(this, style)
            it.setTextColor(Color.rgb(8, 17, 31))
        }
        listOf(input, target, count, mode, polish, flow, preset, status, chip).forEach { it.background = Glass.panel(this, style) }
        input.setPadding(dp(16), dp(12), dp(16), dp(12))
        share.textSize = 12f
        share.minHeight = 0
        share.minimumHeight = 0
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("‹", 28f).apply { setPadding(dp(4), 0, dp(16), 0); setOnClickListener { finish() } })
            addView(label("Ruang AI", 18f), lp(0, 1f))
            addView(chip, lp(-2))
            addView(share, lp(-2))
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(10))
            addView(top)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(status, lp(-1))
            addView(LinearLayout(context).apply { addView(target, lp(0, 1f)); addView(count, lp(0, 1f)); addView(clear, lp(-2)) })
            addView(LinearLayout(context).apply { addView(mode, lp(0, 1.6f)); addView(polish, lp(0, 1f)); addView(flow, lp(0, 1f)); addView(preset, lp(0, 1f)) })
            addView(input, lp(-1))
            addView(LinearLayout(context).apply { addView(send, lp(0, 1f)); addView(talk, lp(0, 1f)); addView(stop, lp(0, 1f)) })
        }
        setContentView(LinearLayout(this).apply {
            fitsSystemWindows = true
            addView(body, LinearLayout.LayoutParams(-1, -1))
        })
        findViewById<android.view.ViewGroup>(android.R.id.content).addView(Glass.backdrop(this, style), 0)
        Talk.start(room, names)
        refresh()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun state(id: String) = when {
        id !in active() -> "belum aktif, buka akunnya dulu"
        File(room, "busy_$id").exists() -> "sedang menjawab…"
        room.list()?.any { it.startsWith("in_$id-") } == true -> "antre"
        else -> "siap"
    }

    private fun active() = names.keys.filter { System.currentTimeMillis() - File(room, "alive_$it").lastModified() < 6000 }

    private fun presets() {
        val file = File(room, "presets")
        val list = runCatching { JSONArray(file.readText()).let { a -> MutableList(a.length()) { a.getString(it) } } }.getOrDefault(mutableListOf())
        fun labels() = list.map { it.replace('\n', ' ').take(60) }.toTypedArray()
        val builder = android.app.AlertDialog.Builder(this)
            .setTitle(if (list.isEmpty()) "Belum ada preset" else "Tempel preset")
            .setPositiveButton("Simpan isi kotak") { _, _ ->
                val text = box.text.toString().trim()
                if (text.isEmpty()) toast("Ketik dulu di kotak pesan")
                else {
                    file.writeText(JSONArray(list + text).toString())
                    toast("Preset disimpan")
                }
            }
            .setNegativeButton("Tutup", null)
        if (list.isNotEmpty()) {
            builder.setItems(labels()) { _, i -> box.text.insert(box.selectionStart.coerceAtLeast(0), list[i]) }
            builder.setNeutralButton("Hapus…") { _, _ ->
                android.app.AlertDialog.Builder(this)
                    .setTitle("Hapus preset")
                    .setItems(labels()) { _, i ->
                        list.removeAt(i)
                        file.writeText(JSONArray(list).toString())
                    }
                    .glass()
            }
        }
        builder.glass()
    }

    // Susun langkah: tiap AI baru dikirimi setelah hasil langkah sebelumnya masuk
    private fun editFlow(goal: String) {
        val ids = active()
        if (ids.isEmpty()) return toast("Belum ada AI yang aktif")
        val file = File(room, "flow")
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(4), dp(20), dp(4)) }
        val rows = mutableListOf<Pair<Button, EditText>>()
        fun addStep(id: String, task: String) {
            val block = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
            val who = Button(this).apply { isAllCaps = false; tag = id; text = "${names[id]} ▾" }
            val input = EditText(this).apply { hint = "Tugas AI ini"; setText(task); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
            val row = who to input
            who.setOnClickListener {
                android.app.AlertDialog.Builder(this)
                    .setItems(ids.map { names[it].orEmpty() }.toTypedArray()) { _, i -> who.tag = ids[i]; who.text = "${names[ids[i]]} ▾" }
                    .glass()
            }
            val remove = Button(this).apply { text = "×"; contentDescription = "Hapus langkah" }
            remove.setOnClickListener { form.removeView(block); rows.remove(row) }
            block.addView(LinearLayout(this).apply { addView(who, LinearLayout.LayoutParams(0, -2, 1f)); addView(remove, LinearLayout.LayoutParams(dp(56), -2)) })
            block.addView(input)
            form.addView(block, form.childCount - 1)
            rows.add(row)
        }
        val more = Button(this).apply { text = "+ Tambah langkah"; isAllCaps = false }
        form.addView(more)
        more.setOnClickListener { addStep(ids[rows.size % ids.size], "") }
        val saved = runCatching { JSONArray(file.readText()) }.getOrDefault(JSONArray())
        for (i in 0 until saved.length()) saved.getJSONObject(i).let { if (it.getString("id") in ids) addStep(it.getString("id"), it.getString("task")) }
        if (rows.isEmpty()) {
            addStep(ids[0], "")
            addStep(ids[1 % ids.size], "")
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Alur kerja")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Jalankan") { _, _ ->
                val steps = rows.map { (who, input) -> who.tag as String to input.text.toString().trim() }
                file.writeText(JSONArray(steps.map { JSONObject().put("id", it.first).put("task", it.second) }).toString())
                if (steps.isEmpty() || steps.any { it.second.isEmpty() }) toast("Isi tugas di tiap langkah, lalu tekan Jalankan lagi")
                else {
                    Talk.stop()
                    Talk.group = steps.map { it.first }
                    Talk.tasks = steps.map { it.second }
                    Talk.topic = goal; Talk.turn = 0; Talk.left = steps.size
                    Talk.add("Sistem", "Alur: " + steps.mapIndexed { i, step -> "${i + 1}. ${names[step.first]}: ${step.second}" }.joinToString("\n"))
                    Talk.ask(Talk.group[0], Talk.prompt(Talk.group[0]))
                    box.setText("")
                }
            }
            .setNegativeButton("Batal", null)
            .glass()
    }

    // Daftar centang, dikelompokkan per akun
    private fun choose(picked: MutableSet<String>, done: () -> Unit) {
        if (names.isEmpty()) return toast("Belum ada AI yang aktif")
        val accent = android.content.res.ColorStateList.valueOf(Color.parseColor(Glass.presets[Glass.load(this).preset].accent))
        val boxes = LinkedHashMap<String, android.widget.CheckBox>()
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(4), dp(24), dp(4)) }
        names.entries.groupBy { it.value.substringAfter(" · ") }.forEach { (account, entries) ->
            form.addView(TextView(this).apply {
                text = account
                textSize = 13f
                setTextColor(accent.defaultColor)
                setPadding(0, dp(12), 0, dp(4))
            })
            entries.forEach { (id, name) ->
                val box = android.widget.CheckBox(this).apply {
                    text = name.substringBefore(" · ")
                    textSize = 16f
                    setTextColor(Color.WHITE)
                    buttonTintList = accent
                    isChecked = id in picked
                    setPadding(dp(8), dp(10), 0, dp(10))
                }
                boxes[id] = box
                form.addView(box, LinearLayout.LayoutParams(-1, -2))
            }
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Pilih AI yang dipakai")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Pakai") { _, _ ->
                val checked = boxes.filterValues { it.isChecked }.keys
                if (checked.isEmpty()) toast("Centang minimal satu AI")
                else {
                    picked.clear()
                    picked.addAll(checked)
                    done()
                }
            }
            .setNegativeButton("Batal", null)
            .setNeutralButton("Semua / kosong", null)
            .glass()
        // Tombol ini tidak menutup dialog
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val all = boxes.values.all { it.isChecked }
            boxes.values.forEach { it.isChecked = !all }
        }
    }

    private fun bubble(who: String, text: String) {
        val mine = who == "Kamu"
        val system = who == "Sistem"
        val index = names.values.indexOf(who).coerceAtLeast(0)
        val view = TextView(this).apply {
            this.text = if (mine || system) text else "$who\n$text"
            textSize = if (system) 12f else 15f
            setTextColor(if (system) Color.LTGRAY else Color.WHITE)
            setTextIsSelectable(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            maxWidth = resources.displayMetrics.widthPixels * 82 / 100
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor(if (mine) "#1565C0" else if (system) "#262626" else this@RoomActivity.colors[index % this@RoomActivity.colors.size]))
            }
        }
        val place = LinearLayout.LayoutParams(-2, -2).apply {
            gravity = if (mine) Gravity.END else if (system) Gravity.CENTER_HORIZONTAL else Gravity.START
            topMargin = dp(8)
        }
        list.addView(view, place)
    }

    private fun refresh() {
        status.text = names.entries.filter { state(it.key) != "siap" }.joinToString("\n") { (id, name) -> "$name: ${state(id)}" }
        status.visibility = if (status.text.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        chip.text = "${names.keys.count { state(it) == "siap" }}/${names.size} siap"
        Talk.draft?.let { box.setText(it); Talk.draft = null }
        halt.visibility = if (Talk.left > 0) android.view.View.VISIBLE else android.view.View.GONE
        val size = chat.length()
        if (size != shown) {
            shown = size
            list.removeAllViews()
            if (size == 0L) bubble("Sistem", "💬\nPilih minimal 2 akun aktif untuk mulai diskusi.\nBuka dulu tiap AI sekali, lalu masuk ke Ruang.")
            else chat.readLines().takeLast(100).forEach { line ->
                runCatching { JSONObject(line) }.getOrNull()?.let { bubble(it.getString("w"), it.getString("t")) }
            }
            scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }
        handler.postDelayed({ refresh() }, 1000)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}

object Talk {
    private val handler = Handler(Looper.getMainLooper())
    private var names: Map<String, String> = emptyMap()
    private var running = false
    private lateinit var room: File
    private var waiting = ""    // nomor pesan giliran yang ditunggu
    private var stoppedAt = 0L
    var group = listOf<String>()
    var topic = ""
    var turn = 0
    var left = 0
    var style = "Singkat"
    var tasks = listOf<String>() // kosong = diskusi biasa, terisi = mode Alur
    var polishing = ""
    var draft: String? = null

    fun rules() = "Aturan: langsung ke isi dan kerjakan sekarang. Tanpa salam, pujian, mengulang tugas, atau janji akan mengerjakan. " +
        "Bahasa Indonesia. Maksimal ${if (style == "Detail") 300 else 80} kata."

    // Tiap giliran membawa nama, tugas, dan balasan sebelumnya
    fun prompt(id: String, previous: String = ""): String {
        val me = names[id].orEmpty().substringBefore(" · ")
        if (tasks.isNotEmpty()) return "Kamu adalah $me, langkah ${turn + 1} dari ${tasks.size} dalam alur kerja tim AI." +
            (if (topic.isEmpty()) "" else "\nTujuan: $topic") + "\nTugasmu: ${tasks[turn]}" +
            (if (previous.isEmpty()) "" else "\n\nHasil langkah sebelumnya dari $previous") +
            (if (left == 1) "\n\nLangkah terakhir: cek hasil terhadap tujuan, lalu tulis hasil akhir lengkap." else "") +
            (if (style == "Bebas") "" else "\n\n${rules()}")
        return "Diskusi tim AI. Kamu adalah $me. Kerjakan hanya bagianmu.\nTugas: $topic" +
            (if (previous.isEmpty()) "" else "\n\nHasil sebelumnya dari $previous") +
            (if (left == 1) "\n\nIni giliran terakhir: tulis hasil akhir gabungan." else "") +
            (if (style == "Bebas") "" else "\n\n${rules()}")
    }

    fun start(dir: File, accounts: Map<String, String>) {
        room = dir
        names = accounts
        if (!running) {
            running = true
            poll()
        }
    }

    fun post(id: String, text: String): String {
        val number = System.currentTimeMillis().toString()
        File(room, "in_$id-$number").writeText(text)
        return number
    }

    fun ask(id: String, text: String) {
        waiting = post(id, text)
    }

    fun add(who: String, text: String) = File(room, "chat.jsonl").appendText(JSONObject().put("w", who).put("t", text).toString() + "\n")

    fun stop() {
        left = 0
        waiting = ""
        polishing = ""
        stoppedAt = System.currentTimeMillis()
        room.listFiles { f -> f.name.startsWith("in_") }?.forEach { it.delete() }
    }

    private fun poll() {
        val replies = room.listFiles { f -> f.name.startsWith("out_") && f.name.contains('-') }.orEmpty()
        replies.sortedBy { it.name.substringAfter('-') }.forEach { file ->
            val id = file.name.removePrefix("out_").substringBefore('-')
            val number = file.name.substringAfter('-')
            val reply = file.readText()
            file.delete()
            val name = names[id]
            // Balasan untuk pesan sebelum Stop dibuang
            if (name == null || (number.toLongOrNull() ?: 0L) <= stoppedAt) return@forEach
            add(name, reply.removePrefix("!"))
            if (number == polishing) {
                polishing = ""
                if (!reply.startsWith("!")) draft = reply
            }
            if (left > 0 && number == waiting && group[turn] == id) {
                left--
                if (reply.startsWith("!") || left == 0) {
                    left = 0
                    add("Sistem", if (reply.startsWith("!")) "Berhenti: $name gagal membalas" else "Selesai")
                } else {
                    turn = (turn + 1) % group.size
                    ask(group[turn], prompt(group[turn], "$name: $reply"))
                }
            }
        }
        if (left > 0 && System.currentTimeMillis() - (waiting.toLongOrNull() ?: 0L) > 16 * 60_000) {
            stop()
            add("Sistem", "Diskusi dihentikan: akun tidak membalas")
        }
        handler.postDelayed({ poll() }, 1000)
    }
}
