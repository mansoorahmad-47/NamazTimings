package io.frontierlabs.namaz

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.*
import kotlinx.coroutines.*
import java.time.LocalDate

internal fun Lang.l(en: String, ur: String) = if (rtl) ur else en
internal val QuranFont = FontFamily(Font(R.font.amiriquran))
/** The King Fahd Complex made this font for its IndoPak text, which stores most signs under codes of its own. */
internal val IndoPakFont = FontFamily(Font(R.font.kfgqpc_nastaleeq))
internal val Nastaliq = FontFamily(Font(R.font.nasta))

internal class Shelf(val db: Library, val prefs: SharedPreferences, val lang: Lang) {
    var version by mutableIntStateOf(0)
    fun get(k: String, fallback: Int = 0): Int {
        version
        return ReadingStore.value(prefs,k,fallback)
    }
    fun set(k: String, value: Int) = ReadingStore.put(prefs,k,value)
    fun toggle(k: String) = set(k, 1-get(k))
    val tafsir get() = get("tafsir", if(get("language", if(lang.rtl) 1 else 0)==1) 0 else 5)
    val ur get() = QuranReading.urdu(tafsir)
    val edition get() = QuranReading.edition(tafsir, get("ur",QuranReading.urduEditions.indexOf(QuranReading.JALANDHRY)), get("en"))
    fun selectTafsir(index: Int) {
        set("tafsir", index)
        set("language", if (QuranReading.urdu(index)) 1 else 0)
    }
    fun selectLanguage(urdu: Boolean) {
        if (ur != urdu) selectTafsir(if (urdu) 0 else 5)
        else set("language", if (urdu) 1 else 0)
    }
    val voiceKey get() = if(ur) "deviceUr" else "deviceEn"
    val translationVoice get() = QuranReading.translationVoice(edition,get(voiceKey)==1)
    val reciter get() = QuranReading.reciterOrDefault(get("reciter",QuranReading.ALAFASY))
    fun selectEdition(index:Int) {
        set(if(ur) "ur" else "en",index)
        set(voiceKey,0)
    }
    fun voiceName(id:Int = translationVoice) = when(id) {
        QuranReading.DISPLAYED_URDU -> l("Offline Urdu voice","آف لائن اردو آواز")
        QuranReading.SHAMSHAD -> "Shamshad Ali Khan"
        QuranReading.IBRAHIM -> "Ibrahim Walk"
        QuranReading.ROWWAD_VOICE -> "QuranEnc · Rowwad"
        else -> l("Device voice","فون کی آواز")
    }
    val size get() = get("size",2)
    // Kept on this phone only: older versions refuse a Drive backup with a record they don't know.
    private var pageViewState by mutableStateOf(prefs.getBoolean("quranPages",false))
    private var largePagesState by mutableStateOf(prefs.getBoolean("quranPagesLarge",false))
    private var indoPakState by mutableStateOf(prefs.getBoolean("quranIndoPak",true))
    /** Whether the Quran is written in the IndoPak script instead of the Madinah one. */
    var indoPak:Boolean
        get()=indoPakState
        set(value) { indoPakState=value; prefs.edit().putBoolean("quranIndoPak",value).apply() }
    /** First ayah of each Para. IndoPak prints start seven of them at another ayah than the Madinah Mushaf. */
    val paras get()=if(indoPak) db.print.paras else db.paras
    fun paraOf(ayah:Int)=QuranReading.passage(paras,ayah).number
    /** Whether Quran reading resumes in the page view. */
    var pageView:Boolean
        get()=pageViewState
        set(value) { pageViewState=value; prefs.edit().putBoolean("quranPages",value).apply() }
    var largePages:Boolean
        get()=largePagesState
        set(value) { largePagesState=value; prefs.edit().putBoolean("quranPagesLarge",value).apply() }
    /** Tells which ayah an open Para has reached, and the ones just unmarked in it. Its other view goes on from these. */
    var place:()->Int={1}
    var leftUnread=intArrayOf()
    fun unreadIn(passage:QuranReading.Passage)=leftUnread.filter { it in passage.start..passage.end }.toIntArray()
    val urFont get() = if (get("nastaliq")==1) Nastaliq else Urdu
    fun l(en: String, ur: String) = lang.l(en,ur)
}

internal fun Context.visit(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }
        .onFailure { Toast.makeText(this,url,Toast.LENGTH_LONG).show() }
}

