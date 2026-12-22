package io.frontierlabs.namaz

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.Lang
import io.frontierlabs.namaz.core.QuranReading
import kotlin.math.abs
import kotlinx.coroutines.*

@Composable
internal fun Shelf.Star(id: Int) {
    val key="star.$id"
    val on=get(key)==1
    IconButton(onClick={toggle(key)}) {
        Glyph(R.drawable.ic_star,21,if(on) GOLD else MUTED.copy(alpha=.65f),
            if(on) l("Remove bookmark","بُک مارک ہٹائیں") else l("Bookmark","بُک مارک لگائیں"))
    }
}

@Composable
internal fun Shelf.Script(text:String, arabic:Boolean=false, urdu:Boolean=false) {
    val rtl=arabic || urdu
    val scale=if (arabic) 23+size*3 else 14+size*2
    Text(text,Modifier.fillMaxWidth(),fontFamily=when {
        arabic -> QuranFont
        urdu -> urFont
        else -> Sans
    },fontSize=scale.sp,lineHeight=(scale * (if(arabic || urdu) 2.12 else 1.55)).sp,
        textAlign=if(rtl) TextAlign.Right else TextAlign.Left,
        style=LocalTextStyle.current.copy(textDirection=if(rtl) TextDirection.Rtl else TextDirection.Ltr))
}

