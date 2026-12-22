package io.frontierlabs.namaz

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.*
import kotlinx.coroutines.*

private fun Shelf.bookTitle(id: String) = if(!lang.rtl) books.getValue(id) else when(id) {
    "bukhari" -> "صحیح بخاری"
    "muslim" -> "صحیح مسلم"
    "abudawud" -> "سنن ابو داؤد"
    "tirmidhi" -> "جامع ترمذی"
    "nasai" -> "سنن نسائی"
    "ibnmajah" -> "سنن ابن ماجہ"
    "nawawi" -> "اربعین نووی"
    else -> "ریاض الصالحین"
}
private fun Report.body(urdu:Boolean) = (if(urdu) ur else en).ifBlank { en.ifBlank { ar.ifBlank { ur } } }
private fun Report.hit(urdu:Boolean) = Hit(id,"${books[book]} · $num",body(urdu))
private fun Hit.route()=if(id<=6236) "preview:$id" else "report:$id"
private fun Topic.route()="had:$book:$number"

@Composable
internal fun Shelf.TopicList(dua:Boolean, go:(String)->Unit) {
    LazyColumn(verticalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(bottom=28.dp)) {
        if(dua) {
            items(listOf(2 to 201, 2 to 286, 3 to 8, 7 to 23, 14 to 41, 20 to 25, 21 to 87, 25 to 74)) { (s,a) ->
                LibraryRow(db.chapters[s-1].title(lang)+" · $s:$a") { go("preview:${db.findVerse(s,a)}") }
            }
        }
        items(Deen.topics.filter { !dua || it.dua }) { topic ->
            LibraryRow(l(topic.title,topic.urdu),bookTitle(topic.book)+" · "+topic.number,R.drawable.ic_star) {
                go(topic.route())
            }
        }
    }
}

@Composable
internal fun Shelf.BookList(go:(String)->Unit) {
    val ctx=LocalContext.current
    LazyColumn(verticalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(bottom=30.dp)) {
        item { Text(l("References use each collection’s own numbering. Grades appear where provided by the edition.",
            "حوالے متعلقہ نسخے کی نمبرنگ کے مطابق ہیں۔ دستیاب ہونے پر درجہ بھی دکھایا جاتا ہے۔"),fontSize=13.sp,color=MUTED) }
        items(books.keys.toList()) { key ->
            val notice=when {
                key=="riyad" && !LibraryMedia.hasRiyad(ctx) -> l("Download · Arabic & English","ڈاؤن لوڈ · عربی اور انگریزی")
                key=="nawawi" || key=="riyad" -> l("Arabic & English","عربی اور انگریزی")
                else -> l("Arabic · English · Urdu where available","عربی، انگریزی، جہاں دستیاب ہو اردو")
            }
            LibraryRow(bookTitle(key),"${db.counts[key] ?: 1896} · $notice") { go("book:$key") }
        }
    }
}

@Composable
internal fun Shelf.HadithBook(book:String, go:(String)->Unit) {
    val context=LocalContext.current.applicationContext
    var number by rememberSaveable {mutableStateOf("")}
    var page by rememberSaveable {mutableIntStateOf(0)}
    var reports by remember {mutableStateOf<List<Report>?>(null)}
    var retry by remember {mutableIntStateOf(0)}
    var failed by remember {mutableStateOf(false)}
    val size=db.counts[book] ?: 1896
    val state=rememberLazyListState()
    val scope=rememberCoroutineScope()
    LaunchedEffect(page,retry) {
        failed=false
        reports=null
        try {
            reports=withContext(Dispatchers.IO) {
                if(book=="riyad") LibraryMedia.riyad(context).drop(page*30).take(30) else db.page(book,page)
            }
        } catch(e:CancellationException){throw e} catch(_:Exception){failed=true}
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        OutlinedTextField(number,{number=Deen.digits(it).filter { c -> c.isDigit() || c=='.' }.take(8)},singleLine=true,
            placeholder={Text(l("Hadith number","حدیث نمبر"))},modifier=Modifier.weight(1f),shape=R16)
        TextButton(onClick={go("had:$book:$number")},enabled=number.isNotBlank()){Text(l("Open","کھولیں"))}
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
        TextButton(onClick={page--;scope.launch {state.scrollToItem(0)}},enabled=page>0){Text(l("Previous","پچھلا"))}
        Text("${page+1} / ${(size+29)/30}",fontFamily=Sans)
        TextButton(onClick={page++;scope.launch {state.scrollToItem(0)}},enabled=page*30+30<size){Text(l("Next","اگلا"))}
    }
    if(failed) Button(onClick={retry++}){Text(l("Download failed · Retry","ڈاؤن لوڈ نہیں ہوا · دوبارہ کوشش کریں"))}
    else if(reports==null) LinearProgressIndicator(Modifier.fillMaxWidth())
    LazyColumn(state=state,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        items(reports.orEmpty()) { h ->
            LibraryRow("#${h.num}  ${h.section}",h.body(ur).take(230)){go("report:${h.id}")}
        }
    }
}

