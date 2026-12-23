package io.frontierlabs.namaz

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.*
import kotlinx.coroutines.*

@Composable
internal fun CountryPicker(lang:Lang,select:(String)->Unit,close:()->Unit) {
    val c=LocalContext.current
    val countries=remember(lang){Places.countries(c,lang)}
    var query by rememberSaveable { mutableStateOf("") }
    FullPage(lang.l("Choose country","ملک منتخب کریں"),close) {
        OutlinedTextField(query,{query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,shape=R16,
            placeholder={Text(lang.l("Search country","ملک تلاش کریں"))},leadingIcon={Glyph(R.drawable.ic_search,20)})
        val q=query.trim()
        key(q) {
            LazyColumn(Modifier.weight(1f)) {
                items(countries.filter { it.label.contains(q,true) || it.english.contains(q,true) || it.code.equals(q,true) }) {
                    Row(Modifier.fillMaxWidth().clickable{select(it.code)}.padding(16.dp)) {
                        Text(it.label,Modifier.weight(1f))
                        Text(it.code,color=MUTED)
                    }
                    HorizontalDivider(color=FAINT)
                }
            }
        }
    }
}

@Composable
internal fun SetupSteps(lang:Lang,prefs:SharedPreferences,language:(Lang)->Unit,finish:(City)->Unit) {
    val c=LocalContext.current
    var step by rememberSaveable {mutableIntStateOf(0)}
    var picker by rememberSaveable {mutableIntStateOf(0)}
    var cc by rememberSaveable {mutableStateOf("PK")}
    var place by rememberSaveable {mutableStateOf("")}
    var urdu by rememberSaveable {mutableStateOf(true)}
    var reciterId by rememberSaveable {mutableIntStateOf(QuranReading.ALAFASY)}
    var ur by rememberSaveable {mutableIntStateOf(QuranReading.urduEditions.indexOf(QuranReading.JALANDHRY))}
    var en by rememberSaveable {mutableIntStateOf(0)}
    var tafsir by rememberSaveable {mutableIntStateOf(0)}
    val country=remember(cc,lang){Places.countries(c,lang).first{it.code==cc}}
    fun encode(city:City)=listOf(city.name,city.province,city.lat,city.lon,city.zoneName).joinToString("\t")
    val city=remember(place,cc) {
        if(place.isBlank()) null else place.split('\t').let { City(it[0],it[1],it[2].toDouble(),it[3].toDouble(),country=cc,zoneName=it[4]) }
    }
    LaunchedEffect(cc,place) {
        if(place.isEmpty()) {
            val default=if(cc=="PK") Cities.default else withContext(Dispatchers.IO) {
                runCatching { Places.search(c,cc,"",lang).firstOrNull() }.getOrNull()
            }
            if(default!=null && place.isEmpty()) place=encode(default)
        }
    }
    fun done() {
        if(reciterId!=QuranReading.ALAFASY) ReadingStore.put(prefs,"reciter",reciterId)
        ReadingStore.put(prefs,"language",if(urdu) 1 else 0)
        ReadingStore.put(prefs,"ur",ur)
        ReadingStore.put(prefs,"en",en)
        ReadingStore.put(prefs,"deviceUr",0)
        ReadingStore.put(prefs,"tafsir",tafsir)
        finish(city ?: Cities.default)
    }
    BackHandler(step>0){step--}
    val titles=listOf(lang.l("Welcome","خوش آمدید"),lang.l("Prayer location","نماز کا مقام"),
        lang.l("Quran recitation","قرآن کی تلاوت"),lang.l("Quran translation","قرآن کا ترجمہ"),
        lang.l("Choose Tafseer","تفسیر منتخب کریں"))
    Column(Modifier.fillMaxSize().background(PAPER).safeDrawingPadding().padding(22.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("${step+1} / ${titles.size}",Modifier.weight(1f),color=GREEN)
            TextButton(onClick=::done,enabled=city!=null || cc=="PK") {Text(lang.l("Skip setup","ابھی چھوڑیں"))}
        }
        LinearProgressIndicator(progress={(step+1).toFloat()/titles.size},modifier=Modifier.fillMaxWidth())
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=24.dp),
            verticalArrangement=Arrangement.spacedBy(18.dp)) {
            BrandIcon(64.dp)
            Heading(titles[step],Modifier.fillMaxWidth(),26)
            when(step) {
                0 -> {
                    Text("Language  ·  زبان",color=MUTED)
                    ChoiceRow(listOf("English","اردو"),if(lang.rtl) 1 else 0){language(Lang.entries[it])}
                    Text(lang.l("You can change these choices later in the app.","آپ یہ ترتیبات بعد میں بھی بدل سکتے ہیں۔"),color=MUTED)
                }
                1 -> {
                    LibraryRow(lang.l("Country","ملک"),country.label,R.drawable.ic_target){picker=1}
                    LibraryRow(lang.l("City","شہر"),city?.let { Strings.cityName(lang,it.name)+" · "+it.province } ?: "…",R.drawable.ic_target){picker=2}
                    Text(lang.l("Prayer times and reminders follow this city’s local time.","نماز کے اوقات اور یاد دہانیاں اسی شہر کے مقامی وقت کے مطابق ہوں گی۔"),color=MUTED)
                }
                2 -> {
                    ReciterPicker(lang,QuranReading.reciterOrDefault(reciterId)) {reciterId=it}
                    Text(lang.l("You can change the reciter later in Reading settings.",
                        "آپ بعد میں مطالعے کی ترتیبات میں قاری بدل سکتے ہیں۔"),color=MUTED)
                }
                3 -> {
                    ChoiceRow(listOf("English","اردو"),if(urdu) 1 else 0) {
                        urdu=it==1
                        tafsir=if(urdu) 0 else 5
                    }
                    val editions=if(urdu) QuranReading.urduEditions else QuranReading.englishEditions
                    SelectionMenu(lang.l("Translator","مترجم"),editions.map{translations[it]},if(urdu) ur else en) {
                        if(urdu) ur=it else en=it
                    }
                    val voice=when(QuranReading.translationVoice(editions[if(urdu) ur else en])) {
                        QuranReading.SHAMSHAD -> "Shamshad Ali Khan"
                        QuranReading.IBRAHIM -> "Ibrahim Walk"
                        QuranReading.ROWWAD_VOICE -> "QuranEnc"
                        QuranReading.DISPLAYED_URDU -> lang.l("Optional Urdu voice download","اختیاری اردو آواز ڈاؤن لوڈ")
                        else -> lang.l("Device voice","فون کی آواز")
                    }
                    Text(lang.l("Translation audio","ترجمے کی آواز")+" · "+voice,color=MUTED)
                }
                else -> {
                    val options=tafsirs.indices.filter{QuranReading.urdu(it)==urdu}
                    SelectionMenu(lang.l("Tafseer","تفسیر"),options.map{tafsirs[it].first},options.indexOf(tafsir)){tafsir=options[it]}
                    Text(lang.l("Open Translation & Tafseer to read at your own pace.","اپنی رفتار سے پڑھنے کے لیے ترجمہ اور تفسیر کھولیں۔"),color=MUTED)
                }
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            if(step>0) OutlinedButton(onClick={step--}) {Text(lang.l("Back","واپس"))}
            Button(modifier=Modifier.weight(1f),enabled=step!=1 || city!=null,onClick={if(step<titles.lastIndex) step++ else done()}) {
                Text(if(step==titles.lastIndex) lang.l("Finish","مکمل کریں") else lang.l("Next","آگے"),fontWeight=FontWeight.Bold)
            }
        }
    }
    if(picker==1) CountryPicker(lang,{ if(it!=cc) {cc=it;place=""};picker=2 },{picker=0})
    if(picker==2) CityPicker(lang,{ cc=it.country;place=encode(it);picker=0 },{picker=0},cc)
}
