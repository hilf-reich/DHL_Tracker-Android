package de.tom.dhltracker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Shipment(val name: String, val code: String)

class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("dhl", Context.MODE_PRIVATE)

    fun loadKey(): String = p.getString("key", "") ?: ""

    fun saveKey(k: String) = p.edit().putString("key", k).apply()

    fun loadStatus(code: String): String? = p.getString("st_$code", null)

    fun saveStatus(code: String, status: String) = p.edit().putString("st_$code", status).apply()

    fun isDone(code: String): Boolean = p.getBoolean("done_$code", false)

    fun markDone(code: String) = p.edit().putBoolean("done_$code", true).apply()

    fun loadShipments(): List<Shipment> {
        val a = JSONArray(p.getString("items", "[]"))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Shipment(o.optString("name"), o.getString("code"))
        }
    }

    fun saveShipments(list: List<Shipment>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("name", it.name).put("code", it.code)) }
        p.edit().putString("items", a.toString()).apply()
    }
}
