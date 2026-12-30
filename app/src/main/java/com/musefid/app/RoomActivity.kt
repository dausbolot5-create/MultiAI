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
                ids.forEach { Talk.post(it, text) }
                input.setText("")
            }
        }
        val talk = button("Diskusi") {
            val text = input.text.toString().trim()
            val ids = active().filter { it in picked }
            if (ids.size < 2) toast("Centang minimal 2 AI yang aktif")
            else if (text.isNotEmpty()) {
                val n = rounds
                Talk.group = ids; Talk.topic = text; Talk.turn = 0; Talk.left = n
                Talk.add("Sistem", "Diskusi $n giliran: $text")
                Talk.ask(ids[0], "Diskusi bersama AI lain. Topik: $text\nBeri pendapat singkat, maksimal 80 kata.")
                input.setText("")
            }
        }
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
        listOf(send, talk, stop, clear, share, target, count).forEach {
            Glass.dress(it, style)
            it.isAllCaps = false
            it.minWidth = 0
            it.minimumWidth = 0
        }
        listOf(send, talk).forEach {
            it.background = Glass.accent(this, style)
            it.setTextColor(Color.rgb(8, 17, 31))
        }
        listOf(input, target, count, status, chip).forEach { it.background = Glass.panel(this, style) }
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
        status.text = names.entries.joinToString("\n") { (id, name) -> "$name: ${state(id)}" }
        chip.text = "${names.keys.count { state(it) == "siap" }}/${names.size} siap"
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
            if (left > 0 && number == waiting && group[turn] == id) {
                left--
                if (reply.startsWith("!") || left == 0) {
                    left = 0
                    add("Sistem", "Diskusi selesai")
                } else {
                    turn = (turn + 1) % group.size
                    ask(group[turn], "Topik: $topic\n$name berkata: $reply\nTanggapi singkat, maksimal 80 kata.")
                }
            }
        }
        if (left > 0 && System.currentTimeMillis() - (waiting.toLongOrNull() ?: 0L) > 6 * 60_000) {
            stop()
            add("Sistem", "Diskusi dihentikan: akun tidak membalas")
        }
        handler.postDelayed({ poll() }, 1000)
    }
}
