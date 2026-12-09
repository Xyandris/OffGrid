/**
 * @file app/src/main/java/com/example/offgrid/MessageNotificationsPollReceiver.kt
 * @brief Cykliczny odbiornik AlarmManager sprawdzający nowe wiadomości w tle bez otwierania aplikacji.
 */
package com.example.offgrid

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.UserManager
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @brief Sprawdza rozmowy na serwerze Firestore w tle i ponownie planuje kolejny cykl.
 */
class MessageNotificationsPollReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        val userManager = app.getSystemService(UserManager::class.java)
        if (userManager?.isUserUnlocked == false) return

        MessageNotifications.initialize(app)
        if (!MessageNotifications.shouldRunBackgroundService(app)) {
            cancel(app)
            return
        }

        scheduleNext(app, POLL_INTERVAL_MS)
        MessageNotificationsWorker.schedulePeriodic(app)

        val offGridApp = app as? OffGridApplication
        if (offGridApp?.isInForeground == true) {
            MessageNotifications.ensureListenerAttached()
            return
        }

        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val pendingResult = goAsync()
        val finished = AtomicBoolean(false)
        val mainHandler = Handler(Looper.getMainLooper())

        fun finishOnce() {
            if (finished.compareAndSet(false, true)) {
                runCatching { pendingResult.finish() }
            }
        }

        val timeoutRunnable = Runnable { finishOnce() }
        mainHandler.postDelayed(timeoutRunnable, FETCH_TIMEOUT_MS)

        ChatRepository.fetchConversations(uid).addOnCompleteListener { task ->
            mainHandler.removeCallbacks(timeoutRunnable)
            if (task.isSuccessful) {
                MessageNotifications.processConversations(
                    context = app,
                    uid = uid,
                    conversations = task.result,
                    fromCache = false
                )
            } else {
                Log.w("OffGridNotifications", "Background alarm message check failed", task.exception)
            }
            finishOnce()
        }
    }

    companion object {
        internal const val POLL_INTERVAL_MS = 20_000L
        internal const val IMMEDIATE_DELAY_MS = 5_000L
        private const val FETCH_TIMEOUT_MS = 8_000L
        private const val REQUEST_CODE = 4201

        fun scheduleNext(context: Context, delayMs: Long = POLL_INTERVAL_MS) {
            val app = context.applicationContext
            val alarmManager = app.getSystemService(AlarmManager::class.java) ?: return
            val triggerAt = SystemClock.elapsedRealtime() + delayMs.coerceAtLeast(3_000L)
            val pendingIntent = buildPendingIntent(app)
            runCatching {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            }.onFailure { error ->
                Log.w("OffGridNotifications", "Could not schedule background alarm check", error)
            }
        }

        fun cancel(context: Context) {
            val app = context.applicationContext
            val alarmManager = app.getSystemService(AlarmManager::class.java) ?: return
            alarmManager.cancel(buildPendingIntent(app))
        }

        private fun buildPendingIntent(context: Context): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                Intent(context, MessageNotificationsPollReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }
}
