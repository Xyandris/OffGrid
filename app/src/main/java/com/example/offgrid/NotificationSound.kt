/**
 * @file app/src/main/java/com/example/offgrid/NotificationSound.kt
 * @brief Definicja dostępnych generycznych dźwięków powiadomień oraz ich kanałów.
 */
package com.example.offgrid

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.annotation.RawRes
import androidx.annotation.StringRes

/**
 * @brief Dostępne warianty dźwięku dla powiadomień o wiadomościach.
 * @param key Stały klucz zapisywany w SharedPreferences.
 * @param channelId Identyfikator kanału powiadomień Androida przypisanego do tego dźwięku.
 * @param labelRes Zasób tekstowy nazwy dźwięku wyświetlanej w ustawieniach.
 * @param channelNameRes Zasób tekstowy nazwy kanału systemowego.
 * @param rawResId Identyfikator zasobu audio w res/raw albo null dla dźwięku domyślnego/ciszy.
 */
internal enum class NotificationSound(
    val key: String,
    val channelId: String,
    @StringRes val labelRes: Int,
    @StringRes val channelNameRes: Int,
    @RawRes val rawResId: Int? = null
) {
    DEFAULT(
        key = "default",
        channelId = "offgrid_messages",
        labelRes = R.string.notifications_sound_default,
        channelNameRes = R.string.notification_channel_messages_name
    ),
    CHIME(
        key = "chime",
        channelId = "offgrid_messages_chime",
        labelRes = R.string.notifications_sound_chime,
        channelNameRes = R.string.notification_channel_messages_chime,
        rawResId = R.raw.notification_chime
    ),
    PING(
        key = "ping",
        channelId = "offgrid_messages_ping",
        labelRes = R.string.notifications_sound_ping,
        channelNameRes = R.string.notification_channel_messages_ping,
        rawResId = R.raw.notification_ping
    ),
    DROP(
        key = "drop",
        channelId = "offgrid_messages_drop",
        labelRes = R.string.notifications_sound_drop,
        channelNameRes = R.string.notification_channel_messages_drop,
        rawResId = R.raw.notification_drop
    ),
    PULSE(
        key = "pulse",
        channelId = "offgrid_messages_pulse",
        labelRes = R.string.notifications_sound_pulse,
        channelNameRes = R.string.notification_channel_messages_pulse,
        rawResId = R.raw.notification_pulse
    ),
    POP(
        key = "pop",
        channelId = "offgrid_messages_pop",
        labelRes = R.string.notifications_sound_pop,
        channelNameRes = R.string.notification_channel_messages_pop,
        rawResId = R.raw.notification_pop
    ),
    SILENT(
        key = "silent",
        channelId = "offgrid_messages_silent",
        labelRes = R.string.notifications_sound_silent,
        channelNameRes = R.string.notification_channel_messages_silent
    );

    /**
     * @brief Buduje URI zasobu audio w res/raw dla kanału powiadomień oraz podglądu.
     */
    fun rawUri(context: Context): Uri? = rawResId?.let { resId ->
        Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/$resId")
    }

    companion object {
        fun fromKey(key: String?): NotificationSound =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
