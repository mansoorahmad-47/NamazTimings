package io.frontierlabs.namaz

import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.ParserException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import io.frontierlabs.namaz.core.FullRecitation
import io.frontierlabs.namaz.core.Take
import kotlinx.coroutines.*
import java.io.File
import java.io.InterruptedIOException

/** Full-surah recordings for unbroken recitation. What is played or downloaded stays on the phone, out of Drive. */
@OptIn(UnstableApi::class)
internal object Recordings {
    private const val RESERVE=32L*1024*1024
    private var cache:SimpleCache?=null
    private var loaded:Pair<Int,FullRecitation?>?=null

    private fun folder(context:Context)=File(context.noBackupFilesDir,"recitations").apply { mkdirs() }
    @Synchronized private fun cache(context:Context)=cache
        ?: SimpleCache(folder(context),NoOpCacheEvictor(),StandaloneDatabaseProvider(context.applicationContext)).also { cache=it }

    /** Null when this reciter has no full recordings. Reads a file: not for the main thread. */
    @Synchronized fun of(context:Context, reciter:Int):FullRecitation? {
        loaded?.takeIf { it.first==reciter }?.let { return it.second }
        cache(context)
        val found=FullRecitation.read(context.assets.open(FullRecitation.ASSET).use { it.readBytes() },reciter)
        loaded=reciter to found
        return found
    }

    fun saved(context:Context, takes:List<Take>)=takes.sumOf { cache(context).getCachedBytes(it.url,it.from,it.length) }
    /** Without internet, only a part that is saved in full can play to its end. */
    fun playable(context:Context, takes:List<Take>)=
        context.getSystemService(ConnectivityManager::class.java)?.activeNetwork!=null ||
            saved(context,takes)>=takes.sumOf { it.length }

    /** The ayah timings fit one exact file. If its server has replaced it, they would light up the wrong ayah. */
    private class SameFile(private val http:HttpDataSource, private val size:Long):DataSource by http {
        override fun open(spec:DataSpec):Long {
            val length=http.open(spec)
            val total=http.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range",ignoreCase=true) }
                ?.value?.firstOrNull()?.substringAfter('/')?.toLongOrNull()
            if(total!=null && total!=size) throw ParserException.createForMalformedContainer("This recording has changed",null)
            return length
        }
    }

    private fun source(context:Context, take:Take):CacheDataSource.Factory {
        val http=DefaultHttpDataSource.Factory().setUserAgent("NamazTimings/2.5 (Android)")
            .setConnectTimeoutMs(12000).setReadTimeoutMs(22000)
        return CacheDataSource.Factory().setCache(cache(context))
            .setUpstreamDataSourceFactory { SameFile(http.createDataSource(),take.fileSize) }
    }

    fun player(context:Context, takes:List<Take>):ExoPlayer {
        val roomy=folder(context).usableSpace>RESERVE+takes.sumOf { it.length }
        val extractor=ExtractorsFactory { arrayOf(Mp3Extractor()) }
        val sources=takes.map { take ->
            val files=source(context,take).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            if(!roomy) files.setCacheWriteDataSinkFactory(null)
            // The player sees the part it needs as a whole file, so it never has to seek.
            val part=ResolvingDataSource.Factory(files) { spec ->
                spec.buildUpon().setPosition(take.from+spec.position)
                    .setLength(if(spec.length==C.LENGTH_UNSET.toLong()) take.length-spec.position else spec.length).build()
            }
            ProgressiveMediaSource.Factory(part,extractor)
                // Audio already buffered plays on while a lost connection is tried again.
                .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(8))
                .createMediaSource(MediaItem.fromUri(take.url))
        }
        return ExoPlayer.Builder(context).setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),false).build().apply { setMediaSources(sources) }
    }

    /** Download what is missing. [onSaved] gets the bytes saved so far. Cancelling keeps them. */
    suspend fun save(context:Context, takes:List<Take>, onSaved:(Long)->Unit)=withContext(Dispatchers.IO) {
        if(folder(context).usableSpace-(takes.sumOf { it.length }-saved(context,takes))<RESERVE) throw LibraryMedia.AudioSpaceException()
        var before=0L
        for(take in takes) {
            var writer:CacheWriter?=null
            // Wait for a player that is still writing this part, or the download would not be kept.
            writer=CacheWriter(source(context,take).setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE).createDataSource(),
                DataSpec.Builder().setUri(take.url).setPosition(take.from).setLength(take.length).build(),null) { _,saved,_ ->
                if(isActive) onSaved(before+saved) else writer?.cancel()
            }
            try { writer.cache() } catch(e:InterruptedIOException) { ensureActive(); throw e }
            before+=take.length
        }
    }

    fun remove(context:Context, takes:List<Take>) {
        val files=cache(context)
        for(take in takes) files.getCachedSpans(take.url).filter { it.position>=take.from && it.position<take.from+take.length }
            .forEach(files::removeSpan)
    }
}

/** Recite [takes] without a pause between ayahs. [onAyah] gets the ayah being heard about ten times a second. */
@OptIn(UnstableApi::class)
@Composable
internal fun PlayTakes(takes:List<Take>, onPause:()->Unit, onWaiting:(Boolean)->Unit, onAyah:(Int)->Unit, done:(Boolean)->Unit) {
    val context=LocalContext.current.applicationContext
    val latestWaiting by rememberUpdatedState(onWaiting)
    val latestAyah by rememberUpdatedState(onAyah)
    val latestDone by rememberUpdatedState(done)
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    LaunchedEffect(takes) {
        val exo=Recordings.player(context,takes)
        player=exo
        try {
            exo.prepare()
            exo.play()
            while(exo.playerError==null && exo.playbackState!=Player.STATE_ENDED) {
                latestWaiting(exo.playbackState==Player.STATE_BUFFERING)
                latestAyah(takes[exo.currentMediaItemIndex].ayahAt(exo.currentPosition))
                delay(100)
            }
            latestDone(exo.playerError==null)
        } finally {
            player=null
            exo.release()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { player?.pause(); onPause() }
}
