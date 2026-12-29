package ua.zvasl.powerschedulewidget

import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.media.RingtoneManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Plays a double notification beep followed by the selected bundled voice.
 * Both widget designs share the same sound preferences.
 */
class NotificationSpeechWorker(
    context: android.content.Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!SecureStore.prefs(applicationContext).getBoolean("sound_notifications_enabled", true)) return Result.success()
        if (NotificationSoundSettings.isQuietNow(applicationContext)) return Result.success()

        val selected = NotificationSoundSettings.voice(applicationContext)
        if (selected == "silent") return Result.success()

        val volume = NotificationSoundSettings.volume(applicationContext)
        if (volume <= 0) return Result.success()

        if (selected == "system") {
            val uri = NotificationSoundSettings.systemSoundUri(applicationContext)
                ?: return Result.success()
            val player = runCatching {
                NotificationAudioPlayback.fromUri(applicationContext, uri)
            }.getOrNull() ?: return Result.success()
            val level = volume / 100f
            player.setVolume(level, level)
            try {
                suspendCancellableCoroutine { continuation ->
                    player.setOnCompletionListener {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                    player.setOnErrorListener { _, _, _ ->
                        if (continuation.isActive) continuation.resume(Unit)
                        true
                    }
                    continuation.invokeOnCancellation {
                        runCatching { if (player.isPlaying) player.stop() }
                        runCatching { player.release() }
                    }
                    runCatching { player.start() }.onFailure {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }
            } finally {
                runCatching { player.release() }
            }
            return Result.success()
        }

        val tone = runCatching {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, volume)
        }.getOrNull() ?: return Result.success()

        try {
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 90)
            delay(130)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 90)
            delay(130)
        } finally {
            tone.release()
        }

        if (selected == "signal") return Result.success()

        val tomorrowSchedule = inputData.getBoolean("tomorrow_schedule", false)
        val hasTomorrowOutages = inputData.getBoolean("tomorrow_has_outages", false)
        val soundRes = if (tomorrowSchedule) {
            when (selected) {
                "male_1" -> if (hasTomorrowOutages) R.raw.voice_male_1_tomorrow_outages else R.raw.voice_male_1_tomorrow_no_outages
                "male_2" -> if (hasTomorrowOutages) R.raw.voice_male_2_tomorrow_outages else R.raw.voice_male_2_tomorrow_no_outages
                else -> if (hasTomorrowOutages) R.raw.voice_female_tomorrow_outages else R.raw.voice_female_tomorrow_no_outages
            }
        } else {
            when (selected) {
                "male_1" -> R.raw.voice_male_1
                "male_2" -> R.raw.voice_male_2
                else -> R.raw.voice_female
            }
        }
        val player = runCatching {
            NotificationAudioPlayback.fromRaw(applicationContext, soundRes)
        }.getOrNull() ?: return Result.success()

        val level = volume / 100f
        // Route bundled speech through the notification stream, just like
        // the preview, so Android notification volume controls the voice.
        player.setVolume(level, level)
        try {
            suspendCancellableCoroutine { continuation ->
                player.setOnCompletionListener {
                    if (continuation.isActive) continuation.resume(Unit)
                }
                player.setOnErrorListener { _, _, _ ->
                    if (continuation.isActive) continuation.resume(Unit)
                    true
                }
                continuation.invokeOnCancellation {
                    runCatching { if (player.isPlaying) player.stop() }
                    runCatching { player.release() }
                }
                runCatching { player.start() }.onFailure {
                    if (continuation.isActive) continuation.resume(Unit)
                }
            }
        } finally {
            runCatching { player.release() }
        }
        return Result.success()
    }
}
