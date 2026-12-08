/**
 * @file app/src/main/java/com/example/offgrid/ChatRepository.kt
 * @brief Modele i operacje prywatnych czatów w Firestore.
 * @details Udostępnia transakcję tworzenia rozmowy, nasłuch list i atomowy zapis wiadomości wraz z podglądem.
 */

package com.example.offgrid

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import java.util.Date

/**
 * @brief Podgląd rozmowy prezentowany na ekranie listy czatów.
 * @param id Identyfikator dokumentu chats/{chatId}.
 * @param peerUid UID drugiego uczestnika rozmowy.
 * @param peerName Nazwa drugiego uczestnika zapisana przy tworzeniu rozmowy.
 * @param lastMessageText Treść ostatniej wiadomości albo pusty tekst dla nowej rozmowy.
 * @param updatedAt Data ostatniej aktualizacji, także oszacowana lokalnie, albo null.
 */
internal data class Conversation(
    val id: String,
    val peerUid: String,
    val peerName: String,
    val lastMessageText: String,
    val updatedAt: Date?,
    val lastMessageId: String = "",
    val lastSenderId: String = ""
)

/**
 * @brief Pojedyncza wiadomość odczytana z podkolekcji messages.
 * @param id Identyfikator dokumentu wiadomości.
 * @param senderId UID autora wiadomości.
 * @param text Treść wiadomości tekstowej.
 * @param sentAt Czas serwera, lokalne oszacowanie albo null.
 * @param pending Wartość true oznacza lokalny zapis oczekujący na potwierdzenie serwera.
 * @param location Jednorazowy punkt albo null dla wiadomości tekstowej.
 * @param serverTimestamp Zatwierdzony czas serwera z nanosekundami używany do zapamiętania punktu odczytu.
 * @note Stan pending nie oznacza potwierdzenia odczytu przez rozmówcę.
 */
internal data class ChatMessage(
    val id: String,
    val senderId: String,
    val text: String,
    val sentAt: Date?,
    val pending: Boolean,
    val location: ChatLocation? = null,
    val serverTimestamp: Timestamp? = null
)

/**
 * @brief Wynik nasłuchu listy wraz z informacją o pochodzeniu danych.
 * @tparam T Typ elementu listy, na przykład Conversation albo ChatMessage.
 * @param items Elementy odczytane z migawki Firestore.
 * @param fromCache Wartość true oznacza migawkę pochodzącą z lokalnej pamięci podręcznej.
 */
internal data class ChatSnapshot<T>(val items: List<T>, val fromCache: Boolean)

/**
 * @brief Obsługuje tworzenie, nasłuch i zapis prywatnych rozmów w Firestore.
 * @details Przechowuje rozmowy w chats/{chatId}, a ich wiadomości w podkolekcji messages.
 *          Łączy UID bieżącej sesji z transakcją otwarcia oraz atomowym zapisem wiadomości i podglądu.
 * @see UserProfiles
 * @see ChatIds
 */
internal object ChatRepository {
    /**
     * @brief Maksymalna długość wiadomości sprawdzana przez klienta w jednostkach UTF-16.
     */
    const val MAX_MESSAGE_LENGTH = 2000
    /**
     * @brief Liczba wiadomości w początkowym oknie historii i przy kolejnym rozszerzeniu.
     */
    const val MESSAGE_PAGE_SIZE = 100
    /**
     * @brief Bieżąca instancja Firebase Authentication udostępniająca UID sesji.
     */
    private val auth get() = FirebaseAuth.getInstance()
    /**
     * @brief Domyślna instancja Firestore skonfigurowana dla aplikacji.
     */
    private val database get() = FirebaseFirestore.getInstance()