@Composable
internal fun TodayLibrary(lang: Lang, date: LocalDate, go: (String)->Unit) {
    val day = date.toEpochDay().toInt()
    val topic = Deen.topics[day % Deen.topics.size]
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { go("search") }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Glyph(R.drawable.ic_search,21,GREEN)
            Text(lang.l("Search Quran, Hadith & Sunnah","قرآن، حدیث اور سنت تلاش کریں"),
                Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=14.sp)
            Glyph(R.drawable.ic_right,17,MUTED)
        }
        HorizontalDivider(color=FAINT)
        Row(Modifier.fillMaxWidth()) {
            listOf(lang.l("Hadith of the day","آج کی حدیث") to "had:nawawi:${day%42+1}",
                lang.l("Sunnah of the day","آج کی سنت") to "had:${topic.book}:${topic.number}").forEach { (title,route) ->
                Text(title,Modifier.weight(1f).clickable { go(route) }.padding(vertical=14.dp),
                    textAlign=TextAlign.Center,color=GREEN,fontSize=13.sp)
            }
        }
    }
}

@Composable
internal fun LibraryRow(title: String, subtitle: String? = null, icon: Int = R.drawable.ic_book,
                        onClick: ()->Unit) {
    Row(Modifier.fillMaxWidth().clip(R16).background(CARD).clickable(onClick=onClick)
        .padding(14.dp).heightIn(min=32.dp), verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(38.dp).background(ACTIVE,CircleShape),contentAlignment=Alignment.Center) {
            Glyph(icon,20,GREEN)
        }
        Column(Modifier.weight(1f)) {
            Text(title,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
            if (!subtitle.isNullOrBlank()) Text(subtitle,fontSize=12.sp,color=MUTED,maxLines=3)
        }
        Glyph(R.drawable.ic_right,16,MUTED)
    }
}

