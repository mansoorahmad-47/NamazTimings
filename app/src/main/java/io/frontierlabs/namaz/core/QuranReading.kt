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
    const val ALAFASY = 0
    const val SHAMSHAD = 1
    const val IBRAHIM = 2
    // Voice ID 3 is retired; do not reuse its cache filenames.
    const val DISPLAYED_URDU = 4
    const val ROWWAD_VOICE = 6
    // These IDs are shared by offline files and reading preferences. Never use list positions.
    enum class AudioProvider(val label:String) {
        TANZIL("Tanzil"), EVERY_AYAH("EveryAyah"), MP3_QURAN("MP3Quran")
    }
    data class Reciter(
        val id:Int, val name:String, val urdu:String, val recording:String,
        val provider:AudioProvider = AudioProvider.TANZIL
    )
    val reciters = listOf(
        Reciter(ALAFASY, "Mishary Alafasy", "مشاری العفاسی", "Alafasy_128kbps", AudioProvider.EVERY_AYAH),
        Reciter(10, "Abdul Basit Abdus Samad", "عبد الباسط عبد الصمد", "abdulbasit"),
        Reciter(11, "Abdul Basit Abdus Samad · Mujawwad", "عبد الباسط عبد الصمد · مجود", "abdulbasit-mjwd"),
        Reciter(12, "Abdur Rahman As-Sudais", "عبد الرحمن السدیس", "sudais"),
        Reciter(13, "Saud Ash-Shuraim", "سعود الشریم", "shuraim"),
        Reciter(14, "Maher Al-Muaiqly", "ماہر المعیقلی", "muaiqly"),
        Reciter(15, "Mahmoud Khalil Al-Husary", "محمود خلیل الحصری", "husary"),
        Reciter(16, "Muhammad Siddiq Al-Minshawi", "محمد صدیق المنشاوی", "minshawi"),
        Reciter(17, "Muhammad Siddiq Al-Minshawi · Mujawwad", "محمد صدیق المنشاوی · مجود", "minshawi-mjwd"),
        Reciter(18, "Saad Al-Ghamdi", "سعد الغامدی", "ghamadi"),
        Reciter(19, "Abdullah Al-Juhany", "عبداللہ الجہنی", "juhany"),
        Reciter(20, "Ali Al-Hudhaify", "علی الحذیفی", "hudhaify"),
        Reciter(21, "Abu Bakr Ash-Shatri", "ابو بکر الشاطری", "shateri"),
        Reciter(22, "Abdullah Basfar", "عبداللہ بصفر", "basfar"),
        Reciter(23, "Muhammad Ayyub", "محمد ایوب", "ayyub"),
        Reciter(24, "Muhammad Jibreel", "محمد جبریل", "jibreel"),
        Reciter(25, "Badr Al-Turki", "بدر الترکی", "badr-turki/r1", AudioProvider.MP3_QURAN),
        Reciter(26, "Yasser Al-Dousary", "یاسر الدوسری", "Yasser_Ad-Dussary_128kbps", AudioProvider.EVERY_AYAH)
    )
    private val recitersById = reciters.associateBy { it.id }
    fun reciterOrDefault(id:Int) = recitersById[id] ?: recitersById.getValue(ALAFASY)
    fun isRecitation(voice:Int) = voice in recitersById
    fun isRecording(voice:Int) = downloadableVoice(voice)
    fun downloadableVoice(voice:Int) = isRecitation(voice) || voice==SHAMSHAD || voice==IBRAHIM || voice==ROWWAD_VOICE
    fun audioFileName(surah:Int, ayah:Int, voice:Int):String {
        require(surah in 1..114 && ayah in 1..286 && downloadableVoice(voice))
        return voice.toString()+"-"+surah.toString().padStart(3,'0')+ayah.toString().padStart(3,'0')+".mp3"
    }
    fun audioUrl(surah:Int, ayah:Int, voice:Int):String {
        val file=audioFileName(surah,ayah,voice).substringAfter('-')
        return when(voice) {
            SHAMSHAD -> "https://everyayah.com/data/translations/urdu_shamshad_ali_khan_46kbps/$file"
            IBRAHIM -> "https://everyayah.com/data/English/Sahih_Intnl_Ibrahim_Walk_192kbps/$file"
            ROWWAD_VOICE -> "https://d.quranenc.com/data/audio/english_rwwad/$file"
            else -> {
                val reciter=recitersById.getValue(voice)
                when(reciter.provider) {
                    AudioProvider.TANZIL -> "https://tanzil.net/res/audio/${reciter.recording}/$file"
                    AudioProvider.EVERY_AYAH -> "https://everyayah.com/data/${reciter.recording}/$file"
                    AudioProvider.MP3_QURAN -> "https://api.mp3quran.net/v4/recitations/${reciter.recording}/surahs/$surah/clip?ayah=$ayah"
                }
            }
        }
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

    private val waqfSpace = Regex(" (?=[\\u06D6-\\u06DC])")
    /**
     * Tanzil puts a space before each waqf sign. Joined to its word instead, the sign sits
     * above the end of the last letter and can't wrap onto the next line by itself.
     * In 2:72 a hamza follows a dagger alef. Stored as a mark, it would be drawn on top of that alef.
     * The King Fahd Complex writes it as a letter of its own, as in the printed Madinah mushaf.
     * For drawing only: Tanzil's terms require the stored text to stay verbatim.
     */
    fun forDisplay(ayah: String) = ayah.replace(waqfSpace, "").replace("\u0670\u0654", "\u0670\u0621")

    /** Al-Faatiha counts its Bismillah as an ayah, and At-Tawbah has none. */
    fun hasBismillah(surah:Int) = surah in 2..114 && surah!=9
    /** Tanzil keeps the Bismillah in front of a surah's first ayah. Split them, so each gets its own line. */
    fun opening(surah:Int, ayah:Int, text:String):Pair<String?,String> {
        if(ayah!=1 || !hasBismillah(surah) || !text.startsWith('\u0628')) return null to text
        val words=text.split(' ',limit=5)
        return if(words.size==5) words.take(4).joinToString(" ") to words[4] else null to text
    }

    /** One ayah as a page prints it. [end] closes the ayah with its number. */
    data class Printed(val bismillah:String?, val text:String, val end:String)
    fun madinah(surah:Int, ayah:Int, stored:String):Printed {
        val (bismillah,text)=opening(surah,ayah,stored)
        return Printed(bismillah,forDisplay(text),"\u06DD"+ayah.toString().map { '\u0660'+(it-'0') }.joinToString(""))
    }
    /**
     * The King Fahd Complex's IndoPak text ends each ayah with its number, which also carries the pause, ruku and
     * sajdah signs. It leaves out the Bismillah that opens a surah, so [first], Al-Faatiha's first ayah, supplies it.
     */
    fun indoPak(surah:Int, ayah:Int, stored:String, first:String) = Printed(
        if(ayah==1 && hasBismillah(surah)) first.substringBeforeLast(' ') else null,
        stored.substringBeforeLast(' '),stored.substringAfterLast(' '))

    /** Only forward traversal counts; reopening at a saved position doesn't mark earlier verses. */
    fun passed(p: Passage, previousIndex: Int, nextIndex: Int): IntRange {
        val size = p.end - p.start + 1
        val from = previousIndex.coerceIn(0, size)
        val until = nextIndex.coerceIn(0, size)
        return (p.start + from) until (p.start + until)
    }
}
