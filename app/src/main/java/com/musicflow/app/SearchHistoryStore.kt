package com.musicflow.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONException

/** Called on the UI thread. Only this preference file is excluded from backup. */
internal class SearchHistoryStore(context: Context, private val section: SearchSection) {
    private val prefs = context.getSharedPreferences("search_history", Context.MODE_PRIVATE)

    fun read(): List<String> {
        val raw = prefs.getString(section.name, null) ?: return emptyList()
        return try {
            val rows = JSONArray(raw)
            List(rows.length()) { rows.getString(it) }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    private fun save(rows: List<String>) {
        val edit = prefs.edit()
        if (rows.isEmpty()) edit.remove(section.name)
        else edit.putString(section.name, JSONArray(rows).toString())
        edit.apply()
    }

    fun record(query: String) {
        val previous = read()
        val updated = SearchHistory.record(previous, query)
        if (updated != previous) save(updated)
    }

    fun remove(query: String) = save(read() - query)
    fun clear() = save(emptyList())
}
