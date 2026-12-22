package io.frontierlabs.namaz

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.*
import java.util.Locale

@Composable
fun TodayScreen(
    city: City,
    settings: Settings,
    prefs: android.content.SharedPreferences,
    lang: Lang,
    dataVersion: Int,
    header: @Composable () -> Unit,
    openLibrary: (String) -> Unit,
) {
    val S = LocalStr.current

    // Ticks every second so the countdown visibly runs. The date is part of
    // the tick, not remembered once: leave the app open overnight and it has
    // to move on by itself.
    val now = rememberTicker(1_000,city.zone)

    val calendarDate = now.toLocalDate()
    val nowMinutes = now.hour * 60 + now.minute

    // The screen follows the PRAYER day, which runs Fajr to Fajr. Between
    // midnight and Fajr that is still yesterday: the Isha being offered is
    // yesterday's, the four already prayed are yesterday's, and showing a
    // fresh empty day at 00:00 would wipe all of that from view and put a
    // completed day on record as incomplete.
    val todayFajr = remember(city, settings, calendarDate) {
        PrayerTimes.forDate(
            calendarDate.year, calendarDate.monthValue, calendarDate.dayOfMonth,
            city, settings,
        ).fajr
    }
    val pd = Tracker.prayerDay(nowMinutes, todayFajr.minutes)
    val day = calendarDate.plusDays(pd.dayOffset.toLong())
    val t = remember(city, settings, day) {
        PrayerTimes.forDate(day.year, day.monthValue, day.dayOfMonth, city, settings)
    }

    var done by remember(day, dataVersion) {
        mutableStateOf(Prefs.readDone(prefs, day.year, day.monthValue, day.dayOfMonth))
    }
    val context = LocalContext.current
    fun toggle(name: String) {
        done = if (done.contains(name)) done - name else done + name
        Prefs.writeDone(prefs, day.year, day.monthValue, day.dayOfMonth, done)
        // The widget shows the same tick and the same count.
        runCatching { NamazWidget.refresh(context) }
    }

    var showHistory by remember { mutableStateOf(false) }
    var historyVersion by remember { mutableIntStateOf(0) }

    val streak = remember(done, historyVersion, day) {
        streakSummary(day.year, day.monthValue, day.dayOfMonth) { y, m, d ->
            val set = if (y == day.year && m == day.monthValue && d == day.dayOfMonth)
                done else Prefs.readDone(prefs, y, m, d)
            Tracker.isDayComplete(set)
        }
    }

    val current = Tracker.currentPrayer(pd.dayMinutes, t)
    val statuses = Tracker.dayStatuses(pd.dayMinutes, t, done)
    // Use the prayer day, including the previous evening's Isha before Fajr.
    val (next, nextStart) = when (current?.first) {
        "Fajr" -> "Sunrise" to t.sunrise
        "Zuhr" -> "Asr" to t.asr
        "Asr" -> "Maghrib" to t.maghrib
        "Maghrib" -> "Isha" to t.isha
        "Isha" -> "Fajr" to t.nextFajr
        else -> if (pd.dayOffset < 0) "Fajr" to todayFajr else "Zuhr" to t.zuhr
    }
    val start = current?.second ?: if (pd.dayOffset < 0) t.ishaEnd else t.sunrise
    val end = current?.third ?: nextStart
    val left = Tracker.minutesUntil(Clock(nowMinutes), end) * 60 - now.second
    val duration = (Tracker.endInDay(start, end) - start.minutes) * 60
    val name = current?.first

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.background(if (darkMode) PAPER else themeColor(R.color.sky))) { header() }
        PrayerHero(lang, name, next, nextStart, left, duration, name != null && name in done)
        Column(Modifier.padding(horizontal = 18.dp)) {
            if(kotlin.math.abs(city.lat)>48) {
                Text(lang.l("At high latitudes some times are estimates. Check your local mosque’s timetable.",
                    "زیادہ عرض بلد پر بعض اوقات تخمینی ہیں۔ مقامی مسجد کے اوقات سے تصدیق کریں۔"),
                    Modifier.padding(top=8.dp),color=AMBER,fontSize=12.sp)
            }
            if (pd.dayOffset != 0) {
                Text(S.stillPreviousDay, Modifier.padding(top = 12.dp), fontSize = 12.sp, color = AMBER)
            }
            Row(Modifier.fillMaxWidth().padding(top = 9.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Heading(S.prayerTimes, Modifier.weight(1f))
                val count = Tracker.completedCount(done)
                Row(
                    Modifier.clip(R12).clickable(onClickLabel = S.pastDays) { showHistory = true }
                        .heightIn(min = 48.dp).padding(start = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(5) { i ->
                        Box(Modifier.padding(end = 3.dp).size(11.dp, 5.dp)
                            .background(if (i < count) GREEN else FAINT, CircleShape))
                    }
                    Text("\u2066$count / 5\u2069", Modifier.padding(start = 5.dp), color = GREEN,
                        fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Glyph(R.drawable.ic_right, 16, GREEN, S.pastDays)
                }
            }
            PrayerList(t, statuses, name, lang, ::toggle)
            Spacer(Modifier.height(14.dp))
            TodayLibrary(lang, calendarDate, openLibrary)
            Spacer(Modifier.height(18.dp))
            Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    FastingTime(S.sehriEnds, t.sehriEnd, R.drawable.ic_fajr)
                    VerticalDivider(Modifier.height(37.dp), color = FAINT)
                    FastingTime(S.iftar, t.iftar, R.drawable.ic_maghrib)
                }
            }
            Spacer(Modifier.height(14.dp))
            StreakCard(streak) { showHistory = true }
            Text(S.tapToMark, Modifier.padding(top = 12.dp), fontSize = 12.sp, color = MUTED)
            Spacer(Modifier.height(12.dp))

            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(S.alsoToday, fontSize = 11.sp, color = MUTED,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(10.dp))
                    MiniRow(S.sunrise, t.sunrise.format12())
                    MiniRow(S.tahajjud, t.tahajjudStart.format12())
                    MiniRow(S.ishraq,
                        "${t.ishraqStart.format12()} – ${t.ishraqEnd.format12()}")
                    MiniRow(S.chasht,
                        "${t.chashtStart.format12()} – ${t.chashtEnd.format12()}")
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = FAINT)
                    Spacer(Modifier.height(6.dp))
                    MiniRow(S.avoidPrayer,
                        "${t.makruhAfterSunrise.first.format12()} – " +
                            t.makruhAfterSunrise.second.format12(), AMBER)
                    MiniRow(S.avoidPrayer,
                        "${t.makruhBeforeZuhr.first.format12()} – " +
                            t.makruhBeforeZuhr.second.format12(), AMBER)
                    MiniRow(S.avoidPrayer,
                        "${t.makruhBeforeMaghrib.first.format12()} – " +
                            t.makruhBeforeMaghrib.second.format12(), AMBER)
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("${settings.method.label} · ${S.asr}: ${settings.asr.label}",
                fontSize = 11.sp, color = MUTED)
            Spacer(Modifier.height(4.dp))
            Text(S.followMasjid, fontSize = 11.sp, color = MUTED)

            Spacer(Modifier.height(24.dp))
            Footer()
        }
        Spacer(Modifier.height(40.dp))
    }

    if (showHistory) {
        CalendarDialog(
            prefs = prefs,
            prayerDay = day,
            dayMinutes = pd.dayMinutes,
            city = city,
            settings = settings,
            lang = lang,
            onDismiss = { showHistory = false },
            onChanged = {
                historyVersion++
                done = Prefs.readDone(prefs, day.year, day.monthValue, day.dayOfMonth)
            },
        )
    }
}


