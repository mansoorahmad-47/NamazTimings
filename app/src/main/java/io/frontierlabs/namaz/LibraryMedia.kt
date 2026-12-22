package io.frontierlabs.namaz

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.frontierlabs.namaz.core.QuranReading
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** User-requested downloads stay private to this installation and out of Drive. */
internal object LibraryMedia {
    private const val AUDIO_AGENT="NamazTimings/2.2 (Android)"
    private const val raw = "https://raw.githubusercontent.com/"
    private fun dir(context: Context) = File(context.noBackupFilesDir, "library").apply { mkdirs() }
    private fun file(context: Context, name: String) = File(dir(context), name)

    /** Publish only a complete download. The caller validates every identifier. */
    private fun <T> cached(context: Context, name: String, url: String, decode: (File) -> T): T {
        val dest = file(context, name)
        if (dest.isFile) return decode(dest)
        val temp = File.createTempFile("load", ".part", dir(context))
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            if(name.startsWith("taqi-")) conn.setRequestProperty("User-Agent",AUDIO_AGENT)
            conn.connectTimeout = 12000
            conn.readTimeout = 22000
            check(conn.responseCode == 200)
            conn.inputStream.use { input ->
                temp.outputStream().use { out ->
                    val buf = ByteArray(32768)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf,0,n)
                        check(out.channel.position() <= if(name.startsWith("taqi-")) 180_000_000 else 18_000_000)
                        if(name.endsWith(".mp3") && out.channel.position() % 1048576 < n && dir(context).usableSpace<32L*1024*1024)
                            throw AudioSpaceException()
                    }
                }
            }
            val length=conn.contentLengthLong
            if(name.endsWith(".mp3") && length>=0) check(temp.length()==length)
            val result = decode(temp)
            check(temp.renameTo(dest) || dest.isFile)
            return result
        } finally {
            temp.delete()
            conn.disconnect()
        }
    }

    fun tafsir(context: Context, index: Int, chapter: Surah): Map<Int,String> {
        val slug = tafsirs[index].second
        require(slug != "sirat")
        return cached(context, "$slug-${chapter.id}.json", "${raw}spa5k/tafsir_api/main/tafsir/$slug/${chapter.id}.json") {
            val text = it.readText().trimStart()
            val list = if (text.startsWith("[")) JSONArray(text) else JSONObject(text).getJSONArray("ayahs")
            buildMap {
                for (i in 0 until list.length()) {
                    val verse = list.getJSONObject(i)
                    val a = verse.getInt("ayah")
                    require(verse.getInt("surah") == chapter.id && a in 1..chapter.count)
                    val body = verse.optString("text").trim()
                    if (body.isNotBlank() && body != "null") put(a,body)
                }
            }
        }
    }

    val editions=mapOf(
        3 to "urd-muhammadtaqiusm", 7 to "eng-muftitaqiusmani",
        QuranReading.SAHEEH to "en.sahih",
        10 to "urd-abulaalamaududi", 11 to "urd-muhammadkaramsh"
    )
    fun isTranslationSaved(context:Context,id:Int):Boolean =
        editions[id]?.let { file(context,"$it.json").isFile } ?: true
    fun isTafsirSaved(context:Context,id:Int,c:Surah):Boolean =
        file(context,"${tafsirs[id].second}-${c.id}.json").isFile

    // Keep only the most recently used optional edition in memory.
    private var loaded:Pair<Int,List<String>>?=null
    @Synchronized fun translation(context:Context, db:Library, id:Int):List<String> {
        loaded?.takeIf { it.first==id }?.let { return it.second }
        val name=editions.getValue(id)
        val url=if(id==QuranReading.SAHEEH) "https://tanzil.net/trans/en.sahih"
            else "${raw}fawazahmed0/quran-api/1/editions/$name.json"
        return cached(context,"$name.json",url) { f ->
            buildList<String> {
                fun addVerse(s:Int,a:Int,t:String) {
                    require(db.findVerse(s,a)==size+1 && t.isNotBlank())
                    add(t)
                }
                if(id==QuranReading.SAHEEH) {
                    f.forEachLine { line ->
                        if(line.firstOrNull()?.isDigit()==true) {
                            val (s,a,t)=line.split('|',limit=3)
                            addVerse(s.toInt(),a.toInt(),t)
                        }
                    }
                } else {
                    val rows=JSONObject(f.readText()).getJSONArray("quran")
                    for(i in 0 until rows.length()) {
                        val row=rows.getJSONObject(i)
                        addVerse(row.getInt("chapter"),row.getInt("verse"),row.getString("text"))
                    }
                }
                require(size==QuranReading.LAST)
            }
        }.also { loaded=id to it }
    }

    @Volatile private var riyad: List<Report>? = null
    @Synchronized fun riyad(context: Context): List<Report> {
        riyad?.let { return it }
        return cached(context, "riyad.json",
            "${raw}AhmedBaset/hadith-json/main/db/by_book/other_books/riyad_assalihin.json") {
            val root = JSONObject(it.readText())
            val array = root.getJSONArray("hadiths")
            val chapters = root.getJSONArray("chapters")
            val titles = (0 until chapters.length()).associate { i ->
                val c=chapters.getJSONObject(i)
                c.getInt("id") to c.getString("english")
            }
            require(array.length() == 1896)
            // The source serializes the introductory book (chapter 0) last.
            val ordered=List(array.length()) { array.getJSONObject(it) }.sortedBy { it.getInt("chapterId") }
            require(ordered.count { it.getInt("chapterId")==0 } == 679)
            ordered.mapIndexed { i,h ->
                val en = h.getJSONObject("english")
                val num=i+1
                Report(50000+num,"riyad",num.toString(),titles.getValue(h.getInt("chapterId")),h.getString("arabic"),
                    en.optString("narrator") + "\n" + en.getString("text"),"","")
            }
        }.also { riyad = it }
    }
    fun hasRiyad(context: Context) = file(context,"riyad.json").isFile

    val recordings = listOf("Alafasy_128kbps","translations/urdu_shamshad_ali_khan_46kbps",
        "English/Sahih_Intnl_Ibrahim_Walk_192kbps")
    class AudioSpaceException: java.io.IOException("Not enough storage for audio")
    private fun validAudio(f:File):Boolean = runCatching {
        f.isFile && f.length()>512 && f.inputStream().use { it.read() in listOf(73,255) }
    }.getOrDefault(false)

    private fun audioName(ref:AudioRef,voice:Int) = when(voice) {
        QuranReading.TAQI_SURAH -> "taqi-surah-${ref.surah}.mp3"
        QuranReading.TAQI_PARA -> "taqi-para-${ref.para}.mp3"
        else -> QuranReading.audioFileName(ref.surah,ref.ayah,voice)
    }
    fun isAudioSaved(context:Context, ref:AudioRef, voice:Int):Boolean =
        validAudio(file(context,audioName(ref,voice)))

    private fun fullUrl(ref:AudioRef,voice:Int)=QuranReading.mishkatUrl(voice,
        if(voice==QuranReading.TAQI_PARA) ref.para else ref.surah)

    // Prefer saved recordings. Android buffers long online tracks as they play.
    fun playbackSource(context:Context, v:Verse, voice:Int):String {
        val ref=AudioRef(v.surah,v.ayah,v.juz)
        if(QuranReading.fullRecording(voice) && !isAudioSaved(context,ref,voice)) return fullUrl(ref,voice)
        return audio(context,ref,voice).path
    }

    fun configurePlayer(context:Context,player:MediaPlayer, source:String) {
        if(source.startsWith("https://")) player.setDataSource(context,android.net.Uri.parse(source),mapOf("User-Agent" to AUDIO_AGENT))
        else player.setDataSource(source)
    }

    fun audio(context:Context, ref:AudioRef, voice:Int):File {
        val name=audioName(ref,voice)
        val dest=file(context,name)
        if(validAudio(dest)) return dest
        if(dest.isFile) dest.delete()
        // Keep a reserve for the maximum temporary MP3 and the rest of the app.
        if(dir(context).usableSpace < 32L*1024*1024) throw AudioSpaceException()
        val id=name.substringAfter('-')
        val url=if(QuranReading.fullRecording(voice)) fullUrl(ref,voice)
            else if(voice==QuranReading.ROWWAD_VOICE) "https://d.quranenc.com/data/audio/english_rwwad/$id"
            else "https://everyayah.com/data/${recordings[voice]}/$id"
        cached(context,name,url) {
            require(validAudio(it))
        }
        check(validAudio(dest))
        return dest
    }

    fun removeAudio(context:Context, refs:List<AudioRef>,voice:Int) {
        require(QuranReading.isRecording(voice))
        refs.forEach { ref ->
            val f=file(context,audioName(ref,voice))
            if(f.isFile) check(f.delete())
        }
    }
}

