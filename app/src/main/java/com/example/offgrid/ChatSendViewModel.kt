/**
 * @file app/src/main/java/com/example/offgrid/ChatSendViewModel.kt
 * @brief Stan szkicu i wysyłania wiadomości niezależny od obrotu ekranu.
 * @details Przekazuje aktualny stan rozmowy do repozytorium i zachowuje szkic podczas wysyłania prośby lub wiadomości.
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
    /**
     * @brief Wartość true oznacza wysyłanie lokalizacji bez kasowania szkicu tekstowego.
     */
    var lastSendWasLocation = false
        private set
    /**
     * @brief Punkt zachowany po nieudanej wysyłce lokalizacji albo null.
     */
    var failedLocation: ChatLocation? = null
        private set
    /**
     * @brief Opcjonalne powiadomienie widocznej aktywności o zmianie stanu wysyłania.
     */
    var onChanged: (() -> Unit)? = null

    /**
     * @brief Rozpoczyna wysyłanie bieżącego szkicu do wybranej rozmowy.
     * @details Sprawdza stan prośby, trwającą wysyłkę i długość szkicu.
     *          Po sukcesie czyści szkic; przy błędzie zachowuje go do ponownej próby i powiadamia obserwatora.
     * @param chat Rozmowa docelowa wraz ze stanem prośby.
     */
    fun send(chat: Conversation) {
        if (!chat.state.canSend || sending || draft.isBlank() || draft.trim().length > ChatRepository.MAX_MESSAGE_LENGTH) return
        sending = true
        failed = false
        lastSendWasLocation = false
        failedLocation = null
        onChanged?.invoke()
        ChatRepository.sendMessage(chat, draft).addOnCompleteListener { task ->
            sending = false
            failed = !task.isSuccessful

            if (task.isSuccessful) draft = ""
            onChanged?.invoke()
        }
    }

    /**
     * @brief Wysyła potwierdzony punkt jako pierwszą wiadomość lub w zaakceptowanym czacie.
     * @details Zachowuje szkic tekstowy. Po błędzie przechowuje ten sam punkt do ponownej próby.
     * @param chat Aktualny podgląd rozmowy ze stanem prośby.
     * @param location Punkt wybrany przez użytkownika.
     * @see ChatRepository.sendLocation
     */
    fun sendLocation(chat: Conversation, location: ChatLocation) {
        if (!chat.state.canSend || sending) return
        sending = true
        failed = false
        lastSendWasLocation = true
        failedLocation = null
        onChanged?.invoke()
        ChatRepository.sendLocation(chat, location).addOnCompleteListener { task ->
            sending = false
            failed = !task.isSuccessful
            failedLocation = if (task.isSuccessful) null else location
            // Wysłanie lokalizacji nigdy nie kasuje wpisanego wcześniej tekstu.
            onChanged?.invoke()
        }
    }

    /**
     * @brief Ponawia zapis wcześniej potwierdzonego punktu bez kolejnego pomiaru.
     * @param chat Aktualny podgląd rozmowy, dla której ponawiana jest wysyłka.
     * @see sendLocation
     */
    fun retryLocation(chat: Conversation) {
        failedLocation?.let { sendLocation(chat, it) }
    }

    /**
     * @brief Usuwa callback aktywności przy zwalnianiu modelu.
     * @details Zapobiega przechowywaniu powiązania z widokiem po zakończeniu życia ViewModel.
     */
    override fun onCleared() {
        onChanged = null
    }
}
