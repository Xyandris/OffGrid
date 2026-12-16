/**
 * @file app/src/main/java/com/example/offgrid/ChatRepository.kt
 * @brief Modele próśb o rozmowę i prywatnych czatów w Firestore.
 * @details Rozdziela prośby od zaakceptowanych rozmów. Zapisuje pierwszą wiadomość, decyzję adresata i kolejne wiadomości.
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
 * @brief Stan prywatnej rozmowy z perspektywy bieżącego konta.
 * @details Pierwsza wiadomość wyznacza nadawcę i adresata. Dopóki prośba oczekuje na decyzję,
 *          żadna ze stron nie może dodać drugiej wiadomości.
 * @see RequestAction
 * @see ChatRepository.respondToRequest
 */
internal enum class ChatState {
    /**
     * @brief Brak wiadomości. Pierwsza wysyłka utworzy prośbę.
     */
    NEW,
    /**
     * @brief Odebrana prośba wymagająca decyzji bieżącego użytkownika.
     */
    INCOMING,
    /**
     * @brief Wysłana prośba oczekująca na decyzję adresata.
     */
    OUTGOING,
    /**
     * @brief Rozmowa widoczna w Chats, dostępna dla obu uczestników.
     */
    ACCEPTED,
    /**
     * @brief Blokada ustawiona przez bieżącego użytkownika.
     */
    BLOCKED_BY_ME,
    /**
     * @brief Blokada ustawiona przez rozmówcę.
     */
    BLOCKED;

    /**
     * @brief Wartość true pozwala wysłać pierwszą wiadomość lub pisać w przyjętej rozmowie.
     */
    val canSend get() = this == NEW || this == ACCEPTED
    /**
     * @brief Wartość true oznacza pozycję widoczną w zakładce Requests.
     */
    val isRequest get() = this == INCOMING || this == OUTGOING

    /**
     * @brief Sprawdza uprawnienie do podjęcia wskazanej decyzji.
     * @param action Operacja wybrana na ekranie rozmowy.
     * @return Wartość true dla decyzji adresata lub cofnięcia własnej blokady.
     */
    fun allows(action: RequestAction) = when (action) {
        RequestAction.UNBLOCK -> this == BLOCKED_BY_ME
        else -> this == INCOMING
    }

    /**
     * @brief Nazwy pól i wartości stanu zapisywane w dokumencie chats/{chatId}.
     */
    companion object {
        /**
         * @brief Klucz pola określającego stan prośby.
         */
        const val FIELD = "requestStatus"
        /**
         * @brief Stan oczekiwania na decyzję adresata.
         */
        const val PENDING_VALUE = "pending"
        /**
         * @brief Stan po zaakceptowaniu pierwszej wiadomości.
         */
        const val ACCEPTED_VALUE = "accepted"
        /**
         * @brief Stan po zablokowaniu nadawcy przez adresata.
         */
        const val BLOCKED_VALUE = "blocked"

        /**
         * @brief Rozpoznaje stan dokumentu z uwzględnieniem kierunku pierwszej wiadomości.
         * @details Dawny dokument z historią pozostaje aktywny. Pusty dokument utworzony wcześniej
         *          przez wyszukiwarkę wymaga pierwszej wiadomości i decyzji odbiorcy.
         * @param status Wartość pola requestStatus lub null dla starego dokumentu.
         * @param lastId Identyfikator ostatniej wiadomości.
         * @param sender UID ostatniego nadawcy.
         * @param uid UID bieżącego użytkownika.
         * @param peer UID drugiego uczestnika.
         * @return Rozpoznany stan albo null dla niespójnych danych.
         */
        fun from(status: Any?, lastId: String, sender: String, uid: String, peer: String): ChatState? {
            if (status == null) return if (lastId.isEmpty()) NEW else ACCEPTED
            if (lastId.isBlank()) return null
            return when (status) {
                PENDING_VALUE -> when (sender) {
                    peer -> INCOMING
                    uid -> OUTGOING
                    else -> null
                }
                ACCEPTED_VALUE -> ACCEPTED
                BLOCKED_VALUE -> when (sender) {
                    peer -> BLOCKED_BY_ME
                    uid -> BLOCKED
                    else -> null
                }
                else -> null
            }
        }
    }
}

/**
 * @brief Decyzje adresata dotyczące pierwszej wiadomości.
 * @see ChatState.allows
 * @see ChatRepository.respondToRequest
 */
internal enum class RequestAction {
    /**
     * @brief Udostępnia historię i możliwość odpowiedzi obu uczestnikom.
     */
    ACCEPT,
    /**
     * @brief Usuwa bieżącą prośbę i jej wiadomość. Dopuszcza kolejną prośbę.
     */
    DECLINE,
    /**
     * @brief Ukrywa prośbę i uniemożliwia dalsze wysyłanie do adresata.
     */
    BLOCK,
    /**
     * @brief Przywraca oczekującą prośbę bez jej automatycznego przyjmowania.
     */
    UNBLOCK
}

