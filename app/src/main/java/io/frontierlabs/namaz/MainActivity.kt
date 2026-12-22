package io.frontierlabs.namaz

import android.Manifest
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.auth.api.identity.Identity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch
import io.frontierlabs.namaz.core.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/** Current language's strings, available to every composable. */
val LocalStr = staticCompositionLocalOf { Strings.EN }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notifications.ensureChannels(this)
        val prefs = Prefs.get(this)
        Prefs.clearLegacyPhoneCount(prefs)
        setContent {
            var themeMode by remember { mutableStateOf(Prefs.themeMode(prefs)) }
            NamazTheme(themeMode, window) {
                AppRoot(prefs, themeMode) { mode ->
                    Prefs.setThemeMode(prefs, mode)
                    themeMode = mode
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-arm on every return to the app. This is the cheap safety net
        // that covers a dropped alarm, a day that rolled over while the app
        // sat in the background, or a permission that was granted in
        // Android's settings rather than in the app.
        runCatching { Scheduler.armAll(this) }
        runCatching { BackupJob.ensureDaily(this) }
        SelfUpdate.appVisible = true
    }

    override fun onPause() {
        super.onPause()
        SelfUpdate.appVisible = false
        // Leaving the app is the natural moment to back up whatever was
        // ticked -- one upload, not one per tap. No-op unless it is on.
        runCatching { BackupJob.scheduleIfNeeded(this) }
    }
}

@Composable
fun AppRoot(
    prefs: android.content.SharedPreferences,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
) {
    val context = LocalContext.current

    var city by remember { mutableStateOf(Prefs.city(prefs)) }
    var settings by remember { mutableStateOf(Prefs.settings(prefs)) }
    var lang by remember { mutableStateOf(Prefs.lang(prefs)) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var destination by rememberSaveable { mutableStateOf("") }
    var pickingCity by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateDecision?>(null) }
    // Asked once, on the very first launch, and never again -- see
    // Prefs.setupDone, which also treats an already-chosen city as "asked".
    var needsSetup by remember { mutableStateOf(!Prefs.setupDone(prefs)) }

    // Android 13+ will not show anything at all until this is granted, and it
    // has to be asked for while a screen is up -- an alarm receiver cannot
    // request it. So it is asked once, on first launch.
    val askNotifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { runCatching { Scheduler.armAll(context) } }

    LaunchedEffect(needsSetup) {
        // One permission dialog at a time. The city comes first; notifications
        // are asked for once the welcome screen is out of the way.
        if (needsSetup) return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    // Bumped when a check has brought down new remote settings, so the
    // things that read them (the Hijri date, the banner) read them again.
    var remoteVersion by remember { mutableIntStateOf(0) }

    // The startup check and Settings share one request. Keep the result
    // available after the user dismisses an optional update.
    var checkRequest by remember { mutableIntStateOf(0) }
    var lastCheck by remember { mutableStateOf<UpdateDecision?>(null) }
    LaunchedEffect(needsSetup, checkRequest) {
        // Not while the welcome screen is up: an update prompt on top of
        // "where are you?" on a first launch is bewildering.
        if (needsSetup) return@LaunchedEffect
        val decision = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            UpdateChecker.fetch(context)
        }
        lastCheck = decision
        remoteVersion++
        runCatching { NamazWidget.refresh(context) }
        if (decision.action != UpdateAction.NONE) update = decision
    }

    fun saveLang(l: Lang) {
        lang = l
        prefs.edit().putString("lang", l.name).apply()
        // The channel names in Android's own settings are in the app's
        // language, so they have to be rewritten when it changes.
        Notifications.ensureChannels(context)
    }

    fun saveCity(c: City) {
        city = c
        prefs.edit().putString("city", c.name).apply()
        Prefs.markSetupDone(prefs)
        // Moving 300 km west shifts every alarm by twenty minutes.
        runCatching { Scheduler.armAll(context) }
    }

    fun saveSettings(s: Settings) {
        settings = s
        prefs.edit()
            .putString("method", s.method.name)
            .putString("asr", s.asr.name)
            .apply()
        runCatching { Scheduler.armAll(context) }
    }

    // The month chart highlights the calendar day, which is the right unit
    // for a printed-style timetable. The Today tab works on the prayer day
    // instead and derives its own dates -- see TodayScreen.
    // Followed, not remembered once, so the header's Islamic date and the
    // month chart's highlight move on at midnight if the app is left open.
    val today = rememberTicker(60_000).toLocalDate()
    var hijriAdjust by remember(remoteVersion) { mutableIntStateOf(Prefs.hijriAdjust(prefs)) }
    var announcementClosed by remember { mutableIntStateOf(0) }
    val announcement = remember(remoteVersion, lang, announcementClosed) {
        Prefs.announcement(prefs, lang)
    }
    val hijriToday = remember(today, hijriAdjust) {
        Hijri.fromGregorian(today.year, today.monthValue, today.dayOfMonth, hijriAdjust)
    }

    // Bumped when a backup restore has rewritten marked prayers, so the
    // Today screen reads them again instead of showing what it had.
    var dataVersion by remember { mutableIntStateOf(0) }
    var showBackup by remember { mutableStateOf(false) }
    var nudgeTick by remember { mutableIntStateOf(0) }
    val showNudge = remember(dataVersion, nudgeTick, tab, needsSetup) {
        !needsSetup && tab == 0 &&
            !Prefs.driveBackupOn(prefs) &&
            System.currentTimeMillis() >= Prefs.backupNudgeHiddenUntil(prefs) &&
            DriveBackup.androidBackupOn(context) != true &&
            Backup.markedDays(Prefs.allDone(prefs)) >= 3
    }
    var shownMonth by rememberSaveable { mutableIntStateOf(today.monthValue) }
    var shownYear by rememberSaveable { mutableIntStateOf(today.year) }

    Language(lang) {
        val S = LocalStr.current
        if (needsSetup) {
            WelcomeDialog(lang) { c -> saveCity(c); needsSetup = false }
            return@Language
        }

        val header: @Composable () -> Unit = {
            CityHeader(city, lang, today, hijriToday,
                onCity = { pickingCity = true }, onSettings = { showSettings = true })
        }
        val top = if (!darkMode && tab == 0) themeColor(R.color.sky) else PAPER
        Column(Modifier.fillMaxSize().background(top).statusBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .background(PAPER), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 680.dp).fillMaxWidth()) {
                // The banner from update.json, e.g. "Eid is on Friday".
                announcement?.let { text ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 10.dp)
                            .clip(R16)
                            .background(GOLD.copy(alpha = .12f))
                            .border(BorderStroke(1.dp, GOLD.copy(alpha = .2f)), R16)
                            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text, Modifier.weight(1f), fontSize = 13.sp, color = GOLD)
                        TextButton(onClick = {
                            Prefs.closeAnnouncement(prefs)
                            announcementClosed++
                        }) { Text("✕", color = MUTED, fontSize = 14.sp) }
                    }
                }

                if (showNudge) {
                    BackupNudge(
                        onOpen = { showBackup = true },
                        onNotNow = {
                            // A month, not forever: "not now" is not "never".
                            Prefs.hideBackupNudge(
                                prefs, System.currentTimeMillis() + 30L * 86_400_000L)
                            nudgeTick++
                        },
                    )
                }

                if (tab == 1 || tab == 3) header()
                when (tab) {
                    0 -> TodayScreen(city, settings, prefs, lang, dataVersion, header) {
                        destination = it
                        tab = 4
                    }
                    1 -> MonthScreen(
                        city, settings, shownYear, shownMonth, lang,
                        isCurrentMonth = shownMonth == today.monthValue && shownYear == today.year,
                        todayDay = today.dayOfMonth,
                        onMonth = { shownMonth = it },
                        onYear = { shownYear = it },
                    )
                    2, 4 -> key(tab) {
                        LibraryScreen(prefs, lang, tab == 2, destination,
                            onHijri = { tab = 5 }, onBackup = { showBackup = true })
                    }
                    5 -> {
                        androidx.activity.compose.BackHandler { tab = 4 }
                        HijriScreen(
                        today = today,
                        lang = lang,
                        adjust = hijriAdjust,
                        onAdjust = {
                            hijriAdjust = it
                            Prefs.setHijriAdjust(prefs, it)
                        },
                        )
                    }
                    else -> QiblaScreen(city, lang)
                }
            }
            HorizontalDivider(color = FAINT)
            BottomTabs(if (tab == 5) 4 else tab) { destination = ""; tab = it }
        }

        if (pickingCity) {
            CityPicker(
                lang,
                onPick = { saveCity(it); pickingCity = false },
                onDismiss = { pickingCity = false },
            )
        }
        if (showSettings) {
            SettingsDialog(
                settings, lang, prefs,
                themeMode = themeMode,
                onThemeChange = onThemeChange,
                onSave = { st, l -> saveSettings(st); saveLang(l); showSettings = false },
                onDismiss = { showSettings = false },
                onOpenBackup = { showSettings = false; showBackup = true },
                onOpenReading = { showSettings = false; destination = "settings"; tab = 2 },
                lastCheck = lastCheck,
                onCheckForUpdates = {
                    val result = lastCheck
                    if (result != null && result.action != UpdateAction.NONE) {
                        update = result
                    } else if (result != null) {
                        lastCheck = null
                        checkRequest++
                    }
                },
            )
        }
        if (showBackup) {
            BackupDialog(
                prefs = prefs,
                onRestored = { dataVersion++ },
                // "No thanks" only when it was the card that asked.
                onNever = if (showNudge) ({
                    Prefs.hideBackupNudge(prefs, Long.MAX_VALUE)
                    showBackup = false
                    nudgeTick++
                }) else null,
                onDismiss = { showBackup = false; nudgeTick++ },
            )
        }
        update?.let { UpdateDialog(it) { update = null } }
    }
}


