package io.frontierlabs.namaz

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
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
    val leading=if(rtl) 2.12 else 1.55
    val scale=if (arabic) 23+size*3 else 14+size*2
    Text(text,Modifier.fillMaxWidth(),fontFamily=when {
        arabic -> QuranFont
        urdu -> urFont
        else -> Sans
    },fontSize=scale.sp,lineHeight=(scale*leading).sp,
        textAlign=if(rtl) TextAlign.Right else TextAlign.Left,
        style=LocalTextStyle.current.copy(textDirection=if(rtl) TextDirection.Rtl else TextDirection.Ltr))
}

/** IndoPak letters are smaller than Madinah ones of the same size. This makes them match. */
private const val INDOPAK_SCALE=1.12f
internal val Shelf.quranSize get()=(23+size*3).toFloat()

/** Quran text in the chosen script. [sp] and [leading] take the same room in both. */
internal fun Shelf.quranStyle(sp:Float, leading:Float)=TextStyle(fontFamily=if(indoPak) IndoPakFont else QuranFont,
    fontSize=(if(indoPak) sp*INDOPAK_SCALE else sp).sp,lineHeight=(sp*leading).sp,textDirection=TextDirection.Rtl)

/** Waqf signs stack above the harakat, so ayahs need more room than other Arabic. */
@Composable
private fun Shelf.QuranText(text:AnnotatedString, align:TextAlign=TextAlign.Right) {
    Text(text,Modifier.fillMaxWidth(),textAlign=align,style=LocalTextStyle.current.merge(quranStyle(quranSize,2.35f)))
}

/** The number that closes an ayah. A no-break space keeps it on the same line as the last word. */
internal fun AnnotatedString.Builder.ayahEnd(page:QuranReading.Printed, color:Color) {
    append('\u00A0')
    withStyle(SpanStyle(color=color)) { append(page.end) }
}

/** Opens a surah inside a Para. Fixed heights let the page view measure its pages. */
internal val BANNER=40.dp
internal val SURAH_END=28.dp