/**
 * @brief Podgląd rozmowy lub prośby dla bieżącego uczestnika.
 * @param id Identyfikator dokumentu chats/{chatId}.
 * @param peerUid UID drugiego uczestnika rozmowy.
 * @param peerName Nazwa drugiego uczestnika zapisana przy tworzeniu rozmowy.
 * @param lastMessageText Treść ostatniej wiadomości albo pusty tekst dla nowej rozmowy.
 * @param updatedAt Data ostatniej aktualizacji, także oszacowana lokalnie, albo null.
 * @param lastMessageId ID ostatniej wiadomości albo pusty tekst przed pierwszą wysyłką.
 * @param lastSenderId UID autora ostatniej wiadomości. W prośbie zawsze jest to jej nadawca.
 * @param state Stan rozmowy z perspektywy zalogowanego uczestnika.
 * @see ChatState.from
 */
internal data class Conversation(
    val id: String,
    val peerUid: String,
    val peerName: String,
    val lastMessageText: String,
    val updatedAt: Date?,
    val lastMessageId: String = "",
    val lastSenderId: String = "",
    val state: ChatState
)

/**
 * @brief Wiadomość z historii lub podgląd pierwszej wiadomości przed akceptacją.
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
 *          Łączy UID bieżącej sesji z transakcją pierwszej wiadomości oraz atomowym zapisem wiadomości i podglądu.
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
     * @brief Obserwuje stan jednej pary użytkowników niezależnie od sposobu otwarcia czatu.
     * @details Wejście z Search, Requests, Chats lub powiadomienia korzysta z tej samej ścieżki.
     *          Samo wybranie osoby nie tworzy dokumentu. Dopiero serwer potwierdza brak rozmowy.
     * @param uid UID zalogowanego użytkownika.
     * @param peerUid UID wybranego rozmówcy.
     * @param onChange Odbiorca aktualnego podglądu albo błędu odczytu.
     * @return Rejestracja nasłuchu usuwana przy zatrzymaniu ekranu.
     * @see ChatIds.between
     */
    fun listenConversation(
        uid: String,
        peerUid: String,
        onChange: (Conversation?, Exception?) -> Unit
    ): ListenerRegistration {
        val chatId = ChatIds.between(uid, peerUid)
        return database.collection("chats").document(chatId)
            .addSnapshotListener(MetadataChanges.INCLUDE) { doc, error ->
                when {
                    error != null -> onChange(null, error)
                    doc == null -> return@addSnapshotListener
                    !doc.exists() -> {
                        if (doc.metadata.isFromCache) {
                            // Nie zgadujemy, że nie ma blokady, gdy brak danych lokalnych.
                            onChange(null, IllegalStateException("Waiting for server"))
                        } else {
                            onChange(Conversation(chatId, peerUid, peerUid, "", null, state = ChatState.NEW), null)
                        }
                    }
                    else -> {
                        val chat = parseConversation(uid, doc)
                        if (chat?.peerUid == peerUid) onChange(chat, null)
                        else onChange(null, IllegalStateException("Invalid conversation"))
                    }
                }
            }
    }

    /**
     * @brief Zapisuje decyzję adresata w transakcji Firestore.
     * @details Ponownie sprawdza sesję, stan i ID pierwszej wiadomości. Odmowa usuwa prośbę
     *          razem z wiadomością. Blokada zachowuje prośbę do czasu odblokowania.
     * @param chat Podgląd prośby widocznej w chwili wyboru decyzji.
     * @param action Akceptacja, odmowa, blokada lub cofnięcie własnej blokady.
     * @return Zadanie kończące się po zatwierdzeniu decyzji lub błędem nieaktualnej prośby, sesji albo zapisu.
     * @note Nadawca nie może sam zatwierdzić prośby ani cofnąć blokady.
     * @see ChatState.allows
     */
    fun respondToRequest(chat: Conversation, action: RequestAction): Task<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Tasks.forException(IllegalStateException("Sign-in required"))
        val ref = database.collection("chats").document(chat.id)
        return database.runTransaction { tx ->
            val current = parseConversation(uid, tx.get(ref))
            check(auth.currentUser?.uid == uid && current != null && current.state.allows(action) &&
                current.lastMessageId == chat.lastMessageId) { "Request no longer available" }
            when (action) {
                RequestAction.ACCEPT -> tx.update(ref, ChatState.FIELD, ChatState.ACCEPTED_VALUE)
                RequestAction.BLOCK -> tx.update(ref, ChatState.FIELD, ChatState.BLOCKED_VALUE)
                RequestAction.UNBLOCK -> tx.update(ref, ChatState.FIELD, ChatState.PENDING_VALUE)
                RequestAction.DECLINE -> {
                    // Prośba ma tylko jedną wiadomość. Nie może wrócić w kolejnej rozmowie.
                    tx.delete(ref.collection("messages").document(current.lastMessageId))
                    tx.delete(ref)
                }
            }
            Unit
        }
    }

    /**
     * @brief Obserwuje zaakceptowane czaty albo oczekujące prośby wskazanego użytkownika.
     * @details Filtr memberIds ogranicza zapytanie do uczestnika, a updatedAt sortuje najnowsze rozmowy jako pierwsze.
     *          Domyślna lista zasila Chats, powiadomienia i liczniki nieprzeczytanych wiadomości.
     *          Zakładka Requests i jej licznik korzystają z wariantu requestsOnly.
     * @param uid UID użytkownika, którego rozmowy mają być wyświetlane.
     * @param requestsOnly Wartość true wybiera wyłącznie prośby przychodzące i wysłane.
     * @param onChange Odbiorca migawki i błędu; przy błędzie otrzymuje null jako migawkę.
     * @return Rejestracja nasłuchu, którą właściciel ekranu powinien usunąć po jego zatrzymaniu.
     * @note Zapytanie wymaga indeksu memberIds ARRAY_CONTAINS oraz updatedAt DESCENDING.
     */
    fun listenConversations(
        uid: String,
        requestsOnly: Boolean = false,
        onChange: (ChatSnapshot<Conversation>?, Exception?) -> Unit
    ): ListenerRegistration = database.collection("chats")
        .whereArrayContains("memberIds", uid)
        .orderBy("updatedAt", Query.Direction.DESCENDING)
        .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) {
                onChange(null, error)
            } else if (snapshot != null) {
                val conversations = parseConversations(uid, snapshot.documents, requestsOnly)
                onChange(ChatSnapshot(conversations, snapshot.metadata.isFromCache), null)
            }
        }

    /**
     * @brief Pobiera z serwera wyłącznie zaakceptowane rozmowy na potrzeby powiadomień w tle.
     * @param uid UID właściciela sprawdzanej skrzynki.
     * @return Zadanie z listą aktywnych rozmów albo błędem połączenia z Firestore.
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

    /**
     * @brief Rozdziela listy próśb i zaakceptowanych rozmów.
     * @details Pomija blokady, dokumenty bez wiadomości oraz niepoprawne dane. Zachowuje kolejność zapytania.
     * @param uid UID właściciela listy.
     * @param documents Dokumenty pobrane z kolekcji chats.
     * @param requestsOnly Wartość true wybiera zakładkę Requests, false wybiera Chats.
     * @return Podglądy przeznaczone dla wybranej listy.
     */
    private fun parseConversations(
        uid: String,
        documents: List<DocumentSnapshot>,
        requestsOnly: Boolean = false
    ): List<Conversation> = documents.mapNotNull { document ->
        parseConversation(uid, document)?.takeIf { chat ->
            if (requestsOnly) chat.state.isRequest else chat.state == ChatState.ACCEPTED
        }
    }

    /**
     * @brief Odczytuje uczestników, podgląd i stan jednego dokumentu.
     * @param uid UID konta, dla którego interpretowany jest kierunek prośby.
     * @param document Migawka dokumentu z kolekcji chats.
     * @return Podgląd rozmowy albo null dla brakujących lub niespójnych danych.
     * @see ChatState.from
     */
    private fun parseConversation(uid: String, document: DocumentSnapshot): Conversation? {
        val members = document.get("memberIds") as? List<*> ?: return null
        if (members.size != 2 || uid !in members) return null
        val peerUid = members.singleOrNull { it != uid } as? String ?: return null
        val names = document.get("memberNames") as? Map<*, *>
        val lastId = document.get("lastMessageId") as? String ?: return null
        val sender = document.get("lastSenderId") as? String ?: return null
        val state = ChatState.from(document.get(ChatState.FIELD), lastId, sender, uid, peerUid)
            ?: return null
        return Conversation(
            id = document.id,
            peerUid = peerUid,
            peerName = names?.get(peerUid) as? String ?: peerUid,
            lastMessageText = document.get("lastMessageText") as? String ?: return null,
            updatedAt = document.estimatedDate("updatedAt"),
            lastMessageId = lastId,
            lastSenderId = sender,
            state = state
        )
    }

    /**
     * @brief Obserwuje końcowe okno historii wybranej rozmowy.
     * @details Pobiera najwyżej limit ostatnich wiadomości, uporządkowanych rosnąco po sentAt.
     *          Zmiany metadanych odświeżają stan zapisu oczekującego; błędne dokumenty są pomijane.
     * @param chatId Identyfikator dokumentu rozmowy.
     * @param limit Dodatnia maksymalna liczba wiadomości w oknie.
     * @param onChange Odbiorca migawki historii lub błędu nasłuchu.
     * @return Rejestracja nasłuchu wymagająca usunięcia przy zamykaniu albo zastępowaniu obserwacji.
     * @note Zwiększenie limitu i ponowne podłączenie nasłuchu udostępnia starsze wiadomości.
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
     * @brief Weryfikuje długość tekstu i wysyła wiadomość lub prośbę o rozmowę.
     * @param chat Aktualny podgląd wraz z uprawnieniami nadawcy.
     * @param rawText Tekst przed usunięciem skrajnych białych znaków.
     * @return Zadanie zapisu albo błąd walidacji tekstu.
     * @see writeMessage
     */
    fun sendMessage(chat: Conversation, rawText: String): Task<*> {
        val text = rawText.trim()
        if (text.isBlank() || text.length > MAX_MESSAGE_LENGTH) {
            return Tasks.forException<Void>(IllegalArgumentException("Invalid message length"))
        }
        return writeMessage(chat, text)
    }

    /**
     * @brief Wysyła jednorazową lokalizację na tych samych zasadach co wiadomość tekstową.
     * @param chat Rozmowa docelowa wraz ze stanem prośby.
     * @param location Punkt potwierdzony przez użytkownika.
     * @return Zadanie zapisu lokalizacji oraz jej tekstowego podglądu.
     * @see writeMessage
     */
    fun sendLocation(chat: Conversation, location: ChatLocation): Task<*> =
        writeMessage(chat, ChatLocation.MESSAGE_PREVIEW, location)

    /**
     * @brief Zapisuje wiadomość razem z podglądem rozmowy.
     * @details Pierwsza wysyłka odczytuje dokument w transakcji. Przy jednoczesnej wysyłce obu kont
     *          tylko jedna wiadomość tworzy prośbę. Dla aktywnego czatu zapis grupowy zachowuje kolejkę offline.
     * @param chat Podgląd rozmowy z identyfikatorem pary i bieżącym stanem.
     * @param text Treść wiadomości lub podgląd lokalizacji.
     * @param location Jednorazowy punkt albo null dla zwykłego tekstu.
     * @return Zadanie zapisu lub błąd sesji, uprawnień, profilu albo transakcji.
     * @note Pierwsza wiadomość wymaga połączenia z serwerem.
     * @see ChatState.canSend
     */
    private fun writeMessage(chat: Conversation, text: String, location: ChatLocation? = null): Task<*> {
        val uid = auth.currentUser?.uid
            ?: return Tasks.forException<Void>(IllegalStateException("Sign-in required"))
        if (!chat.state.canSend || uid == chat.peerUid || chat.id != ChatIds.between(uid, chat.peerUid)) {
            return Tasks.forException<Void>(IllegalStateException("Cannot send to this conversation"))
        }
        val ref = database.collection("chats").document(chat.id)
        val message = ref.collection("messages").document()
        val content = buildMap<String, Any> {
            put("senderId", uid)
            put("text", text)
            put("sentAt", FieldValue.serverTimestamp())
            if (location != null) {
                put("type", ChatLocation.MESSAGE_TYPE)
                put("location", location.toMap())
            }
        }
        val preview = mapOf(
            "lastMessageText" to text,
            "lastMessageId" to message.id,
            "lastSenderId" to uid,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        // Po akceptacji działa dotychczasowe kolejkowanie wiadomości offline.
        if (chat.state == ChatState.ACCEPTED) {
            return database.batch().set(message, content).update(ref, preview).commit()
        }

        // Prośba i pierwsza wiadomość powstają razem, nawet gdy oba konta piszą jednocześnie.
        return database.runTransaction { tx ->
            val existing = tx.get(ref)
            val request = preview + (ChatState.FIELD to ChatState.PENDING_VALUE)
            check(auth.currentUser?.uid == uid) { "Session changed" }
            if (existing.exists()) {
                check(parseConversation(uid, existing)?.state == ChatState.NEW) { "Already started" }
                tx.update(ref, request)
            } else {
                val members = listOf(uid, chat.peerUid).sorted()
                val names = members.associateWith { member ->
                    tx.get(database.collection("users").document(member))
                        .getString("displayName")?.takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException("Public profile missing")
                }
                tx.set(ref, request + mapOf(
                    "memberIds" to members,
                    "memberNames" to names,
                    "createdAt" to FieldValue.serverTimestamp()
                ))
            }
            tx.set(message, content)
            Unit
        }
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