/**
 * The time in Pakistan, moving on by itself at every [stepMillis] boundary.
 *
 * Two things make a plain `delay` loop go stale. The delay counts uptime, and
 * uptime stops while the phone sleeps with the screen off, so after unlocking
 * the screen can sit on the time it showed before the lock. And a fixed
 * delay drifts against the wall clock, so a minute display turns over up to
 * one step late. So the loop sleeps to the next real boundary, and every
 * return to the app reads the clock at once and restarts the loop.
 */
@Composable
fun rememberTicker(stepMillis: Long): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now(PK)) }
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        now = LocalDateTime.now(PK)
        resumes++
    }
    LaunchedEffect(stepMillis, resumes) {
        while (true) {
            // Pakistan is a whole number of hours from UTC, so epoch
            // boundaries are local minute and second boundaries too.
            val ms = System.currentTimeMillis()
            kotlinx.coroutines.delay(stepMillis - ms % stepMillis + 20)
            now = LocalDateTime.now(PK)
        }
    }
    return now
}

@Composable
fun MonthScreen(
    city: City,
    settings: Settings,
    year: Int,
    month: Int,
    lang: Lang,
    isCurrentMonth: Boolean,
    todayDay: Int,
    onMonth: (Int) -> Unit,
    onYear: (Int) -> Unit,
) {
    val S = LocalStr.current
    val rows = remember(city, settings, year, month) {
        PrayerTimes.forMonth(year, month, city, settings)
    }
    var expanded by remember(year, month) { mutableStateOf(-1) }

    val months = rememberLazyListState((month - 3).coerceAtLeast(0))
    val table = rememberLazyListState(if (isCurrentMonth) (todayDay - 5).coerceAtLeast(0) else 0)
    LaunchedEffect(year, month, isCurrentMonth) {
        table.scrollToItem(if (isCurrentMonth) (todayDay - 5).coerceAtLeast(0) else 0)
    }
    val compact = LocalDensity.current.fontScale > 1.2f
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Heading(Strings.monthName(lang, month), Modifier.weight(1f), 25)
            IconButton(onClick = { onYear(year - 1) }) {
                Glyph(R.drawable.ic_left, 18, GREEN, (year - 1).toString())
            }
            Text("$year", fontSize = 15.sp, color = GREEN, fontWeight = FontWeight.Bold)
            IconButton(onClick = { onYear(year + 1) }) {
                Glyph(R.drawable.ic_right, 18, GREEN, (year + 1).toString())
            }
        }
        LazyRow(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 10.dp), state = months,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            items(12) { i ->
                val m = i + 1
                val on = month == m
                val label = Strings.monthName(lang, m)
                Box(Modifier.clip(CircleShape).selectable(on, onClick = { onMonth(m) })
                    .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    Text(if (lang.rtl) label else label.take(3),
                        Modifier.background(if (on) GREEN else CARD, CircleShape)
                            .widthIn(min = 60.dp).padding(11.dp, 10.dp),
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                        color = if (on) MaterialTheme.colorScheme.onPrimary else INK)
                }
            }
        }
        Panel(Modifier.weight(1f).fillMaxWidth()) {
            Row(Modifier.padding(10.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(S.day, S.fajr, S.zuhr, S.asr, S.maghrib, S.isha).forEachIndexed { i, label ->
                    Text(label, Modifier.weight(monthColumn(i)), color = MUTED, textAlign = TextAlign.Center,
                        fontWeight = FontWeight.SemiBold, fontSize = if (compact) 10.sp else 11.sp)
                }
                Spacer(Modifier.width(14.dp))
            }
            HorizontalDivider(color = FAINT)
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 10.dp), state = table) {
                items(rows) { (day, t) ->
                    val weekday = LocalDate.of(year, month, day).dayOfWeek
                    val isToday = isCurrentMonth && day == todayDay
                    val isOpen = expanded == day
                    Column(
                        Modifier.fillMaxWidth().clip(R12)
                            .background(if (isOpen || isToday) ACTIVE else Color.Transparent)
                            .clickable { expanded = if (isOpen) -1 else day }
                    ) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val size = if (compact) 11.sp else 13.sp
                            val weight = if (isToday) FontWeight.Bold else FontWeight.Medium
                            Column(Modifier.weight(monthColumn(0)),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$day", fontSize = size, fontFamily = Sans, fontWeight = weight,
                                    color = if (isToday) GREEN else INK)
                                Text(Strings.weekdayShort(lang, weekday.value % 7),
                                    fontSize = if (compact) 10.sp else 11.sp,
                                    fontFamily = if (lang.rtl) Urdu else Sans,
                                    color = if (isToday) GREEN else MUTED)
                            }
                            t.list().forEachIndexed { i, (_, start, _) ->
                                Text(start.format12().substringBefore(' '), Modifier.weight(monthColumn(i + 1)),
                                    textAlign = TextAlign.Center, fontSize = size, fontFamily = Sans,
                                    fontWeight = weight, color = if (isToday) GREEN else INK)
                            }
                            Glyph(if (isOpen) R.drawable.ic_down else R.drawable.ic_right, 14, MUTED)
                        }
                        if (isOpen) {
                            Column(Modifier.padding(16.dp, 2.dp, 16.dp, 16.dp)) {
                                val dayName = weekday.getDisplayName(TextStyle.FULL, Locale.forLanguageTag(lang.code))
                                Text(
                                    "$dayName, ${Strings.monthName(lang, month)} $day, $year · " +
                                        Strings.cityName(lang, city.name),
                                    fontSize = 12.sp, color = GOLD,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(10.dp))
                                t.fullDay().forEach { row ->
                                    val avoid = row.label == "Avoid prayer"
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1.25f)) {
                                            Text(
                                                Strings.prayerName(lang, row.label),
                                                fontSize = 13.sp,
                                                color = if (avoid) AMBER else Color.Unspecified,
                                            )
                                            row.note?.let {
                                                Text(it, fontSize = 10.sp, color = MUTED)
                                            }
                                        }
                                        Text(row.start.format12(), Modifier.weight(0.85f),
                                            fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        Text(row.end?.format12() ?: "—",
                                            Modifier.weight(0.85f), fontSize = 12.sp,
                                            color = MUTED, textAlign = TextAlign.End)
                                    }
                                    HorizontalDivider(color = FAINT)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(S.windowNote, fontSize = 10.5.sp, color = MUTED)
                            }
                        }
                    }
                    HorizontalDivider(color = FAINT)
                }
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(S.amPmNote, fontSize = 11.sp, color = MUTED)
                        Spacer(Modifier.height(20.dp))
                        Footer()
                        Spacer(Modifier.height(30.dp))
                    }
                }
            }
        }
        Text(S.tapAnyDay, Modifier.fillMaxWidth().padding(vertical = 5.dp), fontSize = 11.sp,
            color = MUTED, textAlign = TextAlign.Center)
    }
}

private fun monthColumn(i: Int) = when (i) {
    0 -> .9f
    4 -> 1.3f
    else -> 1f
}

