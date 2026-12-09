/**
 * @file app/src/main/java/com/example/offgrid/MessageNotifications.kt
 * @brief Nasłuch przychodzących wiadomości, synchronizacja stanu w tle i powiadomienia systemowe.
 * @details Zapisuje ostatnio obsłużone ID wiadomości w SharedPreferences oraz utrzymuje ciągły nasłuch
 *          (usługa w tle, cykliczny AlarmManager i WorkManager), dzięki czemu powiadomienia działają
 *          cały czas bez konieczności wcześniejszego uruchamiania aplikacji.
 */
package com.example.offgrid

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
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
 * @brief Singleton zarządzający kanałami, nasłuchem na żywo, usługą w tle, AlarmManagerem i WorkManagerem.
 */
internal object MessageNotifications {
    internal const val SERVICE_NOTIFICATION_ID = 1001
    private const val CHANNEL_BACKGROUND_SERVICE = "offgrid_background_service"
    private const val PREFS = "offgrid_notifications"
    private const val SEEN_PREFS = "offgrid_notified_messages"
    private const val KEY_PERMISSION_REQUESTED = "permission_requested"
    private val MESSAGE_VIBRATION_PATTERN = longArrayOf(0L, 200L, 100L, 200L)

    private var appContext: Context? = null
    private var initialized = false
    private var sessionUid: String? = null
    private var listener: ListenerRegistration? = null
    private var activeChatId: String? = null
    private val inMemorySeenIds = mutableMapOf<String, String>()

    private val auth get() = FirebaseAuth.getInstance()
    private val authListener = FirebaseAuth.AuthStateListener { firebase ->
        switchUser(firebase.currentUser?.uid)
    }

    /**
     * @brief Inicjalizuje kanały powiadomień, nasłuch sesji oraz ciągłe sprawdzanie w tle.
     */
    @Synchronized
    fun initialize(context: Context) {
        val app = context.applicationContext
        appContext = app
        ensureChannels(app)
        if (initialized) return
        initialized = true
        switchUser(auth.currentUser?.uid)
        auth.addAuthStateListener(authListener)
    }

    /**
     * @brief Wywoływane po wejściu aplikacji na pierwszy plan — uruchamia nasłuch i usługę w tle.
     */
    fun onAppForegrounded(context: Context) {
        initialize(context)
        syncBackgroundState(context, allowStartService = true)
    }

    /**
     * @brief Wywoływane po przejściu aplikacji do tła — upewnia się, że harmonogram sprawdzania jest aktywny.
     */
    fun onAppBackgrounded(context: Context) {
        initialize(context)
        if (shouldRunBackgroundService(context)) {
            MessageNotificationsPollReceiver.scheduleNext(context)
            MessageNotificationsWorker.schedulePeriodic(context)
        }
    }

    /**
     * @brief Obsługuje wynik prośby o uprawnienie POST_NOTIFICATIONS.
     */
    fun onPermissionResult(context: Context, granted: Boolean) {
        initialize(context)
        if (granted) {
            ensureChannels(context.applicationContext)
        }
        syncBackgroundState(context, allowStartService = granted)
    }

    /**
     * @brief Uruchamia lub zatrzymuje nasłuch w tle, AlarmManager i WorkManager zgodnie ze stanem konta.
     */
    fun syncBackgroundState(context: Context, allowStartService: Boolean = false) {
        val app = context.applicationContext
        initialize(app)
        if (shouldRunBackgroundService(app)) {
            ensureListenerAttached()
            MessageNotificationsPollReceiver.scheduleNext(app)
            MessageNotificationsWorker.schedulePeriodic(app)
            if (allowStartService) {
                startBackgroundService(app)
            }
        } else {
            stopBackgroundService(app)
            MessageNotificationsPollReceiver.cancel(app)
            MessageNotificationsWorker.cancel(app)
        }
    }

    /**
     * @brief Sprawdza, czy powiadomienia i nasłuch w tle powinny być aktywne.
     */
    fun shouldRunBackgroundService(context: Context): Boolean {
        val app = context.applicationContext
        return auth.currentUser != null &&
            NotificationSettings.isEnabled(app) &&
            hasPermission(app)
    }

    /**
     * @brief Upewnia się, że aktywny nasłuch Firestore jest podpięty dla bieżącego użytkownika.
     */
    @Synchronized
    fun ensureListenerAttached() {
        val uid = auth.currentUser?.uid
        if (uid != null && (sessionUid != uid || listener == null)) {
            switchUser(uid)
        }
    }

    /**
     * @brief Rejestruje aktualnie otwarty czat i usuwa jego aktywne powiadomienie.
     */
    @Synchronized
    fun setActiveChat(context: Context, chatId: String) {
        activeChatId = chatId
        NotificationManagerCompat.from(context.applicationContext).cancel(notificationId(chatId))
    }

    /**
     * @brief Czyści znacznik aktualnie otwartego czatu przy wyjściu z ekranu rozmowy.
     */
    @Synchronized
    fun clearActiveChat(chatId: String) {
        if (activeChatId == chatId) activeChatId = null
    }

