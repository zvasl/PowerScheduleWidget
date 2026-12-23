package ua.zvasl.powerschedulewidget

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri

/**
 * Configure notification audio attributes before preparing MediaPlayer.
 * MediaPlayer.create() prepares immediately; changing its stream afterwards
 * can fail because the player is already in the prepared state.
 */
object NotificationAudioPlayback {
    private fun create(context: Context, configure: (MediaPlayer) -> Unit): MediaPlayer? {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            configure(player)
            player.prepare()
            player
        } catch (_: Exception) {
            runCatching { player.release() }
            null
        }
    }

    fun fromRaw(context: Context, resourceId: Int): MediaPlayer? =
        create(context) { player ->
            player.setDataSource(
                context,
                Uri.parse("android.resource://${context.packageName}/$resourceId")
            )
        }

    fun fromUri(context: Context, uri: Uri): MediaPlayer? =
        create(context) { player -> player.setDataSource(context, uri) }
}