@Composable
internal fun LibraryScreen(prefs: SharedPreferences, lang: Lang, quran: Boolean, destination: String,
                           onHijri: ()->Unit, onBackup: ()->Unit) {
    val context = LocalContext.current.applicationContext
    var db by remember { mutableStateOf<Library?>(null) }
    var error by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        error=false
        try { db = withContext(Dispatchers.IO) { Library.open(context) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            android.util.Log.e("Library", "Could not open offline library", e)
            error=true
        }
    }
    val opened = db
    if (opened == null) {
        Column(Modifier.fillMaxSize().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.Center) {
            if (error) {
                Text(lang.l("Couldn't open the library. Check free space and retry.","کتب خانہ نہیں کھل سکا۔ فون میں خالی جگہ دیکھیں۔"))
                Button(onClick={attempt++}) { Text(lang.l("Retry","دوبارہ کوشش کریں")) }
            } else {
                CircularProgressIndicator(color=GREEN)
                Text(lang.l("Opening the offline library…","کتب خانہ کھل رہا ہے…"),Modifier.padding(16.dp))
            }
        }
        return
    }
    val shelf=remember(opened,lang) { Shelf(opened,prefs,lang) }
    DisposableEffect(shelf) {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,k ->
            if (k?.startsWith("library:")==true) shelf.version++
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var stack by rememberSaveable(destination) {
        mutableStateOf(arrayListOf(if(quran) "quran" else "more").apply {
            if(destination.isNotEmpty()) add(destination)
        })
    }
    val pages=rememberSaveableStateHolder()
    fun go(route: String) {
        shelf.leftUnread=intArrayOf()
        if (route in stack) {
            while (stack.last()!=route) {
                pages.removeState(stack.last())
                stack=ArrayList(stack.dropLast(1))
            }
        } else stack=ArrayList(stack+route)
    }
    fun back() {
        if(stack.size>1) {
            pages.removeState(stack.last())
            stack=ArrayList(stack.dropLast(1))
        }
    }
    /** Open [route] in place of this page, so back still leads out of the reader. */
    fun swap(route: String) {
        pages.removeState(stack.last())
        pages.removeState(route)
        stack=ArrayList(stack.dropLast(1)+route)
    }
    val route=stack.last()
    val page=route.substringBefore(':')
    val arg=route.substringAfter(':',"")
    val id=arg.toIntOrNull() ?: 1
    val s=LocalStr.current
    BackHandler(stack.size>1) { back() }
    val title=when(page) {
        "quran" -> s.tabQuran
        "more" -> s.tabMore
        "read","readpara","pages" -> lang.l("Quran reading","تلاوت قرآن")
        "study","studypara" -> lang.l("Translation & Tafseer","ترجمہ اور تفسیر")
        "preview" -> lang.l("Ayah","آیت")
        "settings" -> lang.l("Reading settings","مطالعے کی ترتیبات")
        "search" -> lang.l("Deen Search","دینی تلاش")
        "books" -> lang.l("Ahadith","احادیث")
        "book" -> books[arg].orEmpty()
        "had","report" -> lang.l("Hadith","حدیث")
        "sunnah" -> lang.l("Daily Sunnahs","روزمرہ کی سنتیں")
        "duas" -> lang.l("Duas & Azkar","دعائیں اور اذکار")
        "marks" -> lang.l("Bookmarks","بُک مارکس")
        "counter" -> lang.l("Tasbeeh","تسبیح")
        "prophet" -> lang.l("99 names of Muhammad ﷺ","اسمائے نبی ﷺ")
        "names" -> lang.l("99 names of Allah","اسمائے حسنیٰ")
        else -> lang.l("Sources","ماخذ")
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=62.dp),verticalAlignment=Alignment.CenterVertically) {
            if (stack.size>1) IconButton(onClick=::back) { Glyph(R.drawable.ic_left,20,GREEN,s.close) }
            // The same ayah can be read in its surah, in its Para, or on its printed page.
            val views=when(page) {
                "read","readpara","pages" -> listOf("read","readpara","pages")
                "study","studypara" -> listOf("study","studypara")
                else -> emptyList()
            }
            if(views.isNotEmpty()) ViewMenu(views.map { when(it) {
                "read" -> lang.l("Surah","سورت")
                "readpara" -> lang.l("Para","پارہ")
                "study" -> lang.l("Surah study","سورت کا مطالعہ")
                "studypara" -> lang.l("Para study","پارے کا مطالعہ")
                else -> lang.l("Pages","صفحات")
            } },views.indexOf(page),lang.l("Change view","انداز بدلیں"),Modifier.weight(1f)) {
                // Leaving a view stops its recitation.
                swap(views[it]+":"+shelf.place())
            } else Heading(title,Modifier.weight(1f),if (stack.size==1) 27 else 20)
            if (page!="search" && page!="settings") IconButton(onClick={go("search")}) {
                Glyph(R.drawable.ic_search,21,GREEN,lang.l("Search","تلاش"))
            }
            if (page!="settings") IconButton(onClick={go("settings")}) { Glyph(R.drawable.ic_gear,21,GREEN,s.settings) }
        }
        key(route) { pages.SaveableStateProvider(route) {
            with(shelf) {
                when(page) {
                    "quran" -> QuranHome(::go)
                    "read","study","readpara","studypara","preview" -> {
                        // Keep the reader route on the stack. Each selected passage has an
                        // entirely new composition, list state, audio and commentary state.
                        var current by rememberSaveable(route) { mutableIntStateOf(id) }
                        val script=if(page.endsWith("para")) scriptChanges(route,if(page=="studypara") "study" else "reading") { current=it } else 0
                        key(current,script) { Reader(page,current) { next -> current=next } }
                    }
                    "pages" -> {
                        var current by rememberSaveable(route) { mutableIntStateOf(id) }
                        var chosen by rememberSaveable(route) { mutableStateOf(true) }
                        val script=scriptChanges(route,"reading") { chosen=true; current=it }
                        key(current,script) { ParahReader(current,chosen) { next -> chosen=false; current=next } }
                    }
                    "settings" -> ReadingSettings(onBackup,::go)
                    "search" -> Search(::go)
                    "books" -> BookList(::go)
                    "book" -> HadithBook(arg,::go)
                    "had","report" -> HadithDetail(arg)
                    "marks" -> Bookmarks(::go)
                    "sunnah","duas" -> TopicList(page=="duas",::go)
                    "names","prophet" -> Names(page=="prophet")
                    "counter" -> Counter()
                    "sources" -> Sources()
                    else -> More(::go,onHijri,onBackup)
                }
            }
        } }
    }
}

