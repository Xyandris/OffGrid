/**
 * @file app/src/main/java/com/example/offgrid/NotificationSoundPlayer.kt
 * @brief Odtwarzacz podglądu (preview) wybranych dźwięków powiadomień.
 */
package com.example.offgrid

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.util.Log

/**
 * @brief Obsługuje natychmiastowe odtwarzanie i zatrzymywanie podglądu dźwięków w ustawieniach.
 */
internal object NotificationSoundPlayer {
    private var currentPlayer: MediaPlayer? = null
    private var currentRingtone: Ringtone? = null

    /**
     * @brief Odtwarza podgląd wskazanego dźwięku powiadomienia.
     */
    @Synchronized
    fun playPreview(context: Context, sound: NotificationSound) {
        stop()
        val appContext = context.applicationContext
        when (sound) {
            NotificationSound.SILENT -> Unit
            NotificationSound.DEFAULT -> playSystemDefault(appContext)
            else -> playRawSound(appContext, sound)
        }
    }

    /**
     * @brief Zatrzymuje i zwalnia aktualnie odtwarzany podgląd dźwięku.
     */
    @Synchronized
    fun stop() {
        currentRingtone?.let { ringtone ->
            runCatching { if (ringtone.isPlaying) ringtone.stop() }
        }
        currentRingtone = null

        currentPlayer?.let { player ->
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
        currentPlayer = null
    }

    private fun playSystemDefault(context: Context) {
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return
        val ringtone = RingtoneManager.getRingtone(context, uri) ?: return
        ringtone.audioAttributes = notificationAttributes()
        currentRingtone = ringtone
        runCatching { ringtone.play() }
            .onFailure { Log.w("OffGridNotifications", "Could not preview default sound", it) }
    }

    private fun playRawSound(context: Context, sound: NotificationSound) {
        val uri = sound.rawUri(context) ?: return
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(notificationAttributes())
            player.setDataSource(context, uri)
            player.setOnCompletionListener { completed ->
                releaseIfCurrent(completed)
            }
            player.setOnErrorListener { errored, _, _ ->
                releaseIfCurrent(errored)
                true
            }
            player.prepare()
            currentPlayer = player
            player.start()
        } catch (error: Exception) {
            Log.w("OffGridNotifications", "Could not preview sound ${sound.key}", error)
            runCatching { player.release() }
            if (currentPlayer === player) currentPlayer = null
        }
    }

    @Synchronized
    private fun releaseIfCurrent(player: MediaPlayer) {
        if (currentPlayer === player) currentPlayer = null
        runCatching { player.release() }
    }

    internal fun notificationAttributes(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
}