@Composable
internal fun PlayVerse(verse: Verse?, voice: Int, onPause: () -> Unit, onReady: () -> Unit, done: (Boolean) -> Unit) {
    val context = LocalContext.current.applicationContext
    val latest by rememberUpdatedState(done)
    val v = verse ?: return
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { onPause() }
    if(voice==QuranReading.DISPLAYED_URDU) {
        SpeakUrdu(v,onReady,done)
        return
    }
    if(voice==QuranReading.DISPLAYED_ENGLISH) {
        SpeakTranslation(v,"en",done)
        return
    }
    val player = remember(v.id, voice) { MediaPlayer() }
    DisposableEffect(player) {
        onDispose {
            player.setOnPreparedListener(null)
            player.setOnCompletionListener(null)
            player.setOnErrorListener(null)
            player.release()
        }
    }
    LaunchedEffect(player) {
        try {
            val source = withContext(Dispatchers.IO) { LibraryMedia.playbackSource(context,v,voice) }
            player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            LibraryMedia.configurePlayer(context,player,source)
            player.setOnPreparedListener { it.start(); onReady() }
            player.setOnCompletionListener { latest(true) }
            player.setOnErrorListener { _,_,_ ->
                if(!source.startsWith("https://")) File(source).delete()
                latest(false)
                true
            }
            player.prepareAsync()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { latest(false) }
    }
}

/** Speak only the exact displayed translation, never the Arabic verse.
 *  Use an installed voice; do not silently send religious text to a network engine.
 */
@Composable
private fun SpeakTranslation(verse: Verse, language:String, done:(Boolean)->Unit) {
    val context=LocalContext.current.applicationContext
    val latest by rememberUpdatedState(done)
    DisposableEffect(verse.id,verse.translation,language) {
        val main=Handler(Looper.getMainLooper())
        var disposed=false
        var finished=false
        var engine:TextToSpeech?=null
        fun finish(ok:Boolean) {
            main.post {
                if(!disposed && !finished) {
                    finished=true
                    latest(ok)
                }
            }
        }
        engine=TextToSpeech(context) { status ->
            main.post {
                if(!disposed) {
                    val tts=engine
                    if(tts==null || status!=TextToSpeech.SUCCESS) finish(false)
                    else {
                        val selected=tts.voices.orEmpty().filter {
                            it.locale.language==language && !it.isNetworkConnectionRequired &&
                                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                        }.maxByOrNull { it.quality }
                        if(selected==null || tts.setVoice(selected)!=TextToSpeech.SUCCESS ||
                            verse.translation.isBlank() || verse.translation.length>TextToSpeech.getMaxSpeechInputLength()) {
                            finish(false)
                        } else {
                            tts.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                            tts.setOnUtteranceProgressListener(object: UtteranceProgressListener() {
                                override fun onStart(id:String?) {}
                                override fun onDone(id:String?) { finish(true) }
                                @Deprecated("Android callback")
                                override fun onError(id:String?) { finish(false) }
                            })
                            if(tts.speak(verse.translation,TextToSpeech.QUEUE_FLUSH,null,language+"-"+verse.id)
                                !=TextToSpeech.SUCCESS) finish(false)
                        }
                    }
                }
            }
        }
        onDispose {
            disposed=true
            engine?.stop()
            engine?.shutdown()
        }
    }
}
