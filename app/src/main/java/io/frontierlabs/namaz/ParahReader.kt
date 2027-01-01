package io.frontierlabs.namaz

import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.FullRecitation
import io.frontierlabs.namaz.core.PrintedPages
import io.frontierlabs.namaz.core.QuranReading
import io.frontierlabs.namaz.core.Take
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Turning a page counts it as read only after this long, so leafing through a Para marks nothing. */
private const val READ_MS=10_000L
/** Whole pages shrink no further than this, in half sp. Smaller screens scroll the page instead. */
private const val SMALLEST=28
private const val LARGEST=52
/** Below this, waqf signs start to touch the line above. */
private const val PAGE_LEADING=2.1f
private val PAGE_PAD=8.dp
/** The same for a page with the lines of its print, where sizes are those of the IndoPak font itself. */
private const val LINE_LEADING=1.85f
private const val WIDEST_LEADING=2.9f
/** The last line of a surah is spread to the full width only if it is at least this full. Otherwise it is centred. */
private const val FULL_LINE=.8f

/** A printed page, or the part of it inside the Para. [rows] are its lines, when the app knows them. */
private class Sheet(val number:Int, val ayahs:List<PrintedPages.Ayah>, val rows:List<PrintedPages.Row>?) {
    val first get()=ayahs.first().id
    val last get()=ayahs.last().id
    operator fun contains(id:Int)=id in first..last
}

/** The ayahs of one surah on one page. */
private class Stretch(val surah:Surah, val ayahs:List<PrintedPages.Ayah>) {
    val opens=ayahs.first().ayah==1
    val closes=ayahs.last().ayah==surah.count
}

/** One recording to play. The Bismillah between surahs leads into an ayah without being one. */
private data class Clip(val ref:AudioRef, val ayah:Int, val counts:Boolean)

/**
 * A Para as the pages of a printed Quran, turned from right to left. The IndoPak script has the lines of its print too.
 * [chosen] tells an ayah the reader opened from one where turning back a Para happens to arrive.
 */
