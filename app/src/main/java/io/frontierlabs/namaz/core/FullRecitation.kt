package io.frontierlabs.namaz.core

/**
 * An unbroken part of one full-surah recording: the bytes to play, and when each ayah begins in them.
 * [marks] holds one moment per ayah, in milliseconds from the start of the part.
 */
class Take(val url:String, val fileSize:Long, val from:Long, val length:Long, val first:Int,
           private val marks:IntArray, val millis:Int) {
    val last get()=first+marks.size-1
    /** The ayah being recited [ms] into the part. */
    fun ayahAt(ms:Long):Int {
        val next=marks.indexOfFirst { it>ms }
        return first+(if(next<0) marks.size else next).coerceAtLeast(1)-1
    }
}

/**
 * One reciter's 114 full-surah recordings, with the moment each ayah begins. tools/build_recitations.js
 * collects the timings; the recordings themselves stay on their servers.
 */
class FullRecitation private constructor(private val tracks:List<Track>) {
    /** [cuts] has one more entry than the surah has ayahs: the end. [bytes] is set when the bitrate varies. */
    private class Track(val url:String, val size:Long, val data:Long, val kbps:Int, val cuts:IntArray, val bytes:LongArray?) {
        val count get()=cuts.size-1
        fun byteAt(cut:Int)=bytes?.get(cut) ?: (data+cuts[cut].toLong()*kbps/8).coerceAtMost(size)
    }

    /** What to play, in order, for ayahs [start]..[end] (1..6236). A surah's first ayah brings its Bismillah along. */
    fun takes(start:Int, end:Int):List<Take> {
        require(start in 1..end && end<=QuranReading.LAST)
        var before=0
        return tracks.mapNotNull { track ->
            val from=maxOf(start-before,1)
            val until=minOf(end-before,track.count)
            val first=before+from
            before+=track.count
            if(from>until) return@mapNotNull null
            val byte=track.byteAt(from-1)
            Take(track.url,track.size,byte,track.byteAt(until)-byte,first,
                IntArray(until-from+1) { track.cuts[from-1+it]-track.cuts[from-1] },track.cuts[until]-track.cuts[from-1])
        }
    }

    private class Reader(private val data:ByteArray, var at:Int=0) {
        fun number():Long {
            var value=0L
            var shift=0
            while(true) {
                val byte=data[at++].toInt()
                value=value or ((byte and 127).toLong() shl shift)
                if(byte>=0) return value
                shift+=7
            }
        }
        fun int()=number().toInt()
        fun text():String { val length=int(); at+=length; return String(data,at-length,length,Charsets.US_ASCII) }
    }

    companion object {
        const val ASSET="recitations.bin"
        /** Null when [reciter] has no full recordings. */
        fun read(data:ByteArray, reciter:Int):FullRecitation? {
            require(data[0].toInt()==1)
            val reader=Reader(data,1)
            repeat(reader.int()) {
                val id=reader.int()
                val length=reader.int()
                if(id!=reciter) { reader.at+=length; return@repeat }
                val patterns=List(reader.int()) { reader.text() }
                return FullRecitation(List(114) { i ->
                    val url=patterns[reader.int()].replace("###",(i+1).toString().padStart(3,'0')).replace("#",(i+1).toString())
                    val size=reader.number()
                    val start=reader.number()
                    val kbps=reader.int()
                    val count=reader.int()
                    var ms=0
                    val cuts=IntArray(count+1) { ms+=reader.int(); ms }
                    var byte=start
                    Track(url,size,start,kbps,cuts,if(kbps>0) null else LongArray(count+1) { byte+=reader.number(); byte })
                })
            }
            return null
        }
    }
}
