package io.frontierlabs.namaz.core

/** Divides a Para into fifteen evenly filled pages that break only between ayahs. */
object ParahPages {
    const val COUNT=15
    /** Room for a surah's banner, its Bismillah and the part-filled line before it, in letters. */
    private const val OPENING=210
    /** Room for the number that ends an ayah. */
    private const val NUMBER=3

    /** Harakat and waqf signs sit on the letters, so they take no width of their own. */
    fun weight(ayah:Int, text:String)=NUMBER+(if(ayah==1) OPENING else 0)+
        text.count { it.category!=CharCategory.NON_SPACING_MARK && it!='\u0640' }

    /** Index of the first ayah on each page. The least sum of squares keeps the pages closest to equal. */
    fun starts(weights:List<Int>, pages:Int=COUNT):List<Int> {
        require(pages>0 && weights.size>=pages)
        val total=LongArray(weights.size+1)
        weights.forEachIndexed { i,w -> total[i+1]=total[i]+w }
        var best=LongArray(total.size) { if(it==0) 0L else Long.MAX_VALUE }
        val from=Array(pages) { IntArray(total.size) }
        for(page in 0 until pages) {
            val next=LongArray(total.size) { Long.MAX_VALUE }
            for(end in page+1..weights.size) for(start in page until end) {
                if(best[start]==Long.MAX_VALUE) continue
                val size=total[end]-total[start]
                val cost=best[start]+size*size
                if(cost<next[end]) {
                    next[end]=cost
                    from[page][end]=start
                }
            }
            best=next
        }
        val starts=IntArray(pages)
        var end=weights.size
        for(page in pages-1 downTo 0) {
            starts[page]=from[page][end]
            end=starts[page]
        }
        return starts.toList()
    }
}
