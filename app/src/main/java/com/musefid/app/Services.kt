package com.musefid.app

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Service(val id: String, val name: String, val url: String) {
    val host: String get() = Uri.parse(url).host ?: ""
}

/** Daftar AI (services.json). Bisa ditambah dan dihapus dari aplikasi. */
object Services {
    private val defaults = listOf(
        Service("gemini", "Gemini", "https://gemini.google.com"),
        Service("chatgpt", "ChatGPT", "https://chatgpt.com"),
        Service("qwen", "Qwen", "https://chat.qwen.ai"),
        Service("deepseek", "DeepSeek", "https://chat.deepseek.com"),
        Service("claude", "Claude", "https://claude.ai"),
    )

    fun load(c: Context): List<Service> = runCatching {
        val arr = JSONArray(File(c.filesDir, "services.json").readText())
        List(arr.length()) {
            val o = arr.getJSONObject(it)
            Service(o.getString("id"), o.getString("name"), o.getString("url"))
        }
    }.getOrNull()?.ifEmpty { null } ?: defaults

    fun save(c: Context, list: List<Service>) {
        val arr = JSONArray(list.map { JSONObject().put("id", it.id).put("name", it.name).put("url", it.url) })
        val temp = File(c.filesDir, "services.tmp")
        temp.writeText(arr.toString())
        temp.renameTo(File(c.filesDir, "services.json"))
    }
}