@Composable
internal fun Shelf.ParahReader(initial:Int, chosen:Boolean, onPara:(Int)->Unit) {
    val passage=remember(initial) { QuranReading.passage(paras,initial) }
    var pages by remember { mutableStateOf<List<Sheet>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(passage,indoPak,attempt) {
        failed=false
        try {
            pages=withContext(Dispatchers.IO) {
                val ayahs=db.verses(passage.start,passage.end,0,indoPak).map { PrintedPages.Ayah(it.id,it.surah,it.ayah,it.page) }
                db.print.pages(passage.start,passage.end,indoPak).map { page ->
                    val own=ayahs.subList(passage.indexOf(page.start),passage.indexOf(page.end)+1)
                    Sheet(page.number,own,page.lines?.let { PrintedPages.rows(own,it) })
                }
            }
        } catch(e:CancellationException) { throw e } catch(_:Exception) { failed=true }
    }
    if(pages.isEmpty()) SideEffect { place={initial} }
    when {
        failed -> OutlinedButton(onClick={attempt++}) { Text(l("Couldn't open this para. Retry.","پارہ نہیں کھل سکا۔ دوبارہ کوشش کریں۔")) }
        pages.isEmpty() -> LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> ParahBook(passage,pages,initial.coerceIn(passage.start,passage.end),chosen,onPara)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Shelf.ParahBook(passage:QuranReading.Passage, pages:List<Sheet>, initial:Int, chosen:Boolean, onPara:(Int)->Unit) {
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    val view=LocalView.current
    val direction=LocalLayoutDirection.current
    val qari=reciter
    val title=l("Para","پارہ")+" "+passage.number
    fun pageOf(id:Int)=pages.indexOfLast { it.first<=id }.coerceAtLeast(0)
    val pager=rememberPagerState(initialPage=pageOf(initial)) { pages.size }
    val page=pager.currentPage
    // Zero means no ayah is chosen: reading and reciting start at the top of the page.
    var picked by rememberSaveable {
        mutableIntStateOf(if(!chosen || pages[pageOf(initial)].first==initial) 0 else initial)
    }
    var unmarked by rememberSaveable { mutableStateOf(unreadIn(passage)) }
    // Normally the full recordings play, without a break between ayahs. Single ayahs stand in when they can't.
    val full by produceState<FullRecitation?>(null,qari.id) {
        value=withContext(Dispatchers.IO) { runCatching { Recordings.of(context,qari.id) }.getOrNull() }
    }
    var takes by remember { mutableStateOf<List<Take>>(emptyList()) }
    var heard by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf<List<Clip>>(emptyList()) }
    var at by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf(false) }
    var offlineAudio by remember { mutableStateOf(false) }
    var openedAt by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    fun reciting()=if(takes.isNotEmpty()) heard else queue.getOrNull(at)?.ayah
    val playing=reciting()
    val refs=remember(queue) { queue.map { it.ref } }
    val unread=unmarked
    SideEffect {
        place={
            // A reader who has turned away from the reciter's page stays where they are, as when they tap Stop.
            val shown=pager.targetPage
            reciting()?.takeIf { pageOf(it)==shown } ?: if(picked>0) picked else pages[shown].first
        }
        leftUnread=unread
    }

    fun record(ids:List<Int>) {
        ReadingStore.mark(prefs,false,ids)
        QuranStreak.record(context,ids)
    }
    fun turned(from:Int) {
        // While reciting, each finished ayah is recorded instead.
        if(reciting()==null && SystemClock.elapsedRealtime()-openedAt>=READ_MS)
            record((pages[from].first..pages[from].last).filter { it !in unmarked })
    }
    fun silence() {
        takes=emptyList()
        queue=emptyList()
        loading=false
    }
    fun stop() {
        val current=reciting()
        if(current!=null && pageOf(current)==pager.currentPage) picked=current
        silence()
    }
    fun reciteAyahs(from:Int) {
        queue=pages.flatMap { it.ayahs }.filter { it.id>=from }.flatMap {
            val own=Clip(AudioRef(it.surah,it.ayah),it.id,true)
            // Recordings leave out the Bismillah that opens a surah, so play Al-Faatiha's first ayah there.
            if(it.page.bismillah!=null) listOf(Clip(AudioRef(1,1),it.id,false),own) else listOf(own)
        }
        at=0
    }
    fun recite(from:Int) {
        val parts=full?.takes(from,passage.end)
        if(parts!=null && Recordings.playable(context,parts)) {
            heard=from
            takes=parts
        } else reciteAyahs(from)
        picked=0
        problem=false
        set("reading",from)
    }
    /** Turn the page with the reciter, unless the reader has moved to another page. */
    fun follow(from:Int, to:Int) {
        set("reading",to)
        val target=pageOf(to)
        if(target!=pager.currentPage && pageOf(from)==pager.currentPage)
            scope.launch { pager.animateScrollToPage(target) }
    }

    LaunchedEffect(pager) {
        set("readingMode",1)
        pageView=true
        var last=pager.settledPage
        snapshotFlow { pager.settledPage }.collect { now ->
            if(now==last+1) turned(last)
            last=now
            openedAt=SystemClock.elapsedRealtime()
            if(picked !in pages[now]) picked=0
            if(reciting()==null) set("reading",if(picked>0) picked else pages[now].first)
        }
    }
    DisposableEffect(playing!=null) {
        // Android stops this player when the screen turns off, and a whole Para takes about an hour.
        view.keepScreenOn=playing!=null
        onDispose { view.keepScreenOn=false }
    }
    LaunchedEffect(Unit) {
        // Playing and downloading would both write the same recording.
        AudioDownloads.progress.map { it?.active==true && it.batch.full }.distinctUntilChanged()
            .collect { if(it && takes.isNotEmpty()) stop() }
    }
    if(takes.isNotEmpty()) PlayTakes(takes,onPause={stop()},onWaiting={loading=it},onAyah={ id ->
        if(id>heard) {
            val before=heard
            record((before until id).toList())
            heard=id
            follow(before,id)
        }
    }) { ok ->
        silence()
        if(ok) record((heard..passage.end).toList()) else reciteAyahs(heard)
    }
    if(refs.isNotEmpty()) PlayRecordings(refs,qari.id,onPause={stop()},onReady={}) { ok ->
        val clip=queue.getOrNull(at) ?: return@PlayRecordings
        val next=queue.getOrNull(at+1)
        when {
            // Without the Bismillah saved for offline use, go on to the ayah itself.
            !ok && !clip.counts -> { queue=queue.drop(at+1); at=0 }
            !ok -> { problem=true; stop() }
            else -> {
                if(clip.counts) record(listOf(clip.ayah))
                if(next==null) { picked=0; queue=emptyList() }
                else {
                    at++
                    follow(clip.ayah,next.ayah)
                }
            }
        }
    }

    fun goTo(id:Int) {
        silence()
        // Restart the clock, so leaving this page doesn't count it as read.
        openedAt=SystemClock.elapsedRealtime()
        picked=id
        set("reading",id)
        scope.launch { pager.scrollToPage(pageOf(id)) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            val target=playing ?: if(picked>0) picked else pages[page].first
            AyahSelector(passage,target,title,onChoose=::goTo)
            TextButton(modifier=Modifier.weight(1f),onClick={ if(playing!=null) stop() else recite(target) },
                contentPadding=PaddingValues(horizontal=4.dp)) {
                Glyph(if(playing!=null) R.drawable.ic_stop else R.drawable.ic_play,19)
                Spacer(Modifier.width(6.dp))
                Text((if(playing!=null && loading) l("Loading","لوڈ ہو رہا ہے") else if(playing!=null) l("Stop","روکیں") else l("Recite","تلاوت")),
                    fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            val sizeLabel=if(largePages) l("Show whole pages","پورا صفحہ دکھائیں") else l("Larger text","بڑی تحریر")
            IconButton(onClick={largePages=!largePages},modifier=Modifier.semantics { contentDescription=sizeLabel }) {
                Text("Aa",fontFamily=Sans,fontSize=17.sp,fontWeight=FontWeight.SemiBold,color=if(largePages) GOLD else GREEN)
            }
            ResetRead(passage.start..passage.end,false,title,compact=true) {
                silence()
                unmarked=intArrayOf()
                picked=0
                // Restart the clock too, or the page just cleared would count as read when it turns.
                openedAt=SystemClock.elapsedRealtime()
                set("reading",passage.start)
                scope.launch { pager.scrollToPage(0) }
            }
            IconButton(onClick={offlineAudio=true}) { Glyph(R.drawable.ic_download,20,GREEN,l("Downloads","ڈاؤن لوڈ")) }
        }
        if(problem) Text(l("Couldn't play this ayah. Check internet, then tap Recite to go on.",
            "یہ آیت نہیں چل سکی۔ انٹرنیٹ چیک کر کے دوبارہ تلاوت چلائیں۔"),color=AMBER,fontSize=13.sp)
        // The first page sits on the right and the next one follows on its left.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            HorizontalPager(pager,Modifier.fillMaxWidth().weight(1f),beyondViewportPageCount=1,pageSpacing=12.dp) { index ->
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Panel(Modifier.fillMaxSize(),stroke=GOLD.copy(alpha=.55f),shape=R12) {
                        Row(Modifier.fillMaxWidth().padding(start=12.dp,end=12.dp,top=5.dp)) {
                            // The number in print helps to find the same page in a printed copy.
                            Text(title+l(" · page ${pages[index].number} in print"," · مطبوعہ صفحہ ${pages[index].number}"),fontSize=11.sp,color=MUTED)
                            Text(pages[index].ayahs.map { it.surah }.distinct().joinToString(" · ") { id ->
                                db.chapters[id-1].let { if(lang.rtl) it.ar else it.name }
                            },Modifier.weight(1f).padding(start=12.dp),fontSize=11.sp,color=MUTED,textAlign=TextAlign.End,
                                maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        ParahPage(pages[index],playing ?: picked,playing!=null) { id ->
                            if(playing!=null) silence()
                            picked=if(picked==id && playing==null) 0 else id
                            set("reading",if(picked>0) picked else pages[index].first)
                        }
                    }
                }
            }
        }
        val targets=if(picked>0) listOf(picked) else (pages[page].first..pages[page].last).toList()
        val read=targets.all { get("read.$it")==1 }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                val next=passage.nextStart
                if(page<pages.lastIndex) IconButton(onClick={scope.launch { pager.animateScrollToPage(page+1) }}) {
                    Glyph(R.drawable.ic_left,20,GREEN,l("Next page","اگلا صفحہ"))
                } else if(next!=null) TextButton(onClick={
                    turned(page)
                    set("reading",next)
                    onPara(next)
                },contentPadding=PaddingValues(horizontal=6.dp)) {
                    Glyph(R.drawable.ic_left,18)
                    Text(l("Next para","اگلا پارہ"),fontSize=13.sp)
                } else Spacer(Modifier.width(48.dp))
                Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                    var menu by remember { mutableStateOf(false) }
                    TextButton(onClick={menu=true},contentPadding=PaddingValues(horizontal=6.dp)) {
                        Text(l("Page","صفحہ")+" ${page+1} / ${pages.size}",fontSize=13.sp,maxLines=1)
                        Glyph(R.drawable.ic_down,15)
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false},containerColor=CARD,shape=R16,
                        modifier=Modifier.heightIn(max=390.dp)) {
                        pages.forEachIndexed { i,sheet ->
                            val done=(sheet.first..sheet.last).all { get("read.$it")==1 }
                            DropdownMenuItem(text={
                                Text("${i+1}  ·  ${db.ref(sheet.first)} – ${db.ref(sheet.last)}",
                                    fontSize=14.sp,fontFamily=Sans,color=if(i==page) GREEN else LocalContentColor.current)
                            },trailingIcon={ if(done) Glyph(R.drawable.ic_check,16,GREEN,l("Read","پڑھ لیا")) },
                                onClick={menu=false; scope.launch { pager.scrollToPage(i) }})
                        }
                    }
                }
                TextButton(onClick={
                    if(read) {
                        unmarked+=targets
                        ReadingStore.mark(prefs,false,targets,read=false)
                    } else record(targets)
                },contentPadding=PaddingValues(horizontal=6.dp)) {
                    val name=if(picked>0) db.ref(picked) else l("Page","صفحہ")
                    Text(if(read) l("$name read ✓","$name پڑھ لیا ✓") else l("Mark ${name.lowercase()} read","$name پڑھ لیا"),
                        fontSize=13.sp,maxLines=1)
                }
                IconButton(enabled=page>0 || passage.start>1,onClick={
                    if(page>0) scope.launch { pager.animateScrollToPage(page-1) } else onPara(passage.start-1)
                }) {
                    Glyph(R.drawable.ic_right,20,if(page>0 || passage.start>1) GREEN else FAINT2,l("Previous page","پچھلا صفحہ"))
                }
            }
        }
    }
    if(offlineAudio) OfflineAudioDialog(passage.start,passage.end,title,full=true) { offlineAudio=false }
}