private fun prayerIcon(name: String) = when (name) {
    "Fajr", "Sunrise" -> R.drawable.ic_fajr
    "Zuhr" -> R.drawable.ic_zuhr
    "Asr" -> R.drawable.ic_asr
    "Maghrib" -> R.drawable.ic_maghrib
    else -> R.drawable.ic_isha
}

@Composable
private fun PrayerHero(
    lang: Lang, current: String?, next: String, nextTime: Clock,
    seconds: Int, duration: Int, done: Boolean,
) {
    val s = LocalStr.current
    val dark = darkMode
    val shape = if (dark) RoundedCornerShape(24.dp) else RoundedCornerShape(0.dp)
    val urgent = current != null && !done && seconds <= 30 * 60
    val color = if (urgent) RED else GOLD
    Column(Modifier.fillMaxWidth().padding(horizontal = if (dark) 18.dp else 0.dp)
        .clip(shape).background(themeColor(R.color.sky))) {
        Box(Modifier.fillMaxWidth()) {
            Landscape(Modifier.matchParentSize())
            val sky = themeColor(R.color.sky)
            val fade = listOf(sky.copy(alpha = if (dark) .35f else .75f), Color.Transparent)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(if (rtl) fade.reversed() else fade)))
            if (!dark) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to sky, .42f to Color.Transparent)))
            Column(Modifier.fillMaxWidth().heightIn(min = 209.dp)
                .padding(start = 21.dp, end = 12.dp, top = if (dark) 23.dp else 10.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(color, CircleShape))
                    Text(if (current == null) s.noPrayerDue else s.currentPrayer,
                        Modifier.padding(start = 8.dp), color = color,
                        fontSize = if (rtl) 13.sp else 10.5.sp, fontWeight = FontWeight.Bold,
                        letterSpacing = if (rtl) 0.sp else 1.3.sp)
                }
                val longName = current == "Maghrib" && !rtl
                Text(Strings.prayerName(lang, current ?: next), Modifier.padding(vertical = 4.dp),
                    fontFamily = displayFont, fontWeight = FontWeight.SemiBold,
                    letterSpacing = if (rtl) 0.sp else (-2).sp,
                    lineHeight = if (rtl) 61.sp else 64.sp,
                    fontSize = if (rtl || longName) 42.sp else 56.sp)
                val remaining = seconds.coerceAtLeast(0)
                val countdown = String.format(Locale.ROOT, "%d:%02d:%02d",
                    remaining / 3600, remaining / 60 % 60, remaining % 60)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Glyph(R.drawable.ic_time, 18, color)
                    if (current == null) Text(s.beginsIn, fontSize = 14.sp)
                    Text(countdown, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        color = if (urgent) RED else INK, fontFamily = Sans,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum",
                            textDirection = TextDirection.Ltr))
                    if (current != null) Text(s.left, fontSize = 14.sp)
                }
                val progress = 1f - remaining.toFloat() / duration.coerceAtLeast(1)
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.padding(top = 17.dp).width(130.dp).height(3.dp).clip(CircleShape),
                    color = color, trackColor = INK.copy(alpha = .23f),
                )
                if (done) {
                    Row(Modifier.padding(top = 9.dp).background(sky.copy(alpha = .92f), R12)
                        .padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_check, 15, GREEN)
                        Text(s.markedAsPrayed, Modifier.padding(start = 4.dp), fontSize = 12.sp, color = GREEN)
                    }
                }
            }
        }
        val glow = Color(0xFFFFD58D)
        Row(Modifier.fillMaxWidth().background(if (dark) Color(0xFF0C3140) else Color(0xFF174D3E))
            .heightIn(min = 51.dp).padding(horizontal = 18.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Glyph(prayerIcon(next), 22, glow)
            Text(s.upNext, fontSize = 13.sp, color = Color(0xFFD4E8E4))
            Text(Strings.prayerName(lang, next), Modifier.weight(1f), fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold, color = Color.White)
            ClockText(nextTime, glow, 16f)
        }
    }
}

