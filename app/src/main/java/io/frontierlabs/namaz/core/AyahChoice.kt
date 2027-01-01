package io.frontierlabs.namaz.core

/** The ayahs a reader can jump to, surah by surah. Ayahs are global verse IDs. */
object AyahChoice {
    data class Section(val surah:Int, val first:Int, val ayahs:List<Int>) {
        fun number(ayah:Int)=(ayah-first+1).toString()
    }

    /** [surahs] holds the first ayah of every surah. */
    fun sections(surahs:List<Int>, passage:QuranReading.Passage):List<Section> = surahs.indices.mapNotNull { i ->
        val from=maxOf(surahs[i],passage.start)
        val to=minOf((surahs.getOrNull(i+1) ?: (QuranReading.LAST+1))-1,passage.end)
        if(from>to) null else Section(i+1,surahs[i],(from..to).toList())
    }

    /** The surah, if one is given, and the ayah typed so far. Null if it is neither "25" nor "2:25". */
    private fun read(query:String):Pair<Int?,String>? {
        // \d would miss Urdu and Arabic digits.
        val numbers=Regex("\\p{Nd}+").findAll(query).map { part -> part.value.map { it.digitToInt() }.joinToString("") }.toList()
        if(numbers.isEmpty() || numbers.size>2) return null
        // Right after "2:" every ayah of the surah is still possible.
        val apart=query.trimStart().dropWhile { it.isDigit() }.isNotBlank()
        return if(apart) (numbers[0].toIntOrNull() ?: 0) to numbers.getOrElse(1) { "" } else null to numbers[0]
    }

    /**
     * "25" finds ayah 25 first and then 250 to 259. "2:25" looks in surah 2 only. Urdu and Arabic digits work,
     * and so does a space or a full stop between the two numbers.
     */
    fun find(sections:List<Section>, query:String):List<Section> {
        if(query.isBlank()) return sections
        val (surah,ayah)=read(query) ?: return emptyList()
        return sections.filter { surah==null || it.surah==surah }.mapNotNull { section ->
            val fits=section.ayahs.filter { section.number(it).startsWith(ayah) }
            if(fits.isEmpty()) null else section.copy(ayahs=fits)
        }.sortedBy { section -> if(section.ayahs.any { section.number(it)==ayah }) 0 else 1 }
    }

    /**
     * The one ayah that [query] names, or null if it could be several. A number alone means the surah of [current]
     * when more than one surah in the passage has it.
     */
    fun exact(sections:List<Section>, query:String, current:Int):Int? {
        val (_,ayah)=read(query) ?: return null
        val found=find(sections,query)
        val same=found.mapNotNull { s -> s.ayahs.firstOrNull { s.number(it)==ayah }?.let { s.surah to it } }
        val here=sections.firstOrNull { current in it.ayahs }?.surah
        return same.singleOrNull()?.second ?: same.firstOrNull { it.first==here }?.second ?: found.singleOrNull()?.ayahs?.singleOrNull()
    }
}
