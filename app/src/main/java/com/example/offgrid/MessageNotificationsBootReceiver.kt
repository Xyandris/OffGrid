/**
 * @file app/src/main/java/com/example/offgrid/MessageNotificationsBootReceiver.kt
 * @brief Przywraca sprawdzanie powiadomień po restarcie urządzenia lub aktualizacji aplikacji.
 */
package com.example.offgrid

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * @brief Planuje okresowe i natychmiastowe sprawdzenie wiadomości w tle po uruchomieniu telefonu.
 */
class MessageNotificationsBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val app = context.applicationContext
        MessageNotifications.ensureChannels(app)
        if (MessageNotifications.shouldRunBackgroundService(app)) {
            MessageNotificationsWorker.schedulePeriodic(app)
            MessageNotificationsWorker.enqueueBackupCheck(app)
        }
    }
}
