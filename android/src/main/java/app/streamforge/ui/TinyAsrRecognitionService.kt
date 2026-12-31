package app.streamforge.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import org.json.JSONArray
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * In-app offline recognizer. Models are downloaded by the user; no model weights in APK.
 * SpeechRecognizer clients receive partial/final results through Android's standard callbacks.
 */
class TinyAsrRecognitionService : RecognitionService() {
    private val running = AtomicBoolean(false)
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var worker: Thread? = null

    override fun onStartListening(intent: Intent?, callback: Callback) {
        if (!TinyAsrNative.available) {
            callback.error(SpeechRecognizer.ERROR_CLIENT)
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            callback.error(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            return
        }
        val dir = File(filesDir, "tinyasr")
        val locale = intent?.getStringExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE)
            ?: java.util.Locale.getDefault().language
        val lang = locale.substringBefore('-').lowercase()
        val modelName = when (lang) {
            "hi", "mr", "ur" -> "hi-mr-ur.tzf"
            "bn" -> "bn.tzf"
            "ta", "te", "kn", "ml" -> "ta-te-kn-ml.tzf"
            "en", "ru", "uk" -> "en-ru-uk.tzf"
            "es", "it", "pt" -> "en-es-it-pt.tzf"
            else -> "model.tzf"
        }
        val selected = File(dir, modelName)
        val model = if (selected.isFile) selected else File(dir, "model.tzf")
        val vad = File(dir, "silero_vad.onnx")
        if (!model.isFile || !vad.isFile) {
            callback.error(SpeechRecognizer.ERROR_CLIENT)
            return
        }
        if (!running.compareAndSet(false, true)) {
            callback.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
            return
        }
        worker = thread(name = "CastDoo-TinyASR") {
            var record: AudioRecord? = null
            try {
                val error = TinyAsrNative.open(model.absolutePath, vad.absolutePath, lang)
                if (error.isNotEmpty()) throw IllegalStateException(error)
                val minBuffer = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                require(minBuffer > 0)
                record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer * 2, 8192))
                require(record.state == AudioRecord.STATE_INITIALIZED)
                recorder = record
                record.startRecording()
                callback.readyForSpeech(Bundle())
                callback.beginningOfSpeech()
                val buffer = ShortArray(1600)
                val committed = StringBuilder()
                var partial = ""
                var ended = false
                while (running.get() && !ended) {
                    val n = record.read(buffer, 0, buffer.size)
                    if (n <= 0) continue
                    val events = JSONArray(TinyAsrNative.push(buffer, n))
                    for (i in 0 until events.length()) {
                        val event = events.optJSONObject(i) ?: continue
                        when (event.optString("type")) {
                            "commit", "replace" -> {
                                val words = event.optJSONArray("words") ?: continue
                                if (event.optString("type") == "replace") committed.clear()
                                for (j in 0 until words.length()) {
                                    val word = words.optJSONObject(j) ?: continue
                                    if (!word.optBoolean("join", false) && committed.isNotEmpty()) committed.append(' ')
                                    committed.append(word.optString("text"))
                                }
                                partial = ""
                            }
                            "partial" -> {
                                val parts = listOf("open", "tail")
                                partial = parts.flatMap { key ->
                                    val words = event.optJSONArray(key) ?: JSONArray()
                                    (0 until words.length()).mapNotNull { idx ->
                                        words.optJSONObject(idx)?.optString("text")
                                    }
                                }.joinToString(" ")
                            }
                            "eou" -> ended = true
                        }
                    }
                    val text = listOf(committed.toString(), partial).filter { it.isNotBlank() }.joinToString(" ")
                    if (text.isNotBlank()) callback.partialResults(Bundle().apply {
                        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
                    })
                }
                val tail = JSONArray(TinyAsrNative.finish())
                for (i in 0 until tail.length()) {
                    val event = tail.optJSONObject(i) ?: continue
                    if (event.optString("type") == "commit" || event.optString("type") == "replace") {
                        if (event.optString("type") == "replace") committed.clear()
                        val words = event.optJSONArray("words") ?: continue
                        for (j in 0 until words.length()) {
                            val word = words.optJSONObject(j) ?: continue
                            if (!word.optBoolean("join", false) && committed.isNotEmpty()) committed.append(' ')
                            committed.append(word.optString("text"))
                        }
                    }
                }
                callback.endOfSpeech()
                if (committed.isNotBlank()) callback.results(Bundle().apply {
                    putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(committed.toString()))
                }) else callback.error(SpeechRecognizer.ERROR_NO_MATCH)
            } catch (ex: Exception) {
                android.util.Log.e("TinyASR", "Offline recognition failed", ex)
                callback.error(SpeechRecognizer.ERROR_CLIENT)
            } finally {
                running.set(false)
                runCatching { record?.stop() }
                record?.release()
                recorder = null
                TinyAsrNative.close()
            }
        }
    }
    override fun onStopListening(callback: Callback) { running.set(false); recorder?.stop() }
    override fun onCancel(callback: Callback) { running.set(false); recorder?.stop() }
    override fun onDestroy() { running.set(false); recorder?.stop(); super.onDestroy() }
}
