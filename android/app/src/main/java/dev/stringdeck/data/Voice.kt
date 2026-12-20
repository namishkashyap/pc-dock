package dev.stringdeck.data

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * The assistant's ears and voice: Android's speech recognizer (live partial text and the mic level, which drives the
 * orb) and text-to-speech for the answer. Create and call it on the main thread.
 */
class Voice(
    private val ctx: Context,
    private val onPartial: (String) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onSpeaking: (Boolean) -> Unit,
) {
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSay: String? = null

    val canListen: Boolean get() = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun listen() {
        stopSpeaking()
        val r = rec ?: SpeechRecognizer.createSpeechRecognizer(ctx).also { it.setRecognitionListener(listener); rec = it }
        r.cancel()
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        })
    }

    /** Stop listening and use what was heard so far. */
    fun stop() = rec?.stopListening()

    fun cancel() {
        rec?.cancel()
        onLevel(0f)
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        if (tts == null) {
            tts = TextToSpeech(ctx) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    tts?.language = Locale.getDefault()
                    tts?.setSpeechRate(1.05f)
                    pendingSay?.let { say(it) }
                }
                pendingSay = null
            }.also { it.setOnUtteranceProgressListener(progress) }
        }
        if (ttsReady) say(text) else pendingSay = text
    }

    private fun say(text: String) {
        // "58°C" reads badly on some voices; say the words.
        val spoken = text.replace("°C", " degrees").replace("%", " percent")
        tts?.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "deck")
    }

    fun stopSpeaking() {
        pendingSay = null
        tts?.stop()
        onSpeaking(false)
    }

    fun release() {
        rec?.destroy(); rec = null
        tts?.shutdown(); tts = null
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(id: String?) = onSpeaking(true)
        override fun onDone(id: String?) = onSpeaking(false)
        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) = onSpeaking(false)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = onLevel(0f)
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
        override fun onPartialResults(partial: Bundle?) {
            partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) onPartial(it) }
        }
        override fun onResults(results: Bundle?) {
            onLevel(0f)
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (text.isBlank()) onError("I didn't hear anything.") else onFinal(text)
        }
        override fun onError(error: Int) {
            onLevel(0f)
            onError(when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't hear anything."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow the microphone to talk to me; you can still type."
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition needs the internet right now."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The microphone is busy. Try again."
                SpeechRecognizer.ERROR_CLIENT -> "Stopped."
                else -> "I couldn't listen (error $error)."
            })
        }
    }
}
