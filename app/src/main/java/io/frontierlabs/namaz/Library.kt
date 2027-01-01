package io.frontierlabs.namaz

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.frontierlabs.namaz.core.Deen
import io.frontierlabs.namaz.core.Lang
import io.frontierlabs.namaz.core.PrintedPages
import io.frontierlabs.namaz.core.QuranReading
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import kotlin.math.sqrt

internal data class Surah(val id: Int, val name: String, val ar: String, val start: Int, val count: Int, val slug: String) {
    fun title(lang: Lang) = "$id. " + if (lang.rtl) ar else name
}
internal data class Verse(val id: Int, val surah: Int, val ayah: Int, val juz: Int,
                          val ar: String, val translation: String, val note: String, val page: QuranReading.Printed) {
    val ref get() = "$surah:$ayah"
}
internal data class AudioRef(val surah:Int,val ayah:Int)
internal data class Report(val id: Int, val book: String, val num: String, val section: String,
                           val ar: String, val en: String, val ur: String, val grades: String)
internal data class Hit(val id: Int, val ref: String, val text: String, val related: Boolean = false)
internal val books = linkedMapOf(
    "bukhari" to "Sahih al-Bukhari", "muslim" to "Sahih Muslim",
    "abudawud" to "Sunan Abu Dawud", "tirmidhi" to "Jami at-Tirmidhi",
    "nasai" to "Sunan an-Nasa'i", "ibnmajah" to "Sunan Ibn Majah",
    "nawawi" to "Forty Hadith of an-Nawawi", "riyad" to "Riyad as-Salihin",
)
internal val translations = listOf("Kanzul Iman · Ahmed Raza Khan", "Mahmud ul Hasan",
    "Muhammad Junagarhi", "Muhammad Taqi Usmani", "Marmaduke Pickthall",
    "Abdullah Yusuf Ali", "Noor International", "Mufti Taqi Usmani", "Fateh Muhammad Jalandhry",
    "Saheeh International", "Abul A‘la Maududi", "Muhammad Karam Shah Al-Azhari", "Rowwad Translation Center")
internal val tafsirs = listOf(
    "Ibn Kathir · اردو" to "ur-tafseer-ibn-e-kaseer",
    "Bayan ul Quran · Dr Israr Ahmad · اردو" to "ur-tafsir-bayan-ul-quran",
    "As-Saadi · اردو" to "ur-tafsir-as-saadi-urdu",
    "Sirat ul Jinan · اردو ↗" to "sirat",
    "Maarif-ul-Quran · Mufti Muhammad Shafi · English" to "en-tafsir-maarif-ul-quran",
    "Ibn Kathir · English" to "en-tafisr-ibn-kathir",
    "Al-Jalalayn · English" to "en-al-jalalayn",
    "Al-Mukhtasar · English" to "en-tafsir-al-mukhtasar",
)

