package io.frontierlabs.namaz.core

/**
 * The pages of printed Qurans. A page always ends with an ayah. Madinah pages are those of the Madinah Mushaf.
 * IndoPak pages are those of the 15-line Quran printed in Lahore, which also gives the words of every line.
 */
class PrintedPages private constructor(
    /** First ayah of each Para in IndoPak prints. Seven Paras start elsewhere in the Madinah Mushaf. */
    val paras:List<Int>,
    private val madinah:List<Int>,
    private val indoPak:List<Int>,
    private val lines:List<List<Int>>
) {
    /** [start] to [end] is the part of a page that was asked for. [lines] has the number of words on each line, if known. */
    data class Page(val number:Int, val start:Int, val end:Int, val lines:List<Int>?)

    /** The pages that hold the ayahs from [start] to [end], with the numbers they have in print. */
    fun pages(start:Int, end:Int, indoPak:Boolean):List<Page> {
        require(start in 1..QuranReading.LAST && end in start..QuranReading.LAST)
        val starts=if(indoPak) this.indoPak else madinah
        return (starts.indexOfLast { it<=start }..starts.indexOfLast { it<=end }).map { i ->
            val last=(starts.getOrNull(i+1) ?: (QuranReading.LAST+1))-1
            // The IndoPak print has its title on page 1, so Al-Faatiha is page 2.
            if(indoPak) Page(i+2,maxOf(starts[i],start),minOf(last,end),lines[i])
            else Page(i+1,maxOf(starts[i],start),minOf(last,end),null)
        }
    }

    data class Ayah(val id:Int, val surah:Int, val ayah:Int, val page:QuranReading.Printed)
    data class Word(val ayah:Int, val text:String, val number:Boolean=false)
    sealed interface Row {
        data class Title(val surah:Int):Row
        data class Bismillah(val text:String):Row
        data class Line(val words:List<Word>):Row
    }

    companion object {
        const val ASSET="quran-pages.txt"

        /** Reads what tools/build_pages.py wrote, and refuses a file that leaves out an ayah or a page. */
        fun read(rows:Sequence<String>):PrintedPages {
            val named=HashMap<String,List<Int>>()
            val starts=ArrayList<Int>()
            val lines=ArrayList<List<Int>>()
            rows.filter { it.isNotBlank() && it[0]!='#' }.forEach { row ->
                val (name,list)=row.split('|',limit=2)
                val numbers=list.split(' ').map { it.toInt() }
                val start=name.toIntOrNull()
                if(start==null) named[name]=numbers else { starts+=start; lines+=numbers }
            }
            val madinah=named.getValue("madinah")
            val paras=named.getValue("paras")
            fun rising(list:List<Int>)=list.first()==1 && list.last()<=QuranReading.LAST && list.zipWithNext().all { (a,b)->a<b }
            require(madinah.size==604 && starts.size==610 && paras.size==30 && listOf(madinah,starts,paras).all(::rising))
            require(starts.containsAll(paras) && lines.all { page -> page.size in 1..15 && page.all { it>0 } })
            return PrintedPages(paras,madinah,starts,lines)
        }

        /** The words of an ayah and its number. A sign without a letter belongs to the word before it. */
        fun words(ayah:Ayah):List<Word> {
            val words=ArrayList<String>()
            ayah.page.text.split(' ').forEach { word ->
                if(words.isNotEmpty() && word.all { it.category==CharCategory.NON_SPACING_MARK }) words[words.lastIndex]+=" $word"
                else words+=word
            }
            return words.map { Word(ayah.id,it) }+Word(ayah.id,ayah.page.end,number=true)
        }

        /** A page line by line. A surah's name and its Bismillah each take a line before its first ayah. */
        fun rows(ayahs:List<Ayah>, lines:List<Int>):List<Row> {
            val words=ayahs.flatMap(::words)
            require(words.size==lines.sum()) { "Page of ${ayahs.first().surah}:${ayahs.first().ayah}" }
            val opening=ayahs.filter { it.ayah==1 }.associateBy { it.id }.toMutableMap()
            val rows=ArrayList<Row>()
            var at=0
            for(count in lines) {
                val line=words.subList(at,at+count)
                val begins=at==0 || words[at-1].ayah!=line.first().ayah
                if(begins) opening.remove(line.first().ayah)?.let { first ->
                    rows+=Row.Title(first.surah)
                    first.page.bismillah?.let { rows+=Row.Bismillah(it) }
                }
                rows+=Row.Line(line)
                at+=count
            }
            require(opening.isEmpty()) { "A surah starts inside a line" }
            return rows
        }
    }
}
