/**
 * @file app/src/main/java/com/example/offgrid/NotificationSound.kt
 * @brief Definicja dostępnych generycznych dźwięków powiadomień oraz ich kanałów.
 */
package com.example.offgrid

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes

/**
 * @brief Dostępne warianty dźwięku dla powiadomień o wiadomościach.
 * @param key Stały klucz zapisywany w SharedPreferences.
 * @param labelRes Zasób tekstowy nazwy dźwięku wyświetlanej w ustawieniach.
 * @param channelNameRes Zasób tekstowy nazwy kanału systemowego.
 * @param rawResourceName Stała nazwa pliku w res/raw (niezmienna między kompilacjami).
 */
internal enum class NotificationSound(
    val key: String,
    @StringRes val labelRes: Int,
    @StringRes val channelNameRes: Int,
    val rawResourceName: String? = null
) {
    DEFAULT(
        key = "default",
        labelRes = R.string.notifications_sound_default,
        channelNameRes = R.string.notification_channel_messages_name
    ),
    CHIME(
        key = "chime",
        labelRes = R.string.notifications_sound_chime,
        channelNameRes = R.string.notification_channel_messages_chime,
        rawResourceName = "notification_chime"
    ),
    PING(
        key = "ping",
        labelRes = R.string.notifications_sound_ping,
        channelNameRes = R.string.notification_channel_messages_ping,
        rawResourceName = "notification_ping"
    ),
    DROP(
        key = "drop",
        labelRes = R.string.notifications_sound_drop,
        channelNameRes = R.string.notification_channel_messages_drop,
        rawResourceName = "notification_drop"
    ),
    PULSE(
        key = "pulse",
        labelRes = R.string.notifications_sound_pulse,
        channelNameRes = R.string.notification_channel_messages_pulse,
        rawResourceName = "notification_pulse"
    ),
    POP(
        key = "pop",
        labelRes = R.string.notifications_sound_pop,
        channelNameRes = R.string.notification_channel_messages_pop,
        rawResourceName = "notification_pop"
    ),
    SILENT(
        key = "silent",
        labelRes = R.string.notifications_sound_silent,
        channelNameRes = R.string.notification_channel_messages_silent
    );

    /**
     * @brief Zwraca deterministyczny identyfikator kanału dla pary (dźwięk, wibracje).
     */
    fun channelId(hapticsEnabled: Boolean): String =
        "offgrid_messages_v3_${key}_${if (hapticsEnabled) "haptics" else "no_haptics"}"

    /**
     * @brief Zwraca zasób nazwy kanału widocznej w ustawieniach systemowych.
     */
    @StringRes
    fun channelNameRes(hapticsEnabled: Boolean): Int =
        if (this == SILENT && hapticsEnabled) {
            R.string.notification_channel_messages_silent_haptics
        } else {
            channelNameRes
        }

    /**
     * @brief Buduje stabilne URI zasobu audio w res/raw dla kanału powiadomień oraz podglądu.
     */
    fun rawUri(context: Context): Uri? = rawResourceName?.let { name ->
        Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/raw/$name")
    }

    companion object {
        val LEGACY_CHANNEL_IDS = listOf(
            "offgrid_messages",
            "offgrid_messages_chime",
            "offgrid_messages_ping",
            "offgrid_messages_drop",
            "offgrid_messages_pulse",
            "offgrid_messages_pop",
            "offgrid_messages_silent",
            "offgrid_messages_v2_default",
            "offgrid_messages_v2_chime",
            "offgrid_messages_v2_ping",
            "offgrid_messages_v2_drop",
            "offgrid_messages_v2_pulse",
            "offgrid_messages_v2_pop",
            "offgrid_messages_v2_silent"
        )

        fun fromKey(key: String?): NotificationSound =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