    /**
     * @brief Zapamiętuje przeczytaną wiadomość z otwartego czatu, aby nie powiadamiać o niej w tle.
     */
    @Synchronized
    fun markMessageSeen(context: Context, uid: String, chatId: String, messageId: String) {
        if (messageId.isBlank()) return
        val prefs = seenPrefs(context.applicationContext)
        val key = seenKey(uid, chatId)
        if (inMemorySeenIds[key] == messageId && prefs.getString(key, null) == messageId) return
        inMemorySeenIds[key] = messageId
        prefs.edit().putString(key, messageId).apply()
    }

    /**
     * @brief Usuwa wszystkie aktywne powiadomienia o wiadomościach.
     */
    fun cancelAll(context: Context) {
        val manager = context.applicationContext.getSystemService(NotificationManager::class.java)
        if (manager != null) {
            for (active in manager.activeNotifications) {
                if (active.id != SERVICE_NOTIFICATION_ID) {
                    manager.cancel(active.tag, active.id)
                }
            }
        } else {
            NotificationManagerCompat.from(context.applicationContext).cancelAll()
        }
    }

    /**
     * @brief Sprawdza uprawnienie systemowe i czy powiadomienia aplikacji nie są wyłączone w systemie.
     */
    fun hasPermission(context: Context): Boolean {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(app).areNotificationsEnabled()
    }

    /**
     * @brief Zwraca informację, czy prośba o uprawnienie powiadomień była już wcześniej wyświetlona.
     */
    fun wasPermissionRequested(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PERMISSION_REQUESTED, false)