    /**
     * @brief Zwraca istniejącą rozmowę lub tworzy nowy dokument dla pary użytkowników.
     * @details Najpierw synchronizuje własny profil, następnie w transakcji odczytuje dokument rozmowy.
     *          Dla nowej rozmowy odczytuje oba publiczne profile przed zapisem i zapisuje nazwy uczestników.
     *          Ponowienie transakcji zapobiega nadpisaniu rozmowy otwartej równocześnie przez drugie konto.
     * @param peerUid UID drugiego uczestnika, różne od UID zalogowanego użytkownika.
     * @return Zadanie z identyfikatorem rozmowy albo błędem sesji, profilu, walidacji lub transakcji.
     * @pre UserProfiles.initialize musi zostać wywołane podczas uruchomienia aplikacji.
     * @note Pierwsze utworzenie rozmowy wymaga połączenia z serwerem Firestore.
     * @see UserProfiles.ensureCurrentProfile
     * @see ChatIds.between
     */
    fun ensureConversation(peerUid: String): Task<String> {
        val uid = auth.currentUser?.uid
            ?: return Tasks.forException(IllegalStateException("Sign-in required"))
        if (peerUid.isBlank() || peerUid == uid) {
            return Tasks.forException(IllegalArgumentException("Choose another user"))
        }
        val chatId = ChatIds.between(uid, peerUid)
        val reference = database.collection("chats").document(chatId)
        return UserProfiles.ensureCurrentProfile().onSuccessTask {
            if (auth.currentUser?.uid != uid) {
                return@onSuccessTask Tasks.forException<String>(IllegalStateException("Session changed"))
            }
            database.runTransaction { transaction ->
                val existing = transaction.get(reference)
                if (!existing.exists()) {
                    val members = listOf(uid, peerUid).sorted()
                    val profiles = members.associateWith { member ->
                        transaction.get(database.collection("users").document(member))
                    }
                    val names = profiles.mapValues { (_, profile) ->
                        profile.getString("displayName")?.takeIf { it.isNotBlank() }
                            ?: throw IllegalStateException("Public profile missing")
                    }
                    transaction.set(reference, mapOf(
                        "memberIds" to members,
                        "memberNames" to names,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                        "lastMessageText" to "",
                        "lastMessageId" to "",
                        "lastSenderId" to ""
                    ))
                } else {
                    val members = existing.get("memberIds") as? List<*>
                    check(members?.toSet() == setOf(uid, peerUid)) { "Invalid conversation" }
                }
                chatId
            }
        }
    }