private fun printed(ayahs:List<PrintedPages.Ayah>, lit:Int, number:Color, glow:Color)=buildAnnotatedString {
    ayahs.forEachIndexed { i,ayah ->
        if(i>0) append(' ')
        pushStringAnnotation("ayah",ayah.id.toString())
        if(ayah.id==lit) pushStyle(SpanStyle(background=glow))
        append(ayah.page.text)
        ayahEnd(ayah.page,number)
        if(ayah.id==lit) pop()
        pop()
    }
}

/** Android spreads the words of a justified line apart when drawing, but some versions ignore that in hit tests. */
private fun TextLayoutResult.ayahAt(tap:Offset):Int? {
    val text=layoutInput.text
    val line=getLineForVerticalPosition(tap.y)
    val end=getLineEnd(line,visibleEnd=true)
    val words=listOf(getLineStart(line))+(getLineStart(line) until end).filter { text[it]==' ' }.map { it+1 }
    fun fromRight(offset:Int)=size.width-getHorizontalPosition(offset,usePrimaryDirection=true)
    val spare=if(line==lineCount-1 || words.size<2) 0f else (size.width-fromRight(end))/(words.size-1)
    val distance=size.width-tap.x
    val word=words.withIndex().lastOrNull { (i,offset) -> fromRight(offset)+i*spare<=distance }?.value ?: words.first()
    return text.getStringAnnotations("ayah",word,word+1).firstOrNull()?.item?.toInt()
}

