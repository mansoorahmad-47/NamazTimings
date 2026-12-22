package io.frontierlabs.namaz

import android.media.MediaPlayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@Composable
internal fun Shelf.Names(prophet:Boolean) {
    val c=LocalContext.current
    val names=remember(prophet) {
        if(prophet) c.assets.open("prophet.tsv").bufferedReader().readLines().map { it.split('|') }
        else {
            val urdu=c.assets.open("asma-ur.txt").bufferedReader().readLines()
            db.names.mapIndexed {i,(ar,latin,english)->listOf(ar,latin.trim(),english,urdu[i])}
        }
    }
    var playing by remember { mutableIntStateOf(-1) }
    var error by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {playing=-1}
    if(playing>=0) DisposableEffect(playing) {
        val player=MediaPlayer()
        try {
            val number=playing+if(prophet) 99 else 0
            c.assets.openFd("names/$number.ogg").use { player.setDataSource(it.fileDescriptor,it.startOffset,it.length) }
            player.setOnPreparedListener { it.start() }
            player.setOnCompletionListener {playing=-1}
            player.setOnErrorListener {_,_,_->error=true;playing=-1;true}
            player.prepareAsync()
        } catch(_:Exception) {error=true;playing=-1}
        onDispose {
            player.setOnPreparedListener(null)
            player.setOnCompletionListener(null)
            player.setOnErrorListener(null)
            player.release()
        }
    }
    LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=22.dp)) {
        item {
            if(prophet) Text(l("A traditional collection of names and titles of Prophet Muhammad ﷺ. Lists vary.",
                "حضرت محمد ﷺ کے اسماء اور القاب کا روایتی مجموعہ۔ مختلف فہرستوں میں فرق ہے۔"),fontSize=13.sp,color=MUTED)
            Text(l("Arabic pronunciation · Synthetic voice","عربی تلفظ · مصنوعی آواز"),fontSize=12.sp,color=MUTED)
            if(error) Text(l("Could not play this name.","آواز نہیں چل سکی۔"),color=AMBER)
        }
        itemsIndexed(names) {i,row->
            Panel(Modifier.fillMaxWidth(),stroke=if(i==playing) GOLD else STROKE) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("${i+1}. "+row[1],Modifier.weight(1f),fontWeight=FontWeight.Bold,fontFamily=Sans)
                        IconButton(onClick={error=false;playing=if(playing==i) -1 else i}) {
                            Glyph(if(i==playing) R.drawable.ic_stop else R.drawable.ic_play,22,if(i==playing) GOLD else GREEN,
                                (if(i==playing) l("Stop","روکیں") else l("Listen","سنیں"))+" "+row[1])
                        }
                    }
                    Script(row[0],arabic=true)
                    Script(row[3],urdu=true)
                    Text(row[2],fontSize=13.sp,color=MUTED,fontFamily=Sans)
                }
            }
        }
    }
}