    /**
     * @brief Obserwuje rozmowy należące do wskazanego użytkownika.
     * @details Filtr memberIds ogranicza zapytanie do uczestnika, a updatedAt sortuje najnowsze rozmowy jako pierwsze.
     *          Uwzględnia zmiany metadanych i pomija dokumenty, z których nie można odczytać drugiego uczestnika.
     * @param uid UID użytkownika, którego rozmowy mają być wyświetlane.
     * @param onChange Odbiorca migawki i błędu; przy błędzie otrzymuje null jako migawkę.
     * @return Rejestracja nasłuchu, którą właściciel ekranu powinien usunąć po jego zatrzymaniu.
     * @note Zapytanie wymaga indeksu memberIds ARRAY_CONTAINS oraz updatedAt DESCENDING.
     */
    fun listenConversations(
        uid: String,
        onChange: (ChatSnapshot<Conversation>?, Exception?) -> Unit
    ): ListenerRegistration = database.collection("chats")
        .whereArrayContains("memberIds", uid)
        .orderBy("updatedAt", Query.Direction.DESCENDING)
        .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) {
                onChange(null, error)
            } else if (snapshot != null) {
                val conversations = parseConversations(uid, snapshot.documents)
                onChange(ChatSnapshot(conversations, snapshot.metadata.isFromCache), null)
            }
        }

    /**
     * @brief Pobiera aktualną listę rozmów użytkownika z serwera na potrzeby sprawdzeń w tle.
     */
    fun fetchConversations(uid: String): Task<List<Conversation>> = database.collection("chats")
        .whereArrayContains("memberIds", uid)
        .orderBy("updatedAt", Query.Direction.DESCENDING)
        .get(Source.SERVER)
        .continueWith { task ->
            if (!task.isSuccessful) {
                throw task.exception ?: IllegalStateException("Could not fetch conversations")
            }
            parseConversations(uid, task.result.documents)
        }

    private fun parseConversations(
        uid: String,
        documents: List<DocumentSnapshot>
    ): List<Conversation> = documents.mapNotNull { document ->
        val members = (document.get("memberIds") as? List<*>)?.filterIsInstance<String>()
            ?: return@mapNotNull null
        val peerUid = members.singleOrNull { it != uid } ?: return@mapNotNull null
        val names = document.get("memberNames") as? Map<*, *>
        Conversation(
            id = document.id,
            peerUid = peerUid,
            peerName = names?.get(peerUid) as? String ?: peerUid,
            lastMessageText = document.getString("lastMessageText").orEmpty(),
            updatedAt = document.estimatedDate("updatedAt"),
            lastMessageId = document.getString("lastMessageId").orEmpty(),
            lastSenderId = document.getString("lastSenderId").orEmpty()
        )
    }

    /**
     * @brief Obserwuje końcowe okno historii wybranej rozmowy.
     * @details Pobiera do limit ostatnich wiadomości, uporządkowanych rosnąco po sentAt.
     *          Zmiany metadanych odświeżają stan zapisu oczekującego; błędne dokumenty są pomijane.
     * @param chatId Identyfikator dokumentu rozmowy.
     * @param limit Dodatnia maksymalna liczba wiadomości w oknie.
     * @param onChange Odbiorca migawki historii lub błędu nasłuchu.
     * @return Rejestracja nasłuchu wymagająca usunięcia przy zamykaniu albo zastępowaniu obserwacji.
     * @note Zwiększenie limit i ponowne podłączenie nasłuchu udostępnia starsze wiadomości.
     */
    fun listenMessages(
        chatId: String,
        limit: Int,
        onChange: (ChatSnapshot<ChatMessage>?, Exception?) -> Unit
    ): ListenerRegistration = database.collection("chats").document(chatId)
        .collection("messages")
        .orderBy("sentAt", Query.Direction.ASCENDING)
        .limitToLast(limit.toLong())
        .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) {
                onChange(null, error)
            } else if (snapshot != null) {
                val messages = snapshot.documents.mapNotNull { document ->
                    val sender = document.getString("senderId") ?: return@mapNotNull null
                    val location = if (document.get("type") == ChatLocation.MESSAGE_TYPE) {
                        ChatLocation.fromMap(document.get("location"))
                    } else null
                    val text = document.get("text") as? String
                        ?: if (location != null) ChatLocation.MESSAGE_PREVIEW else return@mapNotNull null
                    ChatMessage(
                        id = document.id,
                        senderId = sender,
                        text = text,
                        sentAt = document.estimatedDate("sentAt"),
                        pending = document.metadata.hasPendingWrites(),
                        location = location,
                        serverTimestamp = document.getTimestamp("sentAt", DocumentSnapshot.ServerTimestampBehavior.NONE)
                    )
                }
                onChange(ChatSnapshot(messages, snapshot.metadata.isFromCache), null)
            }
        }

    /**
     * @brief Zapisuje nową wiadomość oraz zgodny podgląd rozmowy w jednym batchu.
     * @details Usuwa skrajne białe znaki i sprawdza długość tekstu oraz obecność zalogowanego użytkownika.
     *          Nadaje wiadomości nowe ID i używa czasu serwera dla sentAt oraz updatedAt.
     * @param chatId Identyfikator istniejącej rozmowy.
     * @param rawText Tekst wpisany w polu wiadomości przed oczyszczeniem.
     * @return Zadanie kończące się po zatwierdzeniu całego zapisu albo z błędem walidacji lub Firestore.
     * @note Bez sieci zapis może oczekiwać lokalnie; sukces zadania oznacza potwierdzenie przez serwer.
     * @see ChatSendViewModel.send
     */
    fun sendMessage(chatId: String, rawText: String): Task<Void> {
        val uid = auth.currentUser?.uid
            ?: return Tasks.forException(IllegalStateException("Sign-in required"))
        val text = rawText.trim()
        if (text.isBlank() || text.length > MAX_MESSAGE_LENGTH) {
            return Tasks.forException(IllegalArgumentException("Invalid message length"))
        }
        return writeMessage(chatId, uid, text)
    }

    /** Zapisuje niezmienny punkt; późniejsze odczyty lokalizacji nie aktualizują dokumentu. */
    fun sendLocation(chatId: String, location: ChatLocation): Task<Void> {
        val uid = auth.currentUser?.uid
            ?: return Tasks.forException(IllegalStateException("Sign-in required"))
        return writeMessage(chatId, uid, ChatLocation.MESSAGE_PREVIEW, location)
    }

    private fun writeMessage(
        chatId: String,
        uid: String,
        text: String,
        location: ChatLocation? = null
    ): Task<Void> {
        val chat = database.collection("chats").document(chatId)
        val message = chat.collection("messages").document()
        return database.batch().apply {
            set(message, buildMap<String, Any> {
                put("senderId", uid)
                put("text", text)
                put("sentAt", FieldValue.serverTimestamp())
                if (location != null) {
                    put("type", ChatLocation.MESSAGE_TYPE)
                    put("location", location.toMap())
                }
            })
            update(chat, mapOf(
                "lastMessageText" to text,
                "lastMessageId" to message.id,
                "lastSenderId" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            ))
        }.commit()
    }

    /**
     * @brief Odczytuje datę z możliwością oszacowania niepotwierdzonego znacznika serwera.
     * @details Rozszerzenie używa ServerTimestampBehavior.ESTIMATE podczas oczekiwania na czas serwera.
     * @param field Nazwa pola typu Timestamp w bieżącym dokumencie.
     * @return Data odczytana z pola albo null, gdy znacznik nie jest dostępny.
     */
    private fun DocumentSnapshot.estimatedDate(field: String): Date? =
        getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
}
