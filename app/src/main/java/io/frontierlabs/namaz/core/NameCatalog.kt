package io.frontierlabs.namaz.core

internal data class NameEntry(val arabic: String, val latin: String, val english: String, val urdu: String)

/** Text-only lists read from assets independently of the cached library database. */
internal object NameCatalog {
    fun parse(lines: List<String>): List<NameEntry> {
        require(lines.size == 99)
        return lines.map { line ->
            val fields = line.split('|')
            require(fields.size == 4 && fields.all { it.isNotBlank() })
            NameEntry(fields[0], fields[1], fields[2], fields[3])
        }.also { names -> require(names.map { it.arabic }.distinct().size == 99) }
    }
}