@Composable
internal fun Shelf.HadithDetail(arg:String) {
    val context=LocalContext.current.applicationContext
    val s=LocalStr.current
    var report by remember {mutableStateOf<Report?>(null)}
    var loading by remember {mutableStateOf(true)}
    var retry by remember {mutableIntStateOf(0)}
    var useUr by rememberSaveable {mutableStateOf(ur)}
    LaunchedEffect(arg,retry) {
        loading=true
        val id=arg.toIntOrNull()
        report=withContext(Dispatchers.IO) {
            runCatching {
                when {
                    arg.startsWith("riyad:") || (id!=null && id>50000) -> LibraryMedia.riyad(context)
                        .getOrNull((if(id!=null) id-50000 else arg.substringAfter(':').toInt())-1)
                    id!=null -> db.hadith(id)
                    else -> db.hadith(arg.substringBefore(':'),arg.substringAfter(':'))
                }
            }.getOrNull()
        }
        loading=false
    }
    val h=report
    if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    else if(h==null) TextButton(onClick={retry++}){Text(l("Not available. Check the number or retry.","دستیاب نہیں۔ نمبر چیک کریں یا دوبارہ کوشش کریں۔"))}
    else Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=34.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(bookTitle(h.book)+" · "+h.num,Modifier.weight(1f),fontSize=19.sp,fontWeight=FontWeight.Bold,color=GREEN)
            Star(h.id)
        }
        if(h.section.isNotBlank()) Text(h.section,color=MUTED,fontSize=13.sp)
        ChoiceRow(listOf("English","اردو"),if(useUr)1 else 0) {useUr=it==1}
        val showUr = if(useUr) h.ur.isNotBlank() else h.en.isBlank() && h.ur.isNotBlank()
        val translation=if(showUr) h.ur else h.en
        if(showUr!=useUr || translation.isBlank()) Text(l("Selected translation unavailable. Showing the available text.","منتخب ترجمہ دستیاب نہیں، دستیاب متن دکھایا جا رہا ہے۔"),color=AMBER)
        if(translation.isNotBlank()) {
            GuideVoice(if(showUr) Lang.UR else Lang.EN,h.num,translation)
            Script(translation,urdu=showUr)
        }
        if(h.grades.isNotBlank()) {
            Panel(Modifier.fillMaxWidth()) {
                Text(l("Grades in this edition","اس نسخے میں درج درجات")+"\n"+h.grades,Modifier.padding(14.dp),
                    fontSize=14.sp,color=GREEN)
            }
        }
        if(h.ar.isNotBlank()) {
            HorizontalDivider(color=FAINT)
            Script(h.ar,arabic=true)
        }
        Text((if(h.book=="riyad") "Ahmed Baset · Hadith JSON" else "Fawaz Ahmed · Hadith API")+
            "  /  ${h.book} · ${h.num}",fontSize=12.sp,color=MUTED)
    }
}

