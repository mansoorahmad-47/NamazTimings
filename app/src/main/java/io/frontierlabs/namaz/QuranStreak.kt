package io.frontierlabs.namaz

import android.app.*
import android.content.*
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.*
import java.time.Instant
import kotlinx.coroutines.delay

internal object QuranStreak {
    private const val ID=5081
    private const val CHANNEL="quran_goal"
    private fun store(c:Context)=c.getSharedPreferences("quran-goal",Context.MODE_PRIVATE)
    fun read(c:Context,now:Long):ReadingGoal {
        val p=store(c)
        return ReadingGoal(p.getInt("goal",0),p.getLong("start",0),p.getLong("unlock",0),
            p.getInt("next",0),p.getInt("days",0),p.getStringSet("verses",emptySet()).orEmpty()
                .mapNotNull { it.toIntOrNull() }.toSet()).current(now)
    }
    private fun save(c:Context,state:ReadingGoal) {
        store(c).edit().putInt("goal",state.goal).putInt("days",state.previous)
            .putInt("next",state.nextGoal).putLong("start",state.start).putLong("unlock",state.unlock)
            .putStringSet("verses",state.read.map {it.toString()}.toSet()).apply()
        if(state.complete) c.getSystemService(NotificationManager::class.java).cancel(ID)
        arm(c)
    }
    fun choose(c:Context,goal:Int) {
        val now=System.currentTimeMillis()
        val current=read(c,now)
        if(!current.locked(now)) save(c,current.choose(goal,now,Prefs.city(Prefs.get(c)).zone))
    }
    fun record(c:Context,ids:Iterable<Int>) {
        val now=System.currentTimeMillis()
        val current=read(c,now)
        if(current.goal==0 || current.complete) return
        val next=current.record(ids,now,Prefs.city(Prefs.get(c)).zone)
        if(next!=current) save(c,next)
    }
    fun arm(c:Context) {
        val now=System.currentTimeMillis()
        val state=read(c,now)
        val manager=c.getSystemService(AlarmManager::class.java)
        val times=state.reminders(now)
        for(i in 0..1) {
            val intent=Intent(c,StreakReceiver::class.java).putExtra("time",times.getOrNull(i) ?: 0L)
            val pending=PendingIntent.getBroadcast(c,ID+i,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            manager.cancel(pending)
            val t=times.getOrNull(i) ?: continue
            if(!Notifications.allowed(c)) continue
            try {
                if(Build.VERSION.SDK_INT<31 || manager.canScheduleExactAlarms())
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t,pending)
                else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t,pending)
            } catch(_:SecurityException) { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t,pending) }
        }
    }
    fun notify(c:Context,scheduled:Long) {
        val now=System.currentTimeMillis()
        val day=read(c,now)
        if(day.start==0L || day.complete || !Notifications.allowed(c)) return
        val hour=(now-day.start)/ReadingGoal.HOUR
        if(hour<16 || scheduled!=day.start+(if(hour>=23) 23 else 16)*ReadingGoal.HOUR) return
        if(store(c).getLong("sent",0L)==scheduled) return
        val lang=Prefs.lang(Prefs.get(c))
        val title=lang.l("Quran streak","قرآن کی مسلسل تلاوت")
        val minutes=(day.deadline-now+59999)/60000
        val left=day.goal-day.read.size
        val text=lang.l("Read $left more ayahs in ${minutes/60}h ${minutes%60}m to keep your streak.",
            "سلسلہ برقرار رکھنے کے لیے ${minutes/60} گھنٹے ${minutes%60} منٹ میں مزید $left آیات پڑھیں۔")
        val nm=c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL,title,NotificationManager.IMPORTANCE_DEFAULT))
        val open=PendingIntent.getActivity(c,ID,Intent(c,MainActivity::class.java).putExtra("quranGoal",true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(ID,NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).setTimeoutAfter(day.deadline-now).build())
        store(c).edit().putLong("sent",scheduled).apply()
    }
}

class StreakReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        QuranStreak.notify(context,intent.getLongExtra("time",0L))
    }
}

@Composable
internal fun Shelf.GoalPanel() {
    val c=LocalContext.current
    var now by remember {mutableLongStateOf(System.currentTimeMillis())}
    LaunchedEffect(Unit) {while(true) {delay(15000);now=System.currentTimeMillis()}}
    val state=remember(now) { QuranStreak.read(c,now) }
    var dialog by remember {mutableStateOf(false)}
    val zone=Prefs.city(prefs).zone
    val minutes=((state.deadline-now+59999)/60000).coerceAtLeast(0)
    val heading=l("Quran streak","قرآن کی مسلسل تلاوت")
    val locked=state.locked(now)
    val time=if(state.complete) l("Goal met","ہدف مکمل") else if(state.start==0L) l("Start reading","تلاوت شروع کریں")
        else l("${minutes/60}h ${minutes%60}m left","${minutes/60} گھنٹے ${minutes%60} منٹ باقی")
    val summary=if(state.goal==0) l("Set a daily ayah goal for one month","ایک ماہ کے لیے روزانہ آیات کا ہدف مقرر کریں")
        else "${state.read.size} / ${state.goal} · $time"
    LibraryRow(heading+if(state.goal==0) "" else if(state.streak==1) l(" · 1 day"," · ۱ دن") else l(" · ${state.streak} days"," · ${state.streak} دن"),summary,R.drawable.ic_target) { dialog=true }
    if(dialog) {
        var amount by remember { mutableStateOf((state.goal.takeIf{it>0} ?: 5).toString()) }
        val count=amount.toIntOrNull() ?: 0
        AlertDialog(onDismissRequest={dialog=false},title={Text(heading)},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(summary,color=GREEN)
                if(locked) {
                    val until=Instant.ofEpochMilli(state.unlock).atZone(zone).toLocalDate()
                    Text(l("Goal locked until $until unless you miss a day.","ہدف $until تک مقرر ہے۔ کسی دن ہدف پورا نہ ہو تو پہلے بدل سکتے ہیں۔"))
                    if(state.nextGoal>0) Text(l("Next goal","اگلا ہدف")+" · "+state.nextGoal)
                } else {
                    OutlinedTextField(amount,{ if(it.length<=4 && it.all(Char::isDigit)) amount=it },
                        label={Text(l("Ayahs per day","روزانہ آیات"))},singleLine=true,
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                    Text(l("Your daily goal locks for one month or until you miss a day.",
                        "روزانہ کا ہدف ایک ماہ تک یا سلسلہ ٹوٹنے تک تبدیل نہیں ہو گا۔"))
                }
                Text(l("Read in Quran reading. Each different ayah counts once per 24 hours, starting with your first ayah. Reminders come with 8 hours and 1 hour left if needed.",
                    "تلاوت قرآن میں پہلی آیت سے ۲۴ گھنٹے شروع ہوں گے۔ ہر آیت ایک بار شمار ہو گی۔ ہدف باقی ہو تو ۸ گھنٹے اور ایک گھنٹہ پہلے یاد دہانی ملے گی۔"),fontSize=14.sp)
                if(!Notifications.allowed(c)) TextButton(onClick={
                    c.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,c.packageName))
                }) {Text(l("Enable notifications","اطلاعات فعال کریں"))}
            }
        },confirmButton={
            if(!locked) Button(enabled=count in 1..6236,onClick={
                QuranStreak.choose(c,count)
                now=System.currentTimeMillis()
                dialog=false
            }){Text(l("Set goal","ہدف مقرر کریں"))}
        },dismissButton={TextButton(onClick={dialog=false}){Text(LocalStr.current.close)}})
    }
}