@Composable
private fun Shelf.More(go:(String)->Unit, hijri:()->Unit, backup:()->Unit) {
    val s=LocalStr.current
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=32.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp)) {
        LibraryRow(l("Islamic calendar","اسلامی تقویم"),s.tabHijri,R.drawable.ic_isha,hijri)
        LibraryRow(l("Deen Search","دینی تلاش"),l("Quran, Ahadith and Sunnah","قرآن، حدیث اور سنت"),R.drawable.ic_search) {go("search")}
        LibraryRow(l("Ahadith","احادیث"),l("Eight collections","آٹھ مجموعے")) {go("books")}
        LibraryRow(l("Daily Sunnahs","روزمرہ کی سنتیں"),icon=R.drawable.ic_zuhr) {go("sunnah")}
        LibraryRow(l("Duas & Azkar","دعائیں اور اذکار"),icon=R.drawable.ic_star) {go("duas")}
        LibraryRow(l("Tasbeeh counter","تسبیح شمار کریں"),icon=R.drawable.ic_target) {go("counter")}
        LibraryRow(l("99 names of Allah","اسمائے حسنیٰ"),icon=R.drawable.ic_fajr) {go("names")}
        LibraryRow(l("99 names of Muhammad ﷺ","اسمائے نبی ﷺ"),icon=R.drawable.ic_book) {go("prophet")}
        LibraryRow(l("Bookmarks","بُک مارکس"),icon=R.drawable.ic_star) {go("marks")}
        LibraryRow(s.backupTitle,icon=R.drawable.ic_cloud,onClick=backup)
        LibraryRow(l("Sources & credits","ماخذ اور حوالہ جات")) {go("sources")}
    }
}

