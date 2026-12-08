/**
 * @file app/src/main/java/com/example/offgrid/ChatActivity.kt
 * @brief Ekran prywatnej rozmowy tekstowej OffGrid.
 * @details Obsługuje tworzenie rozmowy, historię na żywo, starsze wiadomości, szkic i stan zapisu w Firestore.
 */

package com.example.offgrid

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.offgrid.databinding.ScreenChatBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration

/**
 * @brief Obsługuje ekran rozmowy tekstowej dwóch kont Firebase.
 * @details Sprawdza UID rozmówcy, przygotowuje rozmowę i obserwuje jej historię.
 *          Steruje stanem pola wiadomości, ponawianiem operacji i rozszerzaniem okna starszych wiadomości.
 * @see ChatRepository
 * @see ChatSendViewModel
 */
class ChatActivity : BaseActivity() {
    /**
     * @brief Powiązanie widoków ekranu screen_chat.
     */
    private lateinit var binding: ScreenChatBinding
    /**
     * @brief Panel emoji powiązany z kursorem pola wiadomości i przyciskiem klawiatury.
     */
    private lateinit var emojiPicker: ChatEmojiPicker
    private lateinit var actionsMenu: ChatActionsMenu
    private lateinit var locationSharing: ChatLocationSharing
    /**
     * @brief Adapter historii rozpoznający wiadomości bieżącego użytkownika.
     */
    private lateinit var messagesAdapter: MessageAdapter
    /**
     * @brief Model zachowujący szkic i oczekujący zapis podczas zmiany konfiguracji.
     */
    private val sendModel: ChatSendViewModel by viewModels()
    /**
     * @brief Sesja Firebase używana do sprawdzania właściciela aktywności.
     */
    private val auth get() = FirebaseAuth.getInstance()
    /**
     * @brief Rejestracja bieżącego nasłuchu historii albo null po jego usunięciu.
     */
    private var registration: ListenerRegistration? = null
    /**
     * @brief Licznik operacji odrzucający nieaktualne odpowiedzi asynchroniczne.
     */
    private var generation = 0
    /**
     * @brief Wskazuje, czy aktywność jest uruchomiona i może przyjmować odpowiedzi.
     */
    private var active = false
    /**
     * @brief Wskazuje, że rozmowa była wcześniej utworzona lub została potwierdzona transakcją.
     */
    private var ready = false
    /**
     * @brief Wskazuje błąd nasłuchu historii i blokuje wysyłanie do czasu ponowienia.
     */
    private var failedToLoad = false
    /**
     * @brief Bieżąca liczba wiadomości obejmowanych oknem nasłuchu.
     */
    private var messageLimit = ChatRepository.MESSAGE_PAGE_SIZE
    /**
     * @brief UID użytkownika, dla którego utworzono tę instancję ekranu.
     */
    private lateinit var ownerUid: String
    /**
     * @brief UID drugiego uczestnika otrzymane w Intent.
     */
    private lateinit var peerUid: String
    /**
     * @brief Deterministyczny identyfikator dokumentu rozmowy obu uczestników.
     */
    private lateinit var chatId: String