@Composable
fun HijriScreen(
    today: LocalDate,
    lang: Lang,
    adjust: Int,
    onAdjust: (Int) -> Unit,
) {
    val S = LocalStr.current

    val hijri = remember(today, adjust) {
        Hijri.fromGregorian(today.year, today.monthValue, today.dayOfMonth, adjust)
    }
    var shownYear by remember(hijri.year) { mutableIntStateOf(hijri.year) }
    var shownMonth by remember(hijri.month) { mutableIntStateOf(hijri.month) }

    val events = remember(today, adjust) {
        Hijri.upcoming(today.year, today.monthValue, today.dayOfMonth, 5, adjust)
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp),
    ) {

        Box(Modifier.fillMaxWidth().clip(R20).background(themeColor(R.color.sky))) {
            Landscape(Modifier.matchParentSize(), crop = false)
            val sky = themeColor(R.color.sky)
            val stops = listOf(sky, sky.copy(alpha = .82f), Color.Transparent)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(if (rtl) stops.reversed() else stops)))
            Column(Modifier.padding(18.dp, 23.dp).fillMaxWidth(.72f)) {
                SectionLabel(S.islamicDate, R.drawable.ic_isha, GOLD)
                Heading("${hijri.day} ${Strings.hijriMonth(lang, hijri.month)}", size = 27)
                Text("${hijri.year}${if (rtl) "ھ" else " AH"}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Text("${Strings.weekdayShort(lang, today.dayOfWeek.value % 7)}, " +
                    "${today.dayOfMonth} ${Strings.monthName(lang, today.monthValue)} ${today.year}",
                    fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(12.dp))

        // --- the month ------------------------------------------------------
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        if (shownMonth == 1) { shownMonth = 12; shownYear-- }
                        else shownMonth--
                    }) { Glyph(R.drawable.ic_left, 20, GREEN, Strings.hijriMonth(lang, (shownMonth + 10) % 12 + 1)) }
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "${Strings.hijriMonth(lang, shownMonth)} $shownYear",
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        // The small numbers in the grid are Gregorian days;
                        // this says which Gregorian months they belong to.
                        val span = remember(shownYear, shownMonth, adjust, lang) {
                            val first = Hijri.toJdn(shownYear, shownMonth, 1) - adjust
                            val last = first + Hijri.monthLength(shownYear, shownMonth) - 1
                            val (y1, m1, _) = Hijri.jdnToGregorian(first)
                            val (y2, m2, _) = Hijri.jdnToGregorian(last)
                            when {
                                y1 == y2 && m1 == m2 ->
                                    "${Strings.monthName(lang, m1)} $y1"
                                y1 == y2 ->
                                    "${Strings.monthName(lang, m1)} – " +
                                        "${Strings.monthName(lang, m2)} $y2"
                                else ->
                                    "${Strings.monthName(lang, m1)} $y1 – " +
                                        "${Strings.monthName(lang, m2)} $y2"
                            }
                        }
                        Text(span, fontSize = 11.sp, color = MUTED,
                            textAlign = TextAlign.Center)
                    }
                    IconButton(onClick = {
                        if (shownMonth == 12) { shownMonth = 1; shownYear++ }
                        else shownMonth++
                    }) { Glyph(R.drawable.ic_right, 20, GREEN, Strings.hijriMonth(lang, shownMonth % 12 + 1)) }
                }

                Row(Modifier.fillMaxWidth()) {
                    for (i in 0..6) {
                        Text(
                            Strings.weekdayShort(lang, i), Modifier.weight(1f),
                            fontSize = 10.sp, color = MUTED,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))

                // The first of the month can land on any weekday, so where the
                // grid starts is computed from the day number itself rather
                // than assumed.
                // `adjust` has to be a key here. Nudging by a day usually
                // leaves the Hijri month and year alone, so without it the
                // grid would keep its old alignment while the date above it
                // moved -- the two would disagree on screen.
                val firstJdn = remember(shownYear, shownMonth, adjust) {
                    Hijri.toJdn(shownYear, shownMonth, 1) - adjust
                }
                val lead = Hijri.weekdayIndex(firstJdn)
                val length = Hijri.monthLength(shownYear, shownMonth)
                val weeks = (lead + length + 6) / 7
                val todayJdn = Hijri.gregorianToJdn(
                    today.year, today.monthValue, today.dayOfMonth)

                for (w in 0 until weeks) {
                    Row(Modifier.fillMaxWidth()) {
                        for (c in 0..6) {
                            val n = w * 7 + c - lead + 1
                            if (n < 1 || n > length) {
                                Spacer(Modifier.weight(1f).height(HIJRI_CELL))
                            } else {
                                val jdn = firstJdn + (n - 1)
                                val (_, _, gd) = Hijri.jdnToGregorian(jdn)
                                HijriCell(
                                    modifier = Modifier.weight(1f),
                                    hijriDay = n,
                                    gregorianDay = gd,
                                    isToday = jdn == todayJdn,
                                    isEvent = IslamicEvent.entries.any {
                                        it.month == shownMonth && it.day == n
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        Heading(S.comingUp, Modifier.padding(top = 20.dp, bottom = 12.dp))
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                events.forEachIndexed { i, u ->
                    if (i > 0) HorizontalDivider(color = FAINT)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(34.dp).background(PAPER, CircleShape), contentAlignment = Alignment.Center) {
                            Glyph(R.drawable.ic_star, 16, GOLD)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(Strings.eventName(lang, u.event), fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (u.daysAway == 0) GOLD else Color.Unspecified)
                            Text(
                                "${u.hijri.day} ${Strings.hijriMonth(lang, u.hijri.month)} " +
                                    "${u.hijri.year}  \u00B7  " +
                                    "${u.gregorian.third} " +
                                    "${Strings.monthName(lang, u.gregorian.second)} " +
                                    "${u.gregorian.first}",
                                fontSize = 11.sp, color = MUTED,
                            )
                        }
                        Text(
                            when (u.daysAway) {
                                0 -> S.todayIs
                                1 -> S.tomorrow
                                else -> "${S.inDays} ${u.daysAway} ${S.days}"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GREEN,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // --- the adjustment -------------------------------------------------
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(S.hijriAdjust, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold)
                        Text(S.hijriAdjustHelp, fontSize = 12.sp, color = MUTED)
                    }
                    Spacer(Modifier.width(10.dp))
                    StepperButton("\u2212") {
                        if (adjust > -Hijri.MAX_ADJUST) onAdjust(adjust - 1)
                    }
                    Box(
                        Modifier.width(52.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (adjust > 0) "+$adjust" else "$adjust",
                            fontSize = 17.sp, fontWeight = FontWeight.Bold,
                            color = if (adjust == 0) MUTED else GOLD,
                        )
                    }
                    StepperButton("+") {
                        if (adjust < Hijri.MAX_ADJUST) onAdjust(adjust + 1)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(S.hijriNote, fontSize = 12.sp, color = MUTED)
            }
        }

        Spacer(Modifier.height(24.dp))
        Footer()
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun StepperButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(ACTIVE)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = GOLD)
    }
}

private val HIJRI_CELL = 46.dp

/** One square of the Islamic month: the Hijri day large, the Gregorian small. */
@Composable
private fun HijriCell(
    modifier: Modifier,
    hijriDay: Int,
    gregorianDay: Int,
    isToday: Boolean,
    isEvent: Boolean,
) {
    // Line heights are set explicitly. Material's default text style carries a
    // 24sp line height, so two default lines need about 48dp and the Gregorian
    // date was cut in half by the cell. heightIn rather than a fixed height
    // lets the cell grow when the phone's font size is turned up.
    Box(
        modifier
            .heightIn(min = HIJRI_CELL)
            .padding(1.dp)
            .clip(R12)
            .background(if (isToday) GREEN else Color.Transparent)
            .border(
                BorderStroke(1.dp, if (isEvent) GOLD else Color.Transparent), R12)
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "$hijriDay",
                fontSize = 15.sp,
                lineHeight = 18.sp,
                fontWeight = if (isToday || isEvent) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    isToday -> MaterialTheme.colorScheme.onPrimary
                    isEvent -> GOLD
                    else -> Color.Unspecified
                },
            )
            Text(
                "$gregorianDay",
                fontSize = 11.sp,
                lineHeight = 13.sp,
                color = if (isToday) MaterialTheme.colorScheme.onPrimary else MUTED,
            )
        }
    }
}

@Composable
fun Footer() {
    val S = LocalStr.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalDivider(color = FAINT)
        Spacer(Modifier.height(14.dp))
        Text(S.developedBy, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, color = GOLD)
        Spacer(Modifier.height(4.dp))
        Text("${S.footerNote} ${S.followMasjid}", fontSize = 10.5.sp, color = MUTED,
            textAlign = TextAlign.Center)
    }
}

/**
 * The phone's compass, as far as it has one.
 *
 * [heading] is degrees from MAGNETIC north, null until the first reading.
 * [available] is false when there is no magnetometer at all, or when one is
 * listed but has sent nothing for a few seconds -- some cheap phones report
 * a sensor that never delivers, and waiting on it forever helps nobody.
 */
data class Compass(val available: Boolean, val heading: Float?)

/**
 * Live compass readings. Listeners are unregistered on dispose, so the
 * sensors do not keep running once this screen is left.
 *
 * Sensors are tried best first. The rotation vector is smooth but is fused
 * with the gyroscope, which many budget phones lack -- and those phones
 * usually still have an accelerometer and a magnetometer, which together
 * give the same heading, only noisier. Checking for the rotation vector
 * alone is what made the Qibla dial dead on such phones.
 */