@Composable
internal fun ChoiceRow(options: List<String>, selected: Int, onSelect: (Int)->Unit) {
    Row(Modifier.fillMaxWidth().background(CARD,R16).padding(4.dp)) {
        options.forEachIndexed { i, label ->
            Box(Modifier.weight(1f).clip(R12).background(if(i==selected) ACTIVE else CARD)
                .clickable { onSelect(i) }.heightIn(min=44.dp).padding(4.dp),contentAlignment=Alignment.Center) {
                Text(label,color=if(i==selected) GREEN else MUTED,textAlign=TextAlign.Center,
                    fontSize=14.sp,fontWeight=FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Shelf.QuranHome(go: (String)->Unit) {
    var studying by rememberSaveable { mutableStateOf(false) }
    // Surahs, Paras, or Paras as the pages of a printed Quran. Pages hold only the Arabic, so there is nothing to study.
    var layout by rememberSaveable { mutableIntStateOf(0) }
    val juz=layout>0
    val paged=layout==2
    val study=studying && !paged
    var query by rememberSaveable { mutableStateOf("") }
    val entries=remember(version){ReadingStore.entries(prefs)}
    val prefix=if (study) "study" else "read"
    val counts=remember(entries,study) {
        val marks=if(study) "studied." else "read."
        IntArray(6237).apply {
            for(i in 1..6236) this[i]=this[i-1]+if(entries[marks+i]?.value==1) 1 else 0
        }
    }
    val listState=rememberLazyListState()
    LazyColumn(state=listState,contentPadding=PaddingValues(bottom=28.dp)) {
        item {
            listOf(false,true).forEach { learn ->
                val title=if(learn) l("Translation & Tafseer","ترجمہ اور تفسیر") else l("Quran reading","تلاوت قرآن")
                val cursor=get(if(learn) "study" else "reading",1)
                val done=entries.count { (key,entry)-> key.startsWith(if(learn) "studied." else "read.") && entry.value==1 }
                val mode=get(if(learn) "studyMode" else "readingMode")==1
                val asPages=!learn && mode && pageView
                val resume=if(asPages) "pages" else (if(learn) "study" else "read") + if(mode) "para" else ""
                val color=if(learn) GOLD else GREEN
                val passage=if(mode) l("Para ","پارہ ")+paraOf(cursor)
                    else if(lang.rtl) db.chapter(cursor).ar else db.chapter(cursor).name
                Panel(Modifier.fillMaxWidth().padding(bottom=9.dp)) {
                    Column(Modifier.fillMaxWidth().clickable {go("$resume:$cursor")}.padding(horizontal=15.dp,vertical=12.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Glyph(if(learn) R.drawable.ic_book else R.drawable.ic_star,18,color)
                            Spacer(Modifier.width(9.dp))
                            Text(title,Modifier.weight(1f),fontSize=17.sp,fontWeight=FontWeight.Bold)
                            Glyph(R.drawable.ic_right,18,color)
                        }
                        Row(Modifier.padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text((if(done>0 || cursor>1) l("Resume","جاری رکھیں") else l("Start","شروع کریں"))+
                                " · "+passage+"  "+db.ref(cursor)+if(asPages) l("  · Pages","  · صفحات") else "",Modifier.weight(1f),fontSize=13.sp,color=color)
                            Text("$done / 6,236",color=MUTED,fontSize=12.sp,fontFamily=Sans)
                        }
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(FAINT)) {
                            if(done>0) Spacer(Modifier.fillMaxHeight().fillMaxWidth((done/6236f).coerceAtLeast(.007f)).background(color))
                        }
                        if(learn) Text(translations[edition],Modifier.padding(top=6.dp),fontSize=12.sp,color=MUTED)
                    }
                }
            }
            GoalPanel()
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(l("Open a passage","حصہ منتخب کریں"),Modifier.weight(1f),fontWeight=FontWeight.Bold)
                TextButton(onClick={go("marks")}) { Glyph(R.drawable.ic_star,17); Text(l(" Bookmarks"," بُک مارکس")) }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    ChoiceRow(listOf(l("Surahs","سورتیں"), l("Paras","پارے"), l("Pages","صفحات")),layout) {
                        if(juz!=(it>0)) query=""
                        layout=it
                    }
                }
                // Pages keep the menu with one choice, so the tabs beside it don't move.
                Box(Modifier.widthIn(max=112.dp)) {
                    SelectionMenu(null,listOf(l("Read","تلاوت"),l("Study","مطالعہ")).take(if(paged) 1 else 2),if(study)1 else 0) {
                        if(!paged) studying=it==1
                    }
                }
            }
            if(paged) Text(if(indoPak) l("The pages of the printed 15-line IndoPak Quran, line by line. Recitation continues through the whole para.",
                "چھپے ہوئے 15 سطری قرآن کے صفحات، سطر بہ سطر۔ تلاوت پورے پارے میں جاری رہتی ہے۔")
                else l("Each page holds the same ayahs as in the printed Madinah Mushaf. Recitation continues through the whole para.",
                "ہر صفحے پر وہی آیات ہیں جو چھپے ہوئے مدنی مصحف میں ہیں۔ تلاوت پورے پارے میں جاری رہتی ہے۔"),
                Modifier.padding(top=8.dp),fontSize=12.sp,color=MUTED)
            OutlinedTextField(query,{query=it.take(72)},singleLine=true,modifier=Modifier.fillMaxWidth().padding(vertical=10.dp),
                shape=R16, leadingIcon={Glyph(R.drawable.ic_search,19,MUTED)},
                trailingIcon=if(query.isBlank()) null else { {TextButton(onClick={query=""}) {Text(l("Clear","صاف"))}} },
                placeholder={Text(if(juz) l("Find a para by number or surah","پارہ نمبر یا سورت") else l("Surah name, number or 2:255","نام، نمبر یا 2:255"))})
        }
        val exact=Deen.verseRef(query)?.let {db.findVerse(it.first,it.second)}
        val term=passageName(query)
        val starts=if(juz) paras else db.chapters.map { it.start }
        val filtered=starts.indices.filter { i ->
            val end=(starts.getOrNull(i+1) ?: 6237)-1
            when {
                query.isBlank() -> true
                exact!=null -> exact in starts[i]..end
                term.toIntOrNull()!=null -> (i+1).toString().startsWith(term)
                term.isEmpty() -> false
                else -> db.chapters.any { c -> c.start<=end && c.start+c.count>starts[i] &&
                    (passageName(c.name).contains(term) || passageName(c.ar).contains(term)) }
            }
        }
        if(filtered.isEmpty()) item { Text(l("No match. Try a different name or number.","دوسرا نام یا نمبر لکھیں۔"),color=MUTED,modifier=Modifier.padding(14.dp)) }
        items(filtered) { i ->
            val start=starts[i]
            val end=(starts.getOrNull(i+1) ?: 6237)-1
            val c=db.chapter(start)
            val last=db.chapter(end)
            val completed=counts[end]-counts[start-1]
            val count=end-start+1
            val range=if(exact!=null) db.ref(exact) else if(juz) db.ref(start)+" – "+db.ref(end)
                else {
                    val firstPara=paraOf(start)
                    val lastPara=paraOf(end)
                    if(firstPara==lastPara) l("Para ","پارہ ")+firstPara
                    else l("Paras ","پارے ")+"$firstPara–$lastPara"
                }
            val title=if(juz) l("Para ","پارہ ")+(i+1) else c.name
            val subtitle=if(juz) (if(lang.rtl) c.ar else c.name)+if(c==last) "" else " – "+if(lang.rtl) last.ar else last.name
                else "$count "+l("ayahs","آیات")
            Row(Modifier.fillMaxWidth().clip(R12).clickable {
                val route=if(paged) "pages" else prefix + if(juz) "para" else ""
                go("$route:${exact ?: start}")
            }.padding(horizontal=4.dp,vertical=13.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(40.dp).background(ACTIVE,CircleShape),contentAlignment=Alignment.Center) {
                    if(completed==count) Glyph(R.drawable.ic_check,18,GREEN)
                    else Text((i+1).toString(),fontFamily=Sans,fontSize=14.sp,fontWeight=FontWeight.Bold,color=GREEN)
                }
                Column(Modifier.weight(1f)) {
                    Text(title,fontWeight=FontWeight.SemiBold,fontSize=16.sp)
                    Text(subtitle+if(juz) "" else "  ·  "+range,fontSize=12.sp,color=MUTED)
                    if(completed>0) Text("$completed / $count "+if(study) l("studied","مطالعہ") else l("read","تلاوت"),fontSize=12.sp,color=GREEN)
                }
                if(juz) Text(range,fontFamily=Sans,fontSize=13.sp,color=GOLD,style=LocalTextStyle.current.copy(textDirection=TextDirection.Ltr))
                else Text(c.ar,fontFamily=QuranFont,fontSize=23.sp,lineHeight=42.sp,color=GOLD)
                Glyph(R.drawable.ic_right,15,MUTED)
            }
            HorizontalDivider(color=FAINT)
        }
    }
}

/**
 * Counts how often the script changed while [route] was open. The two scripts follow different prints, so an open
 * Para can begin and turn its pages at other ayahs. [open] gets the ayah last read, to open it again there.
 */
@Composable
private fun Shelf.scriptChanges(route:String, cursor:String, open:(Int)->Unit):Int {
    var shown by rememberSaveable(route) { mutableStateOf(indoPak) }
    var changes by rememberSaveable(route) { mutableIntStateOf(0) }
    if(shown!=indoPak) {
        shown=indoPak
        changes++
        open(get(cursor,1))
    }
    return changes
}

private fun passageName(s:String)=Deen.fold(s).replace(Regex("[^\\p{L}0-9]"),"")
    .replace(Regex("([aeiou])\\1"),"$1").replace("ah$".toRegex(),"a")

/** Stands in for the title of an open surah or Para, and switches between them. One line, so pages keep their height. */
@Composable
private fun ViewMenu(views:List<String>, current:Int, action:String, modifier:Modifier, select:(Int)->Unit) {
    var expanded by remember {mutableStateOf(false)}
    Box(modifier) {
        Row(Modifier.minimumInteractiveComponentSize().clip(R16).background(ACTIVE)
            .clickable(onClickLabel=action,role=Role.DropdownList) {expanded=true}.heightIn(min=40.dp).padding(start=14.dp,end=10.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(views[current],Modifier.weight(1f,fill=false),fontSize=17.sp,fontWeight=FontWeight.Bold,color=GREEN,
                maxLines=1,overflow=TextOverflow.Ellipsis)
            Glyph(R.drawable.ic_down,18,GREEN)
        }
        ChoiceMenu(expanded,views,current,{expanded=false}) { if(it!=current) select(it) }
    }
}

@Composable
internal fun SelectionMenu(label:String?, options:List<String>, current:Int, select:(Int)->Unit) {
    var expanded by remember {mutableStateOf(false)}
    Column(Modifier.fillMaxWidth()) {
        if(label!=null) Text(label,Modifier.padding(bottom=6.dp),fontWeight=FontWeight.SemiBold,fontSize=14.sp)
        Box(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clip(R16).background(CARD).border(1.dp,STROKE,R16)
                .clickable {expanded=true}.heightIn(min=52.dp).padding(horizontal=14.dp,vertical=9.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(options[current],Modifier.weight(1f),fontSize=15.sp,fontWeight=FontWeight.Medium)
                Glyph(R.drawable.ic_down,18,GREEN)
            }
            ChoiceMenu(expanded,options,current,{expanded=false},select)
        }
    }
}

@Composable
private fun ChoiceMenu(expanded:Boolean, options:List<String>, current:Int, close:()->Unit, select:(Int)->Unit) {
    DropdownMenu(expanded=expanded,onDismissRequest=close,containerColor=CARD,shape=R16,
        modifier=Modifier.widthIn(min=156.dp,max=340.dp).heightIn(max=390.dp)) {
        options.forEachIndexed { i,text ->
            // A popup lays text out left to right, which would move a number in an Urdu choice to the wrong end.
            DropdownMenuItem(text={Text(text,fontSize=14.sp,color=if(current==i) GREEN else LocalContentColor.current,
                style=LocalTextStyle.current.copy(textDirection=TextDirection.Content))},
                leadingIcon={if(current==i) Glyph(R.drawable.ic_check,18,GREEN) else Spacer(Modifier.size(18.dp))},
                onClick={close();select(i)})
        }
    }
}

@Composable
private fun Shelf.ReadingSettings(backup:()->Unit, go:(String)->Unit) {
    val labels=LocalStr.current
    var offlineAudio by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=40.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        ReciterPicker(lang,reciter) {set("reciter",it)}
        Text(l("Translation language","ترجمے کی زبان"),fontWeight=FontWeight.Bold)
        ChoiceRow(listOf("English","اردو"),if(ur) 1 else 0) { selectLanguage(it==1) }
        val editions=if(ur) QuranReading.urduEditions else QuranReading.englishEditions
        val recorded=editions.filter { QuranReading.recording(it)!=null }
        SelectionMenu(l("Translator","مترجم"),editions.map {
            translations[it]+when(QuranReading.recording(it)) {
                null -> ""
                else -> l(" · Ayah recordings"," · آیت وار ریکارڈنگ")
            }
        },editions.indexOf(edition)) { selectEdition(it) }
        val audioOptions=listOf((if(ur) voiceName(QuranReading.DISPLAYED_URDU) else voiceName(QuranReading.DISPLAYED_ENGLISH))+" · "+translations[edition])+recorded.map {
            val recording=QuranReading.recording(it)!!
            val narrator=voiceName(recording)
            val title=if(it==QuranReading.ROWWAD) narrator else narrator+" · "+translations[it]
            title+if(it==edition) "" else l(" (switch text too)"," (متن بھی تبدیل کریں)")
        }
        val selectedVoice=if(QuranReading.isRecording(translationVoice)) recorded.indexOf(edition)+1 else 0
        SelectionMenu(l("Translation audio","ترجمے کی آواز"),audioOptions,selectedVoice) {
            if(it>0) selectEdition(editions.indexOf(recorded[it-1])) else set(voiceKey,1)
        }
        Text(if(ur && translationVoice==QuranReading.DISPLAYED_URDU)
                l("An optional synthetic voice reads your chosen Urdu text offline.","اختیاری مصنوعی آواز منتخب اردو ترجمہ آف لائن پڑھتی ہے۔")
            else if(QuranReading.downloadableVoice(translationVoice))
            l("The recording follows the selected translation.","ریکارڈنگ منتخب ترجمے کے مطابق ہے۔")
            else l("Your phone reads the selected text. An offline voice for this language must be installed.",
                "فون منتخب ترجمہ پڑھتا ہے۔ اس زبان کی آف لائن آواز نصب ہونا ضروری ہے۔"),color=MUTED,fontSize=12.sp)
        if(ur && (translationVoice==QuranReading.DISPLAYED_URDU || UrduVoice.ready(LocalContext.current))) VoiceDownload(lang)
        SelectionMenu(l("Tafseer","تفسیر"),tafsirs.map { it.first },tafsir) { selectTafsir(it) }
        Text(l("Changing the Tafseer language also switches the translation language. ↗ opens the publisher’s website.",
            "تفسیر کی زبان بدلنے سے ترجمے کی زبان بھی بدلتی ہے۔ ↗ ناشر کی ویب سائٹ پر کھلتی ہے۔"),color=MUTED,fontSize=12.sp)
        LibraryRow(l("Offline downloads","آف لائن ڈاؤن لوڈ"),
            l("Translation, Tafseer and audio","ترجمہ، تفسیر اور آڈیو"),R.drawable.ic_down) {offlineAudio=true}
        if(offlineAudio) OfflineAudioDialog(1,QuranReading.LAST,l("Entire Quran","مکمل قرآن")) {offlineAudio=false}
        Text(l("Quran script","قرآن کا رسم الخط"),fontWeight=FontWeight.Bold)
        ChoiceRow(listOf(l("Madinah","مدنی"),l("IndoPak","انڈو پاک")),if(indoPak) 1 else 0) { indoPak=it==1 }
        Text(l("Text size","تحریر کا سائز"),fontWeight=FontWeight.Bold)
        Slider(size.toFloat(),{set("size",it.toInt())},valueRange=0f..4f,steps=3)
        val sample by produceState("",indoPak) {
            value=withContext(Dispatchers.IO) { db.verses(1,1,0,indoPak).single().page.text }
        }
        Text(sample,Modifier.fillMaxWidth(),textAlign=TextAlign.Center,style=LocalTextStyle.current.merge(quranStyle(quranSize,2.35f)))
        ChoiceRow(listOf("نسخ","نستعلیق"),get("nastaliq")){set("nastaliq",it)}
        Text("اردو ترجمہ اور تفسیر",Modifier.fillMaxWidth(),fontFamily=urFont,fontSize=(15+size*2).sp,
            lineHeight=44.sp,textAlign=TextAlign.Center)
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(l("Include related results in Deen Search","تلاش میں ملتے جلتے نتائج دکھائیں"),Modifier.weight(1f))
            Switch(checked=get("smart",1)==1,onCheckedChange={set("smart",if(it) 1 else 0)})
        }
        LibraryRow(labels.backupTitle,icon=R.drawable.ic_cloud,onClick=backup)
        LibraryRow(l("Sources & credits","ماخذ اور حوالہ جات")) { go("sources") }
    }
}

@Composable
private fun Shelf.Sources() {
    val context=LocalContext.current
    val credits=remember { listOf("tanzil","kfgqpc_nastaleeq").joinToString("\n\n") { name ->
        context.assets.open("licenses/$name.txt").bufferedReader().use { it.readText() }
    } }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=36.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(l("Translations and commentaries are the authors’ interpretations. Hadith numbers follow the listed editions. For a ruling, consult a qualified scholar.",
            "ترجمہ اور تفسیر مصنفین کی تشریح ہے۔ احادیث کے نمبر درج شدہ نسخوں کے مطابق ہیں۔ شرعی مسئلے میں مستند عالم سے رجوع کریں۔"))
        listOf(
            "Tanzil Project · Uthmani 1.1" to "https://tanzil.net/",
            "King Fahd Quran Complex · IndoPak text and font" to "https://qurancomplex.gov.sa/",
            "QUL · Page layout of the 15-line IndoPak Quran (CC BY 4.0)" to "https://qul.tarteel.ai/",
            "IndoPak word spacing · Quran.com" to "https://quran.com/",
            "Tanzil · Jalandhry & Saheeh International (non-commercial)" to "https://tanzil.net/trans/",
            "Quran JSON · CC BY-SA 4.0 · Kanzul Iman, Mahmud ul Hasan, Pickthall, Yusuf Ali" to "https://quran-json.risanb.com/",
            "QuranEnc · Rowwad Translation Center 1.0.22 (text & audio)" to "https://quranenc.com/en/browse/english_rwwad/",
            "QuranEnc · Noor International 1.1.2" to "https://quranenc.com/en/browse/english_saheeh/",
            "QuranEnc · Muhammad Junagarhi 1.1.3" to "https://quranenc.com/en/browse/urdu_junagarhi/",
            "Quran API · Taqi Usmani, Maududi, Karam Shah" to "https://github.com/fawazahmed0/quran-api",
            "Tafsir API · Spark" to "https://github.com/spa5k/tafsir_api",
            "Sirat ul Jinan · Dawat-e-Islami" to "https://www.dawateislami.net/quran/",
            "Hadith API · Fawaz Ahmed" to "https://github.com/fawazahmed0/hadith-api",
            "Riyad as-Salihin · Ahmed Baset" to "https://github.com/AhmedBaset/hadith-json",
            "GeoNames · Places and time zones · CC BY 4.0" to "https://www.geonames.org/export/",
            "Optional Urdu speech · Meta MMS · CC BY-NC 4.0" to "https://huggingface.co/codebucketsolutions/bolo-mms-tts-urdu",
            "Recitations · Tanzil" to "https://tanzil.net/",
            "Recitations · EveryAyah" to "https://everyayah.com/",
            "Recitations and ayah timings · MP3Quran" to "https://www.mp3quran.net/",
            "Abdul Basit, unbroken recitation · Quran.com" to "https://quran.com/",
            "Names of Muhammad ﷺ · Sahih al-Bukhari 3532" to "https://sunnah.com/bukhari:3532",
            "Traditional titles of Muhammad ﷺ" to "https://rahehaq.net/asma-un-nabi-99-names-of-prophet-muhammad/",
            "Asma ul Husna · AlAdhan" to "https://aladhan.com/asma-al-husna",
        ).forEach { (label,url) -> LibraryRow(label,icon=R.drawable.ic_external) {context.visit(url)} }
        Text(credits,fontFamily=Sans,fontSize=12.sp,color=MUTED)
    }
}
