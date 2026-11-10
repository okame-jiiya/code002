package com.okamejiiya.localai.data

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * 日本語の音声入力（Android の音声認識）と読み上げ（TextToSpeech）。
 * 端末内の認識が使えるときはそちらを使い、音声を外に送らない。
 * SpeechRecognizer はメインスレッドから呼ぶこと。
 */
class VoiceIO(
    private val context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onListening(active: Boolean)
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onError(message: String)
        /** 読み上げの列がすべて話し終わった。 */
        fun onSpeakingDone()
    }

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val pendingSpeech = mutableListOf<String>()
    private val queued = AtomicInteger(0)
    private var counter = 0
    var speechRate: Float = 1.0f

    /** 端末内（オフライン）の音声認識が使えるか。 */
    val onDeviceRecognition: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    val recognitionAvailable: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    // ---------------- 聞き取り ----------------

    fun startListening() {
        stopSpeaking()
        val r = recognizer ?: createRecognizer().also { recognizer = it }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ja-JP")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            // 話し終わりの判定を少しゆっくりめに
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }
        r.startListening(intent)
        listener.onListening(true)
    }

    fun stopListening() {
        recognizer?.stopListening()
    }

    fun cancelListening() {
        recognizer?.cancel()
        listener.onListening(false)
    }

    private fun createRecognizer(): SpeechRecognizer {
        val r = if (onDeviceRecognition) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.let { listener.onPartial(it) }
            }

            override fun onResults(results: Bundle?) {
                listener.onListening(false)
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isBlank()) listener.onError("聞き取れませんでした") else listener.onFinal(text)
            }

            override fun onError(error: Int) {
                listener.onListening(false)
                listener.onError(errorText(error))
            }
        })
        return r
    }

    private fun errorText(code: Int) = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "聞き取れませんでした"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "マイクの許可がありません"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "音声認識に通信が必要です。端末の設定で日本語のオフライン音声認識をダウンロードしてください"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "音声認識が使用中です"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            "日本語の音声認識が使えません。端末の設定で日本語の音声データを入れてください"
        else -> "音声認識でエラーが起きました（$code）"
    }

    // ---------------- 読み上げ ----------------

    private fun ensureTts() {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val t = tts ?: return@TextToSpeech
                val res = t.setLanguage(Locale.JAPAN)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    listener.onError("日本語の読み上げ音声がありません。端末の設定で入れてください")
                    return@TextToSpeech
                }
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) = finishedOne()
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = finishedOne()
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {}
                })
                ttsReady = true
                val waiting = pendingSpeech.toList()
                pendingSpeech.clear()
                waiting.forEach { speakNow(it) }
            } else {
                listener.onError("読み上げを使えません")
            }
        }
    }

    private fun finishedOne() {
        if (queued.decrementAndGet() <= 0) {
            queued.set(0)
            if (!moreComing) listener.onSpeakingDone()
        }
    }

    /** 応答がまだ続くあいだは true。話し終わっても「完了」にしない。 */
    @Volatile
    private var moreComing = false

    fun beginReply() {
        moreComing = true
    }

    fun endReply() {
        moreComing = false
        if (queued.get() <= 0) listener.onSpeakingDone()
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        ensureTts()
        queued.incrementAndGet()
        if (ttsReady) speakNow(text) else pendingSpeech.add(text)
    }

    private fun speakNow(text: String) {
        val t = tts ?: return
        t.setSpeechRate(speechRate)
        t.speak(text, TextToSpeech.QUEUE_ADD, null, "u${counter++}")
    }

    val isSpeaking: Boolean get() = queued.get() > 0

    fun stopSpeaking() {
        pendingSpeech.clear()
        queued.set(0)
        moreComing = false
        tts?.stop()
    }

    fun release() {
        stopSpeaking()
        recognizer?.destroy()
        recognizer = null
        tts?.shutdown()
        tts = null
        ttsReady = false
    }
}
