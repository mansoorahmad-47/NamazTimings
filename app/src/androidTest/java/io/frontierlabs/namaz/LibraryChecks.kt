package io.frontierlabs.namaz

import android.app.Activity
import android.app.Instrumentation
import androidx.activity.compose.setContent
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.frontierlabs.namaz.core.Lang
import io.frontierlabs.namaz.core.ThemeMode
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.view.accessibility.AccessibilityNodeInfo
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import android.os.Bundle
import io.frontierlabs.namaz.core.Backup
import io.frontierlabs.namaz.core.Deen
import io.frontierlabs.namaz.core.PrintedPages
import io.frontierlabs.namaz.core.QuranReading
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Offline smoke checks against the installed APK. No account, permissions or live backup. */
class LibraryChecks : Instrumentation() {
    private var readerMode = "surah"
    private var recitationReport = ""
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        readerMode = arguments?.getString("readerMode") ?: "surah"
        start()
    }

    /** No hadith may show a lost letter or leftover markup, and every correction must be in effect. */
    private fun checkHadithText(db: Library) {
        val damage=Regex("[\uFFFC\uFFFD\uE000-\uF8FF]|</?\\p{L}|br>|tanzil\\.net")
        val notArabic=Regex("[A-Za-z$\\\\]")
        for (id in QuranReading.LAST+1..QuranReading.LAST+db.counts.values.sum()) {
            val h=db.hadith(id)!!
            check(listOf(h.section,h.ar,h.en,h.ur,h.grades).none { damage.containsMatchIn(it) }) { "Damaged text in ${h.book} ${h.num}" }
            check(!notArabic.containsMatchIn(h.ar)) { "Stray characters in ${h.book} ${h.num}" }
        }
        val corrections=JSONObject(targetContext.assets.open("hadith-corrections.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
            .getJSONArray("corrections")
        check(corrections.length()==111)
        for (i in 0 until corrections.length()) {
            val fix=corrections.getJSONObject(i)
            val find=fix.getString("find"); val replace=fix.getString("replace")
            val h=db.hadith(fix.getString("book"),fix.getString("num"))!!
            val text=when(fix.getString("field")) { "ar" -> h.ar; "en" -> h.en; else -> h.ur }
            check(replace in text && find !in text) { "Correction missing in ${h.book} ${h.num}" }
            check(fix.getJSONArray("source").length()>0)
        }
        check(db.page("nawawi",0).single { it.num=="6" }==db.hadith("nawawi","6"))
        if(LibraryMedia.hasRiyad(targetContext)) check(LibraryMedia.riyad(targetContext).none { damage.containsMatchIn(it.ar+it.en) })
    }

    override fun onStart() {
        val result = runCatching {
            if (readerMode=="backup") {
                checkBackupScheduling()
                return@runCatching
            }
            if (readerMode=="finder") {
                checkFinderPreview()
                return@runCatching
            }
            if(readerMode=="queue") {
                check(targetContext.packageName.endsWith(".readerqa") || targetContext.packageName.endsWith(".setupqa"))
                checkAyahPlayer(targetContext)
                return@runCatching
            }
            if(readerMode.startsWith("recitation")) {
                checkRecitation(offline=readerMode=="recitationOffline")
                return@runCatching
            }
            val db = Library.open(targetContext)
            check(db.chapters.size == 114 && db.paras.size == 30)
            check(Places.countries(targetContext,Lang.EN).size>200)
            check(Places.search(targetContext,"GB","London",Lang.EN).first().zoneName=="Europe/London")
            check(Places.search(targetContext,"PK","اسلام آباد",Lang.UR).any{it.name=="Islamabad"})
            check(Places.nearest(targetContext,25.20,55.27).first.country=="AE")
            val allahNames = targetContext.assets.open("asma.tsv").bufferedReader(Charsets.UTF_8).use {
                io.frontierlabs.namaz.core.NameCatalog.parse(it.readLines())
            }
            val prophetNames = targetContext.assets.open("prophet.tsv").bufferedReader(Charsets.UTF_8).use {
                io.frontierlabs.namaz.core.NameCatalog.parse(it.readLines())
            }
            check(allahNames.first().arabic == "الرَّحْمَٰنُ")
            check(allahNames[38].arabic == "الْمُقِيتُ" && allahNames[66].arabic == "الْأَحَدُ")
            check(allahNames[79].arabic == "التَّوَّابُ" && allahNames[90].arabic == "الضَّارُّ")
            check(prophetNames.first().arabic == "مُحَمَّدٌ" && prophetNames[15].arabic == "خَاتَمُ النَّبِيِّينَ")
            check(targetContext.assets.list("names").isNullOrEmpty())
            check(!targetContext.assets.list("")!!.contains("urdu-voice.onnx"))
            check(db.counts.size == 7 && db.counts.values.sum() == 34394)
            for (i in db.paras.indices) {
                val range=QuranReading.passage(db.paras,db.paras[i])
                val verses=db.verses(range.start,range.end,0)
                check(verses.map { it.id } == (range.start..range.end).toList())
                check(verses.all { it.juz==i+1 && it.translation.isNotBlank() })
                check(range.nextStart==db.paras.getOrNull(i+1))
            }
            for (script in listOf(true,false)) {
                val paras=if(script) db.print.paras else db.paras
                for (start in paras) {
                    val range=QuranReading.passage(paras,start)
                    val ayahs=db.verses(range.start,range.end,0,script).map { PrintedPages.Ayah(it.id,it.surah,it.ayah,it.page) }
                    val pages=db.print.pages(range.start,range.end,script)
                    check(pages.first().start==range.start && pages.last().end==range.end && pages.size in 19..25)
                    if(script) pages.forEach { p ->
                        PrintedPages.rows(ayahs.subList(range.indexOf(p.start),range.indexOf(p.end)+1),p.lines!!)
                    }
                }
            }
            check(db.chapters.all { c ->
                val (bismillah,ayah)=QuranReading.opening(c.id,1,db.verses(c.start,c.start,0).single().ar)
                ayah.isNotBlank() && (bismillah!=null)==QuranReading.hasBismillah(c.id)
            })
            check(db.verses(1,db.paras[1]-1,0).map { it.surah }.distinct().size>1)
            // SHA-256 of every "surah|ayah|text" line in Tanzil's Uthmani 1.1 download. Its text may never be changed.
            val quran=MessageDigest.getInstance("SHA-256")
            for (chapter in db.chapters) db.verses(chapter,0).forEach { quran.update("${it.surah}|${it.ayah}|${it.ar}\n".toByteArray()) }
            check(quran.digest().joinToString("") { "%02x".format(it) }=="9cf746b2c7501b4497d5db95589b99feab1e641a04bf1856c55a74cba39ecbf3")
            // The same for the King Fahd Complex's IndoPak text, which tools/build_indopak.py checks against its original.
            val indoPak=MessageDigest.getInstance("SHA-256")
            db.verses(1,QuranReading.LAST,0,indoPak=true).forEach { indoPak.update("${it.surah}|${it.ayah}|${it.page.text} ${it.page.end}\n".toByteArray()) }
            check(indoPak.digest().joinToString("") { "%02x".format(it) }=="c72a97900a0a94cb1865ff508fef721e9efe96a71837b044e4b2e5efdc79f692")
            val hamza=db.findVerse(2,72)!!
            check("\u0631\u064E\u0670\u0621\u0652" in QuranReading.forDisplay(db.verses(hamza,hamza,0).single().ar))
            check(db.verses(1,QuranReading.LAST,5).none { it.translation.startsWith("L. ") })
            check(db.hit(db.findVerse(2,1)!!,5)?.text=="A. L. M" && db.hit(db.findVerse(13,1)!!,5)!!.text.startsWith("A. L. M. R. "))
            for (edition in listOf(0, 1, 2, 4, 5, 6, QuranReading.JALANDHRY)) {
                var count = 0
                for (chapter in db.chapters) {
                    val verses = db.verses(chapter, edition)
                    check(verses.size == chapter.count)
                    for (v in verses) {
                        count++
                        check(v.id == count && v.ar.isNotBlank() && v.translation.isNotBlank())
                        check(db.findVerse(v.surah, v.ayah) == count)
                    }
                    check(db.hit(chapter.start, edition)?.text == verses.first().translation)
                }
                check(count == 6236)
            }
            check(Deen.topics.all { db.hadith(it.book, it.number) != null })
            check((1..42).all { db.hadith("nawawi", it.toString()) != null })
            checkHadithText(db)
            check(db.search("2:255", true, 4).single().id == db.findVerse(2,255))
            val official=db.verses(db.chapters.first(),QuranReading.JALANDHRY)
            check(official.size==7 && official.all { it.translation.any { c -> c in '\u0600'..'\u06ff' } })
            check(db.search("2:255",true,QuranReading.JALANDHRY).single().text==
                db.verses(db.findVerse(2,255)!!,db.findVerse(2,255)!!,QuranReading.JALANDHRY).single().translation)
            check(db.search("Muskurana sadqa hai", true, 0).any { it.ref.endsWith("1956") })
            check(db.search("charity", false, 4).any { it.id in 1..6236 })

            val name = "instrumentation-reading-check"
            val prefs = targetContext.getSharedPreferences(name, Context.MODE_PRIVATE)
            try {
                prefs.edit().clear().commit()
                val fresh=Shelf(db,prefs,Lang.EN)
                check(fresh.indoPak) { "The Quran opens in the IndoPak script unless the reader chose Madinah" }
                fresh.indoPak=false
                check(!Shelf(db,prefs,Lang.EN).indoPak)
                val days = mapOf("2026-12-22" to setOf("Fajr"))
                check(ProgressFile.decode(Backup.serialize(days)) == ProgressFile(days))
                for ((key,value) in mapOf("reading" to 5, "study" to 101, "read.4" to 1,
                    "studied.100" to 1, "star.21000" to 1, "language" to 1, "tafsir" to 3)) {
                    ReadingStore.put(prefs,key,value)
                }
                ReadingStore.mark(prefs,true,101..105)
                check((101..105).all { ReadingStore.value(prefs,"studied."+it)==1 })
                check(ReadingStore.value(prefs,"studied.106")==0)
                ReadingStore.mark(prefs,true,listOf(102,106),read=false)
                check(ReadingStore.value(prefs,"studied.102")==0 && ReadingStore.value(prefs,"studied.103")==1)
                check("studied.106" !in ReadingStore.entries(prefs))
                ReadingStore.mark(prefs,true,102..102)
                check(ReadingStore.value(prefs,"studied.102")==1)
                ReadingStore.put(prefs,"studyMode",1)
                val file = ProgressFile(days, ReadingStore.entries(prefs))
                val encoded = file.encode()
                check(Backup.parse(encoded) == days)
                check(ProgressFile.decode(encoded) == file)
                check(runCatching { ProgressFile.decode(encoded.replace("study", "invalid")) }.isFailure)
                prefs.edit().clear().commit()
                ReadingStore.restore(prefs,ProgressFile.decode(encoded).library)
                check(ReadingStore.entries(prefs) == file.library && !prefs.getBoolean("libraryDirty",true))
                ReadingStore.put(prefs,"star.21000",0)
                ReadingStore.restore(prefs,file.library)
                check(ReadingStore.value(prefs,"star.21000") == 0 && prefs.getBoolean("libraryDirty",false))
            } finally {
                targetContext.deleteSharedPreferences(name)
            }
            val job = BackupJob.dailyJob(targetContext)
            check(targetContext.checkSelfPermission(android.Manifest.permission.ACCESS_NETWORK_STATE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED)
            check(job.isPersisted && job.isPeriodic && job.intervalMillis == 86_400_000L)
            check(job.networkType == JobInfo.NETWORK_TYPE_ANY)
            val readerQa=targetContext.packageName.endsWith(".readerqa")
            if (readerMode=="audio") {
                check(readerQa || targetContext.packageName.endsWith(".setupqa"))
                kotlinx.coroutines.runBlocking { audioSmoke(db) }
            } else if (readerQa) {
                readerSmoke()
            }
        }
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("stream", result.exceptionOrNull()?.stackTraceToString()
                ?: if (readerMode=="backup") "Drive backup scheduling checks passed."
                   else if (readerMode=="finder") "Finder inline video advanced without a play gesture."
                   else if (readerMode=="audio") "Reciter playback preparation and offline audio checks passed."
                   else if (readerMode.startsWith("recitation")) "Unbroken recitation checks passed.\n"+recitationReport
                   else if (readerMode=="queue") "Continuous recitation, cached handoff and stop checks passed."
                   else "Library, search, progress restore and daily job checks passed.") })
    }

    // Only exercise Android's real scheduler in an isolated install. The worker
    // checks the app preferences, where Drive stays disabled throughout.
    private fun checkBackupScheduling() {
        val context = targetContext
        check(context.packageName.endsWith(".setupqa"))
        check(!Prefs.driveBackupOn(Prefs.get(context)))
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val daily = BackupJob.dailyJob(context)
        check(BackupJob.updateSchedule(context, enabled = false))
        try {
            check(BackupJob.updateSchedule(context, enabled = true))
            check(BackupJob.updateSchedule(context, enabled = true))
            val registered = checkNotNull(scheduler.getPendingJob(daily.id))
            check(registered.isPersisted && registered.isPeriodic)
            check(registered.networkType == JobInfo.NETWORK_TYPE_ANY)
            check(BackupJob.scheduleChanges(context))
        } finally {
            check(BackupJob.updateSchedule(context, enabled = false))
        }
        check(scheduler.allPendingJobs.none { it.service == daily.service })
    }

    // Exercise the same inline video and MediaStream as Finder without
    // accessing the camera, sending a location or contacting a website.
    private fun checkFinderPreview() {
        check(targetContext.packageName.endsWith(".setupqa"))
        val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val frames = CountDownLatch(1)
        lateinit var preview: WebView
        try {
            runOnMainSync {
                preview = WebView(activity)
                activity.setContentView(preview)
                preview.settings.configureFinder(camera = false, location = false)
                check(preview.settings.mediaPlaybackRequiresUserGesture)
                preview.settings.configureFinder(camera = true, location = false)
                check(!preview.settings.mediaPlaybackRequiresUserGesture)
                preview.webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(view: WebView, title: String?) {
                        if (title == "frames-playing") frames.countDown()
                    }
                }
                preview.loadDataWithBaseURL("https://preview.invalid/", """
                    <video autoplay playsinline muted></video>
                    <script>
                    const v = document.querySelector('video');
                    const c = document.createElement('canvas');
                    const ctx = c.getContext('2d');
                    v.srcObject = c.captureStream(15);
                    setInterval(() => {
                      ctx.fillStyle = (Date.now() % 200 < 100) ? 'green' : 'blue';
                      ctx.fillRect(0,0,c.width,c.height);
                      if (!v.paused && v.videoWidth > 0 && v.currentTime > 0.2)
                        document.title = 'frames-playing';
                    }, 80);
                    </script>
                """.trimIndent(), "text/html", "UTF-8", null)
            }
            check(frames.await(15, TimeUnit.SECONDS)) { "Video did not start automatically" }
        } finally {
            runOnMainSync {
                activity.setContentView(android.view.View(activity))
                preview.destroy()
                activity.finish()
            }
        }
    }
    /**
     * Real streaming in the isolated QA app only. Four reciters recite 1:6 to 2:2 at once: a constant and a
     * varying bitrate, both servers, and a change of surah. Run it online first, then offline from what it saved.
     */
    private fun checkRecitation(offline:Boolean) {
        check(targetContext.packageName.endsWith(".setupqa"))
        class Run(val voice:Int) {
            val takes=checkNotNull(Recordings.of(targetContext,voice)).takes(6,9)
            lateinit var player:ExoPlayer
            val heard=mutableListOf<Int>()
            val reached=LongArray(takes.size)
            var began=0L
            var ended=0L
            var waits=0
        }
        val runs=listOf(25,19,10,14).map(::Run)
        if(offline) check(targetContext.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork==null)
        runs.forEach { run ->
            if(offline) check(Recordings.saved(targetContext,run.takes)==run.takes.sumOf { it.length }) { "Not saved: "+run.voice }
            check(Recordings.playable(targetContext,run.takes))
        }
        val deadline=SystemClock.elapsedRealtime()+120_000L
        runOnMainSync { runs.forEach { it.player=Recordings.player(targetContext,it.takes); it.player.prepare(); it.player.play() } }
        try {
            while(runs.any { it.ended==0L }) {
                val now=SystemClock.elapsedRealtime()
                check(now<deadline) { "Recitation stalled: "+runs.map { it.voice to it.heard } }
                runOnMainSync {
                    for(run in runs.filter { it.ended==0L }) {
                        run.player.playerError?.let { throw it }
                        val item=run.player.currentMediaItemIndex
                        val at=run.player.currentPosition
                        when(run.player.playbackState) {
                            Player.STATE_ENDED -> { run.ended=now; continue }
                            Player.STATE_BUFFERING -> if(run.began>0) run.waits++
                            // Four players starting at once can stutter, so measure from the fifth second.
                            else -> if(run.began==0L && item==0 && at>5000) run.began=now-at
                        }
                        run.reached[item]=maxOf(run.reached[item],at)
                        val ayah=run.takes[item].ayahAt(at)
                        if(run.heard.lastOrNull()!=ayah) run.heard.add(ayah)
                    }
                }
                SystemClock.sleep(40)
            }
        } finally { runOnMainSync { runs.forEach { it.player.release() } } }
        recitationReport=runs.joinToString("\n") { run ->
            "Voice "+run.voice+": ayahs "+run.heard+", played "+(run.ended-run.began)+" ms of "+run.takes.sumOf { it.millis }+
                ", parts "+run.reached.toList()+" of "+run.takes.map { it.millis }+", waits "+run.waits
        }
        for(run in runs) {
            check(run.heard==(6..9).toList() && run.waits==0) { recitationReport }
            // Any break between ayahs, or a wrong cut, would show up here.
            check(kotlin.math.abs(run.ended-run.began-run.takes.sumOf { it.millis })<700) { recitationReport }
            check(run.takes.indices.all { kotlin.math.abs(run.reached[it]-run.takes[it].millis)<350 }) { recitationReport }
        }
    }
    /** Real single-verse downloads in the isolated QA app only. */
    private suspend fun audioSmoke(db:Library) {
        val refs=db.audioRefs(1,1)
        check(refs==listOf(AudioRef(1,1)))
        for(voice in QuranReading.reciters.map { it.id } + listOf(QuranReading.SHAMSHAD,QuranReading.IBRAHIM)) {
            val batch=AudioBatch(1,1,voice,"QA audio")
            LibraryMedia.removeAudio(targetContext,refs,voice)
            check(!LibraryMedia.isAudioSaved(targetContext,refs.single(),voice))
            runOnMainSync { AudioDownloads.start(targetContext,db,batch) }
            val deadline=SystemClock.elapsedRealtime()+45_000L
            while(AudioDownloads.progress.value?.active==true && SystemClock.elapsedRealtime()<deadline)
                SystemClock.sleep(100)
            val result=AudioDownloads.progress.value
            check(result?.batch==batch && result.phase==AudioPhase.COMPLETE && result.done==1) {
                "Audio download did not complete: "+result
            }
            check(LibraryMedia.isAudioSaved(targetContext,refs.single(),voice))
            val first=LibraryMedia.audio(targetContext,refs.single(),voice)
            val player=android.media.MediaPlayer()
            try {
                player.setDataSource(first.path)
                player.prepare()
                check(player.duration>0) { "Invalid audio for voice $voice" }
            } finally { player.release() }
            val modified=first.lastModified()
            check(LibraryMedia.audio(targetContext,refs.single(),voice)==first && first.lastModified()==modified)
            // Resuming the same batch skips the already saved recording.
            runOnMainSync { AudioDownloads.start(targetContext,db,batch) }
            val resumeDeadline=SystemClock.elapsedRealtime()+5_000L
            while(AudioDownloads.progress.value?.active==true && SystemClock.elapsedRealtime()<resumeDeadline)
                SystemClock.sleep(100)
            check(AudioDownloads.progress.value?.phase==AudioPhase.COMPLETE && first.lastModified()==modified)
            LibraryMedia.removeAudio(targetContext,refs,voice)
            check(!LibraryMedia.isAudioSaved(targetContext,refs.single(),voice))
        }
    }

    /** The optional UI smoke check runs exclusively in the separately installed QA package. */
    private fun readerSmoke() {
        val qa = targetContext.packageName
        val prefs = Prefs.get(targetContext)
        prefs.edit().putBoolean("setupDone",true).putString("lang","EN")
            .putBoolean("notifyPrayer",false).putBoolean("notifyQaza",false).apply()
        ReadingStore.put(prefs,"tafsir",0)
        ReadingStore.put(prefs,"ur",0)
        val activity = startActivitySync(Intent(targetContext,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val ui = uiAutomation
        ui.serviceInfo = ui.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        fun allNodes(): List<AccessibilityNodeInfo> {
            val roots = if(Build.VERSION.SDK_INT >= 30) {
                val displays=ui.windowsOnAllDisplays
                buildList {
                    for(i in 0 until displays.size())
                        displays.valueAt(i).forEach { w -> w.root?.let { add(it) } }
                }
            } else listOfNotNull(ui.rootInActiveWindow)
            fun visit(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
                if(node.packageName?.toString()==qa) out.add(node)
                for(i in 0 until node.childCount) node.getChild(i)?.let { visit(it,out) }
            }
            return buildList { roots.forEach { visit(it,this) } }
        }
        fun find(label: String): AccessibilityNodeInfo? {
            val nodes=allNodes()
            return nodes.firstOrNull { it.text?.toString()?.trim()==label || it.contentDescription?.toString()==label }
                ?: nodes.firstOrNull { it.text?.toString()?.contains(label)==true }
        }
        fun waitFor(label: String): AccessibilityNodeInfo {
            repeat(45) { find(label)?.let { return it }; SystemClock.sleep(350) }
            error("Reader smoke: missing "+label+"; visible QA nodes: "+allNodes().mapNotNull { it.text }.take(18))
        }
        fun click(label: String) {
            var node: AccessibilityNodeInfo?=waitFor(label)
            while(node!=null && !node.isClickable) node=node.parent
            val target=checkNotNull(node) { "Cannot click "+label }
            val rect=android.graphics.Rect()
            target.getBoundsInScreen(rect)
            val display=if(Build.VERSION.SDK_INT>=30) target.window?.displayId ?: 0 else 0
            // The emulator uses multiple displays; inject into the actual isolated QA window.
            ui.executeShellCommand("input -d "+display+" tap "+rect.centerX()+" "+rect.centerY()).use { fd ->
                android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
            }
            SystemClock.sleep(800)
        }
        fun scrollTo(label: String) {
            repeat(50) {
                if(find(label)!=null) return
                val scroll=allNodes().firstOrNull { it.isScrollable &&
                    it.actionList.any { a -> a.id==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD } }
                check(scroll?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)==true) { "Cannot scroll to "+label }
                SystemClock.sleep(300)
            }
            error("Could not scroll to "+label)
        }
        val db=Library.open(targetContext)
        val routeState=mutableStateOf(if(readerMode=="para") "studypara:"+(db.paras[1]-1) else "study:7")
        runOnMainSync {
            activity.setContent {
                val route=routeState.value
                key(route) {
                    NamazTheme(ThemeMode.SYSTEM,activity.window) {
                        Language(Lang.EN) { LibraryScreen(prefs,Lang.EN,true,route,{}, {}) }
                    }
                }
            }
        }
        fun reader(route: String) {
            runOnMainSync { routeState.value=route }
        }
        try {
            waitFor("Listen to Urdu translation")
            if(readerMode=="para") {
                waitFor("Para 1")
                waitFor("Next para")
                click("Next para")
                waitFor("Para 2")
                waitFor(db.ref(db.paras[1]))
            } else {
                waitFor("1. Al-Faatiha")
                waitFor("Next surah")
                click("Next surah")
                waitFor("2. Al-Baqara")
                waitFor("2:1")
            }
        } finally {
            runOnMainSync { activity.finish() }
        }
    }

}