@Composable
private fun Shelf.ParahPage(page:Sheet, lit:Int, reciting:Boolean, onPick:(Int)->Unit) {
    if(page.rows!=null && !largePages) LinedPage(page.rows,lit,reciting,onPick)
    else RunningPage(page,lit,reciting,onPick)
}

/** One word of a line, or a whole Bismillah, with its place on the page in pixels. */
private class Placed(val word:PrintedPages.Word, val left:Float, val right:Float)
private class PlacedRow(val title:Int, val words:List<Placed>, val closes:Boolean)
private class LinedLayout(val size:Float, val pitch:Float, val width:Float, val rows:List<PlacedRow>)

/** Spreads the words of each line over the full width, so lines begin and end where they do in print. */
private fun Shelf.layOut(rows:List<PrintedPages.Row>, paint:Paint, width:Float, room:Float, smallest:Float, largest:Float):LinedLayout {
    // Measure at one size. Everything else follows from it.
    paint.textSize=100f
    val space=paint.measureText(" ")/100
    fun em(text:String)=paint.measureText(text)/100
    val lines=rows.map { row -> when(row) {
        is PrintedPages.Row.Title -> emptyList()
        is PrintedPages.Row.Bismillah -> listOf(PrintedPages.Word(0,row.text) to em(row.text))
        is PrintedPages.Row.Line -> row.words.map { it to em(it.text) }
    } }
    fun natural(line:List<Pair<PrintedPages.Word,Float>>)=line.sumOf { it.second.toDouble() }.toFloat()+space*(line.size-1)
    val fullest=lines.maxOf(::natural)
    // A screen that is too short for the whole page scrolls it instead of shrinking the text any further.
    val size=minOf(width/fullest,largest,maxOf(room/(rows.size*LINE_LEADING),smallest))
    val column=fullest*size
    val placed=rows.mapIndexed { i,row ->
        val line=lines[i]
        val own=if(line.isEmpty()) 0f else natural(line)*size
        val closes=row is PrintedPages.Row.Line && row.words.last().let { it.number && db.chapter(it.ayah).let { c -> it.ayah==c.start+c.count-1 } }
        val spread=row is PrintedPages.Row.Line && line.size>1 && (!closes || own>=column*FULL_LINE)
        val gap=space*size+if(spread) (column-own)/(line.size-1) else 0f
        var right=if(spread) column else (column+own)/2
        PlacedRow((row as? PrintedPages.Row.Title)?.surah ?: 0,line.map { (word,w) ->
            Placed(word,right-w*size,right).also { right-=w*size+gap }
        },closes)
    }
    return LinedLayout(size,(room/rows.size).coerceIn(size*LINE_LEADING,size*WIDEST_LEADING),column,placed)
}

