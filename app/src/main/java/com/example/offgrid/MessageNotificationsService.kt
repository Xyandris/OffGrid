/**
 * @file app/src/main/java/com/example/offgrid/MessageNotificationsService.kt
 * @brief Usługa w tle utrzymująca nasłuch Firestore, aby powiadomienia przychodziły cały czas.
 */
package com.example.offgrid

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * @brief Usługa typu remoteMessaging utrzymująca aktywne połączenie dla powiadomień o wiadomościach.
 */
class MessageNotificationsService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()

        if (!MessageNotifications.shouldRunBackgroundService(this)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        MessageNotifications.initialize(this)
        MessageNotifications.ensureListenerAttached()
        MessageNotificationsPollReceiver.scheduleNext(this)
        MessageNotificationsWorker.schedulePeriodic(this)
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (MessageNotifications.shouldRunBackgroundService(this)) {
            MessageNotificationsPollReceiver.scheduleNext(
                this,
                MessageNotificationsPollReceiver.IMMEDIATE_DELAY_MS
            )
            MessageNotificationsWorker.schedulePeriodic(this)
            MessageNotificationsWorker.enqueueBackupCheck(this)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (MessageNotifications.shouldRunBackgroundService(this)) {
            MessageNotificationsPollReceiver.scheduleNext(
                this,
                MessageNotificationsPollReceiver.IMMEDIATE_DELAY_MS
            )
            MessageNotificationsWorker.schedulePeriodic(this)
        }
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val notification = MessageNotifications.buildServiceNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                MessageNotifications.SERVICE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
            )
        } else {
            startForeground(MessageNotifications.SERVICE_NOTIFICATION_ID, notification)
        }
    }
}