@Composable
fun rememberCompass(): Compass {
    val context = LocalContext.current
    val sm = remember { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    val fused = remember {
        sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    }
    val accel = remember { sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    val mag = remember { sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) }
    val hasSensor = fused != null || (accel != null && mag != null)

    var heading by remember { mutableStateOf<Float?>(null) }
    var silent by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listeners = mutableListOf<SensorEventListener>()

        if (sm != null && fused != null) {
            val l = object : SensorEventListener {
                private val rotation = FloatArray(9)
                private val orientation = FloatArray(3)
                override fun onSensorChanged(event: SensorEvent) {
                    SensorManager.getRotationMatrixFromVector(rotation, event.values)
                    SensorManager.getOrientation(rotation, orientation)
                    val deg = Math.toDegrees(orientation[0].toDouble()).toFloat()
                    heading = (deg + 360f) % 360f
                }
                override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
            }
            sm.registerListener(l, fused, SensorManager.SENSOR_DELAY_UI)
            listeners += l
        } else if (sm != null && accel != null && mag != null) {
            val l = object : SensorEventListener {
                private val gravity = FloatArray(3)
                private val field = FloatArray(3)
                private var haveGravity = false
                private var haveField = false
                private val rotation = FloatArray(9)
                private val orientation = FloatArray(3)
                override fun onSensorChanged(event: SensorEvent) {
                    // Raw readings shake, so each vector is low-pass filtered.
                    // Filtering the vectors rather than the final angle means
                    // no special case where the heading wraps past north.
                    val isAccel = event.sensor.type == Sensor.TYPE_ACCELEROMETER
                    val v = if (isAccel) gravity else field
                    val first = if (isAccel) !haveGravity else !haveField
                    for (i in 0..2) {
                        v[i] = if (first) event.values[i]
                               else v[i] + 0.12f * (event.values[i] - v[i])
                    }
                    if (isAccel) haveGravity = true else haveField = true
                    if (!haveGravity || !haveField) return
                    if (!SensorManager.getRotationMatrix(rotation, null, gravity, field)) return
                    SensorManager.getOrientation(rotation, orientation)
                    val deg = Math.toDegrees(orientation[0].toDouble()).toFloat()
                    heading = (deg + 360f) % 360f
                }
                override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
            }
            sm.registerListener(l, accel, SensorManager.SENSOR_DELAY_UI)
            sm.registerListener(l, mag, SensorManager.SENSOR_DELAY_UI)
            listeners += l
        }

        onDispose { listeners.forEach { sm?.unregisterListener(it) } }
    }

    LaunchedEffect(hasSensor) {
        if (!hasSensor) return@LaunchedEffect
        kotlinx.coroutines.delay(3_000)
        if (heading == null) silent = true
    }
    return Compass(available = hasSensor && (heading != null || !silent), heading = heading)
}

@Composable
fun QiblaScreen(city: City, lang: Lang) {
    val S = LocalStr.current
    val qibla = remember(city) { Qibla.bearing(city) }
    val distance = remember(city) { Qibla.distanceKm(city) }

    // A compass reads magnetic north; the Qibla bearing is from TRUE north.
    // Without this correction the arrow is a couple of degrees out in Pakistan
    // and much further out elsewhere.
    val declination = remember(city) {
        GeomagneticField(
            city.lat.toFloat(), city.lon.toFloat(), 0f, System.currentTimeMillis()
        ).declination
    }

    val compass = rememberCompass()
    val trueHeading = compass.heading?.let { (it + declination + 360f) % 360f }
    val turn = trueHeading?.let { Qibla.turnFrom(it.toDouble(), qibla) }
    val aligned = turn != null && kotlin.math.abs(turn) <= 5.0

    var useGuide by remember { mutableStateOf(!compass.available) }
    LaunchedEffect(compass.available) {
        if (!compass.available) useGuide = true
    }
    if (useGuide || !compass.available) {
        QiblaGuide(city, lang, qibla, distance, compass.available) { useGuide = false }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SectionLabel("${S.qiblaFrom} ${Strings.cityName(lang, city.name)}")
        Heading("${Math.round(qibla)}°  ${Qibla.compassPoint(qibla)}", size = 35)
        Text("${S.fromTrueNorth}  ·  ${Math.round(distance)} ${S.kmToMakkah}",
            fontSize = 12.sp, color = MUTED)

        Spacer(Modifier.height(22.dp))

        if (trueHeading == null) {
            Box(Modifier.height(180.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = GREEN)
            }
        } else {
            CompassDial(trueHeading, qibla.toFloat(), aligned)
        }
        Spacer(Modifier.height(18.dp))

        when {
            aligned -> Box(
                Modifier
                    .clip(CircleShape)
                    .background(ACTIVE)
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            ) {
                Text(S.facingQibla, fontSize = 16.sp,
                    fontWeight = FontWeight.Bold, color = GREEN)
            }
            turn != null && turn > 0 ->
                Text("${S.turnRight} ${Math.round(turn)}°", fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold, color = GOLD)
            turn != null ->
                Text("${S.turnLeft} ${Math.round(-turn)}°", fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold, color = GOLD)
        }

        Spacer(Modifier.height(12.dp))
        FinderButton(lang)
        OutlinedButton(onClick = { useGuide = true }) {
            Glyph(R.drawable.ic_zuhr, 20, GREEN)
            Spacer(Modifier.width(8.dp))
            Text(S.pictureGuide)
        }
        Spacer(Modifier.height(14.dp))
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SectionLabel(S.accurateReading, R.drawable.ic_qibla)
                Spacer(Modifier.height(10.dp))
                Text(S.holdFlat, fontSize = 13.sp)
                Spacer(Modifier.height(5.dp))
                Text(S.awayFromMetal, fontSize = 13.sp)
                Spacer(Modifier.height(5.dp))
                Text(S.figureEight, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Text("${S.declinationNote} ${"%.1f".format(declination)}°.",
                    fontSize = 11.sp, color = MUTED)
            }
        }

        Spacer(Modifier.height(24.dp))
        Footer()
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
fun CompassDial(
    headingTrue: Float,
    qiblaBearing: Float,
    aligned: Boolean,
    simpleArrow: Boolean = false,
) {
    val needle = qiblaBearing - headingTrue
    val gold = GOLD
    val green = GREEN
    val face = CARD
    val centerFill = PAPER
    val ink = INK
    val marks = MUTED
    val north = RED
    val line = FAINT
    val type = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 14f
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
        }
    }
    // All coordinates are in a 320-unit square. The dial follows true north,
    // while the star remains fixed and the Kaaba tracks the bearing.
    Canvas(Modifier.widthIn(max = 312.dp).fillMaxWidth().aspectRatio(1f)) {
        val unit = size.minDimension / 320f
        withTransform({ scale(unit, unit, Offset.Zero) }) {
            val c = Offset(160f, 160f)
            drawCircle(face, 149f, c)
            drawCircle(line, 149f, c, style = Stroke(1f))
            drawCircle(gold.copy(alpha = .35f), 141f, c, style = Stroke(1f))
            rotate(-headingTrue, c) {
                repeat(120) { i ->
                    rotate(i * 3f, c) {
                        val major = i % 10 == 0
                        val len = if (major) 13f else if (i % 5 == 0) 9f else 4f
                        drawLine(if (major) gold else marks.copy(alpha = .65f),
                            Offset(160f, 25f), Offset(160f, 25f + len),
                            if (i % 5 == 0) 1.8f else 1.1f, StrokeCap.Round)
                        if (!simpleArrow && i % 30 == 0) {
                            type.color = (if (i == 0) north else ink).toArgb()
                            drawContext.canvas.nativeCanvas.drawText("NESW"[i / 30].toString(), 160f, 56f, type)
                        }
                    }
                }
            }
            drawCircle(centerFill, 89f, c)
            drawCircle(line, 89f, c, style = Stroke(1f))
            val petal = Path().apply {
                moveTo(160f, 78f)
                lineTo(192f, 147f)
                lineTo(160f, 166f)
                lineTo(128f, 147f)
                close()
            }
            repeat(8) { i ->
                rotate(45f * i, c) { drawPath(petal, gold.copy(alpha = .24f), style = Stroke(1f)) }
            }
            rotate(needle, c) {
                if (simpleArrow) {
                    // One unmistakable arrowhead, with no opposing compass tail.
                    val arrow = if (aligned) green else gold
                    drawLine(arrow, c, Offset(160f, 64f), 17f, StrokeCap.Round)
                    for (x in listOf(125f, 195f)) {
                        drawLine(arrow, Offset(x, 100f), Offset(160f, 63f), 17f, StrokeCap.Round)
                    }
                } else {
                    val tip = Path().apply {
                        moveTo(160f, 64f)
                        lineTo(143f, 160f)
                        lineTo(177f, 160f)
                        close()
                    }
                    drawPath(tip, gold)
                    drawPath(Path().apply {
                        moveTo(160f, 64f)
                        lineTo(143f, 160f)
                        lineTo(160f, 160f)
                        close()
                    }, Color.White.copy(alpha = .37f))
                    drawPath(Path().apply {
                        moveTo(143f, 160f)
                        lineTo(177f, 160f)
                        lineTo(160f, 232f)
                        close()
                    }, green)
                }
                val marker = Offset(160f, 21f)
                drawCircle(centerFill, 19f, marker)
                drawCircle(Color(0xFFFFD18B), 16f, marker)
                rotate(-needle, marker) {
                    val cube = Path().apply {
                        moveTo(150f, 15f)
                        lineTo(159f, 12f)
                        lineTo(170f, 15f)
                        lineTo(170f, 26f)
                        lineTo(161f, 30f)
                        lineTo(150f, 26f)
                        close()
                    }
                    drawPath(cube, Color(0xFF112320))
                    val edge = Color(0xFFFFD18B)
                    drawLine(edge, Offset(150f, 18f), Offset(161f, 22f), 1.5f)
                    drawLine(edge, Offset(161f, 22f), Offset(170f, 18f), 1.5f)
                    drawLine(edge, Offset(161f, 18f), Offset(161f, 30f), 1.5f)
                }
            }
            drawCircle(centerFill, 13f, c)
            drawCircle(if (aligned) green else gold, 13f, c, style = Stroke(3f))
            drawCircle(gold, 5f, c)
        }
    }
}

