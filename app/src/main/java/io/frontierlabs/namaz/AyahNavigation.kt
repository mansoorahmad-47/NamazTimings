package io.frontierlabs.namaz

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.AyahChoice
import io.frontierlabs.namaz.core.QuranReading
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val THUMB=60.dp
/** How long the ayah stays beside the scrollbar after the list stops. */
private const val LINGER_MS=900L

/**
 * A scrollbar for the ayahs of [passage]. Dragging its handle moves through the whole passage, and the ayah
 * reached shows beside it, as it does while the list itself scrolls. [onSeek] tells when a drag begins, so the
 * ayahs it skips don't count as read. [onArrive] gets the ayah where it ends.
 */
@Composable
internal fun Shelf.AyahScrollbar(state:LazyListState, passage:QuranReading.Passage, modifier:Modifier, onSeek:()->Unit, onArrive:(Int)->Unit) {
    val last=passage.end-passage.start
    if(last<1) return
    val scope=rememberCoroutineScope()
    val arrive by rememberUpdatedState(onArrive)
    val seek by rememberUpdatedState(onSeek)
    /** How far the held handle is down the track, from 0 to 1. */
    var held by remember { mutableStateOf<Float?>(null) }
    fun index(at:Float)=(at*last).roundToInt().coerceIn(0,last)
    fun scrolled():Float {
        val first=state.firstVisibleItemIndex
        val size=state.layoutInfo.visibleItemsInfo.firstOrNull { it.index==first }?.size ?: 0
        return ((first+if(size>0) state.firstVisibleItemScrollOffset.toFloat()/size else 0f)/last).coerceIn(0f,1f)
    }
    val ayah by remember(passage) { derivedStateOf { passage.at(held?.let(::index) ?: state.firstVisibleItemIndex) } }
    val moving by remember { derivedStateOf { held!=null || state.isScrollInProgress } }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(moving) {
        if(moving) shown=true else { delay(LINGER_MS); shown=false }
    }
    LaunchedEffect(passage) {
        snapshotFlow { held?.let(::index) }.filterNotNull().collectLatest { state.scrollToItem(it) }
    }
    BoxWithConstraints(modifier) {
        val room=(constraints.maxHeight-with(LocalDensity.current) { THUMB.roundToPx() }).coerceAtLeast(1)
        // Read while placing, so scrolling moves the handle without composing anything again.
        fun place()=IntOffset(0,((held ?: scrolled())*room).roundToInt())
        Box(Modifier.align(Alignment.TopEnd).padding(end=6.dp).width(2.dp).fillMaxHeight().background(FAINT))
        AnimatedVisibility(shown,Modifier.align(Alignment.TopEnd).offset { place() }.height(THUMB),enter=fadeIn(),exit=fadeOut()) {
            // Wider than the scrollbar itself: it lies over the ayahs, on the side away from the finger.
            Row(Modifier.layout { measurable,limits ->
                val bubble=measurable.measure(limits.copy(minWidth=0,maxWidth=280.dp.roundToPx()))
                layout(0,bubble.height) { bubble.placeRelative(-bubble.width-40.dp.roundToPx(),0) }
            }.fillMaxHeight().clip(R16).background(GREEN).padding(horizontal=16.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                val chapter=db.chapter(ayah)
                Text(if(lang.rtl) chapter.ar else chapter.name,Modifier.weight(1f,fill=false),fontSize=14.sp,
                    color=MaterialTheme.colorScheme.onPrimary,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(db.ref(ayah),fontSize=24.sp,fontWeight=FontWeight.Bold,fontFamily=Sans,
                    color=MaterialTheme.colorScheme.onPrimary,maxLines=1)
            }
        }
        val hint=l("Scroll to an ayah","آیت تک جائیں")
        Box(Modifier.align(Alignment.TopEnd).offset { place() }.fillMaxWidth().height(THUMB).systemGestureExclusion()
            .semantics {
                contentDescription=hint
                stateDescription=db.ref(ayah)
                progressBarRangeInfo=ProgressBarRangeInfo((ayah-passage.start).toFloat(),0f..last.toFloat())
                setProgress { to ->
                    val target=to.roundToInt().coerceIn(0,last)
                    seek()
                    scope.launch { state.scrollToItem(target); arrive(passage.at(target)) }
                    true
                }
            }
            .pointerInput(passage,room) {
                fun release() {
                    val target=index(held ?: return)
                    scope.launch {
                        state.scrollToItem(target)
                        held=null
                        arrive(passage.at(target))
                    }
                }
                detectVerticalDragGestures(onDragStart={ held=scrolled(); seek() },onDragEnd=::release,onDragCancel=::release) { change,by ->
                    change.consume()
                    held=((held ?: scrolled())+by/room).coerceIn(0f,1f)
                }
            },contentAlignment=Alignment.CenterEnd) {
            val wide=held!=null
            Box(Modifier.padding(end=if(wide) 1.dp else 3.dp).width(if(wide) 12.dp else 8.dp).fillMaxHeight()
                .clip(CircleShape).background(if(wide) GOLD else GREEN))
        }
    }
}

/** Shows the chosen ayah and opens a choice of every ayah in [passage]. */
@Composable
internal fun Shelf.AyahSelector(passage:QuranReading.Passage, current:Int, title:String, study:Boolean=false, onChoose:(Int)->Unit) {
    var open by remember { mutableStateOf(false) }
    val action=l("Choose an ayah","آیت منتخب کریں")
    Row(Modifier.minimumInteractiveComponentSize().clip(R12).background(ACTIVE)
        .clickable(onClickLabel=action,role=Role.DropdownList) { open=true }.heightIn(min=38.dp).padding(start=12.dp,end=8.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(l("Ayah","آیت"),fontSize=12.sp,color=MUTED,maxLines=1)
        Text(db.ref(current),fontSize=15.sp,fontWeight=FontWeight.Bold,fontFamily=Sans,color=GOLD,maxLines=1)
        Glyph(R.drawable.ic_down,16,GREEN)
    }
    if(open) AyahChooser(passage,current,title,study,{ open=false }) { open=false; onChoose(it) }
}

@Composable
private fun Shelf.AyahChooser(passage:QuranReading.Passage, current:Int, title:String, study:Boolean, close:()->Unit, choose:(Int)->Unit) {
    var query by remember { mutableStateOf("") }
    val sections=remember(passage) { AyahChoice.sections(db.chapters.map { it.start },passage) }
    val found=remember(query,sections) { AyahChoice.find(sections,query) }
    val grid=rememberLazyGridState()
    LaunchedEffect(found) {
        // A heading takes one place in the grid, like a number.
        var place=0
        for(section in found) {
            if(current in section.ayahs) { grid.scrollToItem((place+1+section.ayahs.indexOf(current)-8).coerceAtLeast(0)); return@LaunchedEffect }
            place+=section.ayahs.size+1
        }
        grid.scrollToItem(0)
    }
    AlertDialog(onDismissRequest=close,title={Text(l("Choose an ayah","آیت منتخب کریں")+" · "+title,fontSize=18.sp)},
        text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(query,{ query=it.take(8) },Modifier.fillMaxWidth(),singleLine=true,shape=R16,
                placeholder={ Text(l("Ayah number, or 2:255","آیت نمبر، یا 2:255")) },
                leadingIcon={ Glyph(R.drawable.ic_search,19,MUTED) },
                // A phone keypad has no colon, so a space or a full stop works too.
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal,imeAction=ImeAction.Go),
                keyboardActions=KeyboardActions(onGo={ AyahChoice.exact(sections,query,current)?.let(choose) }))
            if(found.isEmpty()) Text(l("No such ayah here.","یہ آیت یہاں نہیں ہے۔"),color=MUTED,modifier=Modifier.padding(8.dp))
            LazyVerticalGrid(GridCells.Adaptive(54.dp),Modifier.fillMaxWidth().heightIn(max=380.dp),state=grid,
                verticalArrangement=Arrangement.spacedBy(6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                found.forEach { section ->
                    val chapter=db.chapters[section.surah-1]
                    item(key=-section.surah,span={ GridItemSpan(maxLineSpan) }) {
                        Text("${chapter.id}. "+if(lang.rtl) chapter.ar else chapter.name,Modifier.padding(top=6.dp),
                            fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=GREEN)
                    }
                    items(section.ayahs,key={ it }) { id ->
                        val chosen=id==current
                        val read=get((if(study) "studied." else "read.")+id)==1
                        val label=l("Ayah ","آیت ")+db.ref(id)+if(read) l(", read","، پڑھ لی") else ""
                        Box(Modifier.heightIn(min=46.dp).clip(R12).background(if(chosen) GREEN else if(read) ACTIVE else CARD)
                            .border(1.dp,if(chosen) GREEN else STROKE,R12).clickable { choose(id) }.semantics { contentDescription=label; selected=chosen },contentAlignment=Alignment.Center) {
                            Text((id-chapter.start+1).toString(),fontFamily=Sans,fontSize=16.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center,
                                color=if(chosen) MaterialTheme.colorScheme.onPrimary else if(read) GREEN else INK)
                        }
                    }
                }
            }
        }},confirmButton={ TextButton(onClick=close) { Text(LocalStr.current.close) } })
}
