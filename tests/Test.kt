import io.frontierlabs.namaz.core.*
import kotlin.math.abs

var passed = 0
var failed = 0

fun check(name: String, cond: Boolean, detail: Any? = "") {
    if (cond) { passed++; println("  PASS  $name") }
    else { failed++; println("  FAIL  $name   $detail") }
}

fun near(a: Double, b: Double, tol: Double) = abs(a - b) <= tol

/** Whole days from [y2]-[m2]-[d2] back to the reference date, 0 being the reference. */
fun daysBetween(ry: Int, rm: Int, rd: Int, y2: Int, m2: Int, d2: Int): Int {
    var y = ry; var m = rm; var d = rd
    for (i in 0..800) {
        if (y == y2 && m == m2 && d == d2) return i
        val p = PrayerTimes.addDays(y, m, d, -1)
        y = p.first; m = p.second; d = p.third
    }
    return -1
}

fun main() {
    val isb = Cities.byName("Islamabad")!!
    val khi = Cities.byName("Karachi")!!
    val lhr = Cities.byName("Lahore")!!
    val pew = Cities.byName("Peshawar")!!

    println("\n-- Julian day (known reference values) --")
    // J2000.0 epoch: 2000-01-01 12:00 UT = JD 2451545.0, so 00:00 = ...544.5
    check("J2000 epoch", PrayerTimes.julianDay(2000, 1, 1) == 2451544.5,
        PrayerTimes.julianDay(2000, 1, 1))
    check("2026-09-19", PrayerTimes.julianDay(2026, 9, 19) == 2461302.5,
        PrayerTimes.julianDay(2026, 9, 19))

    println("\n-- solar declination (objective astronomy) --")
    // At the solstices the sun's declination reaches ±23.44°, at the
    // equinoxes it passes through 0. If this is wrong, every time is wrong.
    val (decJun, _) = PrayerTimes.sunPosition(PrayerTimes.julianDay(2026, 6, 21))
    val (decDec, _) = PrayerTimes.sunPosition(PrayerTimes.julianDay(2026, 12, 21))
    val (decMar, _) = PrayerTimes.sunPosition(PrayerTimes.julianDay(2026, 3, 20))
    check("June solstice declination ≈ +23.44", near(decJun, 23.44, 0.15), decJun)
    check("December solstice declination ≈ -23.44", near(decDec, -23.44, 0.15), decDec)
    check("March equinox declination ≈ 0", abs(decMar) < 0.5, decMar)

    println("\n-- equinox day length (the strongest objective check) --")
    // On an equinox, sunrise to sunset is about 12h 07m everywhere, the extra
    // minutes coming from refraction and the sun's disc. True at any latitude.
    for (c in listOf(khi, isb, Cities.byName("Gilgit")!!)) {
        val t = PrayerTimes.forDate(2026, 3, 20, c)
        val dayLen = t.maghrib.minutes - t.sunrise.minutes
        check("${c.name}: equinox day ≈ 12h07m", dayLen in 719..735,
            "${dayLen / 60}h ${dayLen % 60}m")
    }

    println("\n-- solar noon symmetry --")
    // Sunrise and sunset must be equidistant from solar noon.
    val t1 = PrayerTimes.forDate(2026, 9, 19, isb)
    val beforeNoon = (t1.zuhr.minutes - 1) - t1.sunrise.minutes
    val afterNoon = t1.maghrib.minutes - (t1.zuhr.minutes - 1)
    check("sunrise/sunset symmetric about noon", abs(beforeNoon - afterNoon) <= 2,
        "$beforeNoon vs $afterNoon")

    println("\n-- ordering must always hold --")
    var orderOk = true
    var orderDetail = ""
    for (city in Cities.all) {
        for (month in 1..12) {
            val t = PrayerTimes.forDate(2026, month, 15, city)
            val seq = listOf(t.fajr.minutes, t.sunrise.minutes, t.zuhr.minutes,
                t.asr.minutes, t.maghrib.minutes, t.isha.minutes)
            if (seq != seq.sorted()) {
                orderOk = false
                orderDetail = "${city.name} month $month: $seq"
            }
        }
    }
    check("Fajr < Sunrise < Zuhr < Asr < Maghrib < Isha, all cities all months",
        orderOk, orderDetail)

    println("\n-- longitude shifts time correctly --")
    // 1° of longitude = 4 minutes. Peshawar is ~2.83° west of Lahore, so its
    // Maghrib should be ~11 minutes later.
    val tL = PrayerTimes.forDate(2026, 9, 19, lhr)
    val tP = PrayerTimes.forDate(2026, 9, 19, pew)
    val expected = ((lhr.lon - pew.lon) * 4).toInt()
    val actual = tP.maghrib.minutes - tL.maghrib.minutes
    check("Peshawar Maghrib ≈ ${expected}min after Lahore",
        abs(actual - expected) <= 3, "expected ~$expected, got $actual")

    println("\n-- Asr: Hanafi must be later than Shafi'i --")
    val hanafi = PrayerTimes.forDate(2026, 9, 19, lhr, Settings(asr = AsrMethod.HANAFI))
    val shafi = PrayerTimes.forDate(2026, 9, 19, lhr, Settings(asr = AsrMethod.STANDARD))
    val gap = hanafi.asr.minutes - shafi.asr.minutes
    check("Hanafi Asr is later", gap > 0, gap)
    check("gap is a realistic 25-75 min", gap in 25..75, gap)
    check("only Asr differs between the two",
        hanafi.fajr == shafi.fajr && hanafi.maghrib == shafi.maghrib)

    println("\n-- calculation methods differ as documented --")
    val karachi = PrayerTimes.forDate(2026, 9, 19, khi, Settings(method = CalcMethod.KARACHI))
    val isna = PrayerTimes.forDate(2026, 9, 19, khi, Settings(method = CalcMethod.ISNA))
    // ISNA uses 15° for Fajr vs Karachi's 18°, so ISNA's Fajr is later.
    check("ISNA Fajr later than Karachi (15° vs 18°)",
        isna.fajr.minutes > karachi.fajr.minutes,
        "${karachi.fajr.format24()} vs ${isna.fajr.format24()}")
    check("methods agree on Maghrib (sunset is sunset)",
        karachi.maghrib == isna.maghrib)
    val makkah = PrayerTimes.forDate(2026, 9, 19, khi, Settings(method = CalcMethod.MAKKAH))
    check("Umm al-Qura Isha is exactly 90 min after Maghrib",
        makkah.isha.minutes - makkah.maghrib.minutes == 90,
        makkah.isha.minutes - makkah.maghrib.minutes)

    println("\n-- prayer windows (the qaza boundaries) --")
    val w = PrayerTimes.forDate(2026, 9, 19, isb)
    check("Fajr ends at sunrise", w.fajrEnd == w.sunrise)
    check("Zuhr ends at Asr", w.zuhrEnd == w.asr)
    check("Asr ends at Maghrib", w.asrEnd == w.maghrib)
    check("Maghrib ends at Isha", w.maghribEnd == w.isha)
    check("Isha ends one minute before the next Fajr",
        w.ishaEnd == w.nextFajr - 1, "${w.ishaEnd.format24()} vs ${w.nextFajr.format24()}")
    check("next Fajr is close to today's", abs(w.nextFajr.minutes - w.fajr.minutes) <= 5,
        "${w.fajr.format24()} vs ${w.nextFajr.format24()}")


    println("\n-- Isha must never end after Fajr begins --")
    // The reported bug: Peshawar showed Isha ending 4:37 AM with Fajr at
    // 4:36 AM. Checked across every city and every day of a year.
    var ishaOk = true
    var ishaDetail = ""
    for (c in listOf(pew, khi, lhr, isb, Cities.byName("Gilgit")!!,
                     Cities.byName("Gwadar")!!)) {
        for (mth in 1..12) {
            for (dy in listOf(1, 10, 20, 28)) {
                val d = PrayerTimes.forDate(2026, mth, dy, c)
                // strictly before the next Fajr
                if (d.ishaEnd.minutes >= d.nextFajr.minutes) {
                    ishaOk = false
                    ishaDetail = "${c.name} $dy/$mth: end ${d.ishaEnd.format24()} " +
                        "vs next Fajr ${d.nextFajr.format24()}"
                }
                // and never later than the Fajr shown on the same card
                if (d.ishaEnd.minutes > d.fajr.minutes) {
                    ishaOk = false
                    ishaDetail = "${c.name} $dy/$mth: end ${d.ishaEnd.format24()} " +
                        "after same-day Fajr ${d.fajr.format24()}"
                }
            }
        }
    }
    check("Isha end is before both the next Fajr and the displayed Fajr, " +
        "all cities all year", ishaOk, ishaDetail)

    val pw = PrayerTimes.forDate(2026, 9, 19, pew)
    check("Peshawar: Isha end is not after Fajr",
        pw.ishaEnd.minutes <= pw.fajr.minutes,
        "Isha until ${pw.ishaEnd.format12()}, Fajr ${pw.fajr.format12()}")
    check("Isha is still open just before its end",
        Tracker.statusOf(Tracker.endInDay(pw.isha, pw.ishaEnd) - 1,
            pw.isha, pw.ishaEnd, false) == PrayerStatus.DUE)
    check("Isha is closed once Fajr arrives",
        Tracker.statusOf(pw.fajr.minutes + 1440, pw.isha, pw.ishaEnd, false)
            == PrayerStatus.MISSED)

    println("\n-- Sehri and Iftar --")
    val r = PrayerTimes.forDate(2027, 2, 20, khi)   // around Ramadan
    check("Sehri ends before Fajr", r.sehriEnd.minutes < r.fajr.minutes)
    check("Sehri margin is the configured 3 min",
        r.fajr.minutes - r.sehriEnd.minutes == 3)
    check("Iftar is just after Maghrib", r.iftar.minutes - r.maghrib.minutes == 2)
    val noMargin = PrayerTimes.forDate(2027, 2, 20, khi,
        Settings(sehriPrecautionMinutes = 0, iftarPrecautionMinutes = 0))
    check("zero margin means Iftar == Maghrib", noMargin.iftar == noMargin.maghrib)
    check("zero margin means Sehri end == Fajr", noMargin.sehriEnd == noMargin.fajr)

    println("\n-- seasonal behaviour --")
    val summer = PrayerTimes.forDate(2026, 6, 21, isb)
    val winter = PrayerTimes.forDate(2026, 12, 21, isb)
    val summerDay = summer.maghrib.minutes - summer.sunrise.minutes
    val winterDay = winter.maghrib.minutes - winter.sunrise.minutes
    check("summer day longer than winter", summerDay > winterDay,
        "$summerDay vs $winterDay")
    check("Islamabad summer day ~14h", summerDay in 820..870, summerDay)
    check("Islamabad winter day ~10h", winterDay in 590..640, winterDay)


    println("\n-- nawafil and night times --")
    val n = PrayerTimes.forDate(2026, 9, 19, isb)
    check("night length is 10-14 hours", n.nightLength in 600..840, n.nightLength)
    check("Islamic midnight sits between Maghrib and Fajr",
        n.islamicMidnight.minutes > n.maghrib.minutes || n.islamicMidnight.minutes < n.fajr.minutes,
        n.islamicMidnight.format24())
    check("last third is after Islamic midnight",
        ((n.lastThirdOfNight.minutes - n.maghrib.minutes + 1440) % 1440) >
        ((n.islamicMidnight.minutes - n.maghrib.minutes + 1440) % 1440))
    check("Tahajjud ends at Fajr", n.tahajjudEnd == n.fajr)
    check("Sehri starts at Islamic midnight", n.sehriStart == n.islamicMidnight)
    check("Ishraq is 20 min after sunrise", n.ishraqStart.minutes - n.sunrise.minutes == 20)
    check("Ishraq ends before Chasht begins or at it",
        n.ishraqEnd.minutes <= n.chashtStart.minutes)
    check("Chasht ends before Zawal", n.chashtEnd.minutes < n.zawal.minutes,
        "${n.chashtEnd.format24()} vs ${n.zawal.format24()}")
    check("Zawal is just before Zuhr", n.zuhr.minutes - n.zawal.minutes == 1)

    println("\n-- full day table --")
    val fd = n.fullDay()
    check("15 rows", fd.size == 15, fd.size)
    check("every requested item present",
        listOf("Sehri starts", "Sehri ends", "Tahajjud", "Fajr", "Ishraq",
               "Chasht (Duha)", "Zuhr", "Asr", "Iftar", "Maghrib", "Isha",
               "Avoid prayer", "Sunrise")
            .all { lbl -> fd.any { it.label == lbl } },
        fd.map { it.label })
    check("daytime rows run in order",
        fd.filter { it.label in listOf("Fajr","Sunrise","Zuhr","Asr","Maghrib","Isha") }
          .map { it.start.minutes }.let { it == it.sorted() },
        fd.filter { it.label in listOf("Fajr","Sunrise","Zuhr","Asr","Maghrib","Isha") }
          .map { it.start.format24() })
    check("single-moment rows have no end",
        fd.filter { it.label in listOf("Sunrise","Iftar","Sehri ends","Sehri starts") }
          .all { it.end == null })

    println("\n-- every month selectable --")
    var allMonthsOk = true
    for (mth in 1..12) {
        val rows = PrayerTimes.forMonth(2026, mth, isb)
        if (rows.size != PrayerTimes.daysInMonth(2026, mth)) allMonthsOk = false
        if (rows.any { it.second.fullDay().size != 15 }) allMonthsOk = false
    }
    check("months 1-12 all produce full tables", allMonthsOk)


    println("\n-- Qibla bearing --")
    // From Pakistan the Kaaba is west and a little south, so every city must
    // point into the western half of the compass.
    var allWest = true
    var westDetail = ""
    for (c in Cities.all) {
        val b = Qibla.bearing(c)
        if (b < 230.0 || b > 290.0) { allWest = false; westDetail = "${c.name} -> $b" }
    }
    check("every Pakistani city points WSW-to-W (230-290 degrees)", allWest, westDetail)

    // Standing at the Kaaba's longitude but further north, the Qibla is due south.
    check("due south from directly north of the Kaaba",
        abs(Qibla.bearing(40.0, Qibla.KAABA_LON) - 180.0) < 0.01,
        Qibla.bearing(40.0, Qibla.KAABA_LON))
    // Directly south of it, the Qibla is due north.
    check("due north from directly south of the Kaaba",
        abs(Qibla.bearing(0.0, Qibla.KAABA_LON) - 0.0) < 0.01,
        Qibla.bearing(0.0, Qibla.KAABA_LON))
    // From the SAME latitude, due east, the great circle starts slightly
    // north of due west -- great circles bend poleward. A flat-map answer
    // would say exactly 270, and would be wrong. Verified independently.
    val sameLat = Qibla.bearing(Qibla.KAABA_LAT, Qibla.KAABA_LON + 20.0)
    check("great circle from the same latitude starts north of due west",
        sameLat > 270.0 && sameLat < 280.0, sameLat)

    // Known published values, to about a degree.
    val bKhi = Qibla.bearing(khi)
    val bLhr = Qibla.bearing(lhr)
    val bIsb = Qibla.bearing(isb)
    check("Karachi Qibla ~267 degrees", abs(bKhi - 267.0) < 2.5, bKhi)
    check("Lahore Qibla ~260 degrees", abs(bLhr - 260.0) < 2.5, bLhr)
    check("Islamabad Qibla ~255 degrees", abs(bIsb - 255.0) < 2.5, bIsb)
    // Further north-east means turning further south to face Makkah.
    check("Islamabad bearing is further south than Karachi's", bIsb < bKhi,
        "$bIsb vs $bKhi")

    println("\n-- the sun, for phones with no compass --")
    check("a morning shadow points west", Qibla.Sun(90.0, 25.0).shadowBearing() == 270.0)
    check("a southwest sun casts a northeast shadow", Qibla.Sun(225.0, 40.0).shadowBearing() == 45.0)
    check("no shadow at night or directly overhead", listOf(-20.0, 0.0, 90.0).all {
        Qibla.Sun(80.0, it).shadowBearing() == null
    })
    check("no motion sensor keeps the aligned bearing fixed",
        Qibla.Alignment(263.0, null).heading(120.0) == 263.0)
    check("relative rotation crosses north in either direction",
        Qibla.Alignment(355.0, 350.0).heading(5.0) == 10.0 &&
            Qibla.Alignment(5.0, 10.0).heading(355.0) == 350.0)
    check("turning toward the Kaaba brings the arrow to the top",
        Qibla.turnFrom(Qibla.Alignment(90.0, 30.0).heading(195.0), 255.0) == 0.0)
    // 22 September 2026, the equinox, scanned minute by minute in UTC.
    val eqDay = java.time.LocalDate.of(2026, 9, 22).atStartOfDay(java.time.ZoneOffset.UTC)
        .toInstant().toEpochMilli()
    val khiDay = (0 until 1440).map { it to Qibla.sunAt(eqDay + it * 60_000L, khi) }
    val noon = khiDay.maxByOrNull { it.second.altitude }!!.second
    check("at its highest the sun is due south", abs(noon.azimuth - 180.0) < 2.0, noon)
    check("equinox noon altitude is 90 minus latitude",
        abs(noon.altitude - (90.0 - khi.lat)) < 1.0, noon)
    val morning = khiDay.first { it.second.altitude > 10.0 }.second
    check("the morning sun is in the east", morning.azimuth in 80.0..120.0, morning)
    // Where sunAt says the sun touches the horizon, sunsetAzimuth must agree.
    val setting = khiDay.filter { it.second.azimuth > 180.0 }
        .first { it.second.altitude < 0.0 }.second
    val setAz = Qibla.sunsetAzimuth(eqDay, khi.lat)
    check("equinox sunset is due west", abs(setAz - 270.0) < 1.5, setAz)
    check("sunset azimuth matches the sun's own position at sunset",
        abs(setAz - setting.azimuth) < 1.5, "$setAz vs ${setting.azimuth}")
    val june = java.time.LocalDate.of(2026, 6, 21).atStartOfDay(java.time.ZoneOffset.UTC)
        .toInstant().toEpochMilli()
    val juneSet = Qibla.sunsetAzimuth(june, isb.lat)
    check("midsummer sunset in Islamabad is well north of west (~299)",
        juneSet in 296.0..301.0, juneSet)

    println("\n-- distance to the Kaaba --")
    val dKhi = Qibla.distanceKm(khi)
    val dIsb = Qibla.distanceKm(isb)
    check("Karachi ~2800 km from Makkah", abs(dKhi - 2800.0) < 25.0, dKhi)
    check("Islamabad ~3528 km from Makkah", abs(dIsb - 3528.0) < 25.0, dIsb)
    check("Islamabad is further than Karachi", dIsb > dKhi)
    check("zero distance at the Kaaba itself",
        Qibla.distanceKm(Qibla.KAABA_LAT, Qibla.KAABA_LON) < 0.001)

    println("\n-- compass points --")
    check("0 is N", Qibla.compassPoint(0.0) == "N")
    check("90 is E", Qibla.compassPoint(90.0) == "E")
    check("270 is W", Qibla.compassPoint(270.0) == "W")
    check("247.5 is WSW", Qibla.compassPoint(247.5) == "WSW", Qibla.compassPoint(247.5))
    check("359 wraps back to N", Qibla.compassPoint(359.0) == "N", Qibla.compassPoint(359.0))
    check("Karachi reads as W or WSW",
        Qibla.compassPoint(bKhi) in listOf("W", "WSW"), Qibla.compassPoint(bKhi))

    println("\n-- which way to turn --")
    check("facing the Qibla means no turn", Qibla.turnFrom(255.0, 255.0) == 0.0)
    check("turn right when the Qibla is clockwise",
        Qibla.turnFrom(250.0, 255.0) == 5.0, Qibla.turnFrom(250.0, 255.0))
    check("turn left when the Qibla is anticlockwise",
        Qibla.turnFrom(260.0, 255.0) == -5.0, Qibla.turnFrom(260.0, 255.0))
    // The short way round: facing 10 degrees with the Qibla at 350 is a 20
    // degree turn left, not 340 to the right.
    check("takes the short way round the dial",
        Qibla.turnFrom(10.0, 350.0) == -20.0, Qibla.turnFrom(10.0, 350.0))
    check("never asks for more than a half turn",
        (0..359).all { abs(Qibla.turnFrom(it.toDouble(), 255.0)) <= 180.0 })


    println("\n-- the prayer day turns at Fajr, not midnight --")
    val td = PrayerTimes.forDate(2026, 9, 19, isb)   // Isha 7:33 PM, next Fajr 4:31 AM
    run {
        val fajr = td.fajr.minutes

        check("mid-afternoon belongs to today",
            Tracker.prayerDay(15 * 60, fajr) == PrayerDay(0, 15 * 60))
        check("late evening belongs to today",
            Tracker.prayerDay(23 * 60, fajr) == PrayerDay(0, 23 * 60))

        // The reported bug: at 00:01 the five prayers flipped to the next
        // day's, wiping four already-offered prayers off the screen and
        // recording a finished day as unfinished.
        check("one minute past midnight still belongs to yesterday",
            Tracker.prayerDay(1, fajr) == PrayerDay(-1, 1441),
            Tracker.prayerDay(1, fajr))
        check("three in the morning still belongs to yesterday",
            Tracker.prayerDay(3 * 60, fajr) == PrayerDay(-1, 3 * 60 + 1440))
        check("one minute before Fajr still belongs to yesterday",
            Tracker.prayerDay(fajr - 1, fajr).dayOffset == -1)
        check("Fajr itself starts the new day",
            Tracker.prayerDay(fajr, fajr) == PrayerDay(0, fajr))
        check("the count never goes backwards across the boundary",
            Tracker.prayerDay(fajr - 1, fajr).dayMinutes >
                Tracker.prayerDay(23 * 60, fajr).dayMinutes)
    }

    println("\n-- prayer status on the prayer-day scale --")
    check("before its time: upcoming",
        Tracker.statusOf(td.fajr.minutes - 30, td.fajr, td.fajrEnd, false)
            == PrayerStatus.UPCOMING)
    check("during its window: due",
        Tracker.statusOf(td.fajr.minutes + 10, td.fajr, td.fajrEnd, false)
            == PrayerStatus.DUE)
    check("after its window, unmarked: missed",
        Tracker.statusOf(td.sunrise.minutes + 30, td.fajr, td.fajrEnd, false)
            == PrayerStatus.MISSED)
    check("marked stays done even after the window",
        Tracker.statusOf(td.sunrise.minutes + 30, td.fajr, td.fajrEnd, true)
            == PrayerStatus.DONE)
    check("marked is done even before its time",
        Tracker.statusOf(0, td.fajr, td.fajrEnd, true) == PrayerStatus.DONE)
    check("inside Zuhr just after it starts",
        Tracker.statusOf(td.zuhr.minutes + 5, td.zuhr, td.zuhrEnd, false)
            == PrayerStatus.DUE)
    check("Zuhr is missed once Asr begins",
        Tracker.statusOf(td.asr.minutes, td.zuhr, td.zuhrEnd, false)
            == PrayerStatus.MISSED)
    check("Isha is due at 9 PM",
        Tracker.statusOf(21 * 60, td.isha, td.ishaEnd, false) == PrayerStatus.DUE)
    // A naive start<=now<end would mark Isha missed the moment midnight
    // passed, breaking a user's streak every single night.
    check("Isha is still due at 1 AM on its own prayer day",
        Tracker.statusOf(1440 + 60, td.isha, td.ishaEnd, false) == PrayerStatus.DUE)
    check("at 1 AM, yesterday's morning prayers read as missed, not upcoming",
        listOf(td.fajr to td.fajrEnd, td.zuhr to td.zuhrEnd, td.asr to td.asrEnd)
            .all { (st, en) ->
                Tracker.statusOf(1440 + 60, st, en, false) == PrayerStatus.MISSED
            })

    println("\n-- marking is only offered once the azan has been called --")
    check("Fajr cannot be marked before Fajr",
        !Tracker.hasStarted(td.fajr.minutes - 1, td.fajr))
    check("Fajr can be marked from its first minute",
        Tracker.hasStarted(td.fajr.minutes, td.fajr))
    check("Isha cannot be marked at noon",
        !Tracker.hasStarted(12 * 60, td.isha))
    check("Isha can be marked at 1 AM on its own prayer day",
        Tracker.hasStarted(1440 + 60, td.isha))
    check("every prayer of a finished day can be marked",
        td.list().all { (_, st, _) -> Tracker.hasStarted(2880, st) })
    check("nothing after Zuhr can be marked at midday",
        td.list().filter { it.second.minutes > td.zuhr.minutes }
            .none { Tracker.hasStarted(td.zuhr.minutes, it.second) })

    println("\n-- current prayer on the front page --")
    val cur = Tracker.currentPrayer(td.asr.minutes + 20, td)
    check("mid-afternoon the current prayer is Asr", cur?.first == "Asr", cur?.first)
    check("its end is Maghrib", cur?.third == td.maghrib)
    check("countdown to qaza is positive",
        Tracker.minutesLeft(td.asr.minutes + 20, td.asr, td.maghrib) > 0)
    check("nothing is due between sunrise and Zuhr",
        Tracker.currentPrayer(td.sunrise.minutes + 60, td) == null,
        Tracker.currentPrayer(td.sunrise.minutes + 60, td)?.first)
    check("Isha is current at 11 PM",
        Tracker.currentPrayer(23 * 60, td)?.first == "Isha")
    check("Isha is still current at 2 AM on its own prayer day",
        Tracker.currentPrayer(1440 + 2 * 60, td)?.first == "Isha",
        Tracker.currentPrayer(1440 + 2 * 60, td)?.first)
    check("Isha's remaining time shrinks as the night goes on",
        Tracker.minutesLeft(1440 + 60, td.isha, td.ishaEnd) <
            Tracker.minutesLeft(23 * 60, td.isha, td.ishaEnd))
    check("nothing is left once the window has closed",
        Tracker.minutesLeft(2000, td.fajr, td.fajrEnd) == 0)
    check("countdown wraps correctly across midnight",
        Tracker.minutesUntil(Clock(23 * 60), Clock(60)) == 120,
        Tracker.minutesUntil(Clock(23 * 60), Clock(60)))

    println("\n-- completion --")
    check("empty is zero", Tracker.completedCount(emptySet()) == 0)
    check("three marked", Tracker.completedCount(setOf("Fajr", "Asr", "Isha")) == 3)
    check("all five is complete", Tracker.isDayComplete(Tracker.FARD.toSet()))
    check("four is not complete", !Tracker.isDayComplete(setOf("Fajr","Zuhr","Asr","Isha")))
    check("unknown names do not count",
        Tracker.completedCount(setOf("Tahajjud", "Ishraq")) == 0)

    println("\n-- streaks --")
    // Every day complete.
    check("unbroken history gives a long streak",
        Tracker.currentStreak(2026, 9, 19) { _, _, _ -> true } > 100)
    // Nothing ever complete.
    check("no history gives zero",
        Tracker.currentStreak(2026, 9, 19) { _, _, _ -> false } == 0)
    // Today incomplete but the previous three days complete: streak is 3, and
    // an unfinished today must NOT break it.
    val done3 = setOf(Triple(2026, 9, 18), Triple(2026, 9, 17), Triple(2026, 9, 16))
    check("an unfinished today does not break the streak",
        Tracker.currentStreak(2026, 9, 19) { y, m, d -> Triple(y, m, d) in done3 } == 3,
        Tracker.currentStreak(2026, 9, 19) { y, m, d -> Triple(y, m, d) in done3 })
    // Today complete too: streak is 4.
    val done4 = done3 + Triple(2026, 9, 19)
    check("finishing today extends it",
        Tracker.currentStreak(2026, 9, 19) { y, m, d -> Triple(y, m, d) in done4 } == 4)
    // A gap two days back ends the chain there.
    val gapDays = setOf(Triple(2026, 9, 18), Triple(2026, 9, 16), Triple(2026, 9, 15))
    check("a missed day ends the streak",
        Tracker.currentStreak(2026, 9, 19) { y, m, d -> Triple(y, m, d) in gapDays } == 1,
        Tracker.currentStreak(2026, 9, 19) { y, m, d -> Triple(y, m, d) in gapDays })
    // Streaks must count back across a month boundary.
    val across = setOf(Triple(2026, 9, 1), Triple(2026, 8, 31), Triple(2026, 8, 30))
    check("streak counts back over a month boundary",
        Tracker.currentStreak(2026, 9, 1) { y, m, d -> Triple(y, m, d) in across } == 3,
        Tracker.currentStreak(2026, 9, 1) { y, m, d -> Triple(y, m, d) in across })
    check("best streak finds the longest run",
        Tracker.bestStreak(2026, 9, 19, 10) { y, m, d -> Triple(y, m, d) in gapDays } == 2,
        Tracker.bestStreak(2026, 9, 19, 10) { y, m, d -> Triple(y, m, d) in gapDays })

    println("\n-- qaza notes removed from the day table --")
    check("no prayer row repeats the end time as a note",
        td.fullDay().filter { it.label in Tracker.FARD }.all { it.note == null },
        td.fullDay().filter { it.label in Tracker.FARD }.map { it.note })
    check("useful notes are kept",
        td.fullDay().first { it.label == "Sehri starts" }.note == "Islamic midnight")


    println("\n-- translations --")
    val en = Strings.fields(Strings.EN)
    val ur = Strings.fields(Strings.UR)
    check("same number of strings in both languages", en.size == ur.size,
        "${en.size} vs ${ur.size}")
    check("no English string is blank", en.none { it.isBlank() })
    check("no Urdu string is blank", ur.none { it.isBlank() })
    // The point of the data class: a forgotten translation shows up as an
    // identical English string, so almost nothing should match.
    val untranslated = en.indices.filter { en[it] == ur[it] }
    check("every string is actually translated", untranslated.isEmpty(),
        untranslated.map { en[it] })
    check("Urdu strings use Arabic script",
        ur.count { t -> t.any { it.code in 0x0600..0x06FF } } >= ur.size - 2,
        ur.filterNot { t -> t.any { it.code in 0x0600..0x06FF } })

    check("Urdu is marked right-to-left", Lang.UR.rtl && !Lang.EN.rtl)
    check("prayer names translate",
        Strings.prayerName(Lang.UR, "Fajr") == "فجر" &&
        Strings.prayerName(Lang.UR, "Maghrib") == "مغرب")
    check("English prayer names pass through",
        Strings.prayerName(Lang.EN, "Fajr") == "Fajr")
    check("unknown labels fall back rather than vanish",
        Strings.prayerName(Lang.UR, "Something") == "Something")
    check("months translate", Strings.monthName(Lang.UR, 1) == "جنوری" &&
        Strings.monthName(Lang.EN, 12) == "December")
    check("all 66 cities have an Urdu name",
        Cities.all.all { Strings.CITY_UR.containsKey(it.name) },
        Cities.all.filterNot { Strings.CITY_UR.containsKey(it.name) }.map { it.name })
    check("every province translates",
        Cities.provinces.all { Strings.provinceName(Lang.UR, it) != it },
        Cities.provinces.filter { Strings.provinceName(Lang.UR, it) == it })
    check("city lookup falls back for an unknown city",
        Strings.cityName(Lang.UR, "Nowhere") == "Nowhere")

    println("\n-- update check --")
    val good = """{"latestVersionCode": 5, "latestVersionName": "1.4",
        "minSupportedVersionCode": 3,
        "downloadUrl": "https://github.com/u/r/releases/download/v1.4/app.apk",
        "notes": "Adds Urdu"}"""
    val info = UpdateCheck.parse(good)
    check("parses the version", info?.latestVersionCode == 5, info?.latestVersionCode)
    check("parses the floor", info?.minSupportedVersionCode == 3)
    check("parses the url", info?.downloadUrl?.endsWith("app.apk") == true)
    check("parses the notes", info?.notes == "Adds Urdu")

    check("below the floor is a forced update",
        UpdateCheck.check(2, good).action == UpdateAction.REQUIRED)
    check("at the floor but behind latest is optional",
        UpdateCheck.check(3, good).action == UpdateAction.OPTIONAL)
    check("one behind latest is optional",
        UpdateCheck.check(4, good).action == UpdateAction.OPTIONAL)
    check("current version needs nothing",
        UpdateCheck.check(5, good).action == UpdateAction.NONE)
    check("a successful check includes release details even when up to date",
        UpdateCheck.check(5, good).info?.latestVersionName == "1.4")
    check("a failed check is distinguishable from being up to date",
        listOf(null, "", "<html>404</html>").all { UpdateCheck.check(5, it).info == null })
    check("a newer build than published needs nothing",
        UpdateCheck.check(9, good).action == UpdateAction.NONE)

    // Failing open is the rule that matters most: a prayer app must never be
    // bricked by a network problem or a bad file.
    check("no network (null) never blocks",
        UpdateCheck.check(1, null).action == UpdateAction.NONE)
    check("empty response never blocks",
        UpdateCheck.check(1, "").action == UpdateAction.NONE)
    check("garbage never blocks",
        UpdateCheck.check(1, "<html>404 not found</html>").action == UpdateAction.NONE)
    check("truncated json never blocks",
        UpdateCheck.check(1, """{"latestVersionCode": 5""").action == UpdateAction.NONE)
    check("missing download url never blocks",
        UpdateCheck.check(1, """{"latestVersionCode": 9}""").action == UpdateAction.NONE)
    check("plain http url is rejected",
        UpdateCheck.parse("""{"latestVersionCode":9,"downloadUrl":"http://x.com/a.apk"}""")
            == null)
    check("absent floor means nothing is forced",
        UpdateCheck.check(1, """{"latestVersionCode": 9,
            "downloadUrl": "https://x.com/a.apk"}""").action == UpdateAction.OPTIONAL)

    println("\n-- date arithmetic --")
    check("month rollover", PrayerTimes.addDays(2026, 1, 31, 1) == Triple(2026, 2, 1))
    check("year rollover", PrayerTimes.addDays(2026, 12, 31, 1) == Triple(2027, 1, 1))
    check("leap day exists in 2028",
        PrayerTimes.addDays(2028, 2, 28, 1) == Triple(2028, 2, 29))
    check("no leap day in 2026",
        PrayerTimes.addDays(2026, 2, 28, 1) == Triple(2026, 3, 1))
    check("2000 was a leap year", PrayerTimes.isLeapYear(2000))
    check("1900 was not", !PrayerTimes.isLeapYear(1900))
    check("Feb 2028 has 29 days", PrayerTimes.daysInMonth(2028, 2) == 29)

    println("\n-- month table --")
    val sep = PrayerTimes.forMonth(2026, 9, isb)
    check("September has 30 rows", sep.size == 30, sep.size)
    check("rows are numbered 1..30", sep.first().first == 1 && sep.last().first == 30)
    // Days shorten through September in the northern hemisphere.
    check("Maghrib gets earlier through September",
        sep.last().second.maghrib.minutes < sep.first().second.maghrib.minutes)

    println("\n-- remote settings in update.json --")
    val withCfg = """{"latestVersionCode": 7, "downloadUrl": "https://x.com/a.apk",
        "hijriAdjust": -1, "announcement": "Eid is on Friday",
        "announcementUr": "عید جمعہ کو ہے"}"""
    val cfg = UpdateCheck.parseConfig(withCfg)
    check("reads a negative Hijri correction", cfg?.hijriAdjust == -1, cfg)
    check("reads the announcement", cfg?.announcement == "Eid is on Friday", cfg)
    check("reads the Urdu announcement", cfg?.announcementUr == "عید جمعہ کو ہے", cfg)
    val bare = UpdateCheck.parseConfig("""{"latestVersionCode": 7}""")
    check("absent fields are null, not defaults",
        bare != null && bare.hijriAdjust == null && bare.announcement == null, bare)
    check("an out-of-range correction is ignored, not clamped",
        UpdateCheck.parseConfig("""{"latestVersionCode": 7, "hijriAdjust": 9}""")
            ?.hijriAdjust == null)
    check("a page that is not ours changes nothing",
        UpdateCheck.parseConfig("<html>404</html>") == null &&
            UpdateCheck.parseConfig(null) == null)
    check("the settings do not disturb the version check",
        UpdateCheck.check(6, withCfg).action == UpdateAction.OPTIONAL)

    println("\n-- streak backup --")
    val all5 = Tracker.FARD.toSet()
    val phone = mapOf("2026-09-27" to all5, "2026-09-28" to setOf("Fajr"))
    val round = Backup.parse(Backup.serialize(phone))
    val progress = mapOf("reading" to Backup.Entry(10, 57), "study" to Backup.Entry(12, 8),
        "star.7" to Backup.Entry(10, 1), "read.56" to Backup.Entry(10, 1))
    val cloud = mapOf("reading" to Backup.Entry(7, 1), "study" to Backup.Entry(24, 15),
        "star.7" to Backup.Entry(11, 0), "studied.9" to Backup.Entry(24, 1))
    val combined = Backup.mergeLibrary(progress, cloud)
    check("reading and study have independent resume positions",
        combined["reading"]?.value == 57 && combined["study"]?.value == 15)
    check("bookmark deletion survives a restore", combined["star.7"]?.value == 0)
    check("reading and study completion are independent", combined["read.56"]?.value == 1 &&
        combined["studied.9"]?.value == 1)
    check("reading record round trip", combined.all { (k,v) -> Backup.entry(k,v.encode()) == v })
    check("old prayer-only backup preserves reading", Backup.mergeLibrary(progress,emptyMap()) == progress)
    check("repeated backups are stable", Backup.mergeLibrary(combined,progress) == combined &&
        Backup.mergeLibrary(cloud,progress) == combined)
    check("invalid reading records rejected", Backup.entry("reading","10:6237")==null &&
        Backup.entry("read.0","10:1")==null && Backup.entry("driveBackup","10:1")==null &&
        Backup.entry("language","1:12")==null && Backup.entry("study","invalid")==null)
    check("Roman Urdu retrieves the cited smiling narration",
        Deen.matchingTopics(Deen.query("Maine suna hai ke muskurana bhi sadqa hai")).firstOrNull()?.number=="1956")
    check("Urdu and English share the same topic",
        Deen.matchingTopics(Deen.query("مسکراہٹ")).firstOrNull()==Deen.matchingTopics(Deen.query("smile")).firstOrNull())
    check("standing water search shows both narrations",
        Deen.matchingTopics(Deen.query("Kharay ho kar pani peena")).take(2).map { it.number }.toSet() == setOf("5277","5615"))
    check("references support Urdu and Arabic digits", Deen.verseRef("۲:۲۵۵")==Pair(2,255) && Deen.digits("١٢٣")=="123")
    check("typo distance", Deen.oneEdit("charity","charit") && !Deen.oneEdit("faith","fatwa"))
    check("verse reference", Deen.verseRef("2:255")==Pair(2,255) && Deen.verseRef("123")==null)
    check("a backup reads back exactly what was written", round == phone, round)
    check("an unmarked day survives the round trip",
        Backup.parse(Backup.serialize(mapOf("2026-09-29" to emptySet())))
            ?.get("2026-09-29") == emptySet<String>())
    check("a file that is not ours is refused, never read as empty",
        Backup.parse("""{"days":{}}""") == null && Backup.parse(null) == null)
    check("unknown prayer names are dropped",
        Backup.parse("""{"app":"NamazTimings","days":{"2026-09-01":"Fajr,Hacked"}}""")
            ?.get("2026-09-01") == setOf("Fajr"))

    // A reinstalled phone: nothing locally, a year in the backup.
    val drive = mapOf("2026-09-27" to all5, "2026-09-28" to all5)
    check("a reinstall gets its history back",
        Backup.merge(emptyMap(), drive, emptySet()) == drive)
    // The phone's own change since the last backup wins, even an unmarking.
    val unmarked = Backup.merge(
        mapOf("2026-09-28" to setOf("Fajr")), drive, setOf("2026-09-28"))
    check("a change made on the phone beats the backup",
        unmarked["2026-09-28"] == setOf("Fajr"), unmarked)
    check("days the phone did not touch still come from the backup",
        unmarked["2026-09-27"] == all5, unmarked)
    // Days from before backup was ever switched on are not lost.
    val old = Backup.merge(mapOf("2025-01-01" to all5), emptyMap(), emptySet())
    check("days only on the phone are kept", old["2025-01-01"] == all5, old)
    check("counts only days with something marked",
        Backup.markedDays(mapOf("a" to all5, "b" to emptySet())) == 1)

    println("\n-- clock formatting --")
    check("midnight is 12:00 AM", Clock(0).format12() == "12:00 AM", Clock(0).format12())
    check("noon is 12:00 PM", Clock(720).format12() == "12:00 PM", Clock(720).format12())
    check("05:07 is 5:07 AM", Clock(307).format12() == "5:07 AM", Clock(307).format12())
    check("18:45 is 6:45 PM", Clock(1125).format12() == "6:45 PM", Clock(1125).format12())
    check("24h format pads", Clock(307).format24() == "05:07", Clock(307).format24())
    check("adding wraps past midnight", (Clock(1430) + 20).minutes == 10)
    check("subtracting wraps before midnight", (Clock(5) - 10).minutes == 1435)

    println("\n-- next prayer countdown --")
    val d = PrayerTimes.forDate(2026, 9, 19, isb)
    val beforeFajr = Clock(d.fajr.minutes - 30)
    check("before Fajr, next is Fajr in 30",
        PrayerTimes.nextPrayer(beforeFajr, d).let { it.second == "Fajr" && it.third == 30 },
        PrayerTimes.nextPrayer(beforeFajr, d))
    val afterIsha = Clock(d.isha.minutes + 10)
    check("after Isha, next is Fajr",
        PrayerTimes.nextPrayer(afterIsha, d).second == "Fajr",
        PrayerTimes.nextPrayer(afterIsha, d))
    val midday = Clock(d.zuhr.minutes + 5)
    check("after Zuhr, current is Zuhr and next is Asr",
        PrayerTimes.nextPrayer(midday, d).let { it.first == "Zuhr" && it.second == "Asr" },
        PrayerTimes.nextPrayer(midday, d))

    println("\n-- cities --")
    check("all requested cities present",
        listOf("Peshawar", "Rawalpindi", "Islamabad", "Mardan", "Kohat",
            "Mingora (Swat)", "Lahore").all { Cities.byName(it) != null })
    check("60+ cities", Cities.all.size >= 60, Cities.all.size)
    check("no duplicate names", Cities.all.map { it.name }.toSet().size == Cities.all.size)
    check("all coordinates inside Pakistan's bounding box",
        Cities.all.all { it.lat in 23.0..37.5 && it.lon in 60.0..78.0 },
        Cities.all.filter { it.lat !in 23.0..37.5 || it.lon !in 60.0..78.0 }.map { it.name })
    check("all on UTC+5", Cities.all.all { it.timezone == 5.0 })
    check("search finds Swat", Cities.search("swat").isNotEmpty())
    check("search by province", Cities.search("KP").size >= 10, Cities.search("KP").size)


    println("\n-- translations: nothing left behind --")
    run {
        // fields() is hand-written, so it silently rots when a string is added
        // to Str and not to the list. Java reflection counts the real backing
        // fields without needing kotlin-reflect on the classpath.
        val declared = Str::class.java.declaredFields.count { !it.isSynthetic }
        check("fields() lists every string in Str",
            Strings.fields(Strings.EN).size == declared,
            "listed ${Strings.fields(Strings.EN).size}, declared $declared")
        check("no English string leaked into Urdu",
            Strings.fields(Strings.EN).zip(Strings.fields(Strings.UR))
                .count { (e, u) -> e == u } == 0,
            Strings.fields(Strings.EN).zip(Strings.fields(Strings.UR))
                .filter { (e, u) -> e == u }.map { it.first })
        check("seven weekday names in both languages",
            (0..6).map { Strings.weekdayShort(Lang.EN, it) }.toSet().size == 7 &&
                (0..6).map { Strings.weekdayShort(Lang.UR, it) }.toSet().size == 7)
        check("weekdays are translated",
            (0..6).none {
                Strings.weekdayShort(Lang.EN, it) == Strings.weekdayShort(Lang.UR, it)
            })
    }

    println("\n-- finding the nearest city from a GPS fix --")
    run {
        // The strongest check: from a city's own coordinates, the nearest city
        // must be that city. If any pair of entries has swapped or mistyped
        // coordinates, this is what catches it.
        val wrong = Cities.all.filter { c ->
            Cities.nearest(c.lat, c.lon).first.name != c.name
        }
        check("every city is its own nearest city", wrong.isEmpty(),
            wrong.map { it.name })
        check("and the distance to itself is zero",
            Cities.all.all { Cities.nearest(it.lat, it.lon).second < 0.01 })

        // A point a few km outside a city still resolves to it.
        val nearPew = Cities.nearest(34.05, 71.58)
        check("just outside Peshawar resolves to Peshawar",
            nearPew.first.name == "Peshawar", nearPew.first.name)
        check("and reports a small distance", nearPew.second < 10, nearPew.second)

        // Somewhere between two cities must pick the genuinely closer one,
        // measured properly rather than by comparing raw coordinates.
        val isb = Cities.byName("Islamabad")!!
        val lhr = Cities.byName("Lahore")!!
        val midpoint = Cities.nearest((isb.lat + lhr.lat) / 2, (isb.lon + lhr.lon) / 2)
        check("a point between Islamabad and Lahore picks a real neighbour",
            Cities.distanceKm((isb.lat + lhr.lat) / 2, (isb.lon + lhr.lon) / 2,
                midpoint.first) <= Cities.all.minOf {
                    Cities.distanceKm((isb.lat + lhr.lat) / 2,
                        (isb.lon + lhr.lon) / 2, it)
                } + 0.001,
            midpoint.first.name)

        // Distances against known separations, so the maths is not just
        // self-consistent but actually right.
        check("Karachi to Lahore is about 1020 km",
            abs(Cities.distanceKm(khi.lat, khi.lon, lhr) - 1020) < 40,
            Cities.distanceKm(khi.lat, khi.lon, lhr))
        check("Islamabad to Lahore is about 270 km",
            abs(Cities.distanceKm(isb.lat, isb.lon, lhr) - 270) < 25,
            Cities.distanceKm(isb.lat, isb.lon, lhr))
        // 145 km as the crow flies, not the ~180 km by road that gets quoted.
        // Checked by hand: 1.52 degrees of longitude at this latitude is
        // 141 km, and the 0.33 degrees of latitude adds 37 km.
        check("Peshawar to Islamabad is about 145 km",
            abs(Cities.distanceKm(pew.lat, pew.lon, isb) - 145) < 10,
            Cities.distanceKm(pew.lat, pew.lon, isb))

        // Abroad must not silently resolve to a Pakistani city. Without the
        // distance check the app would put someone in Dubai on Gwadar's
        // timetable and show nothing to explain why every time was wrong.
        val dubai = Cities.nearest(25.2048, 55.2708)
        check("Dubai is further than the trusted radius",
            dubai.second > Cities.MAX_TRUSTED_KM, dubai.second)
        val london = Cities.nearest(51.5074, -0.1278)
        check("London is far outside the trusted radius",
            london.second > 4000, london.second)
        check("everywhere inside Pakistan is within the trusted radius",
            Cities.all.all { Cities.nearest(it.lat, it.lon).second <= Cities.MAX_TRUSTED_KM })
    }

    println("\n-- the Islamic calendar --")
    run {
        // The property that matters is not any single lookup but that the
        // conversion is exactly reversible. A one-day drift anywhere inside
        // the 30-year cycle would show up here and nowhere else.
        var roundTripFails = 0
        var rangeFails = 0
        var backwards = 0
        var previous = -1
        var jdn = Hijri.gregorianToJdn(1900, 1, 1)
        val end = Hijri.gregorianToJdn(2100, 1, 1)
        while (jdn < end) {
            val h = Hijri.fromJdn(jdn)
            if (Hijri.toJdn(h.year, h.month, h.day) != jdn) roundTripFails++
            if (h.month !in 1..12 || h.day !in 1..30) rangeFails++
            if (h.ordinal <= previous) backwards++
            previous = h.ordinal
            jdn++
        }
        check("every day from 1900 to 2100 converts back exactly",
            roundTripFails == 0, "$roundTripFails failures")
        check("every month is 1-12 and every day 1-30", rangeFails == 0, rangeFails)
        check("the date never goes backwards", backwards == 0, backwards)

        // The reference everyone checks a Hijri implementation against.
        val y2k = Hijri.fromGregorian(2000, 1, 1)
        check("1 January 2000 is 24 Ramadan 1420",
            y2k == HijriDate(1420, 9, 24), y2k)

        // Gregorian conversion is its own well-known trap: 1900 was not a leap
        // year and 2000 was, and a formula that gets either wrong is off by a
        // day for every date after it.
        check("1 Jan 1970 is JDN 2440588",
            Hijri.gregorianToJdn(1970, 1, 1) == 2440588L,
            Hijri.gregorianToJdn(1970, 1, 1))
        check("1 Jan 1970 was a Thursday",
            Hijri.weekdayIndex(2440588L) == 4, Hijri.weekdayIndex(2440588L))
        check("29 Feb 2000 exists and 29 Feb 1900 does not",
            Hijri.gregorianToJdn(2000, 3, 1) - Hijri.gregorianToJdn(2000, 2, 28) == 2L &&
            Hijri.gregorianToJdn(1900, 3, 1) - Hijri.gregorianToJdn(1900, 2, 28) == 1L)
        check("Gregorian conversion round-trips too",
            (0 until 40000).all {
                val j = 2400000L + it
                val (gy, gm, gd) = Hijri.jdnToGregorian(j)
                Hijri.gregorianToJdn(gy, gm, gd) == j
            })

        // Month lengths must add up, or a month grid will draw a wrong shape.
        var lengthFails = 0
        for (hy in 1440..1480) {
            val total = (1..12).sumOf { Hijri.monthLength(hy, it) }
            if (total != Hijri.yearLength(hy)) lengthFails++
            if (Hijri.toJdn(hy + 1, 1, 1) - Hijri.toJdn(hy, 1, 1) != total.toLong())
                lengthFails++
        }
        check("month lengths sum to the year, 1440-1480", lengthFails == 0, lengthFails)
        check("a leap year is 355 days and has a 30-day Dhul Hijjah",
            (1440..1480).filter { Hijri.isLeapYear(it) }.all {
                Hijri.yearLength(it) == 355 && Hijri.monthLength(it, 12) == 30
            })
        check("11 leap years in every 30",
            (1440 until 1470).count { Hijri.isLeapYear(it) } == 11,
            (1440 until 1470).count { Hijri.isLeapYear(it) })

        // The adjustment is the whole answer to moon sighting, so it has to
        // behave exactly: shift the date, and still round-trip.
        val plain = Hijri.fromGregorian(2026, 9, 22, 0)
        val plusOne = Hijri.fromGregorian(2026, 9, 22, 1)
        val minusOne = Hijri.fromGregorian(2026, 9, 22, -1)
        check("+1 moves the Islamic date one day forward",
            plusOne.day == plain.day + 1, "$plain vs $plusOne")
        check("-1 moves it one day back",
            minusOne.day == plain.day - 1, "$plain vs $minusOne")
        check("an adjusted date still converts back to the same Gregorian day",
            (-Hijri.MAX_ADJUST..Hijri.MAX_ADJUST).all { adj ->
                val h = Hijri.fromGregorian(2026, 9, 22, adj)
                Hijri.toGregorian(h.year, h.month, h.day, adj) == Triple(2026, 9, 22)
            })

        // Occasions.
        val next = Hijri.upcoming(2026, 9, 22, count = 5)
        check("five occasions come back", next.size == 5, next.size)
        check("they are in order",
            next.map { it.daysAway } == next.map { it.daysAway }.sorted(),
            next.map { it.daysAway })
        check("none of them is in the past", next.all { it.daysAway >= 0 })
        check("each one lands on its own Hijri date",
            next.all { u ->
                u.hijri.month == u.event.month && u.hijri.day == u.event.day
            })
        check("and on the Gregorian day it says",
            next.all { u ->
                val (gy, gm, gd) = u.gregorian
                Hijri.gregorianToJdn(gy, gm, gd) -
                    Hijri.gregorianToJdn(2026, 9, 22) == u.daysAway.toLong()
            })

        // The case that would otherwise return an empty list exactly when it
        // matters: standing inside Dhul Hijjah, everything left is next year.
        val inDhulHijjah = Hijri.toGregorian(1448, 12, 20)
        val fromThere = Hijri.upcoming(
            inDhulHijjah.first, inDhulHijjah.second, inDhulHijjah.third, count = 3)
        check("late in Dhul Hijjah it still finds next year's occasions",
            fromThere.size == 3 && fromThere.all { it.daysAway >= 0 },
            fromThere.map { "${it.event} +${it.daysAway}" })

        println("     today (22 Sep 2026) is " +
            Hijri.fromGregorian(2026, 9, 22).let {
                "${it.day} ${Strings.hijriMonth(Lang.EN, it.month)} ${it.year}"
            })
        for (u in next) {
            val (gy, gm, gd) = u.gregorian
            println("     ${Strings.eventName(Lang.EN, u.event).padEnd(18)} " +
                "${u.hijri.day} ${Strings.hijriMonth(Lang.EN, u.hijri.month)} " +
                "${u.hijri.year}  =  $gd/$gm/$gy  (+${u.daysAway} days)")
        }
    }

    println("\n-- Quran reader passages and translation --")
    run {
        val starts=listOf(1,8,150,400,6234)
        val first=QuranReading.passage(starts,1)
        val middle=QuranReading.passage(starts,300)
        val last=QuranReading.passage(starts,6236)
        check("first passage bounds and next start", first.start==1 && first.end==7 && first.nextStart==8)
        // Ayahs 1 to 7 are surah 1, and the second passage holds surah 2 from 1 to 30 and surah 3 from 1 to 12.
        val choices=AyahChoice.sections(listOf(1,8,38,90),QuranReading.Passage(1,8,49,50))
        fun chosen(query:String)=AyahChoice.find(choices,query).flatMap { s -> s.ayahs.map { "${s.surah}:${it-s.first+1}" } }
        check("the ayah choice holds the passage surah by surah", choices.map { Triple(it.surah,it.ayahs.first(),it.ayahs.last()) }==listOf(Triple(2,8,37),Triple(3,38,49)))
        check("an empty search offers every ayah", chosen("").size==42 && chosen("  ").size==42)
        check("an ayah number comes before longer ones", chosen("12").first()=="2:12" && chosen("3").take(2)==listOf("2:3","2:30") && "3:3" in chosen("3"))
        check("a surah and ayah find one place", listOf("3:12","3.12","3 12","\u06F3:\u06F1\u06F2","\u0663:\u0661\u0662").all { chosen(it)==listOf("3:12") })
        check("a surah alone offers its ayahs", chosen("3:").size==12 && chosen("3:").first()=="3:1")
        check("an ayah outside the passage isn't offered", listOf("31","1:1","3:13","abc","1:2:3").all { chosen(it).isEmpty() })
        fun named(query:String, current:Int=8)=AyahChoice.exact(choices,query,current)
        check("Go opens only the ayah that was named", named("25")==32 && named("3:12")==49 && named("3:1")==38 && named("")==null)
        check("a number in two surahs means the one being read", named("5")==12 && named("5",40)==42)
        check("Go does not guess", named("4:1")==null && named("3:")==null && AyahChoice.exact(AyahChoice.sections(listOf(1,8,300),
            QuranReading.Passage(2,149,259,260)),"25",200)==null)
        check("resume inside passage", middle.start==150 && middle.end==399 && middle.indexOf(300)==150)
        check("last passage cannot advance beyond Quran", last.end==6236 && last.nextStart==null)
        check("forward scroll marks only traversed verses", QuranReading.passed(middle,3,7).toList()==listOf(153,154,155,156))
        val z=java.time.ZoneId.of("Asia/Karachi")
        val now=java.time.Instant.parse("2026-01-31T15:00:00Z").toEpochMilli()
        val h=ReadingGoal.HOUR
        val goal=ReadingGoal().choose(2,now,z)
        val one=goal.record(2..2,now+1000,z)
        val anchor=now+1000
        check("goal locks on confirmation",goal.locked(now) && runCatching {goal.choose(4,now,z)}.isFailure)
        check("first ayah anchors the reminders",one.reminders(anchor)==listOf(anchor+16*h,anchor+23*h))
        check("rereading doesn't inflate streak",one.record(2..2,anchor+h,z).streak==0)
        val met=one.record(3..4,anchor+3*h,z)
        check("only one daily increment",met.streak==1 && met.record(7..8,anchor+4*h,z).streak==1)
        check("no more reminders until next day",met.reminders(anchor+3*h)==listOf(anchor+40*h,anchor+47*h))
        check("missing a goal breaks lock",!one.locked(anchor+24*h) && one.current(anchor+24*h).read.isEmpty())
        check("inactive day resets streak",met.current(anchor+48*h).streak==0)
        check("next day can reread same verses",met.record(2..3,anchor+24*h,z).streak==2)
        var month=met
        repeat(27) { month=month.record(2..3,anchor+(it+1)*24*h,z) }
        check("calendar month unlock",month.streak==28 && month.locked(anchor+27*24*h) && !month.locked(anchor+28*24*h))
        val london=City("London","England",51.5074,-.1278,country="GB",zoneName="Europe/London")
        val ny=City("New York","NY",40.7128,-74.006,country="US",zoneName="America/New_York")
        check("seasonal city offsets", london.offset(java.time.LocalDate.of(2026,6,1))==1.0 &&
            london.offset(java.time.LocalDate.of(2026,1,1))==0.0)
        check("DST overnight Fajr matches following day",
            PrayerTimes.forDate(2026,3,7,ny).nextFajr==PrayerTimes.forDate(2026,3,8,ny).fajr)
        check("US local solar noon",PrayerTimes.forDate(2026,7,1,ny).zuhr.minutes in 770..800)
        check("backward scroll marks nothing", QuranReading.passed(middle,7,3).isEmpty())
        check("footer counts last verse", QuranReading.passed(last,2,3).toList()==listOf(6236))
        check("Urdu editions can only play their own translation", QuranReading.urduEditions.all {
            QuranReading.translationVoice(it)==when(it) {
                QuranReading.JALANDHRY -> QuranReading.SHAMSHAD
                else -> QuranReading.DISPLAYED_URDU
            }
        })
        check("English editions can only play their own translation", QuranReading.englishEditions.all {
            QuranReading.translationVoice(it)==when(it) {
                QuranReading.SAHEEH -> QuranReading.IBRAHIM
                QuranReading.ROWWAD -> QuranReading.ROWWAD_VOICE
                else -> QuranReading.DISPLAYED_ENGLISH
            }
        })
        check("matching text to speech available even for recorded works",
            QuranReading.translationVoice(QuranReading.SAHEEH,true)==QuranReading.DISPLAYED_ENGLISH &&
            QuranReading.translationVoice(QuranReading.JALANDHRY,true)==QuranReading.DISPLAYED_URDU)
        check("Usmani offers translation speech only", QuranReading.translationVoice(3)==QuranReading.DISPLAYED_URDU)
        // Escapes keep the invisible spaces and combining signs readable here.
        check("waqf sign joins its word", QuranReading.forDisplay("\u0628\u064E \u06DB \u0641 \u06DA")=="\u0628\u064E\u06DB \u0641\u06DA")
        val bismillah="\u0628\u0650\u0633\u0652\u0645\u0650 \u0671\u0644\u0644\u0651\u064E\u0647\u0650 \u0671\u0644\u0631 \u0671\u0644\u062D"
        check("Bismillah gets its own line", QuranReading.opening(2,1,"$bismillah \u0627\u0644\u0653\u0645\u0653")==(bismillah to "\u0627\u0644\u0653\u0645\u0653") &&
            QuranReading.opening(108,1,"$bismillah \u0625\u0646 \u0627")==(bismillah to "\u0625\u0646 \u0627"))
        check("Al-Faatiha, At-Tawbah and later ayahs are not split", listOf(1 to 1,9 to 1,2 to 2).all { (s,a) ->
            "$bismillah \u0625\u0646".let { QuranReading.opening(s,a,it)==(null to it) } })
        check("only 112 surahs open with a separate Bismillah", (1..114).count(QuranReading::hasBismillah)==112)
        // Run from the project folder: these read the pages, text and timings that ship with the app.
        val print=java.io.File("app/src/main/assets/"+PrintedPages.ASSET).useLines { PrintedPages.read(it) }
        val stored=java.io.File("app/src/main/assets/quran-indopak.txt").readLines().filter { it[0].isDigit() }.map { it.split('|') }
        val ayahs=stored.mapIndexed { i,(s,a,text) ->
            PrintedPages.Ayah(i+1,s.toInt(),a.toInt(),QuranReading.indoPak(s.toInt(),a.toInt(),text,stored[0][2])) }
        fun ref(id:Int)=ayahs[id-1].let { "${it.surah}:${it.ayah}" }
        for(indoPak in listOf(true,false)) {
            val name=if(indoPak) "IndoPak" else "Madinah"
            val all=print.pages(1,QuranReading.LAST,indoPak)
            check("$name pages hold every ayah once and in order", all.first().start==1 && all.last().end==QuranReading.LAST &&
                all.zipWithNext().all { (a,b)->a.end+1==b.start && a.number+1==b.number } && all.size==if(indoPak) 610 else 604)
        }
        check("IndoPak Paras begin with the words they are named after", listOf(4 to "3:92",7 to "5:83",11 to "9:94",14 to "15:2",
            20 to "27:60",21 to "29:45",23 to "36:22",30 to "78:1").all { (para,ayah)->ref(print.paras[para-1])==ayah })
        val paraPages=print.paras.indices.map { i -> print.pages(print.paras[i],(print.paras.getOrNull(i+1) ?: 6237)-1,true) }
        check("an IndoPak Para never shares a page with another", paraPages.sumOf { it.size }==610 && paraPages.count { it.size==20 }==27)
        check("a Madinah Para can begin inside a page", print.pages(386,390,false).single().let { it.start==386 && it.end==390 && it.number==62 })
        check("pages carry the number printed on them", print.pages(1,1,true).single().number==2 &&
            ayahs.first { it.surah==15 && it.ayah==19 }.let { print.pages(it.id,it.id,true).single().number==264 })
        // Every line of every page, with the surah names and Bismillahs that share the fifteen lines.
        val sheets=print.pages(1,QuranReading.LAST,true).associate { it.number to PrintedPages.rows(ayahs.subList(it.start-1,it.end),it.lines!!) }
        check("every full IndoPak page has fifteen lines", sheets.filter { it.key in 4..610 }.all { it.value.size==15 },
            sheets.filter { it.key in 4..610 && it.value.size!=15 }.keys)
        val drawn=sheets.values.flatten()
        check("every surah is named once, with its Bismillah", drawn.filterIsInstance<PrintedPages.Row.Title>().map { it.surah }==(1..114).toList() &&
            drawn.count { it is PrintedPages.Row.Bismillah }==112)
        val words=drawn.filterIsInstance<PrintedPages.Row.Line>().flatMap { it.words }
        check("the lines spell out the whole Quran unchanged", words.groupBy { it.ayah }.let { all ->
            ayahs.all { a -> all.getValue(a.id).joinToString(" ") { it.text }==stored[a.id-1][2] } })
        val compared=java.security.MessageDigest.getInstance("SHA-256")
        java.io.File("app/src/main/assets/"+PrintedPages.ASSET).readLines().filter { it[0]!='#' }.forEach { compared.update((it+"\n").toByteArray()) }
        check("the pages are the ones compared with the print", compared.digest().joinToString("") { "%02x".format(it) }==
            "b0cdb984702a6b916adb2f3893ab387cc0742020931fce201ed053f847761daa")
        check("an ayah's number never starts a line", drawn.filterIsInstance<PrintedPages.Row.Line>().none { it.words.first().number })
        check("lines break as in the printed copy", (sheets.getValue(264)[14] as PrintedPages.Row.Line).words.let { it.size==9 && it.last().number && ref(it.last().ayah)=="15:33" } &&
            sheets.getValue(262).map { it::class.simpleName }.takeLast(3)==listOf("Title","Bismillah","Line"))
        val timings=java.io.File("app/src/main/assets/"+FullRecitation.ASSET).readBytes()
        val recordings=QuranReading.reciters.associate { it.id to FullRecitation.read(timings,it.id) }
        check("every reciter has full recordings", recordings.values.all { it!=null } && FullRecitation.read(timings,999)==null)
        val everything=recordings.values.map { it!!.takes(1,QuranReading.LAST) }
        check("full recordings hold every ayah once and in order", everything.all { all ->
            all.size==114 && all.first().first==1 && all.last().last==QuranReading.LAST && all.zipWithNext().all { (a,b)->a.last+1==b.first } })
        check("no part reaches past its recording", everything.flatten().all { it.from>=0 && it.length>0 && it.from+it.length<=it.fileSize })
        val turki=recordings.getValue(25)!!
        val firstPara=turki.takes(1,148)
        check("a Para plays as one part for each surah", firstPara.map { it.first to it.last }==listOf(1 to 7,8 to 148))
        check("a Para stops where the next one begins", recordings.values.all { full ->
            val ending=full!!.takes(1,148).last()
            full.takes(149,259).single().from==ending.from+ending.length })
        val three=turki.takes(10,12).single()
        val lengths=(10..12).map { turki.takes(it,it).single().millis }
        check("ayahs change at the moment the next one begins", three.millis==lengths.sum() && three.ayahAt(0)==10 &&
            three.ayahAt(lengths[0]-1L)==10 && three.ayahAt(lengths[0].toLong())==11 && three.ayahAt(Long.MAX_VALUE)==12)
        check("bytes match the time they play", turki.takes(8,8).single().let { it.length==it.millis*192L/8 }, lengths)
        check("Abdul Basit's incomplete Al-Baqara is replaced", recordings.getValue(10)!!.takes(7,8).map { it.url.substringAfterLast("//").substringBefore('/') }==
            listOf("download.quranicaudio.com","cdn.mp3quran.net"))
        check("consecutive waqf signs join the same word", QuranReading.forDisplay("\u0627 \u06DC \u06D7 \u0647")=="\u0627\u06DC\u06D7 \u0647")
        check("hamza after dagger alef is drawn as a letter", QuranReading.forDisplay("\u0631\u064E\u0670\u0654\u0652\u062A")=="\u0631\u064E\u0670\u0621\u0652\u062A")
        check("other hamzas stay on their letters", "\u0644\u0652\u0640\u064E\u0654\u0627 \u0640\u0670\u0653\u0650\u0654".let { QuranReading.forDisplay(it)==it })
        check("rub and sajdah marks keep their spaces", "\u06DE \u0628 \u06E9".let { QuranReading.forDisplay(it)==it })
        check("a Madinah ayah closes with its number", QuranReading.madinah(2,286,"\u0628 \u06DA")==
            QuranReading.Printed(null,"\u0628\u06DA","\u06DD\u0662\u0668\u0666"))
        // Run from the project folder: this reads the IndoPak text that ships with the app.
        val indoPak=java.io.File("app/src/main/assets/quran-indopak.txt").readLines().filter { it.first().isDigit() }
        val printed=indoPak.map { line -> line.split('|',limit=3).let { (s,a,t) ->
            Triple(s.toInt(),a.toInt(),QuranReading.indoPak(s.toInt(),a.toInt(),t,indoPak[0].substringAfterLast('|'))) } }
        check("the IndoPak text is the verified one", java.security.MessageDigest.getInstance("SHA-256")
            .digest(indoPak.joinToString("") { it+"\n" }.toByteArray()).joinToString("") { "%02x".format(it) }==
            "c72a97900a0a94cb1865ff508fef721e9efe96a71837b044e4b2e5efdc79f692")
        check("every IndoPak ayah closes with its own number", printed.size==QuranReading.LAST && printed.all { (_,a,page) ->
            page.end.takeWhile { it in '\u0660'..'\u0669' }.map { it-'\u0660' }.joinToString("")==a.toString() &&
            page.end.dropWhile { it in '\u0660'..'\u0669' }.all { it in '\uFD50'..'\uFDFF' } &&
            page.text.isNotBlank() && page.text.none { it in '\u0660'..'\u0669' || it=='\u00A0' } })
        check("IndoPak surahs open with Al-Faatiha's Bismillah", printed[0].third.bismillah==null &&
            printed.all { (s,a,page) -> page.bismillah==if(a==1 && QuranReading.hasBismillah(s)) printed[0].third.text else null } &&
            printed.count { it.third.bismillah!=null }==112)
        check("no narrator replaces a mismatched text", (0..7).all {
            !QuranReading.downloadableVoice(QuranReading.translationVoice(it))
        })
        check("only current recorded voices can be downloaded",(0..2).all(QuranReading::downloadableVoice) && !QuranReading.downloadableVoice(3) &&
            !QuranReading.downloadableVoice(QuranReading.DISPLAYED_URDU))
        check("recorded tracks keep distinct stable file names",
            QuranReading.audioFileName(2,141,0)=="0-002141.mp3" &&
            QuranReading.audioFileName(2,141,2)=="2-002141.mp3")
        val reciters=QuranReading.reciters
        check("Alafasy stays the default for new and unknown preferences",
            listOf(0,-1,999,QuranReading.SHAMSHAD).all { QuranReading.reciterOrDefault(it).id==0 } &&
            QuranReading.audioUrl(2,255,0)=="https://everyayah.com/data/Alafasy_128kbps/002255.mp3")
        check("reciter recordings and offline files are distinct",
            reciters.map { QuranReading.audioFileName(2,255,it.id) }.distinct().size==reciters.size &&
            reciters.map { QuranReading.audioUrl(2,255,it.id) }.distinct().size==reciters.size)
        check("Tanzil reciters use the selected ayah",
            QuranReading.audioUrl(2,255,12)=="https://tanzil.net/res/audio/sudais/002255.mp3" &&
            reciters.filter { it.provider==QuranReading.AudioProvider.TANZIL }.all {
                QuranReading.audioUrl(114,6,it.id)=="https://tanzil.net/res/audio/${it.recording}/114006.mp3" })
        check("Badr Al-Turki requests one ayah from MP3Quran",
            QuranReading.reciterOrDefault(25).name=="Badr Al-Turki" &&
            QuranReading.audioUrl(2,255,25)=="https://api.mp3quran.net/v4/recitations/badr-turki/r1/surahs/2/clip?ayah=255")
        check("Yasser Al-Dousary uses EveryAyah with a padded reference",
            QuranReading.reciterOrDefault(26).name=="Yasser Al-Dousary" &&
            QuranReading.audioUrl(114,6,26)=="https://everyayah.com/data/Yasser_Ad-Dussary_128kbps/114006.mp3")
        check("all reciters restore using stable IDs",reciters.all {
            QuranReading.reciterOrDefault(it.id)==it && Backup.entry("reciter","1000:${it.id}")?.value==it.id
        })
        check("translation and retired voices cannot be selected as reciters",(1..9).all {
            !QuranReading.isRecitation(it) && Backup.entry("reciter","1000:$it")==null
        })
        check("no synthesized voice MP3 or invalid ayah is requested",
            runCatching{QuranReading.audioFileName(1,1,4)}.isFailure &&
            runCatching{QuranReading.audioFileName(0,1,0)}.isFailure)
        check("fifth Urdu translator has stable distinct ID", QuranReading.edition(0,4,0)==QuranReading.JALANDHRY &&
            QuranReading.isUrduEdition(QuranReading.JALANDHRY))
        check("English translation IDs remain unchanged", (0..3).all { QuranReading.edition(5,4,it)==4+it })
        check("every translator can be restored",
            QuranReading.urduEditions.indices.all { Backup.entry("ur","1000:$it")?.value==it } &&
            QuranReading.englishEditions.indices.all { Backup.entry("en","1000:$it")?.value==it } &&
            Backup.entry("deviceUr","1000:1")!=null && Backup.entry("deviceEn","1000:1")!=null)
        check("fifth Urdu translator can be backed up", Backup.entry("ur","1000:4")?.value==4)
        check("English tafseers choose English text and audio", (4..7).all {
            QuranReading.edition(it,2,1)==5 && QuranReading.translationVoice(5)==QuranReading.DISPLAYED_ENGLISH
        })
    }

    println("\n-- theme choices --")
    run {
        check("fresh install uses default theme", ThemeMode.fromPreference(null) == ThemeMode.SYSTEM)
        check("unknown theme preference falls back to default", ThemeMode.fromPreference("unknown") == ThemeMode.SYSTEM)
        ThemeMode.entries.forEach { mode ->
            check("theme $mode round-trips through preferences", ThemeMode.fromPreference(mode.name) == mode)
        }
        check("default follows a light system", !ThemeMode.SYSTEM.isDark(false))
        check("default follows a dark system", ThemeMode.SYSTEM.isDark(true))
        check("light overrides a dark system", !ThemeMode.LIGHT.isDark(true))
        check("dark overrides a light system", ThemeMode.DARK.isDark(false))
        check("English theme labels are distinct",
            setOf(Strings.EN.themeDefault, Strings.EN.themeLight, Strings.EN.themeDark).size == 3)
        check("Urdu has its own theme labels",
            Strings.UR.themeDefault != Strings.EN.themeDefault &&
                Strings.UR.themeLight != Strings.EN.themeLight && Strings.UR.themeDark != Strings.EN.themeDark)
    }

    println("\n-- alerts: what fires and when --")
    run {
        val t = PrayerTimes.forDate(2026, 9, 19, pew)
        val a = Alerts.forDay(t)

        check("five starts and five warnings", a.size == 10, a.size)
        check("all sorted by time", a.map { it.at } == a.map { it.at }.sorted())

        val starts = a.filter { it.kind == AlertKind.PRAYER_START }
        check("a start for every fard prayer",
            starts.map { it.prayer }.toSet() == Tracker.FARD.toSet(),
            starts.map { it.prayer })
        check("each start is at the azan time",
            t.list().all { (name, s, _) ->
                starts.first { it.prayer == name }.at == s.minutes
            })

        val warns = a.filter { it.kind == AlertKind.QAZA_WARNING }
        check("a warning for every fard prayer",
            warns.map { it.prayer }.toSet() == Tracker.FARD.toSet(),
            warns.map { it.prayer })
        check("each warning is exactly 15 minutes before the window closes",
            t.list().all { (name, _, e) ->
                warns.first { it.prayer == name }.minuteOfDay ==
                    ((e.minutes - 15) + 1440) % 1440
            })

        // The one that midnight breaks. Isha ends at tomorrow's Subh Sadiq, so
        // its warning must land on the NEXT day, not at 4 AM this morning.
        val ishaWarn = warns.first { it.prayer == "Isha" }
        check("Isha's warning lands tomorrow", ishaWarn.at >= 1440, ishaWarn.at)
        check("Isha's warning is after Isha starts",
            ishaWarn.at > t.isha.minutes, "${ishaWarn.at} vs ${t.isha.minutes}")
        check("Isha's warning day offset is 1", ishaWarn.dayOffset == 1, ishaWarn.dayOffset)
        check("the other four warnings land today",
            warns.filter { it.prayer != "Isha" }.all { it.dayOffset == 0 })

        check("request codes are unique",
            a.map { it.requestCode }.toSet().size == 10,
            a.map { it.requestCode })
    }

    println("\n-- alerts: sweep, a warning must never precede its own azan --")
    run {
        var bad = 0
        for (c in listOf(khi, isb, lhr, pew, Cities.byName("Gilgit")!!,
                         Cities.byName("Gwadar")!!)) {
            for (mo in 1..12) for (day in listOf(1, 21)) {
                val t = PrayerTimes.forDate(2026, mo, day, c)
                val a = Alerts.forDay(t)
                for ((name, s, e) in t.list()) {
                    val w = a.firstOrNull {
                        it.kind == AlertKind.QAZA_WARNING && it.prayer == name
                    } ?: continue
                    val endAbs = if (e.minutes <= s.minutes) e.minutes + 1440 else e.minutes
                    if (w.at <= s.minutes || w.at >= endAbs) bad++
                }
            }
        }
        check("every warning sits inside its own window, 6 cities x 12 months",
            bad == 0, "$bad violations")
    }

    println("\n-- alerts: what gets armed --")
    run {
        val t = PrayerTimes.forDate(2026, 9, 19, isb)
        val tm = PrayerTimes.forDate(2026, 9, 20, isb)

        val yd = PrayerTimes.forDate(2026, 9, 18, isb)
        val atDawn = Alerts.toArm(yd, t, tm, nowMinutes = 3 * 60)
        check("arming at 3 AM gives ten alarms", atDawn.size == 10, atDawn.size)
        // At 3 AM the Isha actually running belongs to YESTERDAY, and its
        // qaza warning is roughly ninety minutes away. Building the list from
        // today and tomorrow alone puts that warning a full day late, so the
        // one alert the user needed never arrives.
        val imminent = atDawn.first()
        check("the next alarm at 3 AM is yesterday's Isha qaza warning",
            imminent.kind == AlertKind.QAZA_WARNING &&
                imminent.prayer == "Isha" && imminent.fromDayOffset == -1,
            imminent)
        check("and it is within two hours, not a day away",
            imminent.at - 3 * 60 in 1..120, imminent.at - 3 * 60)
        check("no two alarms share a slot",
            atDawn.map { it.requestCode }.toSet().size == atDawn.size)
        check("everything armed is in the future",
            atDawn.all { it.at > 3 * 60 })
        check("armed list is in time order",
            atDawn.map { it.at } == atDawn.map { it.at }.sorted())

        // Late at night almost nothing is left today, so the list has to reach
        // into tomorrow or the chain dies overnight.
        val lateNight = Alerts.toArm(yd, t, tm, nowMinutes = 23 * 60 + 30)
        check("arming at 11:30 PM still covers tomorrow",
            lateNight.size == 10, lateNight.size)
        check("tomorrow's Fajr is armed",
            lateNight.any { it.prayer == "Fajr" && it.kind == AlertKind.PRAYER_START &&
                it.at == tm.fajr.minutes + 1440 },
            lateNight.filter { it.prayer == "Fajr" }.map { it.at })
        check("nothing armed in the past", lateNight.all { it.at > 23 * 60 + 30 })

        // The distinction that caused a real bug: an alert can ring tomorrow
        // about a prayer that belongs to today. Whoever fires it has to read
        // the right day's marked prayers. Arming at midday, when yesterday is
        // entirely behind us, isolates that case.
        val atNoon = Alerts.toArm(yd, t, tm, nowMinutes = 12 * 60)
        check("nothing from yesterday survives a midday arming",
            atNoon.none { it.fromDayOffset == -1 },
            atNoon.filter { it.fromDayOffset == -1 })
        val ishaWarn = atNoon.first {
            it.prayer == "Isha" && it.kind == AlertKind.QAZA_WARNING
        }
        check("today's Isha warning rings tomorrow about today's prayer",
            ishaWarn.dayOffset == 1 && ishaWarn.fromDayOffset == 0, ishaWarn)
        val tomorrowFajr = lateNight.first {
            it.prayer == "Fajr" && it.kind == AlertKind.PRAYER_START
        }
        check("tomorrow's Fajr rings tomorrow about tomorrow's prayer",
            tomorrowFajr.dayOffset == 1 && tomorrowFajr.fromDayOffset == 1,
            tomorrowFajr)
        check("anything still ringing today belongs to today or earlier",
            atNoon.filter { it.dayOffset == 0 }.all { it.fromDayOffset <= 0 })
        check("a prayer never belongs to a day after the one it rings on",
            (atDawn + atNoon + lateNight).all { it.fromDayOffset <= it.dayOffset })
    }

    println("\n-- alerts: staying quiet when it should --")
    run {
        val a = Alert(AlertKind.QAZA_WARNING, "Asr", 17 * 60)
        check("silent once the prayer is marked",
            !Alerts.stillRelevant(a, 17 * 60, setOf("Asr")))
        check("fires on time when unmarked",
            Alerts.stillRelevant(a, 17 * 60, emptySet()))
        check("fires three minutes late",
            Alerts.stillRelevant(a, 17 * 60 + 3, emptySet()))
        check("stays silent an hour late",
            !Alerts.stillRelevant(a, 18 * 60, emptySet()))
        // An Isha warning lands after midnight; the grace check must not treat
        // "one minute early" as "1439 minutes late".
        val night = Alert(AlertKind.QAZA_WARNING, "Isha", 1440 + 4 * 60 + 20)
        check("a post-midnight warning fires at its own time",
            Alerts.stillRelevant(night, 4 * 60 + 20, emptySet()))
        check("a post-midnight warning fires a minute early",
            Alerts.stillRelevant(night, 4 * 60 + 19, emptySet()))
    }

    println("\n-- streaks: current and longest together --")
    run {
        val all = { _: Int, _: Int, _: Int -> true }
        val none = { _: Int, _: Int, _: Int -> false }

        val lastThirty = { y: Int, m: Int, d: Int ->
            daysBetween(2026, 9, 19, y, m, d) in 0..29
        }
        val perfect = streakSummary(2026, 9, 19, 60, lastThirty)
        check("an unbroken month is both current and best",
            perfect.current == 30 && perfect.best == 30 && perfect.currentIsBest,
            perfect)
        // currentStreak deliberately has no window: it walks back until it
        // finds an incomplete day. Only the *best* search is windowed.
        val forever = streakSummary(2026, 9, 19, 30, all)
        check("an endless history does not spin forever",
            forever.current in 3650..3651 && forever.best == forever.current, forever)

        val empty = streakSummary(2026, 9, 19, 30, none)
        check("nothing prayed means no streak at all",
            empty.current == 0 && empty.best == 0 && !empty.currentIsBest, empty)

        // Complete for the last 3 days, a gap, then a 10-day run before it.
        val gapped = { y: Int, m: Int, d: Int ->
            val days = daysBetween(2026, 9, 19, y, m, d)   // 0 = today
            days in 0..2 || days in 4..13
        }
        val mixed = streakSummary(2026, 9, 19, 60, gapped)
        check("current streak is the recent run", mixed.current == 3, mixed)
        check("best streak is the older, longer run", mixed.best == 10, mixed)
        check("current is correctly not the best", !mixed.currentIsBest, mixed)

        // Today unfinished must not zero the streak, and must not zero the best.
        val exceptToday = { y: Int, m: Int, d: Int ->
            daysBetween(2026, 9, 19, y, m, d) in 1..7
        }
        val pending = streakSummary(2026, 9, 19, 60, exceptToday)
        check("an unfinished today leaves the streak standing",
            pending.current == 7, pending)
        check("best still sees the run behind today", pending.best == 7, pending)
        check("current counts as best when they match",
            pending.currentIsBest, pending)

        // A run longer than the look-back window must never report best < current.
        val longRun = streakSummary(2026, 9, 19, 5, all)
        check("best is never shorter than current",
            longRun.best >= longRun.current, longRun)
    }

    println("\n-- printed sample: Islamabad, 19 Sep 2026 (Karachi method, Hanafi) --")
    val s = PrayerTimes.forDate(2026, 9, 19, isb)
    println("     Sehri ends  ${s.sehriEnd.format12()}")
    println("     Fajr        ${s.fajr.format12()}   until ${s.fajrEnd.format12()}")
    println("     Sunrise     ${s.sunrise.format12()}")
    println("     Zuhr        ${s.zuhr.format12()}   until ${s.zuhrEnd.format12()}")
    println("     Asr         ${s.asr.format12()}   until ${s.asrEnd.format12()}")
    println("     Maghrib     ${s.maghrib.format12()}   until ${s.maghribEnd.format12()}")
    println("     Iftar       ${s.iftar.format12()}")
    println("     Isha        ${s.isha.format12()}   until ${s.ishaEnd.format12()}")

    println("\n$passed passed, $failed failed\n")
    if (failed > 0) kotlin.system.exitProcess(1)
}