/**
 * Past days as a calendar, so a prayer can be marked once it has actually
 * been made up.
 *
 * A qaza prayer is still owed and still prayed. Without this the streak
 * punishes someone permanently for one late Fajr, which is the opposite of
 * what a streak is for.
 *
 * A calendar rather than a list because a month is the unit people think in:
 * the gaps in a streak are visible as gaps, and reaching back three weeks is
 * two taps instead of a long scroll. Future days are drawn but not tappable —
 * marking tomorrow's Fajr as prayed should not be possible.
 */
@Composable
fun CalendarDialog(
    prefs: android.content.SharedPreferences,
    /** The day the app currently considers "today" — Fajr to Fajr. */
    prayerDay: LocalDate,
    /** Minutes into [prayerDay], used to tell which prayers have started. */
    dayMinutes: Int,
    city: City,
    settings: Settings,
    lang: Lang,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val S = LocalStr.current
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(prayerDay.withDayOfMonth(1)) }
    var selected by remember { mutableStateOf<LocalDate?>(prayerDay) }

    FullPage(S.pastDays, onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Panel(Modifier.fillMaxWidth()) {
                val streak = remember(prayerDay, version) {
                    streakSummary(prayerDay.year, prayerDay.monthValue, prayerDay.dayOfMonth) { y, m, d ->
                        Tracker.isDayComplete(Prefs.readDone(prefs, y, m, d))
                    }
                }
                Row(Modifier.fillMaxWidth().background(ACTIVE).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Glyph(R.drawable.ic_history, 28, GREEN)
                    Column(Modifier.weight(1f)) {
                        Text(S.streak, fontSize = 11.sp, color = MUTED)
                        Heading("${streak.current} ${if (streak.current == 1) S.day else S.days}")
                    }
                    Column {
                        Text(S.longest, fontSize = 11.sp, color = MUTED)
                        Heading("${streak.best} ${if (streak.best == 1) S.day else S.days}")
                    }
                }
                // --- month header ------------------------------------------
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { shown = shown.minusMonths(1) }) {
                        Glyph(R.drawable.ic_left, 20, GREEN, Strings.monthName(lang, shown.minusMonths(1).monthValue))
                    }
                    Text(
                        "${Strings.monthName(lang, shown.monthValue)} ${shown.year}",
                        Modifier.weight(1f),
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    // Never page past the current month: there is nothing
                    // there to mark.
                    val canGoForward = shown.isBefore(prayerDay.withDayOfMonth(1))
                    TextButton(
                        onClick = { if (canGoForward) shown = shown.plusMonths(1) },
                        enabled = canGoForward,
                    ) {
                        Glyph(R.drawable.ic_right, 20, if (canGoForward) GREEN else FAINT2,
                            Strings.monthName(lang, shown.plusMonths(1).monthValue))
                    }
                }

                Spacer(Modifier.height(4.dp))

                // --- weekday header, Sunday first --------------------------
                Row(Modifier.fillMaxWidth()) {
                    for (i in 0..6) {
                        Text(
                            Strings.weekdayShort(lang, i),
                            Modifier.weight(1f),
                            fontSize = 10.sp, color = MUTED,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                // --- the grid ----------------------------------------------
                // dayOfWeek.value counts Monday as 1; %7 turns that into a
                // Sunday-first column index, which is how calendars are
                // printed in Pakistan.
                val lead = shown.dayOfWeek.value % 7
                val length = shown.lengthOfMonth()
                val cells = lead + length
                val weeks = (cells + 6) / 7

                for (w in 0 until weeks) {
                    Row(Modifier.fillMaxWidth()) {
                        for (c in 0..6) {
                            val index = w * 7 + c
                            val dayNumber = index - lead + 1
                            if (dayNumber < 1 || dayNumber > length) {
                                Spacer(Modifier.weight(1f).height(44.dp))
                            } else {
                                val date = shown.withDayOfMonth(dayNumber)
                                val future = date.isAfter(prayerDay)
                                val count = run {
                                    version   // read so a write recomposes the grid
                                    Tracker.completedCount(
                                        Prefs.readDone(prefs, date.year,
                                            date.monthValue, date.dayOfMonth)
                                    )
                                }
                                DayCell(
                                    modifier = Modifier.weight(1f),
                                    day = dayNumber,
                                    count = count,
                                    isToday = date == prayerDay,
                                    isSelected = date == selected,
                                    future = future,
                                    onClick = { if (!future) selected = date },
                                )
                            }
                        }
                    }
                }

            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text(S.pastDaysHelp, fontSize = 11.sp, color = MUTED)
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = FAINT)
                Spacer(Modifier.height(8.dp))

                // --- the selected day's prayers ----------------------------
                val d = selected
                if (d == null) {
                    Text(S.pickADate, fontSize = 13.sp, color = MUTED)
                } else {
                    val doneSet = run {
                        version
                        Prefs.readDone(prefs, d.year, d.monthValue, d.dayOfMonth)
                    }
                    Text(
                        "${Strings.weekdayShort(lang, d.dayOfWeek.value % 7)} " +
                            "${d.dayOfMonth} ${Strings.monthName(lang, d.monthValue)} " +
                            (if (d == prayerDay) "· ${S.today}" else ""),
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GOLD,
                    )
                    Spacer(Modifier.height(4.dp))

                    // On any earlier day every prayer has been and gone, so
                    // all five can be marked. On the day still in progress,
                    // only the ones whose azan has been called can.
                    val liveTimes =
                        if (d == prayerDay) remember(city, settings, d) {
                            PrayerTimes.forDate(
                                d.year, d.monthValue, d.dayOfMonth, city, settings)
                        } else null

                    Tracker.FARD.forEach { name ->
                        val on = doneSet.contains(name)
                        val start = liveTimes?.list()?.firstOrNull { it.first == name }?.second
                        val markable = start == null || Tracker.hasStarted(dayMinutes, start)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(R12)
                                .toggleable(value = on, enabled = markable, role = Role.Checkbox) {
                                    val next = if (on) doneSet - name else doneSet + name
                                    Prefs.writeDone(prefs, d.year, d.monthValue,
                                        d.dayOfMonth, next)
                                    version++
                                    onChanged()
                                    runCatching { NamazWidget.refresh(ctx) }
                                }
                                .alpha(if (markable) 1f else 0.45f)
                                .heightIn(min = 48.dp).padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Mark(on, FAINT2)
                            Spacer(Modifier.width(10.dp))
                            Text(Strings.prayerName(lang, name), fontSize = 14.sp,
                                color = if (on) GREEN else Color.Unspecified)
                        }
                    }
                }
            }
        }
    }
}

/**
 * One square in the calendar. The fill says how the day went at a glance:
 * green for all five, gold for a partial day, nothing for a blank one.
 */
@Composable
private fun DayCell(
    modifier: Modifier,
    day: Int,
    count: Int,
    isToday: Boolean,
    isSelected: Boolean,
    future: Boolean,
    onClick: () -> Unit,
) {
    val fill = when {
        future -> Color.Transparent
        count == 5 -> ACTIVE
        count > 0 -> GOLD.copy(alpha = .14f)
        else -> PAPER
    }
    val edge = when {
        isSelected -> GOLD
        isToday -> GREEN
        else -> Color.Transparent
    }

    Box(
        modifier
            .heightIn(min = 44.dp)
            .padding(2.dp)
            .clip(R12)
            .background(fill)
            .border(BorderStroke(if (isSelected) 2.dp else 1.dp, edge), R12)
            .clickable(enabled = !future) { onClick() }
            .alpha(if (future) 0.28f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "$day",
                fontSize = 13.sp,
                fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    count == 5 -> GREEN
                    isToday -> GOLD
                    else -> Color.Unspecified
                },
            )
            if (!future && count in 1..4) {
                Text("$count", fontSize = 8.sp, color = GOLD)
            }
        }
    }
}