    /**
     * @brief Zapisuje informację o wyświetleniu systemowego okna prośby o uprawnienie powiadomień.
     */
    fun markPermissionRequested(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PERMISSION_REQUESTED, true)
            .apply()
    }

    /**
     * @brief Sprawdza, czy należy wyświetlić jednorazową prośbę o uprawnienie powiadomień na starcie.
     */
    fun shouldRequestInitialPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (hasPermission(context)) return false
        if (wasPermissionRequested(context)) return false
        markPermissionRequested(context)
        return true
    }

    /**
     * @brief Tworzy kanał usługi w tle oraz kanał odpowiadający bieżącym ustawieniom dźwięku i wibracji.
     */
    fun ensureChannels(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java) ?: return

        for (legacyId in NotificationSound.LEGACY_CHANNEL_IDS) {
            runCatching { manager.deleteNotificationChannel(legacyId) }
        }

        val serviceChannel = NotificationChannel(
            CHANNEL_BACKGROUND_SERVICE,
            app.getString(R.string.notification_channel_service_name),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            this.description = app.getString(R.string.notification_channel_service_description)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(serviceChannel)

        ensureMessageChannel(
            app,
            NotificationSettings.getSound(app),
            NotificationSettings.isHapticsEnabled(app)
        )
    }

    private fun ensureMessageChannel(
        context: Context,
        sound: NotificationSound,
        hapticsEnabled: Boolean
    ): String {
        val app = context.applicationContext
        val channelId = sound.channelId(hapticsEnabled)
        val manager = app.getSystemService(NotificationManager::class.java) ?: return channelId

        val isCompletelySilent = sound == NotificationSound.SILENT && !hapticsEnabled
        val importance = if (isCompletelySilent) {
            NotificationManager.IMPORTANCE_LOW
        } else {
            NotificationManager.IMPORTANCE_HIGH
        }

        val audioAttributes = NotificationSoundPlayer.notificationAttributes()
        val channel = NotificationChannel(
            channelId,
            app.getString(sound.channelNameRes(hapticsEnabled)),
            importance
        ).apply {
            description = app.getString(R.string.notification_channel_messages_description)
            when (sound) {
                NotificationSound.DEFAULT -> Unit
                NotificationSound.SILENT -> setSound(null, null)
                else -> sound.rawUri(app)?.let { setSound(it, audioAttributes) }
            }
            if (hapticsEnabled) {
                enableVibration(true)
                vibrationPattern = MESSAGE_VIBRATION_PATTERN
            } else {
                enableVibration(false)
            }
        }
        manager.createNotificationChannel(channel)
        return channelId
    }

    /**
     * @brief Buduje dyskretne, ciche powiadomienie wymagane przez usługę w tle.
     */
    fun buildServiceNotification(context: Context): Notification {
        val app = context.applicationContext
        ensureChannels(app)
        val openAppIntent = Intent(app, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            app,
            SERVICE_NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(app, CHANNEL_BACKGROUND_SERVICE)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(app.getString(R.string.notification_service_title))
            .setContentText(app.getString(R.string.notification_service_text))
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setContentIntent(pendingIntent)
            .build()
    }

    /**
     * @brief Przetwarza listę rozmów (z nasłuchu na żywo, AlarmManagera lub WorkManagera) i wysyła powiadomienia.
     */
    @Synchronized
    fun processConversations(
        context: Context,
        uid: String,
        conversations: List<Conversation>,
        fromCache: Boolean
    ) {
        val app = context.applicationContext
        if (auth.currentUser?.uid != uid) return

        val prefs = seenPrefs(app)
        val seededKey = seededKey(uid)
        val alreadySeeded = prefs.getBoolean(seededKey, false)

        if (!alreadySeeded) {
            if (fromCache) return
            val editor = prefs.edit()
            for (conversation in conversations) {
                val key = seenKey(uid, conversation.id)
                inMemorySeenIds[key] = conversation.lastMessageId
                editor.putString(key, conversation.lastMessageId)
            }
            editor.putBoolean(seededKey, true).apply()
            return
        }

        val editor = prefs.edit()
        var prefsDirty = false

        for (conversation in conversations) {
            val messageId = conversation.lastMessageId
            if (messageId.isBlank()) continue

            val key = seenKey(uid, conversation.id)
            val previousId = inMemorySeenIds[key] ?: prefs.getString(key, null)
            if (messageId == previousId) continue

            inMemorySeenIds[key] = messageId
            editor.putString(key, messageId)
            prefsDirty = true

            if (conversation.lastSenderId.isBlank() || conversation.lastSenderId == uid) continue
            if (isViewingChat(app, conversation.id)) continue

            showMessageNotification(app, conversation)
        }

        if (prefsDirty) {
            editor.apply()
        }
    }

    @Synchronized
    private fun switchUser(uid: String?) {
        val app = appContext ?: return
        if (uid == sessionUid && (uid == null || listener != null)) return
        listener?.remove()
        listener = null
        sessionUid = uid

        if (uid == null) {
            cancelAll(app)
            stopBackgroundService(app)
            MessageNotificationsPollReceiver.cancel(app)
            MessageNotificationsWorker.cancel(app)
            return
        }

        if (shouldRunBackgroundService(app)) {
            MessageNotificationsPollReceiver.scheduleNext(app)
            MessageNotificationsWorker.schedulePeriodic(app)
            startBackgroundService(app)
        }

        listener = ChatRepository.listenConversations(uid) { snapshot, error ->
            if (sessionUid != uid) return@listenConversations
            if (error != null) {
                Log.w("OffGridNotifications", "Could not observe incoming messages", error)
                return@listenConversations
            }
            if (snapshot == null) return@listenConversations
            processConversations(app, uid, snapshot.items, snapshot.fromCache)
        }
    }

    private fun startBackgroundService(context: Context) {
        val intent = Intent(context, MessageNotificationsService::class.java)
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (error: Exception) {
            Log.w("OffGridNotifications", "Background service deferred to alarm/worker", error)
        }
    }

    private fun stopBackgroundService(context: Context) {
        runCatching {
            context.stopService(Intent(context, MessageNotificationsService::class.java))
        }
    }

    private fun isViewingChat(context: Context, chatId: String): Boolean {
        val app = context.applicationContext as? OffGridApplication
        return app?.isInForeground == true &&
            activeChatId == chatId &&
            !AppLock.isLocked(context)
    }

    private fun showMessageNotification(context: Context, conversation: Conversation) {
        if (!NotificationSettings.isEnabled(context) || !hasPermission(context)) return
        ensureChannels(context)

        val sound = NotificationSettings.getSound(context)
        val hapticsEnabled = NotificationSettings.isHapticsEnabled(context)
        val channelId = ensureMessageChannel(context, sound, hapticsEnabled)
        val isCompletelySilent = sound == NotificationSound.SILENT && !hapticsEnabled
        val notifId = notificationId(conversation.id)

        val openChatIntent = ChatActivity.intent(
            context,
            conversation.peerUid,
            conversation.peerName,
            conversation.id
        )
        val pendingIntent = TaskStackBuilder.create(context)
            .addNextIntent(Intent(context, MainActivity::class.java))
            .addNextIntent(openChatIntent)
            .getPendingIntent(
                notifId,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        val contentText = conversation.lastMessageText.ifBlank {
            context.getString(R.string.notification_new_message_fallback)
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(conversation.peerName)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(
                if (isCompletelySilent) NotificationCompat.PRIORITY_LOW
                else NotificationCompat.PRIORITY_HIGH
            )
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        if (isCompletelySilent) {
            builder.setSilent(true)
        } else if (hapticsEnabled) {
            builder.setVibrate(MESSAGE_VIBRATION_PATTERN)
        }

        try {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        } catch (error: SecurityException) {
            Log.w("OffGridNotifications", "Notification permission missing", error)
        }
    }

    private fun seenPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(SEEN_PREFS, Context.MODE_PRIVATE)

    private fun seededKey(uid: String) = "${uid.length}:$uid.seeded"

    private fun seenKey(uid: String, chatId: String) = "${uid.length}:$uid/$chatId"

    private fun notificationId(chatId: String): Int = (chatId.hashCode() and 0x7FFFFFFF) + 10_000
}