/** Read-only database in noBackupFilesDir. All opens and queries run on IO. */
internal class Library private constructor(private val db: SQLiteDatabase, private val context:Context) {
    companion object {
        private var instance: Library? = null
        @Synchronized fun open(context: Context): Library {
            instance?.let { return it }
            val file = File(context.noBackupFilesDir, "deen-v3.db")
            if (!file.exists()) {
                val tmp = File(file.parentFile, "deen-v3.tmp")
                try {
                    GZIPInputStream(context.assets.open("deen.pack"), 65536).use { input ->
                        tmp.outputStream().use { input.copyTo(it, 65536) }
                    }
                    check(tmp.renameTo(file))
                    File(file.parentFile,"deen-v2.db").delete()
                    File(file.parentFile,"deen-v1.db").delete() // Superseded extracted asset only.
                } finally { tmp.delete() }
            }
            return Library(SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY),context.applicationContext)
                .also { instance = it }
        }
    }
    private fun <T> rows(sql: String, vararg args: String, read: Cursor.() -> T): List<T> =
        db.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(c.read()) } }
    val chapters = rows("SELECT * FROM surah ORDER BY id") {
        Surah(getInt(0),getString(1),getString(2),getInt(3),getInt(4),getString(5))
    }
    /** The Madinah Mushaf's Paras. A reader of the IndoPak script uses those in [print] instead. */
    val paras = rows("SELECT min(id) FROM verse GROUP BY juz ORDER BY juz") { getInt(0) }
    val print = context.assets.open(PrintedPages.ASSET).bufferedReader(Charsets.UTF_8).useLines { PrintedPages.read(it) }
    val counts = rows("SELECT book,count(*) FROM hadith GROUP BY book") { getString(0) to getInt(1) }.toMap()
    fun chapter(id: Int) = chapters.last { it.start <= id }
    fun ref(id: Int) = chapter(id).let { "${it.id}:${id-it.start+1}" }
    fun findVerse(s: Int, a: Int) = chapters.getOrNull(s-1)?.let { if (a in 1..it.count) it.start+a-1 else null }

    // Unmodified texts, in Tanzil's Surah|Ayah|Text format.
    // Verify every verse against the existing Quran database before displaying it.
    private val jalandhry by lazy { perAyah("ur.jalandhry.txt") }
    private val indoPakText by lazy { perAyah("quran-indopak.txt") }
    private fun perAyah(asset:String): List<String> =
        context.assets.open(asset).bufferedReader(Charsets.UTF_8).useLines { lines ->
            buildList {
                lines.filter { it.firstOrNull()?.isDigit()==true }.forEach { line ->
                    val fields=line.split('|',limit=3)
                    require(fields.size==3 && fields[2].isNotBlank())
                    require(findVerse(fields[0].toInt(),fields[1].toInt())==size+1)
                    add(fields[2])
                }
                require(size==QuranReading.LAST)
            }
        }

    // The source of Yusuf Ali's translation drops the first of the letters that open 12 surahs: "L. M" for "A. L. M".
    private val yusuf = "CASE WHEN yusuf LIKE 'L. %' THEN 'A. '||yusuf ELSE yusuf END"
    // Optional editions use the original Arabic for previews until opened.
    private val columns = listOf("kanz","hasan","jun","ar","pick",yusuf,"noor","ar","ar","ar","ar","ar","rowwad")
    private fun extra(edition:Int): List<String>? = when {
        edition==QuranReading.JALANDHRY -> jalandhry
        LibraryMedia.isTranslationSaved(context,edition) && edition in LibraryMedia.editions ->
            LibraryMedia.translation(context,this,edition)
        else -> null
    }
    fun verses(c: Surah, tr: Int): List<Verse> = verses(c.start, c.start+c.count-1, tr)
    /** [indoPak] chooses the script of [Verse.page]. [Verse.ar] is always Tanzil's text. */
    fun verses(start: Int, end: Int, tr: Int, indoPak: Boolean = false): List<Verse> {
        require(start in 1..6236 && end in start..6236)
        val column = columns[tr]
        val extra = extra(tr)
        val note = when (tr) { 2 -> "junNotes"; 6 -> "noorNotes"; QuranReading.ROWWAD -> "rowwadNotes"; else -> "''" }
        return rows("SELECT id,surah,ayah,juz,ar,$column,$note FROM verse WHERE id BETWEEN ? AND ? ORDER BY id",
            start.toString(), end.toString()) {
            val id=getInt(0)
            val surah=getInt(1)
            val ayah=getInt(2)
            Verse(id,surah,ayah,getInt(3),getString(4),extra?.get(id-1) ?: getString(5),getString(6),
                if(indoPak) QuranReading.indoPak(surah,ayah,indoPakText[id-1],indoPakText[0])
                else QuranReading.madinah(surah,ayah,getString(4)))
        }
    }

    /** Small query for audio batches: do not load all Quran text into memory. */
    fun audioRefs(start:Int,end:Int): List<AudioRef> {
        require(start in 1..6236 && end in start..6236)
        return rows("SELECT surah,ayah FROM verse WHERE id BETWEEN ? AND ? ORDER BY id",
            start.toString(),end.toString()) { AudioRef(getInt(0),getInt(1)) }
    }

    // The source of the hadiths lost some letters and left markup in others. hadith-corrections.json
    // restores each one and cites a published copy. The pack itself keeps the source text.
    private val corrections by lazy {
        val list = JSONObject(context.assets.open("hadith-corrections.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
            .getJSONArray("corrections")
        List(list.length()) { list.getJSONObject(it) }.groupBy { it.getString("book")+":"+it.getString("num") }
    }
    /** Every hadith the app shows is read here. */
    private fun Cursor.report(): Report {
        val fixes = corrections[getString(1)+":"+getString(2)].orEmpty()
        fun text(column: Int, field: String) = fixes.filter { it.getString("field")==field }
            .fold(getString(column)) { text,fix -> text.replace(fix.getString("find"),fix.getString("replace")) }
        return Report(getInt(0),getString(1),getString(2),getString(3),
            text(4,"ar"),text(5,"en"),text(6,"ur"),getString(7))
    }
    fun hadith(book: String, num: String) = rows("SELECT * FROM hadith WHERE book=? AND num=?",book,num) { report() }.firstOrNull()
    fun hadith(id: Int) = rows("SELECT * FROM hadith WHERE id=?",id.toString()) { report() }.firstOrNull()
    fun page(book: String, page: Int) = rows("SELECT * FROM hadith WHERE book=? ORDER BY id LIMIT 30 OFFSET ?",
        book,(page*30).toString()) { report() }

    fun hit(id: Int, edition: Int, related: Boolean = false): Hit? {
        if (id > 6236) return hadith(id)?.let {
            Hit(id,"${books[it.book]} · ${it.num}",(if (QuranReading.isUrduEdition(edition)) it.ur else it.en).ifBlank { it.en.ifBlank { it.ar.ifBlank { it.ur } } },related)
        }
        val additional = extra(edition)
        if(additional!=null && id in 1..QuranReading.LAST)
            return Hit(id,chapter(id).name+" · "+ref(id),additional[id-1],related)
        return rows("SELECT ${columns[edition]} FROM verse WHERE id=?",id.toString()) {
            Hit(id,chapter(id).name+" · "+ref(id),getString(0),related)
        }.firstOrNull()
    }

    // Read in chunks below the Android CursorWindow limit, only for semantic searches.
    private val vectors by lazy {
        val bytes = rows("SELECT length(vectors) FROM model") { getInt(0) }.single()
        ByteArray(bytes).also { out ->
            for (i in 0 until bytes step 512000) {
                rows("SELECT substr(vectors,?,512000) FROM model",(i+1).toString()) { getBlob(0) }
                    .single().copyInto(out,i)
            }
        }
    }

    fun search(input: String, smart: Boolean, edition: Int): List<Hit> {
        Deen.verseRef(input)?.let { (s,a) -> return listOfNotNull(findVerse(s,a)?.let { hit(it,edition) }) }
        val query = Deen.query(input)
        val numbers = Regex("""\d+(?:\.\d+)?""").find(input)?.value
        val direct = mutableSetOf<Int>()
        if (numbers != null) {
            val book = books.keys.firstOrNull { input.contains(it,true) }
            rows("SELECT id,book FROM hadith WHERE num=?", numbers) {
                if (book==null || getString(1)==book) direct.add(getInt(0))
            }
        }
        val name = Deen.fold(input).replace(Regex("[ -]"),"")
        if (name.length >= 3) chapters.filter {
            Deen.fold(it.name).replace("-","").contains(name) || Deen.fold(it.ar).contains(name)
        }.take(4).forEach { direct.add(it.start) }
        val hits = direct.mapNotNull { hit(it,edition) }
        if (query.isEmpty()) return hits
        val scores = FloatArray(6237+counts.values.sum())
        val latent = FloatArray(64)
        for ((word,weight) in query) {
            fun match(term: String, factor: Float) = rows(
                "SELECT idf,postings,semantic FROM terms WHERE word=?",term) {
                val w = getFloat(0)*factor
                val bytes = ByteBuffer.wrap(getBlob(1)).order(ByteOrder.LITTLE_ENDIAN)
                while (bytes.remaining()>=4) {
                    val id = bytes.short.toInt() and 65535
                    scores[id] += w * (bytes.short.toInt() and 65535) / 65535f
                }
                if (smart) getBlob(2).forEachIndexed { i,b -> latent[i] += w*b }
            }.isNotEmpty()
            if (!match(word, weight) && word.length in 5..24 && weight == 1f) {
                val candidates = rows("SELECT word FROM terms WHERE word LIKE ? AND length(word) BETWEEN ? AND ? LIMIT 500",
                    word.take(2)+"%",(word.length-1).toString(), (word.length+1).toString()) { getString(0) }
                candidates.filter { Deen.oneEdit(word,it) }.take(2).forEach { match(it,.65f) }
            }
        }
        val norm = sqrt(latent.sumOf { (it*it).toDouble() }).toFloat()
        val semantic = FloatArray(scores.size)
        if (smart && norm > 0) {
            val matrix = vectors
            for (id in 1 until scores.size) {
                var dot=0f
                for (k in latent.indices) dot += matrix[(id-1)*64+k]*latent[k]
                semantic[id] = dot / (norm*127)
            }
        }
        extra(edition)?.let { additional ->
            val words=Deen.fold(input).split(Regex("[^\\p{L}]+")).filter { it.length>1 }.distinct().take(10)
            if(words.isNotEmpty()) additional.forEachIndexed { index, text ->
                val folded=Deen.fold(text)
                val matched=words.count { folded.contains(it) }
                if(matched==words.size) scores[index+1]+=2f*matched
            }
        }
        fun best(ids: IntRange) = ids.asSequence().filter { it !in direct && (scores[it]>0 || semantic[it]>.75f) }
            .sortedByDescending { scores[it] + .55f * semantic[it] }.take(18)
            .mapNotNull { hit(it,edition,scores[it]==0f) }.toList()
        return hits + best(1..6236) + best(6237 until scores.size)
    }
}
