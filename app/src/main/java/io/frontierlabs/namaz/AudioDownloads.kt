package io.frontierlabs.namaz

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.QuranReading
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** With [kilobytes], the batch is one unbroken recitation from the full recordings instead of a file for each ayah. */
internal data class AudioBatch(val start:Int,val end:Int,val voice:Int,val label:String,val kilobytes:Int=0) {
    init {
        require(start in 1..QuranReading.LAST && end in start..QuranReading.LAST)
        require(QuranReading.isRecording(voice))
    }
    val full get()=kilobytes>0
    val total get()=if(full) kilobytes else end-start+1
    fun refs(db:Library)=db.audioRefs(start,end)
}
internal enum class AudioPhase { RUNNING, STOPPING, COMPLETE, PAUSED, FAILED, NO_SPACE }
internal data class AudioProgress(val batch:AudioBatch,val done:Int,val phase:AudioPhase) {
    val active get()=phase==AudioPhase.RUNNING || phase==AudioPhase.STOPPING
}

/** Explicit downloads only. Completed files are durable, even after process death.
 *  Reopening the app and requesting the same range resumes from its local files.
 */
internal object AudioDownloads {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val mutableProgress=MutableStateFlow<AudioProgress?>(null)
    val progress=mutableProgress.asStateFlow()
    private var job:Job?=null

    fun start(context:Context,db:Library,batch:AudioBatch) {
        if(job?.isActive==true || mutableProgress.value?.active==true) return
        val app=context.applicationContext
        mutableProgress.value=AudioProgress(batch,0,AudioPhase.RUNNING)
        job=scope.launch {
            var done=0
            try {
                if(batch.full) {
                    val takes=withContext(Dispatchers.IO) { checkNotNull(Recordings.of(app,batch.voice)).takes(batch.start,batch.end) }
                    Recordings.save(app,takes) { bytes ->
                        done=(bytes/1024).toInt()
                        mutableProgress.update { if(it?.phase==AudioPhase.RUNNING) AudioProgress(batch,done,AudioPhase.RUNNING) else it }
                    }
                    mutableProgress.value=AudioProgress(batch,batch.total,AudioPhase.COMPLETE)
                    return@launch
                }
                val refs=withContext(Dispatchers.IO) { batch.refs(db) }
                check(refs.size==batch.total)
                // Count first so resuming displays the already downloaded total immediately.
                val remaining=withContext(Dispatchers.IO) {
                    refs.filterNot { LibraryMedia.isAudioSaved(app,it,batch.voice) }
                }
                done=batch.total-remaining.size
                mutableProgress.value=AudioProgress(batch,done,AudioPhase.RUNNING)
                for(ref in remaining) {
                    ensureActive()
                    withContext(Dispatchers.IO) { LibraryMedia.audio(app,ref,batch.voice) }
                    done++
                    mutableProgress.value=AudioProgress(batch,done,AudioPhase.RUNNING)
                    // One request at a time. Never flood the audio host with parallel downloads.
                    delay(60)
                }
                mutableProgress.value=AudioProgress(batch,done,AudioPhase.COMPLETE)
            } catch(e:CancellationException) {
                mutableProgress.value=AudioProgress(batch,done,AudioPhase.PAUSED)
                throw e
            } catch(_:LibraryMedia.AudioSpaceException) {
                mutableProgress.value=AudioProgress(batch,done,AudioPhase.NO_SPACE)
            } catch(_:Exception) {
                mutableProgress.value=AudioProgress(batch,done,AudioPhase.FAILED)
            }
        }
    }
    fun cancel() {
        val current=mutableProgress.value ?: return
        if(current.phase!=AudioPhase.RUNNING) return
        mutableProgress.value=current.copy(phase=AudioPhase.STOPPING)
        job?.cancel()
    }
    suspend fun count(context:Context,db:Library,batch:AudioBatch):Int =
        withContext(Dispatchers.IO) {
            if(batch.full) {
                val takes=checkNotNull(Recordings.of(context,batch.voice)).takes(batch.start,batch.end)
                val saved=Recordings.saved(context,takes)
                if(saved>=takes.sumOf { it.length }) batch.total else (saved/1024).toInt()
            } else batch.refs(db).count { LibraryMedia.isAudioSaved(context,it,batch.voice) }
        }
}

