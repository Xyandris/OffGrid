/**
 * @file app/src/main/java/com/example/offgrid/ChatSendViewModel.kt
 * @brief Stan szkicu i wysyłania wiadomości niezależny od obrotu ekranu.
 * @details Oddziela oczekujący zapis Firestore od instancji ChatActivity i zachowuje tekst po błędzie.
 */

package com.example.offgrid

import androidx.lifecycle.ViewModel

/**
 * @brief Przechowuje szkic wiadomości i stan asynchronicznego wysyłania.
 * @details Instancja przeżywa zmianę konfiguracji aktywności, dzięki czemu obrót ekranu nie ponawia zapisu.
 * @see ChatActivity
 * @see ChatRepository.sendMessage
 */
internal class ChatSendViewModel : ViewModel() {
    /**
     * @brief Aktualny szkic wiadomości, pozostawiany po nieudanym zapisie.
     */
    var draft = ""
    /**
     * @brief Wskazuje, że zadanie zapisu oczekuje na potwierdzenie albo błąd.
     */
    var sending = false
        private set
    /**
     * @brief Wskazuje niepowodzenie ostatniej zakończonej próby wysłania.
     */
    var failed = false
        private set
    /** Rozróżnia status tekstu i punktu, bez modyfikowania szkicu tekstowego. */
    var lastSendWasLocation = false
        private set
    var failedLocation: ChatLocation? = null
        private set
    /**
     * @brief Opcjonalne powiadomienie widocznej aktywności o zmianie stanu wysyłania.
     */
    var onChanged: (() -> Unit)? = null

    /**
     * @brief Rozpoczyna wysyłanie bieżącego szkicu do wybranej rozmowy.
     * @details Pomija wywołanie podczas trwającej wysyłki oraz dla pustego lub zbyt długiego tekstu.
     *          Po sukcesie czyści szkic; przy błędzie zachowuje go do ponownej próby i powiadamia obserwatora.
     * @param chatId Identyfikator rozmowy docelowej.
     */
    fun send(chatId: String) {
        if (sending || draft.isBlank() || draft.trim().length > ChatRepository.MAX_MESSAGE_LENGTH) return
        sending = true
        failed = false
        lastSendWasLocation = false
        failedLocation = null
        onChanged?.invoke()
        ChatRepository.sendMessage(chatId, draft).addOnCompleteListener { task ->
            sending = false
            failed = !task.isSuccessful

            if (task.isSuccessful) draft = ""
            onChanged?.invoke()
        }
    }

    /** Wysyła dokładnie potwierdzony punkt. Obrót ekranu nie powtarza zapisu. */
    fun sendLocation(chatId: String, location: ChatLocation) {
        if (sending) return
        sending = true
        failed = false
        lastSendWasLocation = true
        failedLocation = null
        onChanged?.invoke()
        ChatRepository.sendLocation(chatId, location).addOnCompleteListener { task ->
            sending = false
            failed = !task.isSuccessful
            failedLocation = if (task.isSuccessful) null else location
            // Wysłanie lokalizacji nigdy nie kasuje wpisanego wcześniej tekstu.
            onChanged?.invoke()
        }
    }

    fun retryLocation(chatId: String) {
        failedLocation?.let { sendLocation(chatId, it) }
    }

    /**
     * @brief Usuwa callback aktywności przy zwalnianiu modelu.
     * @details Zapobiega przechowywaniu powiązania z widokiem po zakończeniu życia ViewModel.
     */
    override fun onCleared() {
        onChanged = null
    }
}
