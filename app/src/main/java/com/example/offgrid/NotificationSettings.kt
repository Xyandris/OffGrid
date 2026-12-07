/**
 * @file app/src/main/java/com/example/offgrid/NotificationSettings.kt
 * @brief Przechowywanie ustawień powiadomień osobno dla każdego użytkownika Firebase.
 * @details Wzorowane na AppLock — zapisuje preferencje w SharedPreferences powiązane z UID konta.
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
}
