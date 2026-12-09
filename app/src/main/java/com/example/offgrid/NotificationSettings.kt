/**
 * @file app/src/main/java/com/example/offgrid/NotificationSettings.kt
 * @brief Przechowywanie ustawień powiadomień, dźwięku oraz wibracji (haptics) dla każdego konta Firebase.
 */
package com.example.offgrid

import android.content.Context
import com.google.firebase.auth.FirebaseAuth

/**
 * @brief Singleton zarządzający preferencjami powiadomień aplikacji OffGrid.
 */
internal object NotificationSettings {
    private const val PREFS = "offgrid_notifications"

    private fun userId(): String? = FirebaseAuth.getInstance().currentUser?.uid

    private fun enabledKey(uid: String) = "$uid.enabled"

    private fun soundKey(uid: String) = "$uid.sound"

    private fun hapticsKey(uid: String) = "$uid.haptics"

    /**
     * @brief Sprawdza, czy powiadomienia są włączone dla bieżącego użytkownika.
     */
    fun isEnabled(context: Context): Boolean {
        val uid = userId() ?: return false
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(enabledKey(uid), true)
    }

    /**
     * @brief Zapisuje stan włączenia powiadomień dla bieżącego użytkownika.
     */
    fun setEnabled(context: Context, enabled: Boolean) {
        val uid = userId() ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(enabledKey(uid), enabled)
            .apply()
    }

    /**
     * @brief Odczytuje wybrany dźwięk powiadomień dla bieżącego użytkownika.
     */
    fun getSound(context: Context): NotificationSound {
        val uid = userId() ?: return NotificationSound.DEFAULT
        val key = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(soundKey(uid), NotificationSound.DEFAULT.key)
        return NotificationSound.fromKey(key)
    }

    /**
     * @brief Zapisuje wybrany dźwięk powiadomień dla bieżącego użytkownika.
     */
    fun setSound(context: Context, sound: NotificationSound) {
        val uid = userId() ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(soundKey(uid), sound.key)
            .apply()
    }

    /**
     * @brief Sprawdza, czy wibracje (haptics) dla powiadomień są włączone dla bieżącego użytkownika.
     */
    fun isHapticsEnabled(context: Context): Boolean {
        val uid = userId() ?: return false
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(hapticsKey(uid), true)
    }

    /**
     * @brief Zapisuje ustawienie wibracji (haptics) dla bieżącego użytkownika.
     */
    fun setHapticsEnabled(context: Context, enabled: Boolean) {
        val uid = userId() ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(hapticsKey(uid), enabled)
            .apply()
    }
}
