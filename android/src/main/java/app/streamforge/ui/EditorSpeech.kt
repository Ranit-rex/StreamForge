package app.streamforge.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.streamforge.stream.StreamService
import kotlinx.coroutines.*
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

private suspend fun transcribe(context:Context,bytes:ByteArray):String=coroutineScope {
    require(Build.VERSION.SDK_INT>=33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
        "Install on-device speech recognition or enter captions manually."
    }
    val engine=SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
    val (read,write)=ParcelFileDescriptor.createPipe()
    val result=CompletableDeferred<String>()
    val listener=object:RecognitionListener {
        override fun onReadyForSpeech(params:Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB:Float) {}
        override fun onBufferReceived(buffer:ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(partialResults:Bundle?) {}
        override fun onEvent(eventType:Int,params:Bundle?) {}
        override fun onError(error:Int) {
            if(error==SpeechRecognizer.ERROR_NO_MATCH || error==SpeechRecognizer.ERROR_SPEECH_TIMEOUT) result.complete("")
            else result.completeExceptionally(IllegalStateException("Offline speech service error $error. Check the installed language."))
        }
        override fun onResults(results:Bundle?) {
            result.complete(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
        }
    }
    try {
        engine.setRecognitionListener(listener)
        val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE,read)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT,1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE,16000)
        engine.startListening(intent)
        launch(Dispatchers.IO) {
            runCatching { ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(bytes) } }
        }
        withTimeoutOrNull(18000) { result.await() } ?: error("Speech recognition timed out.")
    } finally { engine.cancel();engine.destroy();read.close();write.close() }
}

private suspend fun captions(context:Context,session:EditorSession,clip:EditClip) {
    val pcm=withContext(Dispatchers.IO){ editorPcm(context,clip.uri) }
    val lines=mutableListOf<Caption>()
    var pos=clip.start
    while(pos<clip.end) {
        session.progressLabel="Transcribing ${(pos-clip.start)/1000} / ${(clip.end-clip.start)/1000} seconds"
        val end=minOf(pos+5000L,clip.end)
        val bytes=withContext(Dispatchers.IO) {
            val stereo=ByteArray(((end-pos)*192).toInt())
            RandomAccessFile(pcm,"r").use {
                it.seek(pos*192)
                it.read(stereo)
            }
            val input=ByteBuffer.wrap(stereo).order(ByteOrder.LITTLE_ENDIAN)
            val out=ByteBuffer.allocate(stereo.size/6).order(ByteOrder.LITTLE_ENDIAN)
            while(input.remaining()>=12) {
                var sum=0
                repeat(6){sum+=input.short}
                out.putShort((sum/6).toShort())
            }
            out.array()
        }
        val text=transcribe(context,bytes)
        val a=clip.timeMap(pos-clip.start,false)
        val b=clip.timeMap(end-clip.start,false)
        if(text.isNotBlank() && b>a) lines+=Caption(a,b,text)
        pos=end
    }
    require(lines.isNotEmpty()) { "No speech recognized. Try manual captions." }
    session.style(clip.style.copy(captions=lines))
}

@Suppress("DEPRECATION")
@Composable
internal fun SpeechTools(session:EditorSession,voice:Boolean,scope:CoroutineScope) {
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var consent by remember { mutableStateOf(false) }
    val startAt=remember { mutableLongStateOf(0L) }
    fun stop(keep:Boolean) {
        val r=recorder ?: return
        val ok=runCatching { r.stop() }.isSuccess
        r.release();recorder=null
        val f=file ?: return
        if(keep && ok) {
            session.seek(startAt.longValue)
            scope.launch { session.importFiles(listOf(Uri.fromFile(f)),"voice") }
        } else {
            f.delete()
            if(keep) session.problem="Record for a little longer."
        }
    }
    DisposableEffect(owner) {
        val observer=LifecycleEventObserver { _,event -> if(event==Lifecycle.Event.ON_PAUSE) stop(false) }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer);stop(false) }
    }
    fun begin() {
        val clip=session.current ?: return
        if(StreamService.recording.value || StreamService.streaming.value) {
            session.problem="Finish the recording or stream before using speech tools."
            return
        }
        session.pause()
        if(!voice) {
            scope.launch { session.busy("Preparing speech…") { captions(context,session,clip) } }
            return
        }
        startAt.longValue=session.position
        val f=File(File(context.filesDir,"voiceovers").apply { mkdirs() },"voice_${System.currentTimeMillis()}.m4a")
        file=f
        val r=if(Build.VERSION.SDK_INT>=31) MediaRecorder(context) else MediaRecorder()
        runCatching {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(48000)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            recorder=r
        }.onFailure { r.release(); f.delete();session.problem="Cannot start the microphone" }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if(ok) begin() else session.problem="Microphone permission was denied"
    }
    fun request() {
        if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) begin()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    if(recorder!=null) {
        AlertDialog(onDismissRequest={stop(false)},title={Text("Recording voiceover")},
            text={Text("Voiceover will start at the selected playhead.")},
            confirmButton={TextButton(onClick={stop(true)}){Text("Stop and add")}},
            dismissButton={TextButton(onClick={stop(false)}){Text("Discard")}})
    }
    if(consent) AlertDialog(onDismissRequest={consent=false},title={Text("Generate captions?")},
        text={Text("Uses the phone’s offline recognizer in 5 second sections. This replaces this clip’s captions. Some speech providers may use the microphone if file input is unavailable.")},
        confirmButton={TextButton(onClick={consent=false;request()}){Text("Generate")}},
        dismissButton={TextButton(onClick={consent=false}){Text("Cancel")}})
    if(voice) ToolButton("Record voiceover") { request() }
    else if(Build.VERSION.SDK_INT>=33 && session.current?.image==false && session.current?.style?.reverse!=true)
        ToolButton("Auto captions") { consent=true }
}
