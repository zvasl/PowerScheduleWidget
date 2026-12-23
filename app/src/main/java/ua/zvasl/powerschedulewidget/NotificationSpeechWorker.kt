package ua.zvasl.powerschedulewidget

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Plays the configured alert after a schedule-change notification is posted.
 * WorkManager keeps this short playback task alive while Android's TTS engine speaks.
 */
class NotificationSpeechWorker(
    context: android.content.Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (NotificationSoundSettings.isQuietNow(applicationContext)) return Result.success()

        val volume = NotificationSoundSettings.volume(applicationContext)
        if (volume <= 0) return Result.success()

        val tone = runCatching {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, volume)
        }.getOrNull()
        try {
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 180)
            delay(230)
        } finally {
            tone?.release()
        }

        if (NotificationSoundSettings.voice(applicationContext) == "signal") {
            return Result.success()
        }

        val engine = createTts() ?: return Result.success()
        try {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            applyVoice(engine, NotificationSoundSettings.voice(applicationContext))
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume / 100f)
            }
            speak(engine, params)
        } finally {
            engine.stop()
            engine.shutdown()
        }
        return Result.success()
    }

    private suspend fun createTts(): TextToSpeech? =
        suspendCancellableCoroutine { continuation ->
            var instance: TextToSpeech? = null
            instance = TextToSpeech(applicationContext) { status ->
                if (continuation.isActive) {
                    continuation.resume(if (status == TextToSpeech.SUCCESS) instance else null)
                } else {
                    instance?.shutdown()
                }
            }
            continuation.invokeOnCancellation { instance?.shutdown() }
        }

    private fun applyVoice(engine: TextToSpeech, selected: String) {
        val ukrainianVoices = engine.voices.orEmpty().filter { it.locale.language == "uk" }
        val keywords = if (selected == "male") {
            listOf("male", "man", "masculine", "чолов")
        } else {
            listOf("female", "woman", "feminine", "жін")
        }
        val voice = ukrainianVoices.firstOrNull { candidate ->
            val name = candidate.name.lowercase(Locale.ROOT)
            keywords.any { name.contains(it) }
        }
        if (voice != null) {
            engine.voice = voice
        } else {
            engine.language = Locale.forLanguageTag("uk-UA")
            // TTS engines do not consistently expose voice gender metadata.
            engine.setPitch(if (selected == "male") 0.88f else 1.16f)
        }
    }

    private suspend fun speak(engine: TextToSpeech, params: Bundle) {
        suspendCancellableCoroutine { continuation ->
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    if (continuation.isActive) continuation.resume(Unit)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (continuation.isActive) continuation.resume(Unit)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (continuation.isActive) continuation.resume(Unit)
                }
            })
            val result = engine.speak(
                "Увага! Відбулись зміни в графіку відключень електроенергії.",
                TextToSpeech.QUEUE_FLUSH,
                params,
                "schedule_change_announcement"
            )
            if (result == TextToSpeech.ERROR && continuation.isActive) {
                continuation.resume(Unit)
            }
            continuation.invokeOnCancellation { engine.stop() }
        }
    }
}
