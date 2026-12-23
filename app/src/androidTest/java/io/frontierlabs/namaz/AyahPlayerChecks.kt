package io.frontierlabs.namaz

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.*

/** Online instrumentation in a separate installation. Play through a Surah boundary within Para 1. */
internal fun checkAyahPlayer(context:Context) = runBlocking(Dispatchers.Main) {
    val refs=listOf(AudioRef(1,7),AudioRef(2,1),AudioRef(2,2))
    val voice=26
    suspend fun play(items:List<AudioRef>,requireLinked:Boolean) {
        val finished=CompletableDeferred<Unit>()
        val started=mutableListOf<AudioRef>()
        val completed=mutableListOf<AudioRef>()
        var links=0
        val start=SystemClock.elapsedRealtime()
        val player=AyahPlayer(context,voice,items,{ref,linked ->
            Log.i("AyahPlayerTest","Started $ref at ${SystemClock.elapsedRealtime()-start}ms linked=$linked")
            if(linked) links++
            started.add(ref)
        },{ref,ok ->
            completed.add(ref)
            if(!ok) finished.completeExceptionally(IllegalStateException("Playback failed for $ref"))
            else if(completed.size==items.size) finished.complete(Unit)
        })
        try {
            player.start()
            withTimeout(90_000) { finished.await() }
            check(started==items && completed==items)
            if(requireLinked) check(links==items.size-1) { "Only $links native transitions" }
        } finally { player.close() }
    }
    withContext(Dispatchers.IO) { LibraryMedia.removeAudio(context,refs,voice) }
    play(refs,false)
    val saved=withContext(Dispatchers.IO) { refs.map { LibraryMedia.audio(context,it,voice).lastModified() } }
    play(refs,true)
    check(withContext(Dispatchers.IO) { refs.map { LibraryMedia.audio(context,it,voice).lastModified() } }==saved)
    val playing=CompletableDeferred<Unit>()
    var callbacks=0
    val interrupted=AyahPlayer(context,voice,refs,{_,_-> callbacks++; playing.complete(Unit) },{_,_->callbacks++})
    try {
        interrupted.start()
        withTimeout(5_000) { playing.await() }
        delay(400)
    } finally { interrupted.close() }
    play(refs.takeLast(1),true)
    check(callbacks==1) { "Stopped queue advanced after selecting another ayah" }
}