    /**
     * @brief Weryfikuje rozmówcę, przygotowuje historię i podpina akcje ekranu.
     * @details Odrzuca brak UID oraz rozmowę z własnym kontem, oblicza chatId i ustawia dane nagłówka.
     *          Odtwarza szkic, konfiguruje RecyclerView oraz przyciski wysyłania, ponowienia i starszej historii.
     * @param savedInstanceState Stan gotowości rozmowy, limitu historii i szkicu albo null.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        ownerUid = auth.currentUser?.uid ?: return
        peerUid = intent.getStringExtra(PEER_UID).orEmpty()
        if (peerUid.isBlank() || peerUid == ownerUid) {
            Toast.makeText(this, R.string.chat_invalid_contact, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        chatId = ChatIds.between(ownerUid, peerUid)
        ready = intent.getStringExtra(CHAT_ID) == chatId || savedInstanceState?.getBoolean("ready") == true
        messageLimit = savedInstanceState?.getInt("messageLimit", messageLimit) ?: messageLimit
        binding = ScreenChatBinding.inflate(layoutInflater)
        showOffGridScreen(binding.root)
        val name = intent.getStringExtra(CONTACT_NAME)?.takeIf { it.isNotBlank() }
            ?: getString(R.string.chat_contact)
        binding.chatContactName.text = name
        binding.chatAvatar.text = UserSearchText.initials(name)
        binding.chatBack.setOnClickListener { finish() }
        messagesAdapter = MessageAdapter(ownerUid)
        binding.chatMessages.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        binding.chatMessages.adapter = messagesAdapter
        if (!sendModel.sending && sendModel.draft.isEmpty()) {
            sendModel.draft = savedInstanceState?.getString("draft").orEmpty()
        }
        binding.chatMessageInput.setText(sendModel.draft)
        emojiPicker = ChatEmojiPicker(
            this, binding.chatMessageInput, binding.chatEmojiButton, binding.chatEmojiPanel
        )
        locationSharing = ChatLocationSharing(this,
            canSend = { canSendLocation() },
            onSelected = { sendModel.sendLocation(chatId, it) },
            onBusyChanged = { renderSendState() }
        )
        actionsMenu = ChatActionsMenu(binding.chatActions) { locationSharing.confirm() }
        binding.chatMessageInput.doAfterTextChanged {
            sendModel.draft = it.toString()
            renderSendState()
        }
        binding.chatSend.setOnClickListener {
            if (canSendLocation() && !locationSharing.isBusy) sendModel.send(chatId)
        }
        binding.chatWriteStatus.setOnClickListener {
            if (canSendLocation() && !locationSharing.isBusy) sendModel.retryLocation(chatId)
        }
        binding.chatCancelLocation.setOnClickListener { locationSharing.cancel() }
        binding.chatRetry.setOnClickListener { prepareConversation() }
        binding.chatLoadOlder.setOnClickListener {
            messageLimit += ChatRepository.MESSAGE_PAGE_SIZE
            observeMessages(scrollToEnd = false)
        }
        renderSendState()
    }

    /**
     * @brief Sprawdza sesję, podpina powiadomienia modelu i przygotowuje nasłuch rozmowy.
     * @details Kończy ekran, jeżeli bieżące konto nie odpowiada UID właściciela tej aktywności.
     */
    override fun onStart() {
        super.onStart()
        if (!::binding.isInitialized || isFinishing) return
        if (auth.currentUser?.uid != ownerUid) {
            finish()
            return
        }
        active = true
        sendModel.onChanged = { renderSendState() }
        renderSendState()
        prepareConversation()
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized && !isFinishing) {
            if (::chatId.isInitialized && !AppLock.isLocked(this)) {
                MessageNotifications.setActiveChat(this, chatId)
            }
            binding.root.post { markVisibleMessagesRead() }
        }
    }

    override fun onPause() {
        if (::chatId.isInitialized) {
            MessageNotifications.clearActiveChat(chatId)
        }
        super.onPause()
    }

    private fun markVisibleMessagesRead() {
        if (!active || isFinishing || auth.currentUser?.uid != ownerUid ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            !binding.root.isShown || AppLock.isLocked(this)) return
        val messages = messagesAdapter.currentList
        UnreadMessages.markRead(this, ownerUid, chatId, peerUid, messages)
        messages.lastOrNull { !it.pending }?.let {
            MessageNotifications.markMessageSeen(this, ownerUid, chatId, it.id)
        }
    }

    /**
     * @brief Unieważnia odpowiedzi i odłącza nasłuch historii oraz callback modelu.
     * @details Trwający zapis pozostaje obsługiwany przez ViewModel i Firestore po odpięciu widoku.
     */
    override fun onStop() {
        active = false
        if (::actionsMenu.isInitialized) actionsMenu.dismiss()
        if (::locationSharing.isInitialized) locationSharing.cancel()
        generation++
        registration?.remove()
        registration = null
        sendModel.onChanged = null
        super.onStop()
    }

    override fun onDestroy() {
        if (::binding.isInitialized) binding.chatMessages.adapter = null
        super.onDestroy()
    }

    /**
     * @brief Zapisuje stan ekranu potrzebny przy odtworzeniu aktywności.
     * @param outState Pakiet otrzymujący gotowość rozmowy, limit historii i niewysłany szkic.
     * @note Szkic trwającej wysyłki nie jest zapisywany jako nowa wiadomość; operacja oczekuje już w Firestore.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        if (::binding.isInitialized) {
            outState.putBoolean("ready", ready)
            outState.putInt("messageLimit", messageLimit)
            if (!sendModel.sending || sendModel.lastSendWasLocation) outState.putString("draft", sendModel.draft)
        }
        super.onSaveInstanceState(outState)
    }

    /**
     * @brief Otwiera istniejącą rozmowę albo zleca jej utworzenie w repozytorium.
     * @details Dla gotowej rozmowy od razu podłącza historię; w innym przypadku oczekuje na transakcję.
     *          Aktualizuje stan przygotowania i możliwość ponowienia, ignorując wyniki z nieaktualnej generacji.
     */
    private fun prepareConversation() {
        if (!active || auth.currentUser?.uid != ownerUid) return
        if (ready) {
            observeMessages(scrollToEnd = messagesAdapter.currentList.isEmpty())
            return
        }
        val request = ++generation
        binding.chatProgress.visibility = View.VISIBLE
        binding.chatRetry.visibility = View.GONE
        binding.chatStatus.setText(R.string.chat_preparing)
        ChatRepository.ensureConversation(peerUid).addOnCompleteListener { task ->
            if (!isCurrent(request)) return@addOnCompleteListener
            binding.chatProgress.visibility = View.GONE
            if (task.isSuccessful) {
                ready = true
                renderSendState()
                observeMessages(scrollToEnd = true)
            } else {
                Log.w("OffGridChats", "Could not prepare conversation", task.exception)
                binding.chatStatus.setText(R.string.chat_prepare_failed)
                binding.chatRetry.visibility = View.VISIBLE
            }
        }
    }

    /**
     * @brief Podłącza nasłuch bieżącego okna historii i aktualizuje listę wiadomości.
     * @details Zastępuje poprzednią obserwację i odbiera maksymalnie messageLimit wiadomości.
     *          Dalsze aktualizacje przewijają listę przy nowej wiadomości, gdy użytkownik jest na dole lub sam ją wysłał.
     *          Steruje komunikatami pamięci podręcznej, pustej historii, błędu i dostępnością starszych wiadomości.
     * @param scrollToEnd Wartość true przewija pierwszy wynik nasłuchu do końca historii.
     */
    private fun observeMessages(scrollToEnd: Boolean) {
        if (!active || !ready || auth.currentUser?.uid != ownerUid) return
        registration?.remove()
        val request = ++generation
        var firstSnapshot = true
        failedToLoad = false
        binding.chatProgress.visibility = View.VISIBLE
        binding.chatLoadOlder.isEnabled = false
        binding.chatRetry.visibility = View.GONE
        registration = ChatRepository.listenMessages(chatId, messageLimit) { snapshot, error ->
            if (!isCurrent(request)) return@listenMessages
            binding.chatProgress.visibility = View.GONE
            if (error != null) {
                Log.w("OffGridChats", "Could not load messages", error)
                failedToLoad = true
                binding.chatStatus.setText(R.string.chat_load_failed)
                binding.chatRetry.visibility = View.VISIBLE
            } else if (snapshot != null) {
                failedToLoad = false
                val oldLastId = messagesAdapter.currentList.lastOrNull()?.id
                val newLast = snapshot.items.lastOrNull()
                val atBottom = !binding.chatMessages.canScrollVertically(1)
                val hasNewLast = oldLastId != newLast?.id
                val shouldScroll = (firstSnapshot && scrollToEnd) ||
                    (!firstSnapshot && hasNewLast && (atBottom || newLast?.senderId == ownerUid))
                firstSnapshot = false
                messagesAdapter.submitList(snapshot.items) {
                    if (isCurrent(request)) markVisibleMessagesRead()
                    if (isCurrent(request) && shouldScroll && messagesAdapter.itemCount > 0) {
                        binding.chatMessages.scrollToPosition(messagesAdapter.itemCount - 1)
                    }
                }
                binding.chatLoadOlder.visibility =
                    if (snapshot.items.size >= messageLimit) View.VISIBLE else View.GONE
                binding.chatLoadOlder.isEnabled = true
                binding.chatStatus.setText(when {
                    snapshot.fromCache -> R.string.chat_cached
                    snapshot.items.isEmpty() -> R.string.chat_no_messages
                    else -> R.string.chat_ready
                })
            }
            renderSendState()
        }
    }

    /**
     * @brief Sprawdza, czy odpowiedź nadal dotyczy aktywnego ekranu i właściwej sesji.
     * @param request Numer generacji zapamiętany przed rozpoczęciem operacji.
     * @return Wartość true dla aktywnej, niezamykanej aktywności, zgodnej generacji i UID.
     */
    private fun isCurrent(request: Int) = active && !isFinishing &&
        generation == request && auth.currentUser?.uid == ownerUid

    private fun canSendLocation() = active && ready && !failedToLoad && !sendModel.sending &&
        !isFinishing && auth.currentUser?.uid == ownerUid && !AppLock.isLocked(this)

    /**
     * @brief Synchronizuje pole wiadomości i przycisk wysyłania ze stanem modelu.
     * @details Aktualizuje szkic, dostępność kontrolek i komunikat błędu albo oczekiwania na serwer.
     *          Nie pozwala rozpocząć kolejnej wysyłki podczas trwania poprzedniej operacji.
     */
    private fun renderSendState() {
        if (!::binding.isInitialized) return
        if (binding.chatMessageInput.text.toString() != sendModel.draft) {
            binding.chatMessageInput.setText(sendModel.draft)
            binding.chatMessageInput.setSelection(binding.chatMessageInput.length())
        }
        val locating = ::locationSharing.isInitialized && locationSharing.isBusy
        val canWrite = canSendLocation() && !locating
        binding.chatMessageInput.isEnabled = canWrite
        if (::emojiPicker.isInitialized) emojiPicker.setEnabled(binding.chatMessageInput.isEnabled)
        if (::actionsMenu.isInitialized) actionsMenu.setEnabled(canWrite)
        binding.chatSend.isEnabled = canWrite && sendModel.draft.isNotBlank()
        binding.chatSend.alpha = if (binding.chatSend.isEnabled) 1f else 0.4f
        val status = when {
            locating -> R.string.chat_location_locating
            sendModel.sending && sendModel.lastSendWasLocation -> R.string.chat_location_sending
            sendModel.sending -> R.string.chat_sending
            sendModel.failedLocation != null -> R.string.chat_location_send_failed
            sendModel.failed -> R.string.chat_send_failed
            else -> null
        }
        binding.chatWriteStatus.visibility = if (status == null) View.GONE else View.VISIBLE
        status?.let { binding.chatWriteStatus.setText(it) }
        binding.chatWriteStatus.isClickable = canWrite && sendModel.failedLocation != null
        binding.chatWriteStatus.isFocusable = binding.chatWriteStatus.isClickable
        binding.chatCancelLocation.visibility = if (locating) View.VISIBLE else View.GONE
    }

    /**
     * @brief Udostępnia klucze dodatków Intent i fabrykę nawigacji do rozmowy.
     */
    companion object {
        /**
         * @brief Klucz dodatku Intent zawierającego UID rozmówcy.
         */
        private const val PEER_UID = "com.example.offgrid.PEER_UID"
        /**
         * @brief Klucz dodatku Intent zawierającego nazwę wyświetlaną w nagłówku.
         */
        const val CONTACT_NAME = "com.example.offgrid.CONTACT_NAME"
        /**
         * @brief Klucz dodatku Intent identyfikującego wcześniej utworzoną rozmowę.
         */
        private const val CHAT_ID = "com.example.offgrid.CHAT_ID"

        /**
         * @brief Buduje Intent otwierający rozmowę ze wskazanym użytkownikiem.
         * @param context Kontekst używany do utworzenia Intent.
         * @param peerUid UID drugiego uczestnika rozmowy.
         * @param name Nazwa rozmówcy prezentowana w nagłówku.
         * @param existingChatId ID znanej rozmowy albo null przy otwieraniu osoby z wyszukiwarki.
         * @return Intent kierujący do ChatActivity z danymi rozmówcy i opcjonalnym ID rozmowy.
         */
        internal fun intent(context: Context, peerUid: String, name: String, existingChatId: String? = null) =
            Intent(context, ChatActivity::class.java)
                .putExtra(PEER_UID, peerUid)
                .putExtra(CONTACT_NAME, name)
                .putExtra(CHAT_ID, existingChatId)
    }
}