@Composable
internal fun Shelf.OfflineAudioDialog(start:Int,end:Int,title:String,full:Boolean=false,onDismiss:()->Unit) {
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    val progress by AudioDownloads.progress.collectAsState()
    val running=progress?.active==true
    var audio by remember { mutableStateOf(running) }
    val entire=start==1 && end==QuranReading.LAST
    val translationTrack=translationVoice
    val available=QuranReading.isRecording(translationTrack)
    val qari=reciter
    val tracks=if(available) listOf(qari.id,translationTrack) else listOf(qari.id)
    // The size of the unbroken recitation, once known. Zero offers separate ayahs.
    val kilobytes by produceState(if(full) null else 0,start,end,qari.id) {
        if(full) value=withContext(Dispatchers.IO) {
            runCatching { Recordings.of(context,qari.id)?.takes(start,end)?.sumOf { it.length } }.getOrNull() ?: 0L
        }.let { ((it+1023)/1024).toInt() }
    }
    fun label(track:Int)=if(track==qari.id && full) l("Unbroken recitation · ","مسلسل تلاوت · ")+qari.label(lang)
        else if(track==qari.id) l("Arabic recitation · ","عربی تلاوت · ")+qari.label(lang)
        else l("Translation · ","ترجمہ · ")+voiceName(track)
    fun batch(track:Int):AudioBatch {
        val range=start..end
        return AudioBatch(range.first,range.last,track,title+" · "+label(track),if(track==qari.id) kilobytes ?: 0 else 0)
    }
    fun amount(done:Int,batch:AudioBatch)=if(batch.full) "${(done+512)/1024} / ${(batch.total+512)/1024} MB"
        else done.toString()+" / "+batch.total
    var counts by remember(start,end,tracks) { mutableStateOf<Map<Int,Int>>(emptyMap()) }
    var reload by remember { mutableIntStateOf(0) }
    var removeTrack by remember { mutableStateOf<Int?>(null) }
    var confirmBatch by remember { mutableStateOf<AudioBatch?>(null) }
    var removing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }

    LaunchedEffect(start,end,tracks,running,reload,kilobytes) {
        if(running || kilobytes==null) return@LaunchedEffect
        counts=try {
            tracks.associateWith { AudioDownloads.count(context,db,batch(it)) }
        } catch(e:CancellationException) { throw e } catch(_:Exception) { emptyMap() }
    }
    fun startDownload(track:Int) {
        val batch=batch(track)
        if(entire) confirmBatch=batch else AudioDownloads.start(context,db,batch)
    }

    AlertDialog(onDismissRequest=onDismiss,
        title={Text(l("Offline downloads","آف لائن ڈاؤن لوڈ"))},
        text={
            Column(Modifier.fillMaxWidth().heightIn(max=460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(title,fontWeight=FontWeight.Bold,color=GREEN)
                ChoiceRow(listOf(l("Text & Tafseer","متن و تفسیر"),l("Audio","آڈیو")),if(audio)1 else 0) { audio=it==1 }
                if(!audio) {
                    OfflineTexts(start,end)
                    return@Column
                }
                Text(l("Use Wi-Fi. Saved verses are skipped when you resume.",
                    "وائی فائی استعمال کریں۔ محفوظ آیات دوبارہ ڈاؤن لوڈ نہیں ہوں گی۔"),color=MUTED,fontSize=12.sp)
                if(entire) Text(l("A full recording can take hours and several GB. Keep the app running. Saved files are retained.",
                    "مکمل قرآن کی آڈیو میں کئی گھنٹے اور کئی جی بی لگ سکتے ہیں۔ ایپ کھلی رکھیں؛ مکمل آڈیو محفوظ رہے گی۔"),fontSize=12.sp,color=AMBER)
                progress?.takeIf { it.phase!=AudioPhase.COMPLETE && (it.active || it.batch.voice in tracks && it.batch==batch(it.batch.voice)) }?.let { state ->
                    Panel(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(state.batch.label,fontWeight=FontWeight.SemiBold,fontSize=13.sp)
                            LinearProgressIndicator(progress={state.done.toFloat()/state.batch.total},modifier=Modifier.fillMaxWidth())
                            Text(amount(state.done,state.batch)+(if(state.batch.full) "" else " "+l("verses","آیات")),fontSize=12.sp)
                            Text(when(state.phase) {
                                AudioPhase.RUNNING -> l("Downloading…","ڈاؤن لوڈ جاری ہے…")
                                AudioPhase.STOPPING -> l("Stopping after current file…","موجودہ فائل کے بعد رک رہا ہے…")
                                AudioPhase.COMPLETE -> l("Ready offline","آف لائن تیار ہے")
                                AudioPhase.PAUSED -> l("Paused. Download again to resume.","رک گیا۔ باقی آڈیو دوبارہ ڈاؤن لوڈ کریں۔")
                                AudioPhase.FAILED -> l("Download interrupted. Retry to resume.","ڈاؤن لوڈ رک گیا۔ دوبارہ کوشش کریں۔")
                                AudioPhase.NO_SPACE -> l("Not enough storage. Free up space and resume.","جگہ کم ہے۔ جگہ خالی کر کے دوبارہ کوشش کریں۔")
                            },fontSize=12.sp,color=if(state.phase==AudioPhase.COMPLETE) GREEN else MUTED)
                            if(state.phase==AudioPhase.RUNNING) TextButton(onClick={AudioDownloads.cancel()}) {
                                Text(l("Pause download","ڈاؤن لوڈ روک دیں"))
                            }
                        }
                    }
                }
                tracks.forEach { track ->
                    val total=batch(track).total
                    val count=counts[track]
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Text(label(track),fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                        Text(if(count==null) l("Checking saved files…","محفوظ فائلیں دیکھ رہا ہے…")
                            else amount(count,batch(track))+" "+l("saved","محفوظ"),
                            color=MUTED,fontSize=12.sp)
                        Button(onClick={startDownload(track)},enabled=!running && !removing && count!=null && count<total,
                            shape=R16,modifier=Modifier.fillMaxWidth()) {
                            Text(when {
                                count==total -> l("Downloaded","ڈاؤن لوڈ مکمل")
                                count!=null && count>0 -> l("Download remaining","باقی ڈاؤن لوڈ کریں")
                                else -> l("Download","ڈاؤن لوڈ کریں")
                            })
                        }
                        if(count!=null && count>0) TextButton(onClick={removeTrack=track},enabled=!running&&!removing) {
                            Text(l("Remove saved audio","محفوظ آڈیو ہٹائیں"),color=RED,fontSize=12.sp)
                        }
                    }
                }
                if(translationTrack==QuranReading.DISPLAYED_URDU) VoiceDownload(lang)
                else if(!available) {
                    Text(l("Device read-aloud works offline with an installed voice. For downloadable recordings choose Jalandhry (Urdu) or Saheeh International or Rowwad (English).",
                        "فون کی آواز نصب ہو تو موجودہ ترجمہ آف لائن سن سکتے ہیں۔ ریکارڈنگ کے لیے جالندھری ، صحیح انٹرنیشنل یا رواد منتخب کریں۔"),
                        color=MUTED,fontSize=12.sp)
                }
                if(error) Text(l("Some audio could not be removed. Please retry.","کچھ آڈیو نہیں ہٹ سکی۔ دوبارہ کوشش کریں۔"),color=AMBER)
            }
        },confirmButton={TextButton(onClick=onDismiss){Text(LocalStr.current.close)}})

    confirmBatch?.let { batch ->
        AlertDialog(onDismissRequest={confirmBatch=null},title={Text(if(entire) l("Download entire Quran?","مکمل قرآن ڈاؤن لوڈ کریں؟") else l("Download full recording?","مکمل ریکارڈنگ ڈاؤن لوڈ کریں؟"))},
            text={Text(batch.label+"\n"+l("This is a large download. Use Wi-Fi and make sure you have enough storage. Already saved verses will be skipped.",
                "یہ بڑا ڈاؤن لوڈ ہے۔ وائی فائی اور کافی جگہ استعمال کریں۔ پہلے سے محفوظ آیات دوبارہ ڈاؤن لوڈ نہیں ہوں گی۔"))},
            confirmButton={TextButton(onClick={confirmBatch=null;AudioDownloads.start(context,db,batch)}){Text(l("Download","ڈاؤن لوڈ کریں"))}},
            dismissButton={TextButton(onClick={confirmBatch=null}){Text(LocalStr.current.cancel)}})
    }
    removeTrack?.let { track ->
        AlertDialog(onDismissRequest={removeTrack=null},title={Text(l("Remove offline audio?","آف لائن آڈیو ہٹائیں؟"))},
            text={Text(title+" · "+label(track)+"\n"+l("Only the saved audio files in this range will be removed. Your reading progress and other data stay unchanged.",
                "صرف اس حصے کی محفوظ آڈیو ہٹے گی۔ پڑھنے کی پیش رفت محفوظ رہے گی۔"))},
            confirmButton={TextButton(onClick={
                removeTrack=null
                removing=true
                error=false
                scope.launch {
                    try {
                        val batch=batch(track)
                        withContext(Dispatchers.IO) {
                            if(batch.full) Recordings.remove(context,checkNotNull(Recordings.of(context,track)).takes(start,end))
                            else LibraryMedia.removeAudio(context,batch.refs(db),track)
                        }
                    }
                    catch(e:CancellationException){throw e} catch(_:Exception){error=true}
                    finally { removing=false;reload++ }
                }
            }){Text(l("Remove","ہٹائیں"),color=RED)}},
            dismissButton={TextButton(onClick={removeTrack=null}){Text(LocalStr.current.cancel)}})
    }
}


