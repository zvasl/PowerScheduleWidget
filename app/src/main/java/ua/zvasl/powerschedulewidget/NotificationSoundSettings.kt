package ua.zvasl.powerschedulewidget

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Shared notification-sound preferences. These settings intentionally do not
 * include a design identifier: both widget designs use the same sound profile.
 */
object NotificationSoundSettings {
    const val DEFAULT_START = "22:00"
    const val DEFAULT_END = "08:00"

    fun isQuietNow(context: Context, now: LocalTime = LocalTime.now()): Boolean {
        val prefs = SecureStore.prefs(context)
        if (!prefs.getBoolean("sound_quiet_enabled", false)) return false

        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        val start = runCatching {
            LocalTime.parse(prefs.getString("sound_quiet_start", DEFAULT_START), formatter)
        }.getOrDefault(LocalTime.of(22, 0))
        val end = runCatching {
            LocalTime.parse(prefs.getString("sound_quiet_end", DEFAULT_END), formatter)
        }.getOrDefault(LocalTime.of(8, 0))

        if (start == end) return true
        return if (start.isBefore(end)) {
            !now.isBefore(start) && now.isBefore(end)
        } else {
            !now.isBefore(start) || now.isBefore(end)
        }
    }

    fun voice(context: Context): String =
        SecureStore.prefs(context).getString("notification_voice", "female") ?: "female"

    /**
     * Capture the Android notification sound at the moment the user selects
     * the system-sound option. Keeping the URI prevents later system changes
     * from silently changing this app's selected sound.
     */
    fun saveCurrentSystemSound(context: Context) {
        val uri = runCatching {
            RingtoneManager.getActualDefaultRingtoneUri(
                context,
                RingtoneManager.TYPE_NOTIFICATION
            ) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }.getOrNull()
        SecureStore.prefs(context).edit()
            .putString("notification_system_sound_uri", uri?.toString())
            .apply()
    }

    fun systemSoundUri(context: Context): Uri? =
        SecureStore.prefs(context).getString("notification_system_sound_uri", null)
            ?.let { runCatching { Uri.parse(it) }.getOrNull() }

    fun volume(context: Context): Int =
        SecureStore.prefs(context).getInt("notification_volume", 75).coerceIn(0, 100)
}