@Composable
private fun ClockText(time: Clock, tint: Color, size: Float, modifier: Modifier = Modifier) {
    val value = time.format12()
    Text(buildAnnotatedString {
        append(value.substringBefore(' '))
        withStyle(SpanStyle(fontSize = (size * .72f).sp, fontWeight = FontWeight.SemiBold)) {
            append(" " + value.substringAfter(' '))
        }
    }, modifier, color = tint, fontWeight = FontWeight.Medium, fontFamily = Sans, fontSize = size.sp,
        textAlign = if (rtl) TextAlign.Right else TextAlign.Left,
        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, fontFeatureSettings = "tnum"))
}

@Composable
private fun PrayerList(
    t: DayTimes, statuses: List<Pair<String, PrayerStatus>>, current: String?,
    lang: Lang, onToggle: (String) -> Unit,
) {
    val s = LocalStr.current
    val dark = darkMode
    val colors = if (dark) listOf(0xFFB3B6FC, 0xFFF6CB71, 0xFFFFD18B, 0xFFFFAB7B, 0xFFA6C6EF)
        else listOf(0xFF726EAF, 0xFFAF721A, 0xFF147556, 0xFFBC6439, 0xFF547A92)
    BoxWithConstraints {
        val narrow = maxWidth.value / LocalDensity.current.fontScale < 320
        val compact = maxWidth.value / LocalDensity.current.fontScale < 270
        val pad = if (narrow) 5.dp else 9.dp
        val size = if (narrow) 13f else 14.5f
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 7.dp, vertical = 5.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).padding(horizontal = pad),
                    verticalAlignment = Alignment.CenterVertically) {
                    val labels = if (compact) listOf(s.prayer, "${s.starts} / ${s.qazaAt}")
                        else listOf(s.prayer, s.starts, s.qazaAt)
                    labels.forEachIndexed { i, text ->
                        Text(text, Modifier.weight(if (i == 0) 1.48f else if (compact) 2f else 1f), color = MUTED,
                            fontWeight = FontWeight.Bold, fontSize = if (rtl) 12.sp else 10.sp,
                            letterSpacing = if (rtl) 0.sp else 1.1.sp)
                    }
                    Spacer(Modifier.width(24.dp))
                }
                t.list().forEachIndexed { i, (name, start, end) ->
                    val status = statuses[i].second
                    val active = name == current
                    val missed = status == PrayerStatus.MISSED
                    val done = status == PrayerStatus.DONE
                    val accent = if (dark) GOLD else GREEN
                    val tint = when {
                        missed -> RED
                        active -> accent
                        else -> INK
                    }
                    if (!active && (i == 0 || statuses[i - 1].first != current))
                        HorizontalDivider(Modifier.padding(horizontal = pad), color = FAINT)
                    val highlight = if (active) Modifier
                        .background(if (dark) GOLD.copy(alpha = .085f) else ACTIVE)
                        .border(1.dp, accent.copy(alpha = .32f), R16) else Modifier
                    Row(Modifier.fillMaxWidth().clip(R16).then(highlight)
                        .toggleable(value = done, enabled = status != PrayerStatus.UPCOMING,
                            role = Role.Checkbox, onValueChange = { onToggle(name) })
                        .heightIn(min = 53.dp).padding(horizontal = pad, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1.48f), verticalAlignment = Alignment.CenterVertically) {
                            if (!narrow) {
                                Glyph(prayerIcon(name), 22, Color(colors[i]))
                                Spacer(Modifier.width(10.dp))
                            }
                            Column {
                                Text(Strings.prayerName(lang, name), color = tint,
                                    fontWeight = FontWeight.SemiBold, fontSize = if (narrow) 14.sp else 15.5.sp)
                                if (missed) Text(s.qazaOwed, color = RED, fontSize = 10.sp)
                            }
                        }
                        if (compact) {
                            Column(Modifier.weight(2f)) {
                                ClockText(start, tint, size)
                                ClockText(end, MUTED, size)
                            }
                        } else {
                            ClockText(start, tint, size, Modifier.weight(1f))
                            ClockText(end, if (active) tint else MUTED, size, Modifier.weight(1f))
                        }
                        Box(Modifier.width(24.dp), contentAlignment = Alignment.CenterEnd) {
                            Mark(done, if (missed || active) tint else FAINT2)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Mark(done: Boolean, tint: Color) {
    Box(Modifier.size(22.dp).clip(CircleShape)
        .then(if (done) Modifier.background(GREEN) else Modifier.border(1.5.dp, tint, CircleShape)),
        contentAlignment = Alignment.Center) {
        if (done) Glyph(R.drawable.ic_check, 16, MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
private fun RowScope.FastingTime(label: String, time: Clock, icon: Int) {
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, 24, if (darkMode) GOLD else GREEN)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(label, fontSize = 12.sp, color = MUTED)
            ClockText(time, INK, 17f)
        }
    }
}

@Composable
private fun StreakCard(summary: StreakSummary, onOpenHistory: () -> Unit) {
    val s = LocalStr.current
    Panel(Modifier.fillMaxWidth().clip(R20).clickable(onClick = onOpenHistory)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Glyph(R.drawable.ic_history, 24, GREEN)
            Column(Modifier.weight(1f)) {
                Text("${s.streak}  ·  ${summary.current} ${if (summary.current == 1) s.day else s.days}",
                    fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(when {
                    summary.best == 0 -> s.noStreakYet
                    summary.currentIsBest && summary.current > 0 -> s.thisIsYourBest
                    else -> "${s.longest}  ·  ${summary.best} ${if (summary.best == 1) s.day else s.days}"
                }, fontSize = 12.sp, color = MUTED)
            }
            Text(s.pastDays, fontSize = 13.sp, color = GREEN)
            Glyph(R.drawable.ic_right, 18, GREEN)
        }
    }
}

@Composable
private fun MiniRow(label: String, value: String, color: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 13.sp,
            color = if (color == Color.Unspecified) MUTED else color)
        Text(value, fontSize = 13.sp)
    }
}