/** A page with the lines of its print. Nothing wraps: the text takes the size at which the fullest line fits. */
@Composable
private fun Shelf.LinedPage(rows:List<PrintedPages.Row>, lit:Int, reciting:Boolean, onPick:(Int)->Unit) {
    val context=LocalContext.current
    val density=LocalDensity.current
    val paint=remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface=context.resources.getFont(R.font.kfgqpc_nastaleeq) } }
    val ink=INK
    val number=GOLD
    val glow=GREEN.copy(alpha=.28f)
    val rule=FAINT
    val end=GOLD_DIM
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=10.dp)) {
        val width=constraints.maxWidth
        val room=constraints.maxHeight
        val page=remember(rows,width,room,density) { with(density) {
            layOut(rows,paint,width.toFloat(),room-(PAGE_PAD*2).toPx(),(SMALLEST/2f).sp.toPx(),(LARGEST/2f).sp.toPx())
        } }
        val scroll=rememberScrollState()
        val pick by rememberUpdatedState(onPick)
        val reading=remember(rows) { rows.joinToString(" ") { row -> when(row) {
            is PrintedPages.Row.Title -> ""
            is PrintedPages.Row.Bismillah -> row.text
            is PrintedPages.Row.Line -> row.words.joinToString(" ") { it.text }
        } }.trim() }
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(vertical=PAGE_PAD),
            verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
            with(density) {
                Box(Modifier.width(page.width.toDp()).height((page.pitch*rows.size).toDp())) {
                    Canvas(Modifier.fillMaxSize().semantics { text=AnnotatedString(reading) }.pointerInput(page) {
                        detectTapGestures { tap ->
                            val words=page.rows.getOrNull((tap.y/page.pitch).toInt())?.words.orEmpty().filter { it.word.ayah>0 }
                            words.minByOrNull { maxOf(it.left-tap.x,tap.x-it.right) }?.let { pick(it.word.ayah) }
                        }
                    }) {
                        // All highlights come first. Drawn with its own line, one would cover the signs that hang from the line above.
                        page.rows.forEachIndexed { i,row ->
                            val own=row.words.filter { lit>0 && it.word.ayah==lit }
                            if(own.isNotEmpty()) drawRect(glow,Offset(own.last().left,i*page.pitch),Size(own.first().right-own.last().left,page.pitch))
                        }
                        for(i in 1 until page.rows.size) drawLine(if(page.rows[i-1].closes) end else rule,
                            Offset(0f,i*page.pitch),Offset(size.width,i*page.pitch),1.dp.toPx())
                        paint.textSize=page.size
                        val metrics=paint.fontMetrics
                        // The writing, with the signs above and below it, sits in the middle of its line.
                        val baseline=page.pitch/2-(metrics.ascent+metrics.descent)/2
                        drawIntoCanvas { canvas ->
                            page.rows.forEachIndexed { i,row -> row.words.forEach {
                                paint.color=(if(it.word.number) number else ink).toArgb()
                                canvas.nativeCanvas.drawText(it.word.text,it.left,i*page.pitch+baseline,paint)
                            } }
                        }
                    }
                    page.rows.forEachIndexed { i,row ->
                        if(row.title>0) Box(Modifier.offset(y=(page.pitch*i).toDp()).height(page.pitch.toDp()),contentAlignment=Alignment.Center) {
                            SurahBanner(db.chapters[row.title-1],minOf(page.pitch.toDp()-4.dp,BANNER))
                        }
                    }
                }
            }
        }
        // Follow the reciter down a page that is taller than the screen.
        LaunchedEffect(lit,reciting,page) {
            val row=page.rows.indexOfFirst { r -> r.words.any { lit>0 && it.word.ayah==lit } }
            if(row<0 || !reciting || scroll.maxValue==0) return@LaunchedEffect
            val y=row*page.pitch
            if(y<scroll.value || y>scroll.value+room*.6f) scroll.animateScrollTo(y.toInt())
        }
    }
}

