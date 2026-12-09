package com.example.offgrid

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query

/** Wspólny nasłuch liczników; punkty odczytu są zapamiętywane osobno dla każdego konta. */
internal object UnreadMessages {
    private var preferences: SharedPreferences? = null
    private val observers = linkedSetOf<(Map<String, Int>) -> Unit>()
    private val counts = mutableMapOf<String, Int>()
    private val watches = mutableMapOf<String, CountWatch>()
    private var conversationsListener: ListenerRegistration? = null
    private var sessionUid: String? = null
    private var generation = 0
    private var authAttached = false
    private val auth get() = FirebaseAuth.getInstance()
    private val authListener = FirebaseAuth.AuthStateListener {
        if (authAttached) switchUser(it.currentUser?.uid)
    }

    private class CountWatch(
        val peerUid: String,
        val cursor: ReadCursor?,
        var registration: ListenerRegistration? = null
    )

    fun observe(context: Context, owner: LifecycleOwner, onChange: (Map<String, Int>) -> Unit) {
        initialize(context)
        owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                observers.add(onChange)
                if (!authAttached) {
                    authAttached = true
                    switchUser(auth.currentUser?.uid)
                    auth.addAuthStateListener(authListener)
                }
                onChange(counts.toMap())
            }

            override fun onStop(owner: LifecycleOwner) {
                observers.remove(onChange)
                if (observers.isEmpty() && authAttached) {
                    authAttached = false
                    auth.removeAuthStateListener(authListener)
                    clearSession()
                }
            }

            override fun onDestroy(owner: LifecycleOwner) {
                onStop(owner)
                owner.lifecycle.removeObserver(this)
            }
        })
    }

    fun markRead(
        context: Context, uid: String, chatId: String, peerUid: String, messages: List<ChatMessage>
    ) {
        if (auth.currentUser?.uid != uid) return
        initialize(context)
        val received = messages.asSequence()
            .filter { (it.senderId == peerUid || it.senderId == uid) && !it.pending }
            .mapNotNull { message ->
                message.serverTimestamp?.let { ReadCursor(it.seconds, it.nanoseconds, message.id) }
            }.maxOrNull() ?: return
        val stored = loadCursor(uid, chatId)
        val latest = ReadCursor.latest(stored, received)
        if (stored != null && latest.compareTo(stored) == 0) return
        val key = cursorKey(uid, chatId)
        preferences!!.edit()
            .putLong("$key.seconds", latest.seconds)
            .putInt("$key.nanoseconds", latest.nanoseconds)
            .putString("$key.messageId", latest.messageId)
            .apply()
        if (sessionUid == uid) {
            watches[chatId]?.let { attachCount(uid, chatId, it.peerUid, latest) }
        }
    }

    private fun initialize(context: Context) {
        if (preferences == null) {
            preferences = context.applicationContext.getSharedPreferences("offgrid_read_messages", Context.MODE_PRIVATE)
        }
    }

    private fun cursorKey(uid: String, chatId: String) = "${uid.length}:$uid/$chatId"

    private fun loadCursor(uid: String, chatId: String): ReadCursor? {
        val key = cursorKey(uid, chatId)
        val prefs = preferences ?: return null
        if (!prefs.contains("$key.seconds")) return null
        return try {
            ReadCursor(prefs.getLong("$key.seconds", 0), prefs.getInt("$key.nanoseconds", 0),
                prefs.getString("$key.messageId", "").orEmpty())
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: ClassCastException) {
            null
        }
    }

    private fun switchUser(uid: String?) {
        if (uid == sessionUid && (uid == null || conversationsListener != null)) return
        clearSession()
        sessionUid = uid
        if (uid == null) return
        val request = generation
        conversationsListener = ChatRepository.listenConversations(uid) { snapshot, error ->
            if (!authAttached || request != generation || sessionUid != uid) return@listenConversations
            if (error != null) {
                Log.w("OffGridUnread", "Could not observe conversations", error)
                return@listenConversations
            }
            if (snapshot == null) return@listenConversations
            val chatIds = snapshot.items.map { it.id }.toSet()
            for (chatId in watches.keys.toList()) {
                if (chatId !in chatIds) {
                    watches.remove(chatId)?.registration?.remove()
                    counts.remove(chatId)
                }
            }
            for (chat in snapshot.items) {
                val cursor = loadCursor(uid, chat.id)
                val watch = watches[chat.id]
                if (watch == null || watch.peerUid != chat.peerUid || !sameCursor(watch.cursor, cursor)) {
                    attachCount(uid, chat.id, chat.peerUid, cursor)
                }
            }
            publish()
        }
    }

    private fun attachCount(uid: String, chatId: String, peerUid: String, cursor: ReadCursor?) {
        watches.remove(chatId)?.registration?.remove()
        val watch = CountWatch(peerUid, cursor)
        watches[chatId] = watch
        var query = FirebaseFirestore.getInstance().collection("chats").document(chatId)
            .collection("messages")
            .orderBy("sentAt", Query.Direction.ASCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.ASCENDING)
        if (cursor != null) query = query.startAfter(Timestamp(cursor.seconds, cursor.nanoseconds), cursor.messageId)
        watch.registration = query.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (!authAttached || sessionUid != uid || watches[chatId] !== watch) return@addSnapshotListener
            if (error != null) {
                Log.w("OffGridUnread", "Could not count unread messages", error)
                return@addSnapshotListener
            }
            if (snapshot == null) return@addSnapshotListener
            val incoming = snapshot.documents.mapNotNull { document ->
                if (document.getString("senderId") != peerUid || document.metadata.hasPendingWrites()) {
                    return@mapNotNull null
                }
                document.getTimestamp("sentAt")?.let { ReadCursor(it.seconds, it.nanoseconds, document.id) }
            }
            counts[chatId] = ReadCursor.countAfter(incoming, cursor)
            publish()
        }
    }

    private fun sameCursor(left: ReadCursor?, right: ReadCursor?): Boolean =
        if (left == null || right == null) left == null && right == null else left.compareTo(right) == 0

    private fun clearSession() {
        generation++
        conversationsListener?.remove()
        conversationsListener = null
        watches.values.forEach { it.registration?.remove() }
        watches.clear()
        counts.clear()
        sessionUid = null
        publish()
    }

    private fun publish() {
        val snapshot = counts.toMap()
        observers.toList().forEach { it(snapshot) }
    }
}
