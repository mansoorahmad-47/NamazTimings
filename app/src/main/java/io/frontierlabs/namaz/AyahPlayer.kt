package io.frontierlabs.namaz

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.*
import java.io.File

/** Owns one playback session on the main thread. Only the first two files need decoders. */
internal class AyahPlayer(
    private val context:Context,
    private val voice:Int,
    private val refs:List<AudioRef>,
    private val onStarted:(AudioRef, Boolean)->Unit,
    private val onFinished:(AudioRef, Boolean)->Unit
) {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val queue=ArrayDeque<Clip>()
    private var index=0

    fun start() {
        check(index==0 && refs.isNotEmpty())
        // Give the first request priority, even on a slow connection.
        queue.addLast(Clip(refs[index++]))
        queue.first().prepare()
    }

    fun close() {
        scope.cancel()
        queue.forEach { it.release() }
        queue.clear()
    }

    private inner class Clip(val ref:AudioRef) {
        private val file=scope.async(Dispatchers.IO) { LibraryMedia.audio(context,ref,voice) }
        var player:MediaPlayer?=null
        var linked=false
        var failed=false
        var started=false
        private var ready=false

        fun prepare() {
            scope.launch {
                try {
                    val source=file.await()
                    val mp=MediaPlayer()
                    player=mp
                    mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    mp.setDataSource(source.path)
                    mp.setOnPreparedListener {
                        ready=true
                        if(this@Clip===queue.firstOrNull()) play()
                        else {
                            // If chaining is unavailable, the completion callback starts the prepared file.
                            val current=queue.firstOrNull()?.player ?: return@setOnPreparedListener
                            try {
                                if(current.isPlaying) {
                                    current.setNextMediaPlayer(mp)
                                    linked=true
                                }
                            } catch(_:RuntimeException) { linked=false }
                        }
                    }
                    mp.setOnCompletionListener { finish() }
                    mp.setOnErrorListener { _,_,_ -> fail(source); true }
                    mp.prepareAsync()
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) { fail() }
            }
        }

        fun play() {
            if(!ready || started) return
            // A linked player has already been started by Android, before the UI callback.
            if(!linked) {
                try { checkNotNull(player).start() }
                catch(_:RuntimeException) { fail(); return }
            }
            started=true
            onStarted(ref,linked)
            // Fetch one extra file for short ayahs and services that prepare clips on demand.
            while(queue.size<3 && index<refs.size) queue.addLast(Clip(refs[index++]))
            queue.getOrNull(1)?.prepare()
        }

        private fun finish() {
            if(this!==queue.firstOrNull() || !started) return
            queue.removeFirst()
            release()
            onFinished(ref,true)
            val next=queue.firstOrNull() ?: return
            if(next.failed) {
                // A failed speculative request must not interrupt the current ayah. Retry in order.
                queue.removeFirst()
                queue.addFirst(Clip(next.ref))
                queue.first().prepare()
            } else next.play() // Still loading? Its prepared listener will start it.
        }

        private fun fail(badFile:File?=null) {
            if(failed || !scope.isActive) return
            failed=true
            if(linked && this!==queue.firstOrNull()) {
                runCatching { queue.first().player?.setNextMediaPlayer(null) }
            }
            release()
            badFile?.delete()
            if(this===queue.firstOrNull()) {
                close()
                onFinished(ref,false)
            }
        }

        fun release() {
            player?.run {
                setOnPreparedListener(null)
                setOnCompletionListener(null)
                setOnErrorListener(null)
                release()
            }
            player=null
        }
    }
}