@Composable
internal fun Shelf.Bookmarks(go:(String)->Unit) {
    val selectedEdition=edition
    var results by remember {mutableStateOf<List<Hit>?>(null)}
    LaunchedEffect(version) {
        results=withContext(Dispatchers.IO) {
            ReadingStore.entries(prefs).filter { (key,v) -> key.startsWith("star.") && v.value==1 }
                .entries.sortedByDescending {it.value.time}.mapNotNull { (key,_)->
                    val id=key.substringAfter('.').toInt()
                    if(id>50000) Hit(id,"Riyad as-Salihin · ${id-50000}","")
                    else db.hit(id,selectedEdition)
                }
        }
    }
    if(results?.isEmpty()==true) Text(l("Tap the star on an ayah or hadith to save it here.","آیت یا حدیث محفوظ کرنے کے لیے ستارے پر دبائیں۔"),color=MUTED)
    LazyColumn(verticalArrangement=Arrangement.spacedBy(9.dp)) {
        items(results.orEmpty()) { h -> LibraryRow(h.ref,h.text.take(175),R.drawable.ic_star){go(h.route())} }
    }
}

@Composable
internal fun Shelf.Search(go:(String)->Unit) {
    val context=LocalContext.current.applicationContext
    var input by rememberSaveable {mutableStateOf("")}
    var failedVoice by remember {mutableStateOf(false)}
    val speech=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { input=it }
    }
    val smart=get("smart",1)==1
    val selectedEdition=edition
    val useUr=QuranReading.isUrduEdition(selectedEdition)
    var results by remember {mutableStateOf<List<Hit>?>(null)}
    val topics=remember(input) {Deen.matchingTopics(Deen.query(input))}
    LaunchedEffect(input,smart,selectedEdition) {
        results=null
        if(input.trim().length<2) return@LaunchedEffect
        delay(280)
        results=withContext(Dispatchers.IO) {
            val hits=db.search(Deen.digits(input.trim()),smart,selectedEdition)
            val extra=if(LibraryMedia.hasRiyad(context)) {
                val terms=Deen.query(input).keys
                runCatching { LibraryMedia.riyad(context).asSequence().filter { r ->
                    val body=Deen.fold(r.ar+" "+r.en)
                    terms.isNotEmpty() && terms.any { body.contains(it) }
                }.take(4).map { it.hit(useUr) }.toList() }.getOrDefault(emptyList())
            } else emptyList()
            hits+extra
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        OutlinedTextField(input,{input=it.take(300)},singleLine=true,modifier=Modifier.weight(1f),
            shape=R16,placeholder={Text(l("Words, question or 2:255","الفاظ، سوال یا 2:255"))})
        IconButton(onClick={
            failedVoice=runCatching {
                speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE,if(useUr) "ur-PK" else "en-US")
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                })
            }.isFailure
        }) {Glyph(R.drawable.ic_mic,23,GREEN,l("Speak","بولیں"))}
    }
    if(failedVoice) Text(l("Voice input is unavailable on this device.","اس فون پر آواز سے تلاش دستیاب نہیں۔"),fontSize=13.sp,color=AMBER)
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(l("Related results · offline","ملتے جلتے نتائج · آف لائن"),Modifier.weight(1f),fontSize=13.sp,color=MUTED)
        Switch(smart,{set("smart",if(it)1 else 0)})
    }
    val found=results.orEmpty()
    if(results==null && input.trim().length>=2) LinearProgressIndicator(Modifier.fillMaxWidth())
    var filter by rememberSaveable(input) {mutableIntStateOf(0)}
    if(input.isNotBlank()) ChoiceRow(listOf(l("All","تمام"),l("Quran","قرآن"),l("Hadith","حدیث"),l("Sunnah","سنت")),filter) { filter=it }
    val state=key(input,filter){rememberLazyListState()}
    if(results==null && input.trim().length>=2) return
    LazyColumn(state=state,verticalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item {Text(l("Matches are references, not rulings. Check the full passage, its context and any grades.",
            "نتائج حوالے ہیں۔ مکمل عبارت، سیاق و سباق اور درجہ دیکھیں۔ فتویٰ کے لیے مستند عالم سے رجوع کریں۔"),
            color=MUTED,fontSize=13.sp)}
        if(input.isBlank()) {
            items(listOf("Muskurana sadqa hai","Kharay ho kar pani peena","Sone se pehle ki dua","قرض","2:255")) {
                LibraryRow(it,icon=R.drawable.ic_search){input=it}
            }
        } else if((filter !in listOf(0,3) || topics.isEmpty()) && found.none {
            filter==0 || (filter==1 && it.id<=6236) || (filter==2 && it.id>6236)
        }) {
            item {Text(l("No matching reference found in this library. Try fewer words.","اس کتب خانے میں حوالہ نہیں ملا۔ کم الفاظ سے تلاش کریں۔"))}
        }
        if(filter in listOf(0,3) && topics.isNotEmpty()) {
            item {Text(l("Sunnah & duas","سنت اور دعائیں"),color=GREEN,fontWeight=FontWeight.Bold)}
            items(topics.take(5)) { t-> LibraryRow(l(t.title,t.urdu),bookTitle(t.book)+" · "+t.number){go(t.route())} }
        }
        for ((title,group) in listOf(LocalStrTitle(lang,true) to found.filter {it.id<=6236},
            LocalStrTitle(lang,false) to found.filter {it.id>6236})) {
            if(group.isNotEmpty() && (filter==0 || filter==if(group.first().id<=6236) 1 else 2)) {
                item { Text(title,color=GREEN,fontWeight=FontWeight.Bold) }
                items(group) { h ->
                    LibraryRow(h.ref+if(h.related) l(" · Related"," · متعلقہ") else "",h.text.take(220)){go(h.route())}
                }
            }
        }
    }
}
private fun LocalStrTitle(lang:Lang, quran:Boolean) = if(quran) lang.l("Quran","قرآن") else lang.l("Ahadith","احادیث")

