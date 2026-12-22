package io.frontierlabs.namaz.core

/** All reader positions are global verse IDs (1..6236), including Para boundaries. */
object QuranReading {
    const val LAST = 6236
    data class Passage(val number: Int, val start: Int, val end: Int, val nextStart: Int?) {
        fun indexOf(id: Int) = (id - start).coerceIn(0, end - start)
        fun at(index: Int) = start + index.coerceIn(0, end - start)
    }

    fun passage(starts: List<Int>, initial: Int): Passage {
        require(starts.isNotEmpty() && starts.first() == 1 && starts.last() <= LAST)
        val id = initial.coerceIn(1, LAST)
        val index = starts.indexOfLast { it <= id }
        val next = starts.getOrNull(index + 1)
        return Passage(index + 1, starts[index], (next ?: (LAST + 1)) - 1, next)
    }

    fun urdu(tafsir: Int) = tafsir in 0..3
    // Append rather than shifting the published English edition IDs.
    const val JALANDHRY = 8
    const val SAHEEH = 9
    const val ROWWAD = 12
    val urduEditions = listOf(0,1,2,3,JALANDHRY,10,11)
    val englishEditions = listOf(4,5,6,7,SAHEEH,ROWWAD)
    fun isUrduEdition(edition:Int) = edition in urduEditions
    fun edition(tafsir: Int, urduEdition: Int, english: Int) =
        if (urdu(tafsir)) urduEditions.getOrElse(urduEdition) { 0 }
        else englishEditions.getOrElse(english) { 4 }
    // IDs 0/1/2 are existing Arabic, Shamshad and Ibrahim recordings.
    // Do not renumber them: the downloaded file cache uses these IDs.
    const val SHAMSHAD = 1
    const val IBRAHIM = 2
    // Voice ID 3 is retired; do not reuse its cache filenames.
    const val DISPLAYED_URDU = 4
    const val ROWWAD_VOICE = 6
    fun isRecording(voice:Int) = downloadableVoice(voice)
    fun downloadableVoice(voice:Int) = voice in 0..IBRAHIM || voice==ROWWAD_VOICE
    fun audioFileName(surah:Int, ayah:Int, voice:Int):String {
        require(surah in 1..114 && ayah in 1..286 && downloadableVoice(voice))
        return voice.toString()+"-"+surah.toString().padStart(3,'0')+ayah.toString().padStart(3,'0')+".mp3"
    }
    const val DISPLAYED_ENGLISH = 5

    fun recording(edition:Int):Int? = when(edition) {
        JALANDHRY -> SHAMSHAD
        SAHEEH -> IBRAHIM
        ROWWAD -> ROWWAD_VOICE
        else -> null
    }
    fun translationVoice(edition:Int, deviceVoice:Boolean=false):Int {
        if(!deviceVoice) recording(edition)?.let { return it }
        return if(isUrduEdition(edition)) DISPLAYED_URDU else DISPLAYED_ENGLISH
    }

    /** Only forward traversal counts; reopening at a saved position doesn't mark earlier verses. */
    fun passed(p: Passage, previousIndex: Int, nextIndex: Int): IntRange {
        val size = p.end - p.start + 1
        val from = previousIndex.coerceIn(0, size)
        val until = nextIndex.coerceIn(0, size)
        return (p.start + from) until (p.start + until)
    }
}