@Composable
fun UpdateDialog(decision: UpdateDecision, onDismiss: () -> Unit) {
    val S = LocalStr.current
    val context = LocalContext.current
    val info = decision.info ?: return
    val forced = decision.action == UpdateAction.REQUIRED
    val prefs = remember { Prefs.get(context) }
    val scope = rememberCoroutineScope()

    // The APK starts downloading the moment the dialog opens, so by the time
    // someone has read the notes, Install is usually ready to tap.
    var file by remember(info) { mutableStateOf<java.io.File?>(null) }
    var progress by remember(info) { mutableFloatStateOf(0f) }
    var downloading by remember(info) { mutableStateOf(true) }
    var installing by remember { mutableStateOf(false) }
    var canInstall by remember { mutableStateOf(SelfUpdate.canInstall(context)) }
    // Android refused this version before, or it cannot be downloaded: the
    // browser download, which is how every update used to work, still does.
    var failed by remember(info) {
        mutableStateOf(Prefs.installFailedVersion(prefs) >= info.latestVersionCode)
    }

    LaunchedEffect(info) {
        if (failed) { downloading = false; return@LaunchedEffect }
        val f = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            SelfUpdate.download(context, info) { p -> progress = p }
        }
        file = f
        downloading = false
        if (f == null) failed = true
    }

    // Back from Android's "Install unknown apps" setting, or from its install
    // screen after pressing Cancel.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canInstall = SelfUpdate.canInstall(context)
        installing = false
        if (Prefs.installFailedVersion(prefs) >= info.latestVersionCode) failed = true
    }

    AlertDialog(
        // A forced update cannot be dismissed by tapping away or pressing back.
        onDismissRequest = { if (!forced) onDismiss() },
        confirmButton = {
            val f = file
            when {
                failed -> TextButton(onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl)))
                    }
                }) { Text(S.downloadInBrowser, color = GOLD, fontWeight = FontWeight.Bold) }

                downloading || f == null -> TextButton(onClick = {}, enabled = false) {
                    Text("${S.downloading} ${Math.round(progress * 100)}%")
                }

                !canInstall -> TextButton(onClick = {
                    runCatching { context.startActivity(SelfUpdate.permissionIntent(context)) }
                }) { Text(S.allowInstalls, color = GOLD, fontWeight = FontWeight.Bold) }

                installing -> TextButton(onClick = {}, enabled = false) { Text(S.installing) }

                else -> TextButton(onClick = {
                    installing = true
                    scope.launch {
                        val apk = f ?: return@launch
                        val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            SelfUpdate.install(context, apk, info, interactive = true)
                        }
                        if (!ok) { installing = false; failed = true }
                    }
                }) { Text(S.installUpdate, color = GOLD, fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = {
            if (!forced) TextButton(onClick = onDismiss) { Text(S.later) }
        },
        title = {
            Text(if (forced) S.updateRequired else S.updateAvailable, fontSize = 17.sp)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (forced) {
                    Text(S.updateBlockedNote, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                }
                Text(info.latestVersionName, fontSize = 20.sp,
                    fontWeight = FontWeight.Bold, color = GOLD)
                if (info.notes.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(info.notes, fontSize = 13.sp)
                }
                when {
                    failed -> {
                        Spacer(Modifier.height(10.dp))
                        Text(S.updateFailed, fontSize = 12.sp, color = AMBER)
                    }
                    downloading -> {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = GOLD,
                        )
                    }
                    !canInstall -> {
                        Spacer(Modifier.height(10.dp))
                        Text(S.allowInstallsHelp, fontSize = 12.sp, color = MUTED)
                    }
                }
            }
        },
    )
}

// --- streak backup -----------------------------------------------------------

/**
 * Start Google's sign-in for Drive backup. Returns the function to call from
 * a button. [onToken] gets an access token. [onFail] gets Google's status
 * code when there is one (10 = Google does not recognise this app: package
 * name or SHA-1 not registered; 7 = no connection), or null when Google's
 * screen closed without saying why.
 *
 * Only an explicit "cancelled" from Google is treated as the user backing
 * out. Everything else is reported, because a sign-in that silently vanishes
 * after picking an account is exactly what a setup mistake looks like.
 */
@Composable
fun rememberDriveSignIn(onToken: (String) -> Unit, onFail: (Int?, String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    fun codeOf(e: Throwable) =
        (e as? com.google.android.gms.common.api.ApiException)?.statusCode

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        val data = res.data
        if (data == null) {
            // Closed with nothing to read: either the user backed out or
            // Google gave up. Say so either way; it costs one line of text.
            onFail(null, null)
            return@rememberLauncherForActivityResult
        }
        runCatching {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
        }.onSuccess { r ->
            r.accessToken?.let(onToken) ?: onFail(null, null)
        }.onFailure { e ->
            val code = codeOf(e)
            if (code != com.google.android.gms.common.api.CommonStatusCodes.CANCELED) onFail(code, e.message)
        }
    }
    return {
        runCatching {
            Identity.getAuthorizationClient(context).authorize(DriveBackup.request())
                .addOnSuccessListener { r ->
                    val pi = r.pendingIntent
                    if (r.hasResolution() && pi != null) {
                        runCatching {
                            launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                        }.onFailure { onFail(null, null) }
                    } else {
                        r.accessToken?.let(onToken) ?: onFail(null, null)
                    }
                }
                .addOnFailureListener { e -> onFail(codeOf(e), e.message) }
        }.onFailure { e -> onFail(codeOf(e), e.message) }
    }
}

/** "29 Sep, 4:05 PM" in Pakistan time. */
private fun backupTime(millis: Long): String =
    java.time.Instant.ofEpochMilli(millis).atZone(PK)
        .format(java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a", java.util.Locale.ENGLISH))

/**
 * Everything about keeping streaks safe, in one place: what Android's own
 * backup is doing, and the optional Drive backup with its controls.
 *
 * Nothing here happens without a tap. The dialog explains, and the person
 * decides -- including deciding never to be asked again ([onNever]).
 *
 * [onRestored] is called after a sync that changed days on this phone, so the
 * screens behind can re-read them.
 */
@Composable
fun BackupDialog(
    prefs: android.content.SharedPreferences,
    onRestored: () -> Unit,
    onNever: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val S = LocalStr.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val androidBackup = remember { DriveBackup.androidBackupOn(context) }
    val driveAvailable = remember { DriveBackup.available(context) }
    var on by remember { mutableStateOf(Prefs.driveBackupOn(prefs)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var last by remember { mutableLongStateOf(Prefs.lastBackup(prefs)) }
    var account by remember { mutableStateOf(Prefs.backupAccount(prefs)) }
    var needsSignIn by remember { mutableStateOf(Prefs.backupNeedsSignIn(prefs)) }

    fun afterSync(outcome: DriveBackup.Outcome) {
        busy = false
        if (outcome.ok) {
            on = true
            needsSignIn = false
            Prefs.setDriveBackupOn(prefs, true)
            BackupJob.ensureDaily(context)
            last = Prefs.lastBackup(prefs)
            account = Prefs.backupAccount(prefs)
            message = if (outcome.restoredDays > 0)
                "${outcome.restoredDays} ${S.restoredDays}" else null
            messageIsError = false
            onRestored()
        } else {
            // Signed in, but Drive said no. The detail ("list failed: 403")
            // is what tells the developer the Drive API is not enabled.
            message = S.backupSaveFailed + (outcome.detail?.let { " ($it)" } ?: "")
            messageIsError = true
        }
    }

    val signIn = rememberDriveSignIn(
        onToken = { token ->
            busy = true
            message = null
            scope.launch {
                val outcome = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    DriveBackup.sync(context, token)
                }
                afterSync(outcome)
            }
        },
        onFail = { code, detail ->
            busy = false
            messageIsError = true
            // "Unregistered" (and error 10) both mean this package + SHA-1
            // is not on an Android OAuth client. Printing the real values
            // turns a guessing game into a copy and paste.
            val unregistered = code == com.google.android.gms.common.api.CommonStatusCodes.DEVELOPER_ERROR ||
                detail?.contains("UNREGISTERED", ignoreCase = true) == true
            val identity = if (unregistered)
                "\n\nPackage: ${context.packageName}\nSHA-1: ${DriveBackup.signingSha1(context) ?: "?"}"
            else ""
            message = when (code) {
                null -> S.signInNotFinished
                com.google.android.gms.common.api.CommonStatusCodes.NETWORK_ERROR -> S.signInFailed
                com.google.android.gms.common.api.CommonStatusCodes.DEVELOPER_ERROR ->
                    "${S.signInSetup} (${S.errorCode} 10)"
                // Google's own text says what "error 8" actually means,
                // which the bare code does not.
                else -> "${S.signInError} (${S.errorCode} $code)" +
                    (detail?.let { "\n$it" } ?: "")
            } + identity
        },
    )

    fun turnOff(delete: Boolean) {
        busy = true
        scope.launch {
            Prefs.setDriveBackupOn(prefs, false)
            BackupJob.ensureDaily(context)
            val removed = !delete || kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                DriveBackup.silentToken(context)?.let { DriveBackup.deleteBackup(it) } == true
            }
            Prefs.setBackupAccount(prefs, null)
            on = false
            busy = false
            messageIsError = !removed
            message = if (removed) null else "Google Drive · " + S.signInFailed
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(S.close, color = GOLD) } },
        dismissButton = {
            if (onNever != null && !on) {
                TextButton(onClick = onNever) { Text(S.noThanks, color = MUTED) }
            }
        },
        title = { Text(S.backupTitle, fontSize = 17.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(S.backupIntro, fontSize = 13.sp)

                // --- Android's own backup --------------------------------
                Spacer(Modifier.height(16.dp))
                SectionLabel(S.androidBackupTitle)
                Text(
                    when (androidBackup) {
                        true -> "✓  ${S.androidBackupOn}"
                        false -> S.androidBackupOff
                        null -> S.androidBackupUnknown
                    },
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    color = when (androidBackup) { true -> GREEN; false -> AMBER; null -> MUTED },
                )
                Spacer(Modifier.height(4.dp))
                Text(S.androidBackupHelp, fontSize = 12.sp, color = MUTED)
                if (androidBackup != true) {
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(android.provider.Settings.ACTION_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }, contentPadding = PaddingValues(0.dp)) {
                        Text(S.openSettings, color = GOLD, fontSize = 13.sp)
                    }
                }

                // --- Google Drive ----------------------------------------
                Spacer(Modifier.height(14.dp))
                SectionLabel(S.driveTitle)
                when {
                    busy -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            Modifier.size(16.dp), strokeWidth = 2.dp, color = GOLD)
                        Spacer(Modifier.width(10.dp))
                        Text(S.backingUp, fontSize = 13.sp)
                    }

                    on -> {
                        Text(
                            "✓  ${S.backedUpTo} ${account ?: "Google Drive"}",
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GREEN,
                        )
                        Text(
                            "${S.lastBackup}: ${if (last > 0) backupTime(last) else "—"}",
                            fontSize = 12.sp, color = MUTED,
                        )
                        Text(S.driveHelp, fontSize = 12.sp, color = MUTED)
                        if (needsSignIn) {
                            Spacer(Modifier.height(6.dp))
                            Text(S.signInAgain, fontSize = 12.sp, color = AMBER)
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = signIn,
                            border = BorderStroke(1.dp, GOLD_DIM),
                        ) { Text(if (needsSignIn) S.signInGoogle else S.backupNow, color = GOLD) }
                        TextButton(onClick = { turnOff(delete = false) },
                            contentPadding = PaddingValues(0.dp)) {
                            Text(S.turnOff, color = MUTED, fontSize = 13.sp)
                        }
                        TextButton(onClick = { turnOff(delete = true) },
                            contentPadding = PaddingValues(0.dp)) {
                            Text(S.turnOffDelete, color = RED, fontSize = 13.sp)
                        }
                    }

                    !driveAvailable -> Text(S.driveUnavailable, fontSize = 12.sp, color = AMBER)

                    else -> {
                        Text(S.driveHelp, fontSize = 12.sp, color = MUTED)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = signIn,
                            border = BorderStroke(1.dp, GOLD_DIM),
                        ) { Text(S.signInGoogle, color = GOLD) }
                    }
                }
                message?.let {
                    Spacer(Modifier.height(8.dp))
                    // Selectable, so an error's SHA-1 can be copied, not retyped.
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(it, fontSize = 12.sp,
                            color = if (messageIsError) AMBER else GREEN)
                    }
                }
            }
        },
    )
}

