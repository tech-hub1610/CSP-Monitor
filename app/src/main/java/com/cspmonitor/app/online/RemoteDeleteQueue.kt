package com.cspmonitor.app.online

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class PendingDelete(
    val table: String,
    val key: String
)

/**
 * Durable queue for records deleted locally. The sync pass replays these
 * against the backend so deletions survive offline periods.
 */
object RemoteDeleteQueue {

    private const val PREFS = "remote_sync_deletes"
    private const val KEY_PENDING = "pending"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    @Synchronized
    fun record(table: String, key: String) {
        if (table.isBlank() || key.isBlank()) return
        val current = pending().toMutableList()
        if (current.none { it.table == table && it.key == key }) {
            current += PendingDelete(table, key)
        }
        persist(current)
    }

    @Synchronized
    fun pending(): List<PendingDelete> {
        val raw = prefs?.getString(KEY_PENDING, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val table = item.optString("table")
                    val key = item.optString("key")
                    if (table.isNotBlank() && key.isNotBlank()) {
                        add(PendingDelete(table, key))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun remove(entries: Collection<PendingDelete>) {
        if (entries.isEmpty()) return
        val removeSet = entries.map { it.table to it.key }.toSet()
        persist(pending().filterNot { (it.table to it.key) in removeSet })
    }

    private fun persist(entries: List<PendingDelete>) {
        val array = JSONArray()
        entries.forEach { entry ->
            val item = JSONObject()
            item.put("table", entry.table)
            item.put("key", entry.key)
            array.put(item)
        }
        val editor = prefs?.edit() ?: return
        editor.putString(KEY_PENDING, array.toString())
        editor.apply()
    }
}