private data class TextProgress(val label:String,val saved:Int,val total:Int,val phase:AudioPhase) {
    val active get()=phase==AudioPhase.RUNNING || phase==AudioPhase.STOPPING
}

/** A Para can intersect several surahs. Save whole chapters so overlapping ranges reuse them. */
private object TextDownloads {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val state=MutableStateFlow<TextProgress?>(null)
    val progress=state.asStateFlow()
    private var job:Job?=null

    fun start(label:String,total:Int,saved:Int,remaining:List<()->Unit>) {
        if(state.value?.active==true || job?.isActive==true) return
        var done=saved
        fun report(phase:AudioPhase) {state.value=TextProgress(label,done,total,phase)}
        job=scope.launch {
            report(AudioPhase.RUNNING)
            try {
                for(fetch in remaining) {
                    ensureActive()
                    withContext(Dispatchers.IO) { fetch() }
                    done++
                    report(AudioPhase.RUNNING)
                    delay(80)
                }
                report(AudioPhase.COMPLETE)
            } catch(e:CancellationException) { report(AudioPhase.PAUSED);throw e }
            catch(_:Exception) {report(AudioPhase.FAILED)}
        }
    }
    fun pause() {
        state.value=state.value?.copy(phase=AudioPhase.STOPPING)
        job?.cancel()
    }
}