/**
 * The one-time "keep your streaks safe" card. Shown only when Android's own
 * backup is off or cannot be confirmed, Drive backup is not on, and there is
 * something worth keeping -- a few days of marked prayers -- so a brand-new
 * user is not greeted with it.
 */
@Composable
private fun BackupNudge(onOpen: () -> Unit, onNotNow: () -> Unit) {
    val S = LocalStr.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 10.dp)
            .clip(R16)
            .background(CARD)
            .border(BorderStroke(1.dp, STROKE), R16)
            .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(S.nudgeText, Modifier.weight(1f), fontSize = 12.5.sp)
        TextButton(onClick = onNotNow) { Text(S.notNow, color = MUTED, fontSize = 12.sp) }
        TextButton(onClick = onOpen) {
            Text(S.nudgeAction, color = GOLD, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}


/**
 * The first launch, and only the first.
 *
 * Asked once because the answer almost never changes: people pray where they
 * live. Asking every launch would be noise, and guessing silently would be
 * worse -- a wrong city is wrong by ten or twenty minutes, which is a missed
 * prayer rather than a cosmetic error.
 *
 * Location is offered first because it is one tap, but the list is offered
 * beside it, not behind it. Someone who does not want to grant location — or
 * whose phone simply cannot get a fix indoors — should not have to refuse a
 * system dialog before they are allowed to use the app. Every failure path
 * ends at the same list.
 *
 * There is no way to dismiss this without choosing. Prayer times are
 * meaningless without a place, so a "skip" would only produce an app quietly
 * showing Islamabad's times to someone in Karachi.
 */
@Composable
fun WelcomeDialog(lang: Lang, onDone: (City) -> Unit) {
    val S = LocalStr.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var picking by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun locate() {
        locating = true
        problem = null
        scope.launch {
            when (val r = LocationFinder.findCity(context)) {
                is LocationFinder.Result.Found -> onDone(r.city)
                is LocationFinder.Result.TooFar -> {
                    locating = false
                    problem = S.locationTooFar
                    picking = true
                }
                LocationFinder.Result.Unavailable -> {
                    locating = false
                    problem = S.locationFailed
                    picking = true
                }
            }
        }
    }

    val askLocation = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        // A refusal is not a dead end: it just means choosing from the list,
        // which is what the second button does anyway.
        if (granted) locate() else picking = true
    }

    if (picking) {
        CityPicker(
            lang,
            onPick = { onDone(it) },
            // Backing out of the list returns to the welcome screen rather
            // than into an app with no city set.
            onDismiss = { picking = false },
        )
        return
    }

    val sky = themeColor(R.color.sky)
    Column(Modifier.fillMaxSize().background(sky).statusBarsPadding().background(PAPER)
        .navigationBarsPadding().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().background(sky)) {
            Box(Modifier.fillMaxWidth().height(210.dp).align(Alignment.BottomCenter)) {
                Landscape(Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to sky, .44f to Color.Transparent)))
            }
            Column(Modifier.fillMaxWidth().padding(top = 30.dp, bottom = 195.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                BrandIcon(88.dp)
                Spacer(Modifier.height(15.dp))
                Heading(S.appName, size = 28)
            }
        }
        Column(Modifier.widthIn(max = 540.dp).fillMaxWidth().padding(23.dp)) {
            Heading(S.welcomeTitle, size = 25)
            Spacer(Modifier.height(12.dp))
            Text(S.welcomeBody, fontSize = 15.sp, color = MUTED, lineHeight = 23.sp)
            Spacer(Modifier.height(22.dp))
            if (locating) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(S.finding)
                }
            } else {
                Button(onClick = {
                    if (LocationFinder.hasPermission(context)) locate()
                    else askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = R16) {
                    Glyph(R.drawable.ic_target, 20)
                    Spacer(Modifier.width(10.dp))
                    Text(S.useMyLocation)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { picking = true }, shape = R16, border = BorderStroke(1.dp, FAINT2),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Glyph(R.drawable.ic_pin, 19)
                    Spacer(Modifier.width(10.dp))
                    Text(S.chooseMyCity)
                }
            }
            problem?.let { Text(it, Modifier.padding(top = 10.dp), fontSize = 13.sp, color = AMBER) }
            Text("${S.locationPrivacy} ${S.changeAnyTime}", Modifier.padding(top = 20.dp),
                textAlign = TextAlign.Center, color = MUTED, fontSize = 12.sp)
        }
    }
}

@Composable
private fun BrandIcon(size: Dp) {
    // Adaptive launcher masks crop their layers. Draw the complete artwork
    // inside our own frame instead, with the active in-app palette.
    val themedContext = LocalPaletteContext.current
    val art = remember(themedContext) {
        listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground).map { id ->
            requireNotNull(ContextCompat.getDrawable(themedContext, id)).toBitmap().asImageBitmap()
        }
    }
    Box(Modifier.size(size).clip(R12)) {
        art.forEach { bitmap ->
            Image(bitmap, contentDescription = null, modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Fit)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FullPage(
    title: String, onDismiss: () -> Unit,
    action: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(Modifier.fillMaxSize(), color = PAPER, contentColor = INK) {
            // Measure the scroll viewport inside the system bars, even while
            // the navigation bar is temporarily hidden. safeDrawing includes the IME.
            val safeArea = WindowInsets.safeDrawing.union(WindowInsets.navigationBarsIgnoringVisibility)
            Box(Modifier.fillMaxSize().windowInsetsPadding(safeArea), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 620.dp).fillMaxSize().padding(horizontal = 18.dp)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) {
                            Glyph(R.drawable.ic_left, 22, label = LocalStr.current.close)
                        }
                        Heading(title, Modifier.weight(1f).padding(horizontal = 8.dp), 24)
                        action()
                    }
                    content()
                }
            }
        }
    }
}

@Composable
fun CityPicker(lang: Lang, onPick: (City) -> Unit, onDismiss: () -> Unit) {
    val S = LocalStr.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var locating by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val results = remember(query, lang) {
        if (lang.rtl && query.isNotBlank()) {
            (Cities.search(query) + Cities.all.filter {
                Strings.cityName(lang, it.name).contains(query.trim())
            }).distinct()
        } else Cities.search(query)
    }

    val askLocation = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) { problem = S.locationFailed; return@rememberLauncherForActivityResult }
        locating = true
        scope.launch {
            when (val r = LocationFinder.findCity(context)) {
                is LocationFinder.Result.Found -> onPick(r.city)
                is LocationFinder.Result.TooFar -> { locating = false; problem = S.locationTooFar }
                LocationFinder.Result.Unavailable -> { locating = false; problem = S.locationFailed }
            }
        }
    }

    FullPage(S.chooseCity, onDismiss) {
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text(S.searchCity) }, leadingIcon = { Glyph(R.drawable.ic_search, 20) },
            singleLine = true, modifier = Modifier.fillMaxWidth(), shape = R16,
        )
        LazyColumn(Modifier.weight(1f)) {
            item {
                TextButton(modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    onClick = {
                        problem = null
                        if (LocationFinder.hasPermission(context)) {
                            locating = true
                            scope.launch {
                                when (val r = LocationFinder.findCity(context)) {
                                    is LocationFinder.Result.Found -> onPick(r.city)
                                    is LocationFinder.Result.TooFar -> {
                                        locating = false; problem = S.locationTooFar
                                    }
                                    LocationFinder.Result.Unavailable -> {
                                        locating = false; problem = S.locationFailed
                                    }
                                }
                            }
                        } else {
                            askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }
                    },
                    enabled = !locating,
                ) {
                    Glyph(R.drawable.ic_target, 20, GOLD)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (locating) S.finding else S.detectCity,
                        color = GOLD, fontSize = 13.sp,
                    )
                }
                problem?.let {
                    Text(it, fontSize = 11.5.sp, color = AMBER)
                    Spacer(Modifier.height(4.dp))
                }
            }
            items(results) { c ->
                Row(
                    Modifier.fillMaxWidth().background(CARD).clickable { onPick(c) }
                        .padding(16.dp)
                ) {
                    Text(Strings.cityName(lang, c.name), Modifier.weight(1f),
                        fontSize = 15.sp)
                    Text(Strings.provinceName(lang, c.province), fontSize = 12.sp,
                        color = MUTED)
                }
                HorizontalDivider(color = FAINT)
            }
            if (results.isEmpty()) {
                item {
                    Text(S.noCityMatched,
                        Modifier.padding(vertical = 16.dp),
                        fontSize = 13.sp, color = MUTED)
                }
            }
        }
    }
}

