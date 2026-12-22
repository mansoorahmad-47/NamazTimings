package io.frontierlabs.namaz

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.io.FileInputStream
import java.nio.channels.FileChannel
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local synthetic speech for Urdu translations. Only the displayed translation
 * enters the model. No Arabic recitation, surrounding ayahs or Tafseer.
 * Model provenance and licence are in assets/licenses/urdu-voice.txt.
 */
internal object UrduReader {
    private const val RATE = 16000
    private val lock = Mutex()
    private val env by lazy { OrtEnvironment.getEnvironment() }
    private var model: OrtSession? = null
    private var tokens = emptyMap<Char, Long>()
    private val cleanup = CoroutineScope(SupervisorJob()+Dispatchers.Default)
    private var expiry: Job? = null

    private fun open(context: Context): OrtSession {
        tokens = context.assets.open("urdu-tokens.txt").bufferedReader().useLines { lines ->
            lines.associate { it.first() to it.substring(2).toLong() }
        }
        // Map the uncompressed model directly from the APK to avoid a second copy.
        val bytes = context.assets.openFd("urdu-voice.onnx").use { fd ->
            FileInputStream(fd.fileDescriptor).use {
                it.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
            }
        }
        return OrtSession.SessionOptions().use {
            it.setIntraOpNumThreads(2)
            it.setCPUArenaAllocator(false)
            it.setMemoryPatternOptimization(false)
            env.createSession(bytes, it)
        }
    }

    private fun synthesize(session: OrtSession, text: String): FloatArray {
        val symbols = (text + "  ").mapNotNull { tokens[it] }
        // MMS expects blank 0 between characters, and at both ends.
        val ids = LongArray(symbols.size * 2 + 1)
        symbols.forEachIndexed { i, value -> ids[i * 2 + 1] = value }
        val inputs = mutableMapOf<String,OnnxTensor>()
        try {
            inputs["x"] = OnnxTensor.createTensor(env, arrayOf(ids))
            inputs["x_length"] = OnnxTensor.createTensor(env, longArrayOf(ids.size.toLong()))
            inputs["noise_scale"] = OnnxTensor.createTensor(env, floatArrayOf(.45f))
            inputs["noise_scale_w"] = OnnxTensor.createTensor(env, floatArrayOf(.2f))
            inputs["length_scale"] = OnnxTensor.createTensor(env, floatArrayOf(1.06f))
            session.run(inputs).use { result ->
                val samples = (result[0] as OnnxTensor).floatBuffer
                check(samples.hasRemaining())
                return FloatArray(samples.remaining()).also { samples.get(it) }
            }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    private fun clean(text: String): String = text
        .replace('ك','ک').replace('ي','ی').replace('ى','ی').replace('ه','ہ')
        .replace('ة','ہ').replace('ٱ','ا').replace("ﷲ","اللہ").replace("ﷺ"," صلی اللہ علیہ وسلم ")
        .replace('إ','ا').replace("ء","").replace("ۓ","ئے")
        .replace(Regex("[\\u064B-\\u065F\\u0640]"),"")
        .map { if (it in tokens) it else ' ' }.joinToString("")
        .trim().replace(Regex(" +")," ")

    // Bound inference time and RAM on long ayahs, while playing every clause in order.
    private fun chunks(text: String): List<String> = buildList {
        var rest = clean(text)
        while (rest.length > 95) {
            val split = rest.lastIndexOf(' ',95).takeIf { it>0 } ?: 95
            add(rest.take(split))
            rest = rest.drop(split).trimStart()
        }
        if (rest.isNotEmpty()) add(rest)
        check(isNotEmpty())
    }

    suspend fun read(context: Context, text: String, onReady: () -> Unit) =
        withContext(Dispatchers.Default) {
            lock.withLock {
                expiry?.cancel()
                try {
                    val session = model ?: open(context).also { model=it }
                    ensureActive()
                    play(session, chunks(text), onReady)
                } finally {
                    // Reuse across nearby taps, then release native weights and threads.
                    expiry = cleanup.launch {
                        delay(30_000)
                        lock.withLock { model?.close(); model=null }
                    }
                }
            }
        }

    private suspend fun play(session: OrtSession, parts: List<String>, onReady: () -> Unit) = coroutineScope {
        val mono = AudioFormat.CHANNEL_OUT_MONO
        val pcm = AudioFormat.ENCODING_PCM_FLOAT
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(mono).setEncoding(pcm).build())
            .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(RATE, mono, pcm), 16384))
            .setTransferMode(AudioTrack.MODE_STREAM).build()
        try {
            var frames=0
            var next=async { synthesize(session, parts.first()) }
            parts.forEachIndexed { i,_ ->
                val audio=next.await()
                ensureActive()
                if (i<parts.lastIndex) next=async { synthesize(session, parts[i+1]) }
                if (i==0) {
                    track.play()
                    withContext(Dispatchers.Main) { onReady() }
                }
                var offset=0
                while (offset<audio.size) {
                    ensureActive()
                    val written=track.write(audio, offset, minOf(1024,audio.size-offset), AudioTrack.WRITE_BLOCKING)
                    check(written>0)
                    frames+=written
                    offset+=written
                }
            }
            withTimeout(5000) { while (track.playbackHeadPosition<frames) delay(20) }
        } finally {
            try { track.pause(); track.flush() } finally { track.release() }
        }
    }
}

@Composable
internal fun SpeakUrdu(verse: Verse, onReady: () -> Unit, done: (Boolean) -> Unit) {
    val context=LocalContext.current.applicationContext
    val finished by rememberUpdatedState(done)
    LaunchedEffect(verse.id,verse.translation) {
        try {
            UrduReader.read(context,verse.translation,onReady)
            finished(true)
        } catch(e: Exception) {
            ensureActive()
            android.util.Log.e("UrduReader","Could not play the translation",e)
            finished(false)
        } catch(e: LinkageError) {
            android.util.Log.e("UrduReader","Offline speech runtime unavailable",e)
            finished(false)
        }
    }
}
