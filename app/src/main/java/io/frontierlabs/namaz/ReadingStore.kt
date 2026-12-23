package io.frontierlabs.namaz

import android.content.SharedPreferences
import io.frontierlabs.namaz.core.Backup

/** Only these small, validated records go to Drive. Never send searches, audio or texts. */
internal object ReadingStore {
    private const val PREFIX = "library:"

    fun entries(prefs: SharedPreferences) = prefs.all.mapNotNull { (key, v) ->
        if (!key.startsWith(PREFIX) || v !is String) return@mapNotNull null
        val name = key.removePrefix(PREFIX)
        Backup.entry(name, v)?.let { name to it }
    }.toMap()

    fun value(prefs: SharedPreferences, key: String, fallback: Int = 0) =
        Backup.entry(key, prefs.getString(PREFIX + key, "").orEmpty())?.value ?: fallback

    @Synchronized
    fun put(prefs: SharedPreferences, key: String, value: Int) {
        val previous = Backup.entry(key, prefs.getString(PREFIX + key, "").orEmpty())
        if (previous?.value == value) return
        val now = maxOf(System.currentTimeMillis(), (previous?.time ?: 0L) + 1)
        val entry = Backup.Entry(now, value)
        require(Backup.entry(key, entry.encode()) == entry)
        prefs.edit().putString(PREFIX + key, entry.encode()).putBoolean("libraryDirty", true).apply()
    }

    /** Mark ayahs read or not read in a single preference write, preserving bookmarks and other progress. */
    @Synchronized
    fun mark(prefs: SharedPreferences, study: Boolean, ids: Iterable<Int>, read: Boolean = true) {
        val value = if (read) 1 else 0
        val prefix = if (study) "studied." else "read."
        val editor = prefs.edit()
        var changed = false
        val now = System.currentTimeMillis()
        for (id in ids) {
            if (id !in 1..6236) continue
            val key = prefix + id
            val previous = Backup.entry(key, prefs.getString(PREFIX + key, "").orEmpty())
            if ((previous?.value ?: 0) == value) continue
            val entry = Backup.Entry(maxOf(now, (previous?.time ?: 0L) + 1), value)
            editor.putString(PREFIX + key, entry.encode())
            changed = true
        }
        if (changed) editor.putBoolean("libraryDirty", true).apply()
    }

    @Synchronized
    fun restore(prefs: SharedPreferences, uploaded: Map<String, Backup.Entry>) {
        val current = entries(prefs)
        val final = Backup.mergeLibrary(current, uploaded)
        val editor = prefs.edit()
        final.forEach { (key, entry) ->
            if (current[key] != entry) editor.putString(PREFIX + key, entry.encode())
        }
        editor.putBoolean("libraryDirty", final != uploaded).apply()
    }
}