@Composable
fun SettingsDialog(
    current: Settings,
    currentLang: Lang,
    prefs: android.content.SharedPreferences,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    onSave: (Settings, Lang) -> Unit,
    onDismiss: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenReading: () -> Unit,
    lastCheck: UpdateDecision?,
    onCheckForUpdates: () -> Unit,
) {
    val S = LocalStr.current
    val context = LocalContext.current
    var method by remember { mutableStateOf(current.method) }
    var asr by remember { mutableStateOf(current.asr) }
    var lang by remember { mutableStateOf(currentLang) }
    var notifyPrayer by remember { mutableStateOf(Prefs.prayerAlerts(prefs)) }
    var notifyQaza by remember { mutableStateOf(Prefs.qazaAlerts(prefs)) }

    val blocked = !Notifications.allowed(context)

    FullPage(S.settings, onDismiss, action = {
        Button(onClick = {
            Prefs.setPrayerAlerts(prefs, notifyPrayer)
            Prefs.setQazaAlerts(prefs, notifyQaza)
            onSave(current.copy(method = method, asr = asr), lang)
            // The switches only take effect once the alarms are redrawn.
            runCatching { Scheduler.armAll(context) }
        }, shape = R16) { Text(S.save) }
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SectionLabel(S.language, R.drawable.ic_book)
            Row(Modifier.fillMaxWidth().background(CARD, R16).padding(5.dp)) {
                Lang.entries.forEach { l ->
                    val on = lang == l
                    Box(Modifier.weight(1f).clip(R12).background(if (on) GREEN else Color.Transparent)
                        .selectable(on, role = Role.RadioButton) { lang = l }.heightIn(min = 44.dp),
                        contentAlignment = Alignment.Center) {
                        Text(l.label, fontFamily = if (l.rtl) Urdu else Sans,
                            fontWeight = FontWeight.SemiBold, color = if (on) MaterialTheme.colorScheme.onPrimary else INK)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            SectionLabel(S.appearance)
            Panel(Modifier.fillMaxWidth().selectableGroup()) {
                ThemeMode.entries.forEachIndexed { index, mode ->
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = FAINT)
                    val label = when (mode) {
                        ThemeMode.SYSTEM -> S.themeDefault
                        ThemeMode.LIGHT -> S.themeLight
                        ThemeMode.DARK -> S.themeDark
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(themeMode == mode, role = Role.RadioButton) { onThemeChange(mode) }
                            .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = themeMode == mode, onClick = null)
                        Column(Modifier.weight(1f)) {
                            Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            if (mode == ThemeMode.SYSTEM) Text(S.themeDefaultHelp, fontSize = 12.sp, color = MUTED)
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            SectionLabel(S.notifications, R.drawable.ic_sound)
            Column(Modifier.fillMaxWidth().background(CARD, R20).padding(16.dp)) {
                if (blocked) {
                    // Every switch below is dead until Android's own
                    // permission is granted, so say so rather than letting
                    // someone turn them all on and wonder why nothing arrives.
                    Text(
                        "${S.allowNotifications}. ${S.allowNotificationsHelp}",
                        fontSize = 11.5.sp, color = AMBER,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                SwitchRow(S.notifyPrayer, S.notifyPrayerHelp, notifyPrayer) {
                    notifyPrayer = it
                }
                HorizontalDivider(color = FAINT)
                SwitchRow(S.notifyQaza, S.notifyQazaHelp, notifyQaza) { notifyQaza = it }
                Spacer(Modifier.height(4.dp))
                Text(S.exactAlarmsNote, fontSize = 12.sp, color = MUTED)

            }
            Spacer(Modifier.height(18.dp))
            SectionLabel(S.calculation, R.drawable.ic_zuhr)
            Column(Modifier.fillMaxWidth().background(CARD, R20).padding(16.dp)) {
                SectionLabel(S.asrMethod)
                AsrMethod.entries.forEach { a ->
                    Row(
                        Modifier.fillMaxWidth().selectable(asr == a) { asr = a }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = asr == a, onClick = null, modifier = Modifier.padding(10.dp))
                        Text(a.label, fontSize = 14.sp)
                    }
                }
                Text(S.asrNote, fontSize = 12.sp, color = MUTED)

                Spacer(Modifier.height(14.dp))
                SectionLabel(S.fajrIshaAngles)
                CalcMethod.entries.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().selectable(method == m) { method = m }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = method == m, onClick = null, modifier = Modifier.padding(10.dp))
                        Text(m.label, fontSize = 13.sp)
                    }
                }
                Text(S.methodNote, fontSize = 12.sp, color = MUTED)
            }
            Spacer(Modifier.height(18.dp))
            SectionLabel(S.tabQuran, R.drawable.ic_book)
            LibraryRow(currentLang.l("Reading settings", "مطالعے کی ترتیبات"),
                currentLang.l("Translation, Tafseer, fonts and search", "ترجمہ، تفسیر، فونٹ اور تلاش"),
                onClick = onOpenReading)
            Spacer(Modifier.height(18.dp))
            SectionLabel(S.backupSection, R.drawable.ic_cloud)
            Panel(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenBackup() }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        val on = Prefs.driveBackupOn(prefs)
                        Text(
                            if (on) "✓  ${S.backedUpTo} Google Drive" else S.backupOff,
                            fontSize = 14.sp,
                            color = if (on) GREEN else Color.Unspecified,
                        )
                        Text(S.backupTitle, fontSize = 12.sp, color = MUTED)
                    }
                    Glyph(R.drawable.ic_right, 20, GREEN)
                }
            }
            Spacer(Modifier.height(18.dp))
            AppUpdateSection(lastCheck, onCheckForUpdates)
            Spacer(Modifier.height(30.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BrandIcon(48.dp)
                Text(S.appName, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun AppUpdateSection(result: UpdateDecision?, onCheck: () -> Unit) {
    val S = LocalStr.current
    val context = LocalContext.current
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }
    val checking = result == null
    val available = result != null && result.action != UpdateAction.NONE
    val failed = result != null && result.info == null
    // A cached response can arrive before the spinner has drawn a frame.
    var tapped by remember { mutableStateOf(false) }
    LaunchedEffect(tapped, checking) {
        if (tapped && !checking) {
            kotlinx.coroutines.delay(2500)
            tapped = false
        }
    }
    val confirmed = tapped && !checking && !failed && !available
    SectionLabel(S.appUpdates, R.drawable.ic_update)
    Panel(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
                .clickable(enabled = !checking, role = Role.Button) {
                    tapped = !available
                    onCheck()
                }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                val title = when {
                    checking -> S.checkingForUpdates
                    available -> "${S.updateAvailable} · ${result?.info?.latestVersionName}"
                    confirmed -> S.upToDate
                    else -> S.checkForUpdates
                }
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    color = if (confirmed) GREEN else INK)
                val status = when {
                    failed -> S.updateCheckFailed
                    checking || available || confirmed -> null
                    else -> S.upToDate
                }
                val installed = version?.let { "${S.currentVersion} $it" }
                Text(listOfNotNull(installed, status).joinToString(" · "),
                    fontSize = 12.sp, color = if (failed) AMBER else MUTED)
            }
            if (checking) {
                CircularProgressIndicator(Modifier.size(20.dp), color = GREEN, strokeWidth = 2.dp)
            } else if (confirmed) {
                Glyph(R.drawable.ic_check, 22, GREEN)
            } else {
                Glyph(if (available) R.drawable.ic_right else R.drawable.ic_update, 20, GREEN)
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, icon: Int? = null, color: Color = GREEN) {
    Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (icon != null) Glyph(icon, 17, color)
        Text(text.uppercase(java.util.Locale.ROOT), fontSize = if (rtl) 13.sp else 11.sp,
            color = color, fontWeight = FontWeight.Bold, letterSpacing = if (rtl) 0.sp else 1.1.sp)
    }
}

@Composable
private fun SwitchRow(
    label: String,
    help: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 54.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(help, fontSize = 12.sp, color = MUTED)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}
