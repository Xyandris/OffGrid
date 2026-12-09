/**
 * @file app/src/main/java/com/example/offgrid/MessageNotificationsService.kt
 * @brief Krótka usługa synchronizacji wiadomości, która automatycznie ukrywa swoje powiadomienie.
 */
package com.example.offgrid

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @brief Wykonuje jednorazową synchronizację i natychmiast kończy działanie, bez stałego powiadomienia.
 */
class MessageNotificationsService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeTimeout: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()

        if (!MessageNotifications.shouldRunBackgroundService(this)) {
            finishImmediately(startId)
            return START_NOT_STICKY
        }

        MessageNotifications.initialize(this)
        MessageNotificationsPollReceiver.scheduleNext(this)
        MessageNotificationsWorker.schedulePeriodic(this)

        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            finishImmediately(startId)
            return START_NOT_STICKY
        }

        val completed = AtomicBoolean(false)
        fun finishOnce() {
            if (completed.compareAndSet(false, true)) {
                activeTimeout?.let { mainHandler.removeCallbacks(it) }
                activeTimeout = null
                finishImmediately(startId)
            }
        }

        val timeout = Runnable { finishOnce() }
        activeTimeout?.let { mainHandler.removeCallbacks(it) }
        activeTimeout = timeout
        mainHandler.postDelayed(timeout, MAX_SYNC_DURATION_MS)

        ChatRepository.fetchConversations(uid).addOnCompleteListener { task ->
            if (task.isSuccessful) {
                MessageNotifications.processConversations(
                    context = applicationContext,
                    uid = uid,
                    conversations = task.result,
                    fromCache = false
                )
            } else {
                Log.w("OffGridNotifications", "Quick sync check failed", task.exception)
            }
            finishOnce()
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        activeTimeout?.let { mainHandler.removeCallbacks(it) }
        activeTimeout = null
        if (MessageNotifications.shouldRunBackgroundService(this)) {
            MessageNotificationsPollReceiver.scheduleNext(this)
            MessageNotificationsWorker.schedulePeriodic(this)
        }
        super.onDestroy()
    }

    private fun finishImmediately(startId: Int) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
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

    companion object {
        private const val MAX_SYNC_DURATION_MS = 1_500L
    }
}
