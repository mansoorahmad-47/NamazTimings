<div align="center">

# Namaz Timings

**Local prayer times — accurate, offline, and free.**

[![Download](https://img.shields.io/badge/Download-NamazTimings.apk-D9B45B?style=for-the-badge&logo=android&logoColor=white)](https://github.com/mansoorahmad-47/NamazTimings/releases/latest/download/NamazTimings.apk)

[![Latest release](https://img.shields.io/github/v/release/mansoorahmad-47/NamazTimings?label=latest%20version&color=4EC27F)](https://github.com/mansoorahmad-47/NamazTimings/releases/latest)
[![Build](https://github.com/mansoorahmad-47/NamazTimings/actions/workflows/build-apk.yml/badge.svg)](https://github.com/mansoorahmad-47/NamazTimings/actions)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84)](#will-it-run-on-my-phone)

*244 countries and territories · English and Urdu · No ads · No account · No tracking*

</div>

<!--
  NOTE: the build badge above points at `.github/workflows/build-apk.yml`.
  If your workflow file has a different name (GitHub's "new workflow" button
  creates `blank.yml`), change the filename in that badge URL or it will just
  show "no status".

  Screenshots go here once you have them. Take 3-4 on a phone, drop them in a
  folder called `screenshots/` in this repo, and uncomment the block below.

  <p align="center">
    <img src="screenshots/today.png"  width="200">
    <img src="screenshots/month.png"  width="200">
    <img src="screenshots/qibla.png"  width="200">
  </p>
-->

---

## Install it

1. Tap the gold **Download** button above. The file `NamazTimings.apk` will
   download — that link always gives you the newest version.
2. Open the downloaded file. Android will ask whether to allow installing apps
   from your browser. Say yes; it only asks the first time.
3. Tap **Install**, then open the app.
4. It will ask where you are. Tap **Use my location** and it picks your city by
   itself, or tap **Choose my city** and find it in the list. It only asks once.

That's it. Everything else works without any setup.

> **Updating from an older version?** Just install the new file over the top —
> your streaks and marked prayers are kept. If Android says *"App not
> installed"*, you have a very early copy from before the app was properly
> signed; uninstall it first, then install this one. That only happens once.

---

## What it does

**Every prayer with a start *and* an end.** The end is the part most apps leave
out, and it is the one that matters: once that time passes, the prayer becomes
**qaza** and has to be made up.

| Prayer | Starts at | Window closes at |
| --- | --- | --- |
| Fajr | Subh Sadiq | Sunrise |
| Zuhr | After solar noon | Asr |
| Asr | Shadow length rule | Maghrib |
| Maghrib | Sunset | Isha |
| Isha | Twilight ends | One minute before the next Fajr |

**Starts** shows when the prayer window opens. Local mosques may call the azan later.
**Sehri and Iftar** are shown separately, with a small caution margin —
three minutes before Subh Sadiq for Sehri, two minutes after sunset for Iftar.

**The home screen leads with the current prayer and its countdown.** A progress
bar shows how much of the window has elapsed. The countdown turns red during
the last half hour if the prayer is still unmarked. The strip below shows the
next time, and the timetable lists the start and qaza times for all five prayers.

The default theme follows your phone. In Settings > Appearance, choose Light mode or Dark mode instead. First Light features a
sunlit Faisal Mosque in cream and jade. Blue Hour pairs a twilight mosque
with deep teal and gold. Both use the same arch-and-sun app icon.

**Notifications.** One when each prayer's time begins, and a warning fifteen
minutes before a window closes — but only if you have not marked that prayer
yet. Mark Asr at four o'clock and the 5:55 warning never arrives. Both can be
switched off in Settings.

**Quran.** The first card opens the Arabic reader. The second opens Translation
& Tafseer. Each keeps its own reading position and records the ayahs traversed
as you scroll. Switch between Surahs and Paras, choose Read or Study, then
open a passage. A Para includes its whole verse range, even when it crosses a
Surah boundary. A banner opens each Surah inside a Para and a gold line closes
it. Search by name, number or reference such as 2:255. Resume remembers the
passage mode. Previews leave both reading positions unchanged.

Tap an ayah that shows Read ✓ to unmark it. Reset at the top of a Surah or
Para clears all its read marks and returns to its first ayah. Bookmarks and
the streak stay as they are.

**Printed pages.** Choose Pages on the Quran tab to read each Para as the pages
of a printed Quran, turned from right to left. Every page ends with an ayah. In
the IndoPak script they are the pages of the 15-line Quran printed in Lahore:
the same 15 lines, breaking at the same words, and usually 20 pages to a Para. In
the Madinah script each page holds the same ayahs as in the Madinah Mushaf, but
its lines break where they fit. The page number in print is shown above the text.
The whole page fits the screen. Tap Aa for the size chosen in Reading settings
and scroll instead.
Recite plays from the chosen ayah to the end of the Para, highlights the current
ayah and turns the pages. It streams the reciter’s full-Surah recordings, so
there is no break between ayahs. What you hear is saved on the phone. To listen
offline, open Downloads and save the unbroken recitation first. Without internet
or a saved copy, it plays the ayahs you have downloaded one by one. The screen
stays on while it plays; leaving the app or locking the phone stops it. Turning
a page counts its ayahs as read after ten seconds on it.

**Moving around.** Tap Surah, Para or Pages at the top of an open passage to
change between them. The other view opens at the same ayah. A recitation stops
there; tap Recite to go on. Study has the same choice between Surah and Para.

Tap Ayah beside Recite to choose where to start: pick a number, or type one such
as 25 or 2:255. In a Surah or Para, drag the handle at the edge to move through
the whole passage. The ayah reached shows beside it, also while you swipe. Ayahs
skipped with the handle or the selector don’t count as read.

**Reading settings.** Open the Quran gear or Settings → Reading settings.
Choose a language, translator, translation audio and Tafseer. Switching the
Tafseer language recalls the translator selected for that language.

**Quran script.** Reading settings also offers two scripts for the Arabic:
IndoPak, the default, as printed in Pakistan and India, and Madinah. IndoPak
ayahs keep their own pause signs and mark each ruku and sajdah on the ayah
number. Seven Paras (4, 7, 11, 14, 20, 21 and 23) start at another ayah in IndoPak
prints than in the Madinah Mushaf, and the app follows the chosen script.
Recitation, bookmarks and progress work the same in both. The choice stays on
this phone and isn’t part of the backup.

The app offers seven Urdu and six English translations. Four in each language
are bundled. The Taqi Usmani editions, Maududi, Muhammad Karam Shah and
Saheeh International download on request. The source list includes
[Tanzil translations](https://tanzil.net/trans/), [Quran API](https://github.com/fawazahmed0/quran-api)
and [QuranEnc’s Rowwad edition](https://quranenc.com/en/browse/english_rwwad/).

| Translation | Recorded audio |
| --- | --- |
| Fateh Muhammad Jalandhry | Shamshad Ali Khan |
| Saheeh International | Ibrahim Walk |
| Rowwad Translation Center | QuranEnc |

Tap an ayah to select it. Recite and Translation start at the highlighted
reference and continue through the passage. The speaker under the text plays
one translation. The Arabic button on each card plays one recitation.
Continuous playback of a recording loads up to two ayahs ahead within
the current Surah or Para. It prepares the next ayah while the current one
plays. Download the passage first if the connection is slow.

Choose a Quran reciter during setup or in Reading settings. Preview plays
Al-Fatihah 1:1 without changing reading progress. Mishary Alafasy remains
the default, including when you skip setup. Recitations come from
[Tanzil](https://tanzil.net/), [EveryAyah](https://everyayah.com/) and
[MP3Quran](https://www.mp3quran.net/). Badr Al-Turki’s recordings can take
a few seconds to prepare the first time you play an ayah. Translation audio
is selected separately.

The default Urdu pair is Fateh Muhammad Jalandhry with Shamshad Ali Khan.
For editions with no matching recorded ayah, download the optional 114 MB
Urdu voice from Reading settings or the first time you tap play.
The app verifies the file before it can be used. Pronunciation may vary.

The [MMS Urdu voice](https://huggingface.co/codebucketsolutions/bolo-mms-tts-urdu)
is licensed for non-commercial use under CC BY-NC 4.0. Attribution and
license details are in [the voice license](app/src/main/assets/licenses/urdu-voice.txt).
Run `python tools/build_urdu_voice.py` to verify the remote file and prepare
its tokens and attribution. Only the runtime and tokens ship with the app.

**Quran streak.** Choose a daily goal on the Quran tab. Quran reading counts
distinct ayahs per 24 hours from the first recorded ayah. A missed day unlocks
the goal early. Otherwise it unlocks after one calendar month. If the goal is
incomplete, Android schedules reminders after 16 and 23 hours. The streak is local.

**Names.** Both offline lists offer vocalized Arabic text and Urdu and English
meanings. The collections are traditional selections; scholarly lists vary.
See the sources in the app assets.

**Offline downloads.** Choose Downloads in a Surah or Para, or Reading
settings → Offline downloads for the whole Quran. Text & Tafseer saves the
selected translation and commentary. Seven commentaries are available by
surah. Sirat ul Jinan opens the publisher’s page. Audio offers the selected
reciter and matching recorded translations. Each reciter has separate downloads.
Choose that reciter again to use or remove their files. Keep the app running during a download.
You can pause, resume missing files or remove saved audio. Downloaded files
stay on the phone. A full audio download can take several GB.

**More → Deen Search.** Type words, a reference or a question. The offline
index searches Quran and Hadith texts and uses topic terms for Sunnahs, duas
and common Roman Urdu spellings. The related results switch enables an
on-device semantic ranking model. Matches may be approximate. Read the full
source and consult a qualified scholar for rulings. The microphone opens the
phone’s speech recognizer. Hadith pages support installed read-aloud voices.

**More → Ahadith** includes 34,394 records in seven offline collections.
Riyad as-Salihin downloads separately. Numbering and grades follow each
edition, and some records lack a translation or Arabic text. More also
contains daily Sunnahs, duas and azkar, a Tasbeeh counter, the 99 names,
bookmarks and source credits. Today links to a daily Hadith and Sunnah.

**Tracking and streaks.** Tap a prayer to mark it prayed; tap again to undo.
Unmarked prayers turn red once their time has passed. Your streak counts
consecutive days on which all five were prayed. Tap the streak card to see
your current and longest streaks alongside the calendar.

**A calendar for past days.** Tap the streak card to see a month at a time,
each day coloured by how it went — green for all five, gold for a partial day —
so the gaps are visible as gaps. Tap any past day to mark prayers you have
since made up. A qaza prayer is still prayed, so your streak recovers once you
have offered it.

**The day turns at Fajr, not at midnight.** Isha runs until Subh Sadiq, so at
one in the morning the prayer you are offering still belongs to the previous
day — and so do the four you already prayed. The app stays on that day until
Fajr instead of wiping your progress at 12:00.

**Monthly chart.** Every day of any month in one scrollable table, today's row
highlighted. Pick any month, step through years, and tap a row for that day's
complete timetable: Sehri, Tahajjud, Fajr, sunrise, Ishraq, Chasht, Zuhr, Asr,
Iftar, Maghrib and Isha, each with its start and the time its window closes,
plus all three periods when prayer should be avoided.

**A home-screen widget.** Resize it to any shape. It shows the prayer you are
in, when it started, when it becomes qaza, and a countdown that ticks live
without you opening anything — plus today's five as dots, your streak, and a
button to mark the prayer without opening the app at all. Drag it small and it
keeps the countdown and drops the rest; drag it wide and everything shows.

To add it: long-press an empty part of your home screen, tap **Widgets**, find
**Namaz Timings**, and drag it where you want. Not every launcher looks the
same, but they all work this way.

**The Islamic calendar.** Today's Hijri date sits in the header, always
visible, and **More → Islamic calendar** lays the Islamic month out against the Gregorian one —
each square showing the Hijri day large and the Gregorian day small, so the two
calendars can be read together. Below it, the occasions coming up with how many
days away each one is: Ramadan, both Eids, Ashura, Shab-e-Barat, Shab-e-Qadr,
Shab-e-Miraj, Eid Milad-un-Nabi, the Day of Arafah and the Islamic New Year.

**This date is calculated, not sighted, and it will sometimes disagree with the
date announced in Pakistan** — usually by a day, occasionally by two. The
Ruet-e-Hilal Committee declares the month on the evening the crescent is
actually seen, and weather and geography move that around; no formula can
predict it. That is not a fault to be fixed, it is the difference between a
calculation and an observation. So there is an adjustment of up to two days
either way, sitting on the calendar screen rather than buried in Settings.
Follow the announcement and set it to match.

**Qibla compass.** The true great-circle bearing to the Kaaba from your city,
with a live needle. Magnetic declination is corrected for, so the needle points
at true Qibla rather than a couple of degrees off. Phones without a gyroscope
fall back to the plain accelerometer and magnetometer. On phones with no
compass sensor, a picture guide opens automatically. Hold the phone flat and
point its top along your shadow, or toward the place where the sun set
after dark. Tap **I'm lined up**. The guide uses the selected city and time
to point an arrow toward the Kaaba. Accuracy depends on that initial alignment.
Phones with a working game rotation sensor track the turn for up to a minute
and vibrate when aligned if haptics are enabled. Otherwise, keep the phone
still and follow the fixed arrow. Tap the speaker for spoken prompts if an
offline voice is installed in the app's language.

**Google Qibla Finder.** Tap the camera button on either Qibla screen to
open Google's website inside the app. It needs internet and asks for camera
and approximate location access. The camera overlay depends on your phone's
sensors and Android WebView. If you see a map, you can adjust the pin. Use the
external link button to try your browser, or go back to the offline guide.

**English and Urdu.** Switch in Settings. The whole interface flips to
right-to-left in Urdu, including prayer names, month names, major Pakistani city names
and the provinces.

**Offline locations.** The skippable first-run guide lets you select a language,
country, city, translation and commentary. Tap the city header later to change
the location. The offline index includes GeoNames populated places for Pakistan
and cities15000 worldwide. See `tools/build_places.py`. Dates, alarms, and
widgets use the selected local time zone. Check local calculation conventions
in Settings, particularly at high latitudes where some times are estimates.

---

## Is it accurate?

The times are not downloaded and not read from a stored table. The app works
out the sun's position for your date and your city's coordinates, which is why
it works with no internet at all, for any year, forwards or backwards.

**Two settings decide everything, and both default to the Pakistani ones.**

**Asr — Hanafi.** The shadow rule: Hanafi uses a shadow twice the object's
length, the other schools use once. The difference is 30 to 60 minutes and it
is the single most common error in prayer apps. Most of Pakistan is Hanafi.
Switchable in Settings.

**Fajr and Isha — University of Islamic Sciences, Karachi.** 18° below the
horizon for both, the standard across Pakistan. Muslim World League, ISNA,
Egyptian and Umm al-Qura are also available if your mosque follows one of
those.

The app has 322 automated checks that run on every build,
including the ones that actually catch mistakes: day length on the equinox must
be 12h 07m at every latitude, sunrise and sunset must be symmetric about solar
noon, prayer order must hold for the original cities across all 12 months, Isha must
never end after Fajr begins, and every single day from 1900 to 2100 must
convert to a Hijri date and back again exactly.

Sample output — Islamabad, 19 September 2026:

```
Sehri ends  4:27 AM
Fajr        4:30 AM   until 5:54 AM
Sunrise     5:54 AM
Zuhr       12:03 PM   until 4:25 PM
Asr         4:25 PM   until 6:10 PM
Maghrib     6:10 PM   until 7:33 PM
Iftar       6:12 PM
Isha        7:33 PM   until 4:30 AM
```

These match published timetables to within a couple of minutes.

**Follow your local masjid where it differs.** Mosque committees sometimes
round times or apply their own margin, particularly for Fajr and Isha, and in
Ramadan. Calculated times are a reference, not a ruling.

---

## What it asks for, and why

The prayer timetable works without camera or location access.

| Permission | What it is for |
| --- | --- |
| Notifications | Prayer time alerts and qaza warnings. Refuse it and everything still works, silently. |
| Location *(coarse)* | Optional nearest-city lookup and, with separate permission, Google's Qibla Finder. |
| Camera | Optional live view on Google's Qibla Finder website. |
| Alarms & reminders | So a prayer alert arrives at the prayer time rather than twenty minutes later. |
| Internet | Updates, optional library downloads, Drive backup and the online Qibla Finder. Prayer times never need it. |
| Install apps | So the app can install its own updates. Android asks you once; it can only ever install this app. |

The app has no advertising, analytics or developer-operated account service.
Read the [privacy policy](PRIVACY.md) for details on optional network requests.

**Optional progress backup.** Under **More → Back up prayers and reading**,
sign in with Google to restore or save prayer history, both Quran positions
and completion marks, bookmarks and reading preferences in your private
Drive app folder. Android schedules a daily sync with network access and an
extra sync after changes when the app goes into the background. Android may
delay the job. Use **Back up now** for an immediate sync. Sign in again with
the same account after reinstalling. Older prayer-only backups can be restored.
Avoid syncing from older versions that only save prayer history.

The app does not send usage counts or install identifiers. Its public GitHub
update feed supplies the latest version and optional announcements.

---

## Updates

Open **Settings → App updates → Check for updates** to see your installed
version and check for a new release. If you dismiss an optional update,
tap **Update available** in the same place to open it again.

The app also checks at startup and once a day in the background. It downloads
new releases and hands them to Android's installer. Your streaks and settings
are kept.

- **The first time**, Android asks you to allow Namaz Timings to install
  updates ("Install unknown apps"). Switch it on once and it is remembered.
- **Android 8 to 11:** each update is one tap on Android's **Install** button,
  from the app or from the "tap to install" notification.
- **Android 12 and newer:** after the first update, later ones usually install
  by themselves in the background, with no prompt at all.

If anything goes wrong, the app falls back to a "Download from website"
button, which is how updates used to work.

---

## Will it run on my phone?

Any phone running **Android 8.0 or newer**, which is effectively every phone
still in use. It is around 6 MB, uses no battery in the background beyond
setting its alarms, and works with no internet connection.

**If notifications arrive late**, turn off battery optimisation for Namaz
Timings in Android's settings. Some phone brands are aggressive about stopping
background alarms, and no app can get around that from the inside.

---

## Questions and problems

Something wrong with a time? A city missing? Open an
[issue](https://github.com/mansoorahmad-47/NamazTimings/issues) and say what
you expected and what you saw.

---

<div align="center">

**Developed by Mansoor Ahmad**

App source code is free to use and share under the [MIT licence](LICENSE). Third-party text, fonts and optional models retain their respective [licenses](app/src/main/assets/licenses/), including non-commercial restrictions for the Tanzil translations and Urdu MMS voice.
Times are calculated, not fetched.

</div>

---

<details>
<summary><b>For developers</b> — building it yourself</summary>

<br>

Kotlin and Jetpack Compose, `minSdk 26`, `targetSdk 36`.
Optional Drive authorization uses Google Play Services.

The prayer calculations, search helpers and merge rules live in `core/`, which
can be compiled and tested on a plain JVM with no Android SDK present:

```bash
kotlinc app/src/main/java/io/frontierlabs/namaz/core/*.kt tests/Test.kt \
  -include-runtime -d /tmp/t.jar && java -jar /tmp/t.jar
```

The checked-in `app/src/main/assets/deen.pack` expands once on first use
to about 157 MB in app-private storage. Sources include [Tanzil Uthmani](https://tanzil.net/),
[Quran JSON](https://github.com/risan/quran-json) and [Hadith API](https://github.com/fawazahmed0/hadith-api).
Edition details, licenses and download hashes are under
[assets/licenses](app/src/main/assets/licenses). To rebuild the database,
run `python tools/build_library.py` with requests, NumPy and scikit-learn.
Some hadiths in the Hadith API source have lost letters or leftover markup.
[hadith-corrections.json](app/src/main/assets/hadith-corrections.json) restores
each one and cites a published copy. The app applies it when it reads a hadith,
and the build script applies it when it builds the database.
Review changes to source editions and IDs before replacing the pack. Update
the extracted database version in Library.kt if the pack changes.

The bundled `amiriquran.ttf` is Amiri Quran 1.003 with added anchors that place
waqf signs just above the end of their word, as in the printed Madinah mushaf.
Do not replace it with the upstream file: run `node tools/build_quran_font.js`
on that file instead.

The IndoPak script is the [King Fahd Complex’s](https://qurancomplex.gov.sa/)
own text, `quran-indopak.txt`, with the font made for it, `kfgqpc_nastaleeq.ttf`.
Most of its signs have no standard code, so neither works without the other. The
font’s [terms](app/src/main/assets/licenses/kfgqpc_nastaleeq.txt) allow free use
and distribution but not selling or changing it. Run `python tools/build_indopak.py`
to rebuild both and check the text against the Complex’s document.

`quran-pages.txt` holds the printed pages, built by `python tools/build_pages.py`. The
15-line layout is [QUL’s](https://qul.tarteel.ai/), CC BY 4.0, read from Quran.com. It was
compared with scans of the print line by line, and the script lists the 21 line breaks
corrected since. It stops if the result is no longer the one that was compared.

The bundled `recitations.bin` holds the moment each ayah begins in the full
recordings of all 18 reciters. The timings come from
[MP3Quran](https://www.mp3quran.net/) and, for Abdul Basit’s Murattal,
[Quran.com](https://quran.com/). To rebuild it, run `node tools/build_recitations.js`.
If a server replaces a recording, the app notices the new size and plays single
ayahs until the file is rebuilt.

To run offline checks against an installed debug build, use a test device.

```bash
./gradlew :app:installDebug :app:installDebugAndroidTest
adb shell am instrument -w io.frontierlabs.namaz.test/io.frontierlabs.namaz.LibraryChecks
```

Open the folder in Android Studio and **Build → Build APK(s)**, or push and let
the GitHub Actions workflow build it. The workflow signs the APK with a key
restored from the `KEYSTORE_BASE64` repository secret and fails loudly if that
secret is missing — a build signed with a different key cannot install over an
existing copy.

```
app/src/main/java/io/frontierlabs/namaz/
  core/PrayerTimes.kt   the astronomy and prayer windows — pure, no I/O
  core/Cities.kt        Legacy city identifiers and geographic calculations
  core/Qibla.kt         great-circle bearing and distance to the Kaaba
  core/Tracker.kt       prayer day, status, completion and streak rules
  core/Strings.kt       English and Urdu text, city, month and weekday names
  core/Alerts.kt        which notification fires when, and when to stay quiet
  core/PrintedPages.kt  the pages and lines of printed Qurans
  core/AyahChoice.kt    finds an ayah inside the open Surah or Para
  core/FullRecitation.kt when each ayah begins in the full-Surah recordings
  core/Hijri.kt         Islamic calendar conversion, month shape and occasions
  core/UpdateCheck.kt   update JSON parsing and the prompt decision
  MainActivity.kt       Compose UI: today, monthly chart, calendar, settings
  Prefs.kt              the stored keys, shared by the UI and the receivers
  Recordings.kt         streams and saves the full-Surah recordings
  LocationFinder.kt     coarse location to nearest city, with a timeout
  NamazWidget.kt        the home-screen widget, and how it stays current
  Notifications.kt      channels and the notifications themselves
  Scheduler.kt          turns Alerts decisions into AlarmManager alarms
  AlertReceiver.kt      an alarm fired: show it if it still matters, re-arm
  BootReceiver.kt       re-arm after reboot, clock change or reinstall
  UpdateReceiver.kt     the daily new-version check
  SelfUpdate.kt         download and install updates in-app
  DriveBackup.kt        optional progress backup to the user's Google Drive
tests/Test.kt           384 tests, runnable on a plain JVM
```

**Releasing a new version.** Bump `versionCode` and `versionName` in
`app/build.gradle.kts`, push, attach the built `NamazTimings.apk` to a GitHub
Release, then update `latestVersionCode`, `latestVersionName` and the tag in
`downloadUrl` inside `update.json`. Every phone downloads it within a day, or
at once when the app is opened.

**Changes that need no new version.** `update.json` can also carry settings
that every phone picks up the next time it checks. Every field is optional:

```json
{
  "latestVersionCode": 7,
  "latestVersionName": "1.6",
  "minSupportedVersionCode": 0,
  "downloadUrl": "https://github.com/…/releases/download/v1.6/NamazTimings.apk",
  "notes": "…",

  "hijriAdjust": -1,
  "announcement": "Eid ul Adha is on Friday, 27 June",
  "announcementUr": "عید الاضحیٰ جمعہ، 27 جون کو ہے"
}
```

- `hijriAdjust` (−2 to 2): the moon-sighting correction for everyone. When it
  changes, it replaces each phone's own adjustment once; people can still
  nudge it afterwards. Leave it out to leave everyone's setting alone. Adding
  it at all overrides what people have set by hand, so only add it when you
  mean to.
- `announcement` / `announcementUr`: a banner at the top of the app, which
  people can close. Remove the field to take the banner down. Plain text, no
  double quotes (`"`).

Only data can travel this way. A code fix still needs a new version, but that
now installs itself as described under *Updates*.

**Setting up the Google Drive backup (once).** Google only lets an app it
knows sign people in. Until this is done, "Sign in with Google" just shows
"Couldn't reach Google" and nothing else is affected.

1. In [Google Cloud Console](https://console.cloud.google.com/), create a
   project and enable the **Google Drive API** for it.
2. Set up the **OAuth consent screen** (Google Auth Platform): type
   *External*, app name, your email. Under *Data access*, add the scope
   `https://www.googleapis.com/auth/drive.appdata`.
3. Under *Clients*, create an OAuth client of type **Android**: package name
   `io.frontierlabs.namaz`, and the **SHA-1** of the release key. The build
   summary on GitHub Actions prints it under *Signature*.
4. Under *Audience*, **publish the app** (move it out of *Testing*). In Testing
   mode only listed test users can sign in, and their access expires after 7
   days.

No key or client ID goes into the code: Google recognises the app by its
package name and signature.

</details>
