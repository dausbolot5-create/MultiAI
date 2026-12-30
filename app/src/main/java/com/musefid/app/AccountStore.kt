package com.musefid.app

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Account(val id: String, val name: String, val proxy: String = "", val slot: Int = 0, val service: String = "gemini")

/** Baca dan simpan daftar akun (accounts.json, proxy terenkripsi). */
class AccountStore(private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences("musefid", Context.MODE_PRIVATE) }

    fun newId() = "akun_${System.currentTimeMillis()}"

    fun load(accounts: MutableList<Account>) {
        val file = File(context.filesDir, "accounts.json")
        val arr = runCatching {
            JSONArray(if (file.exists()) file.readText() else prefs.getString("accounts", null) ?: "[]")
        }.getOrElse {
            file.renameTo(File(context.filesDir, "accounts.corrupt"))
            JSONArray()
        }
        accounts.clear()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val s = if (Build.VERSION.SDK_INT >= 28) o.optInt("slot", i % 4) else 0
            accounts.add(Account(o.getString("id"), o.getString("name"), Secret.open(o.optString("proxy")) ?: "rusak", s, o.optString("service", "gemini")))
        }
        if (accounts.isEmpty()) accounts.add(Account(newId(), "Akun 1", service = Services.load(context).first().id))
        val active = runCatching { File(context.filesDir, "active").readText() }.getOrDefault("")
        val used = mutableSetOf<String>()
        var renamed = false
        for (account in accounts.sortedBy { it.id != active }) {
            if (used.add(account.name)) continue
            var n = 2
            while (accounts.any { it.name == "Akun $n" }) n++
            accounts[accounts.indexOfFirst { it.id == account.id }] = account.copy(name = "Akun $n")
            used.add("Akun $n")
            renamed = true
        }
        if (renamed || !file.exists()) save(accounts)
        prefs.edit().remove("accounts").apply()
    }

    fun save(accounts: List<Account>) {
        val list = accounts.map { JSONObject().put("id", it.id).put("name", it.name).put("proxy", Secret.seal(it.proxy)).put("slot", it.slot).put("service", it.service) }
        val temp = File(context.filesDir, "accounts.tmp")
        temp.writeText(JSONArray(list).toString())
        temp.renameTo(File(context.filesDir, "accounts.json"))
    }
}