@Composable
internal fun Shelf.SurahBanner(c:Surah, height:Dp=BANNER) {
    Row(Modifier.fillMaxWidth().height(height).background(ACTIVE,R12).border(1.dp,GOLD_DIM,R12).padding(horizontal=12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(l("${c.id}. ${c.name}",c.id.toString()),Modifier.weight(1f),fontSize=12.sp,color=MUTED,maxLines=1)
        Text((if(lang.rtl) "سورۃ " else "سورة ")+c.ar,fontFamily=Urdu,fontSize=17.sp,fontWeight=FontWeight.Bold,color=GOLD,maxLines=1)
        Text("${c.count} "+l("ayahs","آیات"),Modifier.weight(1f),fontSize=12.sp,color=MUTED,textAlign=TextAlign.End,maxLines=1)
    }
}

@Composable
internal fun Shelf.SurahEnd(c:Surah) {
    Row(Modifier.fillMaxWidth().height(SURAH_END),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(Modifier.weight(1f),color=GOLD_DIM)
        Text(l("End of ${c.name}","سورۃ ${c.ar} مکمل"),fontSize=13.sp,fontWeight=FontWeight.SemiBold,color=GOLD,maxLines=1)
        HorizontalDivider(Modifier.weight(1f),color=GOLD_DIM)
    }
}

/** Clears the read marks of a whole surah or Para. Bookmarks and the streak are separate records. */
@Composable
internal fun Shelf.ResetRead(range:IntRange, study:Boolean, title:String, compact:Boolean=false, onReset:()->Unit) {
    val prefix=if(study) "studied." else "read."
    val done=remember(version,range,study) { range.count { get(prefix+it)==1 } }
    var ask by remember { mutableStateOf(false) }
    val action=l("Reset","ری سیٹ")
    if(done>0) {
        if(compact) IconButton(onClick={ask=true}) { Glyph(R.drawable.ic_history,20,GREEN,"$action $title") }
        else TextButton(onClick={ask=true}) {
            Glyph(R.drawable.ic_history,18)
            Text("  $action",fontSize=13.sp)
        }
    }
    if(ask) AlertDialog(onDismissRequest={ask=false},
        title={Text(l("Reset $title?","$title ری سیٹ کریں؟"))},
        text={Text(l("$done of ${range.count()} ayahs are marked as read. All of them will show as not read, and you start again from ${db.ref(range.first)}. Bookmarks and your streak stay.",
            "${range.count()} میں سے $done آیات پڑھی ہوئی ہیں۔ سب نشان ہٹ جائیں گے اور تلاوت ${db.ref(range.first)} سے شروع ہو گی۔ بُک مارکس اور سلسلہ برقرار رہیں گے۔"))},
        confirmButton={TextButton(onClick={
            ask=false
            ReadingStore.mark(prefs,study,range,read=false)
            onReset()
        }) {Text(action)}},
        dismissButton={TextButton(onClick={ask=false}) {Text(l("Cancel","منسوخ"))}})
}

@Composable
internal fun Shelf.Reader(page:String, initial:Int, onNext:(Int)->Unit) {
    val study=page.startsWith("study") || page=="preview"
    val preview=page=="preview"
    val para=page.endsWith("para")
    val cursor=if (study) "study" else "reading"
    val safeInitial=initial.coerceIn(1,QuranReading.LAST)
    val passage=remember(para,safeInitial) {
        QuranReading.passage(if(para) paras else db.chapters.map { it.start },safeInitial)
    }
    val chapter=db.chapter(passage.start)
    val title=if(para) l("Para","پارہ")+" "+passage.number else chapter.title(lang)
    val tr=if(study) edition else 0
    val source=tafsir
    val translationUrdu=QuranReading.urdu(source)
    val ayahVoice=translationVoice
    val qari=reciter
    var selected by rememberSaveable(passage) { mutableIntStateOf(safeInitial) }
    var pendingVoice by remember { mutableStateOf<Pair<Verse,Boolean>?>(null) }
    var buffering by remember {mutableStateOf(false)}
    val context=LocalContext.current.applicationContext
    val browser=LocalContext.current
    val scope=rememberCoroutineScope()
    var playback by remember { mutableStateOf<Verse?>(null) }
    var playlist by remember { mutableStateOf<List<AudioRef>>(emptyList()) }
    var voice by remember { mutableIntStateOf(qari.id) }
    var continuous by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf(false) }
    var speechProblem by remember { mutableStateOf(false) }
    var offlineAudio by remember { mutableStateOf(false) }
    var list by remember(passage,tr,indoPak) { mutableStateOf<List<Verse>>(emptyList()) }
    var openNote by rememberSaveable(passage,source) { mutableIntStateOf(0) }
    val noteChapter=abs(openNote).takeIf { it in passage.start..passage.end }?.let(db::chapter)
    var explanations by remember(source,noteChapter?.id) { mutableStateOf<Map<Int,String>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    // Scrolling past an ayah again must not undo what the reader just unmarked.
    var unmarked by rememberSaveable(passage) { mutableStateOf(unreadIn(passage)) }
    val first=if(preview) 0 else passage.indexOf(safeInitial)
    val state=rememberLazyListState(first)
    /** True while the scrollbar or the ayah selector moves the list. Ayahs skipped that way don't count as read. */
    var seeking by remember { mutableStateOf(false) }
    val unread=unmarked
    SideEffect {
        // A list still gliding after a fling has not selected the ayah it shows yet.
        place={ if(playback==null && state.isScrollInProgress) passage.at(state.firstVisibleItemIndex) else selected }
        leftUnread=unread
    }

    LaunchedEffect(passage,tr,indoPak,retry) {
        problem=false
        playback=null
        continuous=false
        try {
            list=withContext(Dispatchers.IO) {
                val start=if(preview) safeInitial else passage.start
                val end=if(preview) safeInitial else passage.end
                if(tr in LibraryMedia.editions) LibraryMedia.translation(context,db,tr)
                db.verses(start,end,tr,indoPak).also { check(it.size==end-start+1) }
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
    fun record(ids:Iterable<Int>) {
        ReadingStore.mark(prefs,study,ids)
        if(!study) QuranStreak.record(context,ids)
    }
    if(!preview && list.isNotEmpty()) {
        LaunchedEffect(passage,state,tr) {
            set(if(study) "studyMode" else "readingMode",if(para) 1 else 0)
            if(!study) pageView=false
            var previous: Int? = null
            snapshotFlow {
                val info=state.layoutInfo
                if(info.totalItemsCount<list.size+1) null
                else Triple(state.firstVisibleItemIndex,state.isScrollInProgress,seeking)
            }.collect { observation ->
                val (idx,moving,skipping)=observation ?: return@collect
                // A visible footer doesn't imply that the last few ayahs were read.
                val position=idx.coerceIn(0,list.size)
                val earlier=previous
                if(playback==null) {
                    if(earlier!=null && position>earlier && moving && !skipping) {
                        record(QuranReading.passed(passage,earlier,position).filter { it !in unmarked })
                    }
                    if(!moving && !skipping) {
                        val visible=state.layoutInfo.visibleItemsInfo.filter { it.index<list.size }
                        if(visible.none { list[it.index].id==selected }) {
                            val firstVisible=visible.firstOrNull { it.offset+it.size/2>0 } ?: visible.firstOrNull()
                            if(firstVisible!=null) selected=list[firstVisible.index].id
                        }
                        set(cursor,passage.at(idx))
                    }
                }
                previous=position
            }
        }
    }
    fun start(v:Verse, track:Int, all:Boolean) {
        selected=v.id
        if(track==QuranReading.DISPLAYED_URDU && !UrduVoice.ready(context)) {
            playback=null
            continuous=false
            pendingVoice=v to all
            return
        }
        if(!preview) {
            set(cursor,v.id)
            if(all) scope.launch { state.scrollToItem(passage.indexOf(v.id)) }
        }
        buffering=track==QuranReading.DISPLAYED_URDU
        // Keep this list stable as playback advances. A user-initiated start replaces the queue.
        playlist=when {
            !QuranReading.isRecording(track) -> emptyList()
            all -> list.drop(passage.indexOf(v.id)).map { AudioRef(it.surah,it.ayah) }
            else -> listOf(AudioRef(v.surah,v.ayah))
        }
        voice=track
        continuous=all
        playback=v
        problem=false
        speechProblem=false
    }
    /** Chooses an ayah away from the ones on screen, and stops a recitation that would scroll back from it. */
    fun goTo(id:Int) {
        playback=null
        continuous=false
        selected=id
        set(cursor,id)
        seeking=true
        scope.launch { try { state.scrollToItem(passage.indexOf(id)) } finally { seeking=false } }
    }
    fun playTranslation(v:Verse) {
        if(playback==v && voice==ayahVoice) {
            playback=null
            continuous=false
        } else start(v,ayahVoice,false)
    }
    pendingVoice?.let { (verse,all) ->
        val progress by UrduVoice.status.collectAsState()
        LaunchedEffect(progress) {
            if(progress==100 && UrduVoice.ready(context)) {
                pendingVoice=null
                start(verse,ayahVoice,all)
            }
        }
        AlertDialog(onDismissRequest={pendingVoice=null},
            title={Text(l("Read Urdu translation","اردو ترجمہ سنیں")+" · "+verse.ref)},
            text={VoiceDownload(lang)},
            confirmButton={TextButton(onClick={pendingVoice=null}) { Text(LocalStr.current.close) }})
    }
    val activePlaylist=playlist
    PlayVerse(playback,voice,activePlaylist,onPause={ continuous=false; playback=null },onReady={buffering=false}) { ok ->
        if(playlist!==activePlaylist) return@PlayVerse
        val played=playback ?: return@PlayVerse
        playback=null
        if(!ok) {
            when {
                QuranReading.isRecording(voice) -> problem=true
                else -> speechProblem=true
            }
            continuous=false
        }
        else if(!preview) {
            val index=list.indexOfFirst { it.id==played.id }
            if(index>=0) {
                if(!study || voice==ayahVoice) record(played.id..played.id)
                if(continuous && index<list.lastIndex) {
                    selected=list[index+1].id
                    set(cursor,selected)
                    playback=list[index+1]
                    // Follow the reciter, unless the reader has moved away to look at another ayah.
                    if(state.layoutInfo.visibleItemsInfo.any { it.index==index }) scope.launch {state.scrollToItem(index+1)}
                } else continuous=false
            }
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title,fontWeight=FontWeight.Bold,color=GREEN)
            if(para) Text(db.ref(passage.start)+" – "+db.ref(passage.end),fontSize=12.sp,color=MUTED)
            Text(if(study) translations[tr] else qari.label(lang),fontSize=12.sp,color=MUTED)

        }
        if(!preview && list.isNotEmpty()) ResetRead(passage.start..passage.end,study,if(para) title else chapter.let { if(lang.rtl) it.ar else it.name }) {
            playback=null
            continuous=false
            unmarked=intArrayOf()
            selected=passage.start
            set(cursor,selected)
            scope.launch { state.scrollToItem(0) }
        }
        IconButton(onClick={info=true}) { Glyph(R.drawable.ic_book,20,GREEN,l("Text source","متن کا ماخذ")) }
    }
    if(!preview && list.isNotEmpty()) {
        val target=list[passage.indexOf(selected)]
        val arabic=playback!=null && QuranReading.isRecitation(voice)
        val translating=playback!=null && voice==ayahVoice
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            AyahSelector(passage,target.id,if(para) title else if(lang.rtl) chapter.ar else chapter.name,study,::goTo)
            TextButton(modifier=Modifier.weight(1f),onClick={
                if(arabic) {playback=null; continuous=false} else start(target,qari.id,true)
            },contentPadding=PaddingValues(horizontal=4.dp)) {
                Glyph(if(arabic) R.drawable.ic_stop else R.drawable.ic_play,19)
                Spacer(Modifier.width(4.dp))
                Text(if(arabic) l("Stop recitation","تلاوت روکیں") else l("Recite","تلاوت"),fontSize=13.sp)
            }
            if(study) TextButton(modifier=Modifier.weight(1.3f),onClick={
                if(translating) {playback=null; continuous=false} else start(target,ayahVoice,true)
            },contentPadding=PaddingValues(horizontal=4.dp)) {
                Glyph(if(translating) R.drawable.ic_stop else R.drawable.ic_play,19)
                Spacer(Modifier.width(4.dp))
                Text(if(translating) l("Stop translation","ترجمہ روکیں") else l("Translation","ترجمہ"),fontSize=13.sp)
            }
            IconButton(onClick={offlineAudio=true}) {
                Glyph(R.drawable.ic_download,20,GREEN,l("Downloads","ڈاؤن لوڈ"))
            }
        }
        Text(l("Tap an ayah to start there","یہاں سے شروع کرنے کے لیے آیت منتخب کریں"),fontSize=12.sp,color=MUTED)
        if(offlineAudio) OfflineAudioDialog(passage.start,passage.end,title) { offlineAudio=false }
    }
    if(study && ayahVoice==QuranReading.DISPLAYED_URDU) {
        val playing=playback!=null && voice==ayahVoice
        if(playing && buffering) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(when {
            playing && buffering -> l("Preparing Urdu translation…","اردو ترجمہ تیار ہو رہا ہے…")
            else -> l("Urdu translation only · Synthetic voice","صرف اردو ترجمہ · مصنوعی آواز")
        },fontSize=12.sp,color=if(playing) GREEN else MUTED,modifier=Modifier.padding(bottom=5.dp))
    }
    val textSite=if(indoPak) "qurancomplex.gov.sa" else "tanzil.net"
    val textSource="https://$textSite/"
    if(info) AlertDialog(onDismissRequest={info=false},title={Text(l("Reading sources","ماخذ"))},
        text={Column {
            Text(if(indoPak) "King Fahd Glorious Quran Printing Complex · IndoPak" else "Tanzil Project · Uthmani 1.1")
            TextButton(onClick={browser.visit(textSource)}) {Text(textSite+" ↗")}
            Text(qari.provider.label+" · "+qari.label(lang))
            if(study) {
                Text(translations[tr])
                Text(tafsirs[source].first)
                if(tr==QuranReading.JALANDHRY) {
                    Text("Fateh Muhammad Jalandhry – Tanzil")
                    TextButton(onClick={browser.visit("https://tanzil.net/trans/")}) {Text("tanzil.net/trans/")}
                }
                Text(l("Ayah audio","آیت کا ترجمہ")+" · "+voiceName(ayahVoice))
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
        Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(),state=state,verticalArrangement=Arrangement.spacedBy(12.dp),
        contentPadding=PaddingValues(top=6.dp,bottom=32.dp)) {
        items(list,key={v->v.id}) { v ->
            val surah=db.chapters[v.surah-1]
            // The banner and ending share the ayah's item, so list positions still match ayahs.
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(para && v.ayah==1) SurahBanner(surah)
            Panel(Modifier.fillMaxWidth(),stroke=if(v.id==selected) GOLD else STROKE) {
                Column(Modifier.fillMaxWidth().clickable(enabled=!preview,onClickLabel=l("Select ayah","آیت منتخب کریں")) {
                    if(selected!=v.id) {
                        playback=null
                        continuous=false
                        selected=v.id
                        set(cursor,v.id)
                    }
                }.padding(horizontal=15.dp,vertical=6.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        if(v.id==selected && !preview) {
                            Glyph(R.drawable.ic_check,16,GOLD,l("Selected","منتخب"))
                            Spacer(Modifier.width(6.dp))
                        }
                        if(para) Text((if(lang.rtl) surah.ar else surah.name)+"  ",fontSize=12.sp,color=MUTED)
                        Text(v.ref,color=GREEN,fontWeight=FontWeight.Bold,fontFamily=Sans)
                        Text(if(para) "" else "  ·  "+l("Para ","پارہ ")+paraOf(v.id),color=MUTED,fontSize=12.sp,modifier=Modifier.weight(1f))
                        TextButton(onClick={ if(playback==v && QuranReading.isRecitation(voice)) playback=null else start(v,qari.id,false) }) {
                            val reciting=playback==v && QuranReading.isRecitation(voice)
                            Glyph(if(reciting) R.drawable.ic_stop else R.drawable.ic_play,20,GREEN,
                                (if(reciting) l("Stop","روکیں") else l("Recite","تلاوت"))+" "+v.ref)
                        }
                        Star(v.id)
                    }
                    v.page.bismillah?.let { QuranText(AnnotatedString(it),TextAlign.Center) }
                    val number=GOLD
                    QuranText(remember(v.page,number) { buildAnnotatedString {
                        append(v.page.text)
                        // IndoPak ayahs carry their last pause sign, ruku and sajdah on the number.
                        if(indoPak) ayahEnd(v.page,number)
                    } })
                    if(!study && selected==v.id && playback==null) {
                        val read=get("read."+v.id)==1
                        TextButton(onClick={
                            if(read) {
                                unmarked+=v.id
                                ReadingStore.mark(prefs,study,listOf(v.id),read=false)
                            } else {
                                record(v.id..v.id)
                                if(v.id<passage.end) {
                                    selected=v.id+1
                                    set(cursor,selected)
                                    scope.launch { state.scrollToItem(passage.indexOf(v.id+1)) }
                                }
                            }
                        }) { Text(if(read) l("Read ✓  ·  Tap to unmark","پڑھ لی ✓  ·  نشان ہٹائیں") else l("Mark read","پڑھ لی")) }
                    }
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
                            Glyph(if(active) R.drawable.ic_stop else R.drawable.ic_play,19)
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
            if(para && v.ayah==surah.count) SurahEnd(surah)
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
                        if(state.firstVisibleItemIndex>=list.lastIndex && passage.end !in unmarked) record(passage.end..passage.end)
                        set(cursor,next)
                        onNext(next)
                    },modifier=Modifier.fillMaxWidth(),shape=R16) {
                        Text(if(para) l("Next para","اگلا پارہ") else l("Next surah","اگلی سورت"))
                    } else Text(l("End of the Quran","قرآن مکمل"),color=GREEN,fontWeight=FontWeight.SemiBold)
                }
            }
            TextButton(onClick={browser.visit(textSource)}) {
                Text((if(indoPak) "King Fahd Quran Complex" else "Tanzil Project")+" · $textSite ↗",color=MUTED)
            }
            if(!preview) Spacer(Modifier.fillParentMaxHeight(.65f))
        }
        }
        // It stands in the margin beside the ayahs.
        if(!preview) AyahScrollbar(state,passage,Modifier.align(Alignment.CenterEnd).offset(x=16.dp).fillMaxHeight().width(36.dp),
            onSeek={seeking=true}) { id ->
            // While an ayah plays, looking around must not change which one is playing.
            if(playback==null) {
                selected=id
                set(cursor,id)
            }
            seeking=false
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
