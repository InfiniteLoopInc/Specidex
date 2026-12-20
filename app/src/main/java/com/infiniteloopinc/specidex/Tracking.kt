package com.infiniteloopinc.specidex

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Species the user is trying to catch, newest first. Kept on the phone only. */
class Tracking(context: Context) {
    private val prefs = context.getSharedPreferences("specidex", Context.MODE_PRIVATE)

    var ids by mutableStateOf(prefs.getString(KEY, "").orEmpty().split("\n").filter { it.isNotBlank() })
        private set

    operator fun contains(id: String) = id in ids

    /** Start or stop tracking. Returns false if the list is full. */
    fun toggle(id: String): Boolean {
        if (id in ids) { ids = ids - id; save(); return true }
        if (ids.size >= MAX) return false
        ids = listOf(id) + ids
        save()
        return true
    }

    /** Stop tracking (it was caught). Returns true if it was being tracked. */
    fun remove(id: String): Boolean {
        if (id !in ids) return false
        ids = ids - id
        save()
        return true
    }

    private fun save() = prefs.edit().putString(KEY, ids.joinToString("\n")).apply()

    companion object {
        private const val KEY = "tracking"
        const val MAX = 30
    }
}
