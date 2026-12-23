package io.frontierlabs.namaz.core

/**
 * The streak backup: what goes into the file in the user's Google Drive, and
 * how it is merged back. Pure Kotlin, so the merge rules can be tested.
 *
 * The original days object is preserved. The Drive adapter adds a separate
 * optional library object, so a prayer-only file can still be restored.
 *
 * The file is small, flat JSON, one entry per day:
 *
 *     {"app":"NamazTimings","format":1,
 *      "days":{"2026-09-28":"Fajr,Zuhr,Asr,Maghrib,Isha","2026-09-29":"Fajr"}}
 *
 * A day with an empty string is kept on purpose: it is how "I unmarked that"
 * reaches the backup.
 */
object Backup {

    // Each cursor, ayah and bookmark has its own clock. An explicit removal
    // (value zero) is kept so restoring another phone cannot revive it.
    data class Entry(val time: Long, val value: Int) {
        fun encode() = "$time:$value"
    }

    fun entry(key: String, encoded: String): Entry? {
        val time = encoded.substringBefore(':').toLongOrNull() ?: return null
        val value = encoded.substringAfter(':', "").toIntOrNull() ?: return null
        if (time <= 0 || time >= 32503680000000L) return null
        if (key == "reciter") return if (QuranReading.isRecitation(value)) Entry(time, value) else null
        val range = when (key) {
            "reading", "study" -> 1..6236
            "language", "smart", "nastaliq", "readingMode", "studyMode" -> 0..1
            "en" -> QuranReading.englishEditions.indices
            "ur" -> QuranReading.urduEditions.indices
            "deviceUr", "deviceEn" -> 0..1
            "urduVoice" -> 0..2
            "tafsir" -> 0..7
            "size" -> 0..4
            else -> {
                val id = key.substringAfter(".", "").toIntOrNull() ?: return null
                when (key.substringBefore(".")) {
                    "read", "studied" -> if (id !in 1..6236) return null
                    "star" -> if (id !in 1..99999) return null
                    else -> return null
                }
                0..1
            }
        }
        return if (value in range) Entry(time, value) else null
    }

    fun mergeLibrary(local: Map<String, Entry>, remote: Map<String, Entry>): Map<String, Entry> =
        (local.keys + remote.keys).associateWith { key ->
            listOfNotNull(local[key], remote[key]).maxWith(compareBy<Entry> { it.time }.thenBy { it.value })
        }

    /** Days are "yyyy-mm-dd"; values are the prayers marked that day. */
    fun serialize(days: Map<String, Set<String>>): String = buildString {
        append("{\"app\":\"NamazTimings\",\"format\":1,\"days\":{")
        days.toSortedMap().entries.forEachIndexed { i, (day, done) ->
            if (i > 0) append(',')
            // In the fixed prayer order, so the file reads naturally.
            val names = Tracker.FARD.filter { it in done }.joinToString(",")
            append('"').append(day).append("\":\"").append(names).append('"')
        }
        append("}}")
    }

    /**
     * Read a backup file. Null when it is not one of ours, so a damaged or
     * foreign file can never wipe anything. Unknown prayer names are dropped.
     */
    fun parse(json: String?): Map<String, Set<String>>? {
        if (json.isNullOrBlank() || !json.contains("\"app\":\"NamazTimings\"")) return null
        val out = mutableMapOf<String, Set<String>>()
        Regex("\"(\\d{4}-\\d{2}-\\d{2})\"\\s*:\\s*\"([^\"]*)\"").findAll(json).forEach { m ->
            val names = m.groupValues[2].split(',').map { it.trim() }
                .filter { it in Tracker.FARD }.toSet()
            out[m.groupValues[1]] = names
        }
        return out
    }

    /**
     * Combine the phone's days with the backup's.
     *
     * A day changed on this phone since the last successful backup ([dirty])
     * is taken from the phone -- that is the newest word on it, including an
     * unmarking. Every other day is taken from the backup when it has one,
     * which is what brings a reinstalled phone's history back, and from the
     * phone when it does not, so nothing from before backup was switched on
     * is ever lost.
     */
    fun merge(
        local: Map<String, Set<String>>,
        remote: Map<String, Set<String>>,
        dirty: Set<String>,
    ): Map<String, Set<String>> {
        val out = mutableMapOf<String, Set<String>>()
        for (day in local.keys + remote.keys) {
            out[day] = when {
                day in dirty -> local[day] ?: emptySet()
                day in remote -> remote.getValue(day)
                else -> local.getValue(day)
            }
        }
        return out
    }

    /** How many days in [days] have at least one prayer marked. */
    fun markedDays(days: Map<String, Set<String>>): Int = days.values.count { it.isNotEmpty() }
}