@Composable
private fun Shelf.OfflineTexts(start:Int,end:Int) {
    val app=LocalContext.current.applicationContext
    val tr=edition
    val source=tafsir
    val chapters=remember(start,end) {db.chapters.filter {it.start<=end && it.start+it.count>start}}
    val progress by TextDownloads.progress.collectAsState()
    val active=progress?.active==true
    val text=translations[tr]
    val commentary=tafsirs[source].first
    var saved by remember(tr) {mutableStateOf<Boolean?>(null)}
    var pending by remember(source,start,end) {mutableStateOf<List<Surah>?>(null)}
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(tr,source,active,start,end) {
        saved=withContext(Dispatchers.IO) {LibraryMedia.isTranslationSaved(app,tr)}
        pending=withContext(Dispatchers.IO) {chapters.filterNot { LibraryMedia.isTafsirSaved(app,source,it) }}
    }
    val missing=pending.orEmpty()
    fun fetchTafsir() {
        TextDownloads.start(commentary,chapters.size,chapters.size-missing.size,missing.map { c ->
            { LibraryMedia.tafsir(app,source,c); Unit }
        })
    }
    Text(l("Translation","ترجمہ")+" · "+text,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
    if(saved==true) Text(l("All 6,236 ayahs available offline","تمام ۶۲۳۶ آیات آف لائن دستیاب ہیں"),fontSize=12.sp,color=GREEN)
    else if(saved==false) OutlinedButton(enabled=!active,onClick={
        TextDownloads.start(text,1,0,listOf({LibraryMedia.translation(app,db,tr); Unit}))
    }) {Text(l("Download translation","ترجمہ ڈاؤن لوڈ کریں"))}
    Text(l("Tafseer","تفسیر")+" · "+commentary,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
    if(source==3) Text(l("Publisher’s website only. Choose another Tafseer for offline reading.",
        "صرف ویب سائٹ پر دستیاب ہے۔ آف لائن مطالعے کے لیے دوسری تفسیر منتخب کریں۔"),color=AMBER,fontSize=12.sp)
    else if(pending!=null) {
        Text("${chapters.size-missing.size} / ${chapters.size} "+l("surahs saved","سورتیں محفوظ ہیں"),
            color=if(missing.isEmpty()) GREEN else MUTED,fontSize=12.sp)
        if(missing.isNotEmpty()) OutlinedButton(enabled=!active,onClick={
            if(chapters.size==114) confirm=true else fetchTafsir()
        }) {Text(l("Download Tafseer","تفسیر ڈاؤن لوڈ کریں"))}
    }
    progress?.let { p ->
        if(p.active || p.phase!=AudioPhase.COMPLETE && p.label in listOf(text,commentary)) {
            Text(p.label+" · ${p.saved}/${p.total}",fontSize=12.sp)
            LinearProgressIndicator(progress={p.saved.toFloat()/p.total},modifier=Modifier.fillMaxWidth())
            if(p.active) TextButton(onClick=TextDownloads::pause,enabled=p.phase==AudioPhase.RUNNING) {
                Text(l("Pause download","ڈاؤن لوڈ روکیں"))
            } else Text(if(p.phase==AudioPhase.PAUSED) l("Paused. Download again to resume.","باقی فائلیں دوبارہ ڈاؤن لوڈ کریں۔")
                else l("Download interrupted. Check internet and storage, then retry.","انٹرنیٹ اور فون کی جگہ چیک کر کے دوبارہ کوشش کریں۔"),color=AMBER,fontSize=12.sp)
        }
    }
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text(l("Download full Tafseer?","مکمل تفسیر ڈاؤن لوڈ کریں؟"))},
        text={Text(commentary+"\n"+l("Use Wi-Fi for all 114 surahs. Downloads resume from saved chapters.",
            "تمام ۱۱۴ سورتوں کے لیے وائی فائی استعمال کریں۔ محفوظ سورتیں دوبارہ ڈاؤن لوڈ نہیں ہوں گی۔"))},
        confirmButton={TextButton(onClick={confirm=false;fetchTafsir()}){Text(l("Download","ڈاؤن لوڈ کریں"))}},
        dismissButton={TextButton(onClick={confirm=false}){Text(LocalStr.current.cancel)}})
}
