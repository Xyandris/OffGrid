/**
 * @file app/src/main/java/com/example/offgrid/MessageNotifications.kt
 * @brief Nasłuch przychodzących wiadomości i wyświetlanie powiadomień z wybranym dźwiękiem.
 * @details Obserwuje rozmowy zalogowanego użytkownika w Firestore i publikuje powiadomienie
 *          w kanale odpowiadającym wybranemu przez użytkownika dźwiękowi.
 */
package com.example.offgrid

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.TaskStackBuilder
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration

/**
 * @brief Singleton zarządzający kanałami powiadomień oraz powiadamianiem o nowych wiadomościach.
 */
internal object MessageNotifications {
    private const val PREFS = "offgrid_notifications"
    private const val KEY_PERMISSION_REQUESTED = "permission_requested"

    private lateinit var appContext: Context
    private var initialized = false
    private var sessionUid: String? = null
    private var listener: ListenerRegistration? = null
    private var seeded = false
    private val knownLastMessageIds = mutableMapOf<String, String>()
    private var activeChatId: String? = null

    private val auth get() = FirebaseAuth.getInstance()
    private val authListener = FirebaseAuth.AuthStateListener { firebase ->
        switchUser(firebase.currentUser?.uid)
    }

    /**
     * @brief Inicjalizuje kanały powiadomień i rozpoczyna obserwację sesji użytkownika.
     */
    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        appContext = context.applicationContext
        ensureChannels(appContext)
        switchUser(auth.currentUser?.uid)
        auth.addAuthStateListener(authListener)
    }

    /**
     * @brief Rejestruje aktualnie otwarty czat i usuwa jego aktywne powiadomienie.
     */
    fun setActiveChat(context: Context, chatId: String) {
        activeChatId = chatId
        NotificationManagerCompat.from(context.applicationContext).cancel(notificationId(chatId))
    }

    /**
     * @brief Czyści znacznik aktualnie otwartego czatu przy wyjściu z ekranu rozmowy.
     */
    fun clearActiveChat(chatId: String) {
        if (activeChatId == chatId) activeChatId = null
    }

    /**
     * @brief Usuwa wszystkie aktywne powiadomienia aplikacji.
     */
    fun cancelAll(context: Context) {
        NotificationManagerCompat.from(context.applicationContext).cancelAll()
    }

    /**
     * @brief Sprawdza, czy aplikacja posiada uprawnienie do wyświetlania powiadomień.
     */
    fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * @brief Sprawdza, czy należy wyświetlić jednorazową prośbę o uprawnienie powiadomień.
     */
    fun shouldRequestInitialPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (hasPermission(context)) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PERMISSION_REQUESTED, false)) return false
        prefs.edit().putBoolean(KEY_PERMISSION_REQUESTED, true).apply()
        return true
    }

    private fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val description = context.getString(R.string.notification_channel_messages_description)
        val audioAttributes = NotificationSoundPlayer.notificationAttributes()

        val channels = NotificationSound.entries.map { sound ->
            val importance = if (sound == NotificationSound.SILENT) {
                NotificationManager.IMPORTANCE_LOW
            } else {
                NotificationManager.IMPORTANCE_HIGH
            }
            NotificationChannel(
                sound.channelId,
                context.getString(sound.channelNameRes),
                importance
            ).apply {
                this.description = description
                when (sound) {
                    NotificationSound.DEFAULT -> Unit
                    NotificationSound.SILENT -> setSound(null, null)
                    else -> sound.rawUri(context)?.let { setSound(it, audioAttributes) }
                }
            }
        }
        manager.createNotificationChannels(channels)
    }

    private fun switchUser(uid: String?) {
        if (uid == sessionUid && (uid == null || listener != null)) return
        listener?.remove()
        listener = null
        knownLastMessageIds.clear()
        seeded = false
        sessionUid = uid

        if (uid == null) {
            NotificationManagerCompat.from(appContext).cancelAll()
            return
        }

        listener = ChatRepository.listenConversations(uid) { snapshot, error ->
            if (sessionUid != uid) return@listenConversations
            if (error != null) {
                Log.w("OffGridNotifications", "Could not observe incoming messages", error)
                return@listenConversations
            }
            if (snapshot == null) return@listenConversations

            val activeIds = snapshot.items.map { it.id }.toSet()
            knownLastMessageIds.keys.retainAll(activeIds)

            if (!seeded) {
                for (conversation in snapshot.items) {
                    knownLastMessageIds[conversation.id] = conversation.lastMessageId
                }
                if (!snapshot.fromCache) {
                    seeded = true
                }
                return@listenConversations
            }

            for (conversation in snapshot.items) {
                val messageId = conversation.lastMessageId
                val previousId = knownLastMessageIds[conversation.id]
                knownLastMessageIds[conversation.id] = messageId

                if (messageId.isBlank() || messageId == previousId) continue
                if (conversation.lastSenderId.isBlank() || conversation.lastSenderId == uid) continue
                if (isViewingChat(conversation.id)) continue

                showMessageNotification(conversation)
            }
        }
    }

    private fun isViewingChat(chatId: String): Boolean {
        val app = appContext as? OffGridApplication
        return app?.isInForeground == true &&
            activeChatId == chatId &&
            !AppLock.isLocked(appContext)
    }

    private fun showMessageNotification(conversation: Conversation) {
        if (!NotificationSettings.isEnabled(appContext) || !hasPermission(appContext)) return
        ensureChannels(appContext)

        val sound = NotificationSettings.getSound(appContext)

        val openChatIntent = ChatActivity.intent(
            appContext,
            conversation.peerUid,
            conversation.peerName,
            conversation.id
        )
        val pendingIntent = TaskStackBuilder.create(appContext)
            .addNextIntent(Intent(appContext, MainActivity::class.java))
            .addNextIntent(openChatIntent)
            .getPendingIntent(
                notificationId(conversation.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        val contentText = conversation.lastMessageText.ifBlank {
            appContext.getString(R.string.notification_new_message_fallback)
        }

        val builder = NotificationCompat.Builder(appContext, sound.channelId)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(conversation.peerName)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(
                if (sound == NotificationSound.SILENT) NotificationCompat.PRIORITY_LOW
                else NotificationCompat.PRIORITY_HIGH
            )
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        if (sound == NotificationSound.SILENT) {
            builder.setSilent(true)
        }

        try {
            NotificationManagerCompat.from(appContext)
                .notify(notificationId(conversation.id), builder.build())
        } catch (error: SecurityException) {
            Log.w("OffGridNotifications", "Notification permission missing", error)
        }
    }

    private fun notificationId(chatId: String): Int = chatId.hashCode()
}