@Composable
internal fun Shelf.Reader(page:String, initial:Int, onNext:(Int)->Unit) {
    val study=page.startsWith("study") || page=="preview"
    val preview=page=="preview"
    val para=page.endsWith("para")
    val cursor=if (study) "study" else "reading"
    val safeInitial=initial.coerceIn(1,QuranReading.LAST)
    val passage=remember(para,safeInitial) {
        QuranReading.passage(if(para) db.paras else db.chapters.map { it.start },safeInitial)
    }
    val chapter=db.chapter(passage.start)
    val title=if(para) l("Para","پارہ")+" "+passage.number else chapter.title(lang)
    val tr=if(study) edition else 0
    val source=tafsir
    val translationUrdu=QuranReading.urdu(source)
    val translationVoice=QuranReading.passageVoice(this.translationVoice,para)
    val wholeRecording=QuranReading.fullRecording(translationVoice)
    val ayahVoice=QuranReading.ayahVoice(translationVoice)
    var buffering by remember {mutableStateOf(false)}
    var recordingFailed by remember {mutableStateOf(false)}
    val context=LocalContext.current.applicationContext
    val browser=LocalContext.current
    val scope=rememberCoroutineScope()
    var playback by remember { mutableStateOf<Verse?>(null) }
    var voice by remember { mutableIntStateOf(0) }
    var continuous by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf(false) }
    var speechProblem by remember { mutableStateOf(false) }
    var offlineAudio by remember { mutableStateOf(false) }
    var list by remember(passage,tr) { mutableStateOf<List<Verse>>(emptyList()) }
    var openNote by rememberSaveable(passage,source) { mutableIntStateOf(0) }
    val noteChapter=abs(openNote).takeIf { it in passage.start..passage.end }?.let(db::chapter)
    var explanations by remember(source,noteChapter?.id) { mutableStateOf<Map<Int,String>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val first=if(preview) 0 else passage.indexOf(safeInitial)
    val state=rememberLazyListState(first)

    LaunchedEffect(passage,tr,retry) {
        problem=false
        playback=null
        continuous=false
        try {
            list=withContext(Dispatchers.IO) {
                val start=if(preview) safeInitial else passage.start
                val end=if(preview) safeInitial else passage.end
                if(tr in LibraryMedia.editions) LibraryMedia.translation(context,db,tr)
                db.verses(start,end,tr).also { check(it.size==end-start+1) }
            }
        } catch(e:CancellationException){ throw e } catch(_:Exception){ problem=true }
    }
    LaunchedEffect(noteChapter?.id,source,retry) {
        loading=false
        if(noteChapter==null || source==3 || explanations!=null) return@LaunchedEffect
        loading=true
        try {
            explanations=withContext(Dispatchers.IO) { LibraryMedia.tafsir(context,source,noteChapter) }
        } catch(e:CancellationException){ throw e } catch(_:Exception){ problem=true }
        finally {loading=false}
    }
    if(!preview && list.isNotEmpty()) {
        LaunchedEffect(passage,state,tr) {
            set(if(study) "studyMode" else "readingMode",if(para) 1 else 0)
            var previous: Int? = null
            snapshotFlow {
                val info=state.layoutInfo
                val footerVisible=info.visibleItemsInfo.any { it.index==list.size }
                if(info.totalItemsCount<list.size+1) null
                else Triple(state.firstVisibleItemIndex,state.isScrollInProgress,footerVisible)
            }.collect { observation ->
                val (idx,moving,atEnd)=observation ?: return@collect
                val position=if(atEnd) list.size else idx.coerceIn(0,list.lastIndex)
                val earlier=previous
                if(earlier!=null && position>earlier)
                    ReadingStore.markPassed(prefs,study,QuranReading.passed(passage,earlier,position))
                if(atEnd && !moving) ReadingStore.markPassed(prefs,study,passage.end..passage.end)
                previous=position
                if(!moving) set(cursor,passage.at(idx))
            }
        }
    }
    fun start(v:Verse, track:Int, all:Boolean) {
        recordingFailed=false
        buffering=QuranReading.fullRecording(track) || track==QuranReading.DISPLAYED_URDU
        voice=track
        continuous=all
        playback=v
        problem=false
        speechProblem=false
    }
    fun playTranslation(v:Verse) {
        if(playback==v && voice==ayahVoice) {
            playback=null
            continuous=false
        } else start(v,ayahVoice,false)
    }
    PlayVerse(playback,voice,onPause={ continuous=false; playback=null },onReady={buffering=false}) { ok ->
        val played=playback
        playback=null
        if(!ok) {
            when {
                QuranReading.fullRecording(voice) -> recordingFailed=true
                QuranReading.isRecording(voice) -> problem=true
                else -> speechProblem=true
            }
            continuous=false
        }
        else if(played!=null && !preview && !QuranReading.fullRecording(voice)) {
            val index=list.indexOfFirst { it.id==played.id }
            if(index>=0) {
                if(!study || voice==ayahVoice) ReadingStore.markPassed(prefs,study,played.id..played.id)
                if(continuous && index<list.lastIndex) {
                    playback=list[index+1]
                    scope.launch {state.scrollToItem(index+1)}
                } else continuous=false
            }
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title,fontWeight=FontWeight.Bold,color=GREEN)
            if(para) Text(db.ref(passage.start)+" – "+db.ref(passage.end),fontSize=12.sp,color=MUTED)
            if(study) Text(translations[tr],fontSize=12.sp,color=MUTED)

        }
        IconButton(onClick={info=true}) { Glyph(R.drawable.ic_book,20,GREEN,l("Text source","متن کا ماخذ")) }
        if(!preview && list.isNotEmpty()) {
            TextButton(onClick={
                if(playback!=null) { playback=null; continuous=false }
                else start(list[state.firstVisibleItemIndex.coerceAtMost(list.lastIndex)],0,true)
            }) {Text(if(playback==null) l("Recite","تلاوت") else l("Stop","روکیں"))}
        }
    }
    if(!preview) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(study && list.isNotEmpty()) TextButton(modifier=Modifier.weight(1f),onClick={
                if(playback!=null && voice!=0) { playback=null; continuous=false }
                else {
                    val visible=list[state.firstVisibleItemIndex.coerceAtMost(list.lastIndex)]
                    if(translationUrdu) playTranslation(visible) else start(visible,ayahVoice,true)
                }
            }) {
                Glyph(R.drawable.ic_speaker,18)
                Text("  "+if(playback!=null && voice!=0) l("Stop translation","ترجمہ روکیں")
                    else if(translationUrdu) l("This ayah’s translation","اس آیت کا ترجمہ سنیں")
                    else l("Listen to translation","ترجمہ سنیں"),fontSize=13.sp)
            }
            if(!study) Text(l("Auto-save on","خودکار محفوظ"),Modifier.weight(1f),fontSize=12.sp,color=MUTED)
            TextButton(onClick={offlineAudio=true}) {
                Glyph(R.drawable.ic_down,18,GREEN)
                Text(" "+l("Downloads","ڈاؤن لوڈ"),fontSize=13.sp)
            }
        }
        if(offlineAudio) OfflineAudioDialog(passage.start,passage.end,title,if(para) passage.number else null,
            playFull=if(study && wholeRecording && list.isNotEmpty()) ({
                offlineAudio=false
                start(list.first(),translationVoice,false)
            }) else null
        ) { offlineAudio=false }
    }
    if(study && ayahVoice==QuranReading.DISPLAYED_URDU) {
        val playing=playback!=null && voice!=0
        if(playing && buffering) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(when {
            playing && QuranReading.fullRecording(voice) -> l("Hafiz Afzal Mishkat · Arabic + Urdu","حافظ افضل مشکات · عربی و اردو")
            playing && buffering -> l("Preparing Urdu translation…","اردو ترجمہ تیار ہو رہا ہے…")
            else -> l("Urdu translation only · Synthetic voice","صرف اردو ترجمہ · مصنوعی آواز")
        },fontSize=12.sp,color=if(playing) GREEN else MUTED,modifier=Modifier.padding(bottom=5.dp))
        if(recordingFailed && list.isNotEmpty()) OutlinedButton(onClick={start(list.first(),translationVoice,false)}) {
            Text(l("Recording unavailable. Tap to retry.","ریکارڈنگ نہیں چل سکی۔ دوبارہ کوشش کریں۔"))
        }
    }
    if(info) AlertDialog(onDismissRequest={info=false},title={Text(l("Reading sources","ماخذ"))},
        text={Column {
            Text("Tanzil Project · Uthmani 1.1")
            TextButton(onClick={browser.visit("https://tanzil.net/")}) {Text("tanzil.net ↗")}
            Text("EveryAyah · Mishary Alafasy")
            if(study) {
                Text(translations[tr])
                Text(tafsirs[source].first)
                if(tr==QuranReading.JALANDHRY) {
                    Text("Fateh Muhammad Jalandhry – Tanzil")
                    TextButton(onClick={browser.visit("https://tanzil.net/trans/")}) {Text("tanzil.net/trans/")}
                }
                Text(l("Ayah audio","آیت کا ترجمہ")+" · "+voiceName(ayahVoice))
                if(wholeRecording) Text(l("Full recording","مکمل ریکارڈنگ")+" · "+voiceName(translationVoice))
            }
        }},confirmButton={TextButton(onClick={info=false}) {Text(LocalStr.current.close)}})
    if(speechProblem && translationUrdu) Text(l("Couldn’t read this ayah. Tap the translation to retry.",
        "اس آیت کا ترجمہ نہیں چل سکا۔ دوبارہ کوشش کریں۔"),color=AMBER,fontSize=13.sp)
    if(speechProblem && !translationUrdu) TextButton(onClick={
        runCatching {browser.startActivity(android.content.Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))}
            .onFailure { browser.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }
    }) {
        Text(l("Install an offline English voice ↗","آف لائن انگریزی آواز نصب کریں ↗"),color=AMBER,fontSize=13.sp)
    }
    if(problem) OutlinedButton(onClick={retry++;problem=false;playback=null}) {
        Text(l("Couldn't load. Check internet and retry.","لوڈ نہیں ہو سکا۔ انٹرنیٹ چیک کر کے دوبارہ کوشش کریں۔"))
    }
    if(list.isEmpty() && !problem) LinearProgressIndicator(Modifier.fillMaxWidth())
    // Do not measure the footer alone while loading. Compose would clamp the saved ayah to zero.
    if(list.isNotEmpty()) {
        LazyColumn(Modifier.fillMaxSize(),state=state,verticalArrangement=Arrangement.spacedBy(12.dp),
        contentPadding=PaddingValues(top=6.dp,bottom=32.dp)) {
        items(list,key={v->v.id}) { v ->
            Panel(Modifier.fillMaxWidth(),stroke=if(playback==v && !QuranReading.fullRecording(voice)) GOLD else STROKE) {
                Column(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=6.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        if(para) Text(db.chapters[v.surah-1].let { if(lang.rtl) it.ar else it.name }+"  ",fontSize=12.sp,color=MUTED)
                        Text(v.ref,color=GREEN,fontWeight=FontWeight.Bold,fontFamily=Sans)
                        Text(if(para) "" else "  ·  "+l("Para ","پارہ ")+v.juz,color=MUTED,fontSize=12.sp,modifier=Modifier.weight(1f))
                        TextButton(onClick={ if(playback==v && voice==0) playback=null else start(v,0,false) }) {
                            Text(if(playback==v && voice==0) "■" else "▶",fontFamily=Sans)
                        }
                        Star(v.id)
                    }
                    Script(v.ar,arabic=true)
                    if(study) {
                        HorizontalDivider(Modifier.padding(vertical=10.dp),color=FAINT)
                        Text(if(translationUrdu) "اردو ترجمہ" else "Translation",color=GREEN,
                            fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                        Script(v.translation,urdu=translationUrdu)
                        var showNotes by remember(v.id) {mutableStateOf(false)}
                        if(v.note.isNotBlank()) {
                            TextButton(onClick={showNotes=!showNotes}) { Text(l("Translator's notes","مترجم کے حواشی")) }
                            if(showNotes) Script(v.note,urdu=translationUrdu)
                        }
                        val active=playback==v && voice==ayahVoice
                        TextButton(onClick={playTranslation(v)}) {
                            Glyph(R.drawable.ic_speaker,18)
                            Text("  "+when {
                                active -> l("Stop translation","ترجمہ روکیں")
                                ayahVoice==QuranReading.DISPLAYED_URDU -> l("Listen to Urdu translation","اردو ترجمہ سنیں")
                                else -> l("Audio","آڈیو")+" · "+voiceName(ayahVoice)
                            },fontSize=13.sp)
                        }
                        Row(Modifier.fillMaxWidth().clickable {
                            if(source==3) browser.visit("https://www.dawateislami.net/quran/${db.chapters[v.surah-1].slug}/ayat-${v.ayah}/translation-1/tafseer")
                            else openNote=if(openNote==v.id) 0 else v.id
                        }.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(l("Tafseer","تفسیر")+" · "+tafsirs[source].first,Modifier.weight(1f),
                                fontSize=14.sp,color=GOLD,fontWeight=FontWeight.SemiBold)
                            Glyph(if(openNote==v.id) R.drawable.ic_down else R.drawable.ic_right,18,GOLD)
                        }
                        if(openNote==v.id) {
                            if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                            val note=explanations?.get(v.ayah)
                            if(note!=null) {
                                // Several works have very long introductions. Keep the reading surface bounded.
                                TextButton(onClick={info=false; openNote=-v.id}) {
                                    Text(l("Open full commentary","مکمل تفسیر کھولیں"))
                                }
                                Script(note.take(360)+if(note.length>360) "…" else "",urdu=source<4)
                            } else if(explanations!=null) Text(l("No separate entry for this ayah.","اس آیت کی الگ تفسیر دستیاب نہیں۔"))
                        }
                    }
                }
            }
        }
        item {
            if(!preview) {
                Column(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(l("Reading position saved automatically","پڑھنے کی جگہ خود محفوظ ہوتی ہے"),fontSize=12.sp,color=MUTED)
                    val next=passage.nextStart
                    if(next!=null) Button(onClick={
                        continuous=false
                        playback=null
                        ReadingStore.markPassed(prefs,study,passage.end..passage.end)
                        set(cursor,next)
                        onNext(next)
                    },modifier=Modifier.fillMaxWidth(),shape=R16) {
                        Text(if(para) l("Next para","اگلا پارہ") else l("Next surah","اگلی سورت"))
                    } else Text(l("End of the Quran","قرآن مکمل"),color=GREEN,fontWeight=FontWeight.SemiBold)
                }
            }
            TextButton(onClick={browser.visit("https://tanzil.net/")}) {Text("Tanzil Project · tanzil.net ↗",color=MUTED)}
            if(!preview) Spacer(Modifier.fillParentMaxHeight(.65f))
        }
        }
    }
    if(openNote<0 && noteChapter!=null) {
        val ayah=-openNote-noteChapter.start+1
        val content=explanations?.get(ayah)
        if(content!=null) FullPage("${noteChapter.id}:$ayah",{openNote=-openNote}) {
            LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=30.dp)) {
                item { Text(tafsirs[source].first,color=GOLD,fontWeight=FontWeight.Bold) }
                items(content.split("\n").filter { it.isNotBlank() }) { Script(it,urdu=source<4) }
            }
        }
    }
}
