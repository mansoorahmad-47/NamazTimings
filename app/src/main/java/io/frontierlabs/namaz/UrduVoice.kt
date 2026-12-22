package io.frontierlabs.namaz

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.Lang
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** Data only. The pinned model is verified before it can be opened by the runtime. */
internal object UrduVoice {
    private const val URL_PATH = "https://huggingface.co/codebucketsolutions/bolo-mms-tts-urdu/resolve/713eced25f3a006cc8a74f9260ce3a771f998fce/model.onnx"
    private const val SIZE = 114035432L
    private const val SHA = "a6c07f2bdcc77489d65e727c9fd0c2057384965347845df814997b6f54f147f4"
    fun file(c:Context) = File(c.noBackupFilesDir,"urdu-v1.onnx")
    fun ready(c:Context) = file(c).length()==SIZE
    val status=MutableStateFlow(-1)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var task:Job?=null
    fun cancel() { task?.cancel() }

    fun fetch(c:Context) {
        if(task?.isCompleted==false || ready(c)) return
        status.value=0
        task=scope.launch {
            val tmp=File(c.noBackupFilesDir,"urdu-v1.part")
            try {
                tmp.delete()
                if(tmp.parentFile!!.usableSpace<SIZE+8_000_000) { status.value=-3; return@launch }
                val digest=MessageDigest.getInstance("SHA-256")
                val conn=URL(URL_PATH).openConnection() as HttpsURLConnection
                try {
                    conn.connectTimeout=20000
                    conn.readTimeout=30000
                    check(conn.responseCode==200)
                    conn.inputStream.use { input ->
                        tmp.outputStream().buffered().use { out ->
                            val block=ByteArray(65536)
                            var length=0L
                            while(true) {
                                ensureActive()
                                val count=input.read(block)
                                if(count<0) break
                                length+=count
                                check(length<=SIZE)
                                out.write(block,0,count)
                                digest.update(block,0,count)
                                status.value=(length*100/SIZE).toInt().coerceAtMost(99)
                            }
                            check(length==SIZE)
                        }
                    }
                } finally { conn.disconnect() }
                ensureActive()
                check(digest.digest().joinToString("") { "%02x".format(it) }==SHA)
                check(tmp.renameTo(file(c)))
                status.value=100
            } catch(e:CancellationException) {
                status.value=-1
                throw e
            } catch(e:Exception) {
                android.util.Log.w("UrduVoice","Download failed",e)
                status.value=-2
            } finally { tmp.delete() }
        }
    }
}

@Composable
internal fun VoiceDownload(lang:Lang) {
    val c=LocalContext.current.applicationContext
    val progress by UrduVoice.status.collectAsState()
    var remove by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        when {
            progress in 0..99 -> {
                LinearProgressIndicator(progress={progress/100f}, modifier=Modifier.fillMaxWidth())
                TextButton(onClick=UrduVoice::cancel) { Text(lang.l("Cancel download","ڈاؤن لوڈ روکیں")+" · $progress%") }
            }
            UrduVoice.ready(c) -> TextButton(onClick={remove=true}) {
                Text(lang.l("Remove Urdu voice","اردو آواز حذف کریں")+" · 114 MB")
            }
            else -> {
                if(progress==-3) Text(lang.l("Free up 122 MB first.","پہلے ۱۲۲ ایم بی جگہ خالی کریں۔"),color=AMBER)
                if(progress==-2) Text(lang.l("Download failed. Check your connection and retry.","ڈاؤن لوڈ نہیں ہو سکا۔ دوبارہ کوشش کریں۔"),color=AMBER)
                Text(lang.l("Optional synthetic voice from Meta MMS via Hugging Face. Works offline after download.",
                    "میٹا کی اختیاری مصنوعی آواز ڈاؤن لوڈ کے بعد آف لائن دستیاب ہے۔"),fontSize=13.sp,color=MUTED)
                OutlinedButton(onClick={UrduVoice.fetch(c)}) {
                    Text(lang.l("Download Urdu voice","اردو آواز ڈاؤن لوڈ کریں")+" · 114 MB")
                }
            }
        }
    }
    if(remove) AlertDialog(onDismissRequest={remove=false},
        title={Text(lang.l("Remove the Urdu voice?","اردو آواز حذف کریں؟"))},
        confirmButton={TextButton(onClick={
            if(UrduVoice.file(c).delete()) UrduVoice.status.value=-1
            remove=false
        }) {Text(lang.l("Remove","حذف کریں"))}},
        dismissButton={TextButton(onClick={remove=false}){Text(LocalStr.current.cancel)}})
}
