package io.frontierlabs.namaz

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.frontierlabs.namaz.core.Lang
import io.frontierlabs.namaz.core.QuranReading

internal fun QuranReading.Reciter.label(lang:Lang) = lang.l(name,urdu)

@Composable
internal fun ReciterPicker(lang:Lang, selected:QuranReading.Reciter, onSelect:(Int)->Unit) {
    val reciters=QuranReading.reciters
    var preview by remember(selected) { mutableStateOf(false) }
    var loading by remember(selected) { mutableStateOf(false) }
    var failed by remember(selected) { mutableStateOf(false) }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        SelectionMenu(lang.l("Quran reciter","قاری"),reciters.map {
            it.label(lang) + if(it.id==QuranReading.ALAFASY) lang.l(" · Default"," · ڈیفالٹ") else ""
        },reciters.indexOf(selected)) { onSelect(reciters[it].id) }
        OutlinedButton(onClick={
            failed=false
            preview=!preview
            loading=preview
        }) {
            if(loading) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
            else Glyph(if(preview) R.drawable.ic_stop else R.drawable.ic_play,18)
            Spacer(Modifier.width(8.dp))
            Text(if(preview) lang.l("Stop preview","تلاوت روکیں")
                else lang.l("Preview · Al-Fatihah 1:1","سنیں · سورۃ الفاتحہ ۱:۱"))
        }
        if(failed) Text(lang.l("Couldn’t play the preview. Check your connection and try again.",
            "تلاوت نہیں چل سکی۔ انٹرنیٹ چیک کریں اور دوبارہ کوشش کریں۔"),color=AMBER,fontSize=13.sp)
    }
    if(preview) {
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { preview=false; loading=false }
        PlayRecording(AudioRef(1,1),selected.id,onReady={loading=false}) { ok ->
            preview=false
            loading=false
            failed=!ok
        }
    }
}
