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
    const val TAQI_SURAH = 7
    const val TAQI_PARA = 8
    fun passageVoice(selected:Int, para:Boolean) =
        if (selected==TAQI_SURAH && para) TAQI_PARA else selected
    fun fullRecording(voice:Int) = voice==TAQI_SURAH || voice==TAQI_PARA
    // The Mishkat recordings mix recitation and translation, without verse timestamps.
    // Never route an ayah button to either long recording.
    fun ayahVoice(voice:Int) = if (fullRecording(voice)) DISPLAYED_URDU else voice
    fun isRecording(voice:Int)=downloadableVoice(voice) || fullRecording(voice)

    private const val NOOR_AUDIO =
        "https://www.nooresunnat.com/Audio/Complete%20Quran/Audio%20Quran%20Taqi%20Usmani/"
    fun mishkatUrl(voice:Int, number:Int):String {
        if(voice==TAQI_PARA) {
            require(number in 1..30)
            return NOOR_AUDIO+"Para%20Wise/Para%20$number.mp3"
        }
        require(voice==TAQI_SURAH && number in 1..114)
        if(number==63) return NOOR_AUDIO+"tu_mr_s_063.mp3"
        val file=when(number) {
            1 -> "001_dTacVzr.mp3"
            2 -> "002.mpeg"
            else -> number.toString().padStart(3,'0')+".mp3"
        }
        return "https://www.jamiat.org.in/media/media/audio/tu_mr_s_$file"
    }
    fun downloadableVoice(voice:Int) = voice in 0..IBRAHIM || voice==ROWWAD_VOICE
    fun audioFileName(surah:Int, ayah:Int, voice:Int):String {
        require(surah in 1..114 && ayah in 1..286 && downloadableVoice(voice))
        return voice.toString()+"-"+surah.toString().padStart(3,'0')+ayah.toString().padStart(3,'0')+".mp3"
    }
    const val DISPLAYED_ENGLISH = 5

    fun recording(edition:Int):Int? = when(edition) {
        3 -> TAQI_SURAH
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
