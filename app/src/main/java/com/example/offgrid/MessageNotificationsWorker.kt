/**
 * @file app/src/main/java/com/example/offgrid/MessageNotificationsWorker.kt
 * @brief Zadanie WorkManager sprawdzające nowe wiadomości i podtrzymujące pętlę sprawdzania w tle.
 */
package com.example.offgrid

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.TimeUnit

/**
 * @brief Pobiera rozmowy z serwera Firestore w tle i podtrzymuje harmonogram powiadomień.
 */
class MessageNotificationsWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        val context = applicationContext
        MessageNotifications.initialize(context)

        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return Result.success()
        if (!NotificationSettings.isEnabled(context) || !MessageNotifications.hasPermission(context)) {
            MessageNotificationsPollReceiver.cancel(context)
            return Result.success()
        }

        MessageNotificationsPollReceiver.scheduleNext(context)

        return try {
            val conversations = Tasks.await(ChatRepository.fetchConversations(uid), 25, TimeUnit.SECONDS)
            MessageNotifications.processConversations(
                context = context,
                uid = uid,
                conversations = conversations,
                fromCache = false
            )
            Result.success()
        } catch (error: Exception) {
            Log.w("OffGridNotifications", "Background message check failed", error)
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "offgrid_periodic_message_notifications"
        private const val BACKUP_WORK_NAME = "offgrid_backup_message_notifications"

        private fun networkConstraints(): Constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequest.Builder(
                MessageNotificationsWorker::class.java,
                15,
                TimeUnit.MINUTES
            )
                .setConstraints(networkConstraints())
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun enqueueBackupCheck(context: Context) {
            val request = OneTimeWorkRequest.Builder(MessageNotificationsWorker::class.java)
                .setInitialDelay(10, TimeUnit.SECONDS)
                .setConstraints(networkConstraints())
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                BACKUP_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        fun cancel(context: Context) {
            val manager = WorkManager.getInstance(context.applicationContext)
            manager.cancelUniqueWork(PERIODIC_WORK_NAME)
            manager.cancelUniqueWork(BACKUP_WORK_NAME)
        }
    }
}