@Composable
internal fun Shelf.Counter() {
    var total by remember {mutableIntStateOf(prefs.getInt("tasbeeh",0))}
    var reset by remember {mutableStateOf(false)}
    fun save(n:Int) {total=n;prefs.edit().putInt("tasbeeh",n).apply()}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical=24.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(20.dp)) {
        Text("سبحان الله   ·   الحمد لله   ·   الله أكبر",fontFamily=QuranFont,fontSize=25.sp,lineHeight=50.sp)
        Box(Modifier.widthIn(max=260.dp).fillMaxWidth().aspectRatio(1f).clip(CircleShape)
            .background(ACTIVE).clickable {save(total+1)},contentAlignment=Alignment.Center) {
            Text(total.toString(),color=GREEN,fontSize=55.sp,fontFamily=Sans)
        }
        Text(l("Tap to count","گننے کے لیے دبائیں"),color=MUTED)
        Row {
            TextButton(onClick={save(total-1)},enabled=total>0) {Text(l("Undo","واپس لیں"))}
            TextButton(onClick={reset=true},enabled=total>0) {Text(l("Reset","صفر کریں"))}
        }
        if(reset) AlertDialog(onDismissRequest={reset=false},title={Text(l("Reset counter?","گنتی صفر کریں؟"))},
            confirmButton={Button(onClick={save(0);reset=false}){Text(l("Reset","صفر کریں"))}},
            dismissButton={TextButton(onClick={reset=false}){Text(LocalStr.current.cancel)}})
    }
}

@Composable
internal fun Shelf.Names() {
    LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        itemsIndexed(db.names) {i,(ar,latin,meaning)->
            Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${i+1}. $latin",fontWeight=FontWeight.Bold,fontFamily=Sans)
                        Text(meaning,fontSize=13.sp,color=MUTED,fontFamily=Sans)
                    }
                    Text(ar,fontFamily=QuranFont,fontSize=25.sp,lineHeight=48.sp,color=GREEN)
                }
            }
        }
    }
}
