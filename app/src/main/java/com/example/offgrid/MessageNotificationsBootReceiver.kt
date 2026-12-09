/**
 * @file app/src/main/java/com/example/offgrid/MessageNotificationsBootReceiver.kt
 * @brief Przywraca ciągłe nasłuchiwanie powiadomień po restarcie urządzenia lub aktualizacji aplikacji.
 */
package com.example.offgrid

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @brief Uruchamia nasłuch w tle, harmonogram sprawdzania i natychmiastowy odczyt po starcie telefonu.
 */
class MessageNotificationsBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_QUICKBOOT_POWERON &&
            action != ACTION_HTC_QUICKBOOT_POWERON
        ) {
            return
        }

        val app = context.applicationContext
        val userManager = app.getSystemService(UserManager::class.java)
        if (userManager?.isUserUnlocked == false) return

        MessageNotifications.initialize(app)
        if (!MessageNotifications.shouldRunBackgroundService(app)) return

        MessageNotifications.syncBackgroundState(app, allowStartService = true)
        MessageNotificationsPollReceiver.scheduleNext(app, MessageNotificationsPollReceiver.IMMEDIATE_DELAY_MS)
        MessageNotificationsWorker.enqueueBackupCheck(app)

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
        mainHandler.postDelayed(timeoutRunnable, 8_000L)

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
                Log.w("OffGridNotifications", "Initial boot message check failed", task.exception)
            }
            finishOnce()
        }
    }

    companion object {
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
        private const val ACTION_HTC_QUICKBOOT_POWERON = "com.htc.intent.action.QUICKBOOT_POWERON"
    }
}