/** A page whose lines break where they fit. It shows the larger text and the Madinah script. */
@Composable
private fun Shelf.RunningPage(page:Sheet, lit:Int, reciting:Boolean, onPick:(Int)->Unit) {
    val stretches=remember(page) {
        page.ayahs.groupBy { it.surah }.map { (surah,ayahs) -> Stretch(db.chapters[surah-1],ayahs) }
    }
    val ink=INK
    val number=GOLD
    val glow=GREEN.copy(alpha=.28f)
    val density=LocalDensity.current
    val measurer=rememberTextMeasurer(0)
    fun style(sp:Float,leading:Float,align:TextAlign=TextAlign.Justify)=quranStyle(sp,leading)
        .copy(color=ink,textAlign=align,lineBreak=LineBreak.Paragraph)
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=12.dp)) {
        val width=constraints.maxWidth
        val room=constraints.maxHeight
        val large=largePages
        // The largest text that still shows the whole page.
        val sp=if(large) quranSize else remember(stretches,width,room,density) {
            fun height(half:Int):Float {
                val body=style(half/2f,PAGE_LEADING)
                val line=Constraints(maxWidth=width)
                return with(density) { (PAGE_PAD*2).toPx() }+stretches.sumOf { s ->
                    var total=measurer.measure(printed(s.ayahs,0,number,glow),body,constraints=line).size.height.toDouble()
                    if(s.opens) total+=with(density) { BANNER.toPx() }
                    s.ayahs.first().page.bismillah?.let { total+=measurer.measure(AnnotatedString(it),body,constraints=line).size.height }
                    if(s.closes) total+=with(density) { SURAH_END.toPx() }
                    total
                }.toFloat()
            }
            var low=SMALLEST
            var high=LARGEST
            while(low<high) {
                val middle=(low+high+1)/2
                if(height(middle)<=room) low=middle else high=middle-1
            }
            low/2f
        }
        val leading=if(large) 2.35f else PAGE_LEADING
        val scroll=rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(vertical=PAGE_PAD)) {
            stretches.forEach { s -> key(s.surah.id) {
                if(s.opens) SurahBanner(s.surah)
                s.ayahs.first().page.bismillah?.let { BasicText(it,Modifier.fillMaxWidth(),style=style(sp,leading,TextAlign.Center)) }
                val own=lit.takeIf { id -> s.ayahs.any { it.id==id } } ?: 0
                val text=remember(s,number) { printed(s.ayahs,0,number,glow) }
                var placed by remember { mutableStateOf<TextLayoutResult?>(null) }
                var top by remember { mutableFloatStateOf(0f) }
                val pick by rememberUpdatedState(onPick)
                Box(Modifier.fillMaxWidth().onPlaced { top=it.positionInParent().y }) {
                    // The highlight sits under the writing. Behind its own letters only, it would be painted over
                    // the vowel signs that hang from the line above.
                    if(own!=0) BasicText(remember(s,own,glow) { printed(s.ayahs,own,Color.Transparent,glow) },
                        Modifier.fillMaxWidth().clearAndSetSemantics {},style=style(sp,leading).copy(color=Color.Transparent))
                    BasicText(text,Modifier.fillMaxWidth().pointerInput(Unit) {
                        detectTapGestures { tap -> placed?.ayahAt(tap)?.let { pick(it) } }
                    },style=style(sp,leading),onTextLayout={placed=it})
                }
                // Follow the reciter down a page that is taller than the screen.
                LaunchedEffect(own,reciting,sp) {
                    val layout=placed ?: return@LaunchedEffect
                    if(own==0 || !reciting || scroll.maxValue==0) return@LaunchedEffect
                    val start=layout.layoutInput.text.getStringAnnotations("ayah",0,layout.layoutInput.text.length)
                        .firstOrNull { it.item==own.toString() }?.start ?: return@LaunchedEffect
                    val y=top+layout.getLineTop(layout.getLineForOffset(start))
                    if(y<scroll.value || y>scroll.value+room*.6f) scroll.animateScrollTo(y.toInt())
                }
                if(s.closes) SurahEnd(s.surah)
            } }
        }
    }
}
