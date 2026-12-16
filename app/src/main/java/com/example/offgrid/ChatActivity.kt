/**
 * @file app/src/main/java/com/example/offgrid/ChatActivity.kt
 * @brief Ekran pierwszej wiadomości, decyzji adresata oraz prywatnej rozmowy OffGrid.
 * @details Odczytuje stan prośby po wejściu z Search, Requests, Chats lub powiadomienia.
 *          Po akceptacji udostępnia pełną historię i pole odpowiedzi.
 */

package com.example.offgrid

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.viewModels
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.offgrid.databinding.ScreenChatBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import kotlin.math.roundToInt

/**
 * @brief Pasek decyzji o pierwszej wiadomości osadzony w istniejącym układzie screen_chat.
 * @details Adresat może wybrać akceptację, odmowę lub blokadę. Po zablokowaniu nadawcy
 *          wyłącznie adresat widzi przycisk odblokowania. Nadawca oczekującej prośby widzi jej treść.
 * @param binding Powiązanie ekranu rozmowy zawierające pole wiadomości.
 * @param onAction Akcja wywoływana po wyborze decyzji przez adresata.
 * @see ChatState.allows
 */
internal class RequestActions(binding: ScreenChatBinding, onAction: (RequestAction) -> Unit) {
    /**
     * @brief Istniejący wiersz z polem wiadomości i przyciskiem wysyłania.
     */
    private val composer = binding.chatSend.parent as View

    /**
     * @brief Kontener przycisków widoczny zamiast pola wiadomości podczas podejmowania decyzji.
     */
    private val bar = LinearLayout(binding.root.context).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
        val inset = (8 * resources.displayMetrics.density).roundToInt()
        setPadding(inset, inset, inset, inset)
    }

    /**
     * @brief Przyciski przypisane do decyzji, utworzone raz dla każdej instancji ekranu.
     */
    private val buttons = RequestAction.entries.associateWith { action ->
        val context = bar.context
        val label = when (action) {
            RequestAction.ACCEPT -> "Accept"
            RequestAction.DECLINE -> "Decline"
            RequestAction.BLOCK -> "Block"
            RequestAction.UNBLOCK -> "Unblock"
        }
        val button = Button(context, null, 0, R.style.Widget_OffGrid_ActionButton).apply {
            text = label
            minimumHeight = (48 * resources.displayMetrics.density).roundToInt()
            setBackgroundResource(R.drawable.bg_request_button)
            val color = when (action) {
                RequestAction.ACCEPT -> R.color.offgrid_message_outgoing
                RequestAction.BLOCK -> R.color.offgrid_logout_background
                else -> R.color.offgrid_button
            }
            backgroundTintList = ColorStateList.valueOf(context.getColor(color))
            setTextColor(context.getColor(when (action) {
                RequestAction.ACCEPT -> R.color.offgrid_message_outgoing_text
                RequestAction.BLOCK -> R.color.offgrid_logout_text
                else -> R.color.offgrid_text
            }))
            setOnClickListener { onAction(action) }
        }
        bar.addView(button, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = bar.paddingStart / 2
            marginEnd = bar.paddingEnd / 2
        })
        button
    }

    init {
        binding.root.addView(bar, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        render(null, false)
    }

    /**
     * @brief Pokazuje pole pisania lub przyciski dozwolone w aktualnym stanie rozmowy.
     * @param state Odczytany stan rozmowy albo null przed zakończeniem odczytu.
     * @param deciding Wartość true wyłącza przyciski na czas zatwierdzania decyzji.
     */
    fun render(state: ChatState?, deciding: Boolean) {
        composer.visibility = if (state?.canSend == true) View.VISIBLE else View.GONE
        bar.visibility = if (state == ChatState.INCOMING || state == ChatState.BLOCKED_BY_ME) {
            View.VISIBLE
        } else View.GONE
        buttons.forEach { (action, button) ->
            button.visibility = if (state?.allows(action) == true) View.VISIBLE else View.GONE
            button.isEnabled = !deciding
        }
    }
}

/**
 * @brief Obsługuje prośbę o rozmowę i zaakceptowany czat dwóch kont Firebase.
 * @details Sprawdza oba UID i obserwuje dokument pary. Zmiana stanu na innym urządzeniu
 *          aktualizuje dostępność pisania i decyzji bez ponownego otwierania ekranu.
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
    /**
     * @brief Menu dodatkowych akcji dostępnych podczas pisania wiadomości.
     */
    private lateinit var actionsMenu: ChatActionsMenu
    /**
     * @brief Obsługa potwierdzenia, pomiaru i wysłania jednorazowej lokalizacji.
     */
    private lateinit var locationSharing: ChatLocationSharing
    /**
     * @brief Przyciski decyzji przypisane do bieżącego ekranu.
     */
    private lateinit var requestActions: RequestActions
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
     * @brief Podgląd dokumentu rozmowy albo null w trakcie ustalania stanu prośby.
     */
    private var conversation: Conversation? = null
    /**
     * @brief Nasłuch stanu prośby działający niezależnie od limitu historii.
     */
    private var conversationListener: ListenerRegistration? = null
    /**
     * @brief Wartość true blokuje powtórne zatwierdzenie podczas trwania transakcji.
     */
    private var deciding = false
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
     * @param savedInstanceState Stan limitu historii i szkicu albo null.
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
        val existingId = intent.getStringExtra(CHAT_ID)
        if (existingId != null && existingId != chatId) {
            Toast.makeText(this, R.string.chat_invalid_contact, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        messageLimit = savedInstanceState?.getInt("messageLimit", messageLimit) ?: messageLimit
        binding = ScreenChatBinding.inflate(layoutInflater)
        requestActions = RequestActions(binding, ::chooseAction)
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
            canSend = { canSend() },
            onSelected = { point -> conversation?.let { sendModel.sendLocation(it, point) } },
            onBusyChanged = { renderSendState() }
        )
        actionsMenu = ChatActionsMenu(binding.chatActions) { locationSharing.confirm() }
        binding.chatMessageInput.doAfterTextChanged {
            sendModel.draft = it.toString()
            renderSendState()
        }
        binding.chatSend.setOnClickListener {
            if (canSend() && !locationSharing.isBusy) conversation?.let(sendModel::send)
        }
        binding.chatWriteStatus.setOnClickListener {
            if (canSend() && !locationSharing.isBusy) conversation?.let(sendModel::retryLocation)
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
        prepareConversation()
    }

    /**
     * @brief Rejestruje widoczny czat i zleca sprawdzenie odczytu po odblokowaniu aplikacji.
     */
    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized && !isFinishing) {
            if (::chatId.isInitialized && !AppLock.isLocked(this)) {
                MessageNotifications.setActiveChat(this, chatId)
            }
            binding.root.post { markVisibleMessagesRead() }
        }
    }

    /**
     * @brief Usuwa oznaczenie aktywnego czatu przed wstrzymaniem ekranu.
     */
    override fun onPause() {
        if (::chatId.isInitialized) {
            MessageNotifications.clearActiveChat(chatId)
        }
        super.onPause()
    }

    /**
     * @brief Przesuwa punkt odczytu wyłącznie dla zaakceptowanego czatu widocznego po odblokowaniu.
     */
    private fun markVisibleMessagesRead() {
        if (conversation?.state != ChatState.ACCEPTED || !active || isFinishing || auth.currentUser?.uid != ownerUid ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            !binding.root.isShown || AppLock.isLocked(this)) return
        val messages = messagesAdapter.currentList
        UnreadMessages.markRead(this, ownerUid, chatId, peerUid, messages)
        messages.lastOrNull { !it.pending }?.let {
            MessageNotifications.markMessageSeen(this, ownerUid, chatId, it.id)
        }
    }

    /**
     * @brief Unieważnia odpowiedzi, odłącza nasłuch stanu prośby i historii oraz callback modelu.
     * @details Trwający zapis pozostaje obsługiwany przez ViewModel i Firestore po odpięciu widoku.
     */
    override fun onStop() {
        active = false
        if (::actionsMenu.isInitialized) actionsMenu.dismiss()
        if (::locationSharing.isInitialized) locationSharing.cancel()
        generation++
        conversationListener?.remove()
        conversationListener = null
        conversation = null
        deciding = false
        registration?.remove()
        registration = null
        sendModel.onChanged = null
        super.onStop()
    }

    /**
     * @brief Odłącza adapter historii od niszczonego widoku aktywności.
     */
    override fun onDestroy() {
        if (::binding.isInitialized) binding.chatMessages.adapter = null
        super.onDestroy()
    }

    /**
     * @brief Zapisuje stan ekranu potrzebny przy odtworzeniu aktywności.
     * @param outState Pakiet otrzymujący limit historii i niewysłany szkic.
     * @note Szkic trwającej wysyłki nie jest zapisywany jako nowa wiadomość; operacja oczekuje już w Firestore.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        if (::binding.isInitialized) {
            outState.putInt("messageLimit", messageLimit)
            if (!sendModel.sending || sendModel.lastSendWasLocation) outState.putString("draft", sendModel.draft)
        }
        super.onSaveInstanceState(outState)
    }

    /**
     * @brief Podłącza nasłuch dokumentu pary i oczekuje na ustalenie stanu rozmowy.
     * @details Przed otrzymaniem prawidłowej migawki nie pozwala pisać ani podejmować decyzji.
     *          Dla przyjętej rozmowy dołącza historię. W pozostałych stanach wyświetla podgląd.
     * @see ChatRepository.listenConversation
     * @see showRequest
     * @see observeMessages
     */
    private fun prepareConversation() {
        if (!active || auth.currentUser?.uid != ownerUid) return
        val request = ++generation
        conversationListener?.remove()
        registration?.remove()
        registration = null
        conversation = null
        failedToLoad = false
        binding.chatProgress.visibility = View.VISIBLE
        binding.chatRetry.visibility = View.GONE
        binding.chatLoadOlder.visibility = View.GONE
        binding.chatStatus.setText(R.string.chat_preparing)
        renderSendState()
        conversationListener = ChatRepository.listenConversation(ownerUid, peerUid) { chat, error ->
            if (!isCurrent(request)) return@listenConversation
            conversation = chat
            if (error != null || chat == null) {
                registration?.remove()
                registration = null
                binding.chatProgress.visibility = View.GONE
                binding.chatStatus.setText(R.string.chat_prepare_failed)
                binding.chatRetry.visibility = View.VISIBLE
            } else if (chat.state == ChatState.ACCEPTED) {
                if (registration == null) observeMessages(scrollToEnd = messagesAdapter.currentList.isEmpty())
            } else {
                binding.chatRetry.visibility = View.GONE
                registration?.remove()
                registration = null
                showRequest(chat)
            }
            renderSendState()
        }
    }

    /**
     * @brief Wyświetla opis bieżącego stanu i ewentualną treść pierwszej wiadomości.
     * @details Odczytuje podgląd z dokumentu rozmowy. Pełna historia i mapa lokalizacji
     *          stają się dostępne dopiero po przyjęciu prośby.
     * @param chat Bieżący podgląd nowej, oczekującej lub zablokowanej rozmowy.
     */
    private fun showRequest(chat: Conversation) {
        binding.chatProgress.visibility = View.GONE
        binding.chatLoadOlder.visibility = View.GONE
        binding.chatStatus.text = when (chat.state) {
            ChatState.NEW -> "Your first message goes to Requests. Wait for acceptance before sending more."
            ChatState.INCOMING -> "Accept to move this conversation to Chats and reply."
            ChatState.OUTGOING -> "Request sent. Waiting for acceptance."
            ChatState.BLOCKED_BY_ME -> "Unblock this person to review the request again."
            ChatState.BLOCKED -> "You cannot message this person."
            ChatState.ACCEPTED -> return
        }
        val preview = if (chat.state.isRequest) {
            listOf(ChatMessage(chat.lastMessageId, chat.lastSenderId, chat.lastMessageText,
                chat.updatedAt, pending = false))
        } else emptyList()
        messagesAdapter.submitList(preview)
    }

    /**
     * @brief Przekazuje decyzję do zapisu, prosząc o potwierdzenie przed blokadą.
     * @param action Decyzja przypisana do naciśniętego przycisku.
     * @see respond
     */
    private fun chooseAction(action: RequestAction) {
        val chat = conversation ?: return
        if (action != RequestAction.BLOCK) {
            respond(chat, action)
            return
        }
        val block = "Block"
        MaterialAlertDialogBuilder(this)
            .setTitle(block)
            .setMessage("This person will no longer be able to message you. You can unblock them in Search.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton(block) { _, _ -> respond(chat, action) }
            .show()
    }

    /**
     * @brief Zleca zapis decyzji dotyczącej wyświetlonej prośby.
     * @details Weryfikuje sesję oraz identyfikator pierwszej wiadomości. Po akceptacji nasłuch
     *          udostępnia historię. Odmowa i blokada zamykają ekran dopiero po sukcesie transakcji.
     * @param chat Prośba wyświetlona w chwili wyboru decyzji.
     * @param action Akceptacja, odmowa, blokada lub odblokowanie.
     * @see ChatRepository.respondToRequest
     */
    private fun respond(chat: Conversation, action: RequestAction) {
        val request = generation
        if (!isCurrent(request) || deciding || AppLock.isLocked(this) ||
            conversation?.lastMessageId != chat.lastMessageId || conversation?.state?.allows(action) != true) return
        deciding = true
        renderSendState()
        ChatRepository.respondToRequest(chat, action).addOnCompleteListener(this) { task ->
            if (!isCurrent(request)) return@addOnCompleteListener
            deciding = false
            if (!task.isSuccessful) {
                Toast.makeText(this, "Could not save your decision. Try again.", Toast.LENGTH_LONG).show()
            } else if (action == RequestAction.DECLINE || action == RequestAction.BLOCK) {
                finish()
            }
            renderSendState()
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
        if (!active || conversation?.state != ChatState.ACCEPTED || auth.currentUser?.uid != ownerUid) return
        registration?.remove()
        val request = generation
        val limit = messageLimit
        var firstSnapshot = true
        failedToLoad = false
        binding.chatProgress.visibility = View.VISIBLE
        binding.chatLoadOlder.isEnabled = false
        binding.chatRetry.visibility = View.GONE
        registration = ChatRepository.listenMessages(chatId, limit) { snapshot, error ->
            if (!isCurrent(request) || limit != messageLimit || conversation?.state != ChatState.ACCEPTED) {
                return@listenMessages
            }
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

    /**
     * @brief Sprawdza gotowość do wysłania tekstu albo lokalizacji.
     * @return Wartość true dla nowego lub zaakceptowanego czatu przy aktywnej i odblokowanej sesji.
     */
    private fun canSend() = active && conversation?.state?.canSend == true && !deciding &&
        !failedToLoad && !sendModel.sending &&
        !isFinishing && auth.currentUser?.uid == ownerUid && !AppLock.isLocked(this)

    /**
     * @brief Synchronizuje przyciski decyzji, pole wiadomości i wskaźnik wysyłania ze stanem rozmowy.
     * @details Aktualizuje szkic, dostępność kontrolek i komunikat błędu albo oczekiwania na serwer.
     *          Nie pozwala rozpocząć kolejnej wysyłki podczas trwania poprzedniej operacji.
     */
    private fun renderSendState() {
        if (!::binding.isInitialized) return
        if (binding.chatMessageInput.text.toString() != sendModel.draft) {
            binding.chatMessageInput.setText(sendModel.draft)
            binding.chatMessageInput.setSelection(binding.chatMessageInput.length())
        }
        val state = conversation?.state
        requestActions.render(state, deciding)
        val locating = ::locationSharing.isInitialized && locationSharing.isBusy
        val canWrite = canSend() && !locating
        binding.chatMessageInput.isEnabled = canWrite
        if (::emojiPicker.isInitialized) emojiPicker.setEnabled(binding.chatMessageInput.isEnabled)
        if (::actionsMenu.isInitialized) actionsMenu.setEnabled(canWrite)
        binding.chatSend.isEnabled = canWrite && sendModel.draft.isNotBlank()
        binding.chatSend.alpha = if (binding.chatSend.isEnabled) 1f else 0.4f
        val status = when {
            deciding -> "Saving your decision…"
            state?.canSend != true -> null
            sendModel.sending && state == ChatState.NEW -> "Sending request…"
            locating -> getString(R.string.chat_location_locating)
            sendModel.sending && sendModel.lastSendWasLocation -> getString(R.string.chat_location_sending)
            sendModel.sending -> getString(R.string.chat_sending)
            sendModel.failedLocation != null -> getString(R.string.chat_location_send_failed)
            sendModel.failed -> getString(R.string.chat_send_failed)
            else -> null
        }
        binding.chatWriteStatus.visibility = if (status == null) View.GONE else View.VISIBLE
        binding.chatWriteStatus.text = status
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
         * @brief Klucz identyfikatora znanego dokumentu używanego do weryfikacji pary kont.
         */
        private const val CHAT_ID = "com.example.offgrid.CHAT_ID"
        /**
         * @brief Buduje Intent otwierający rozmowę ze wskazanym użytkownikiem.
         * @param context Kontekst używany do utworzenia Intent.
         * @param peerUid UID drugiego uczestnika rozmowy.
         * @param name Nazwa rozmówcy prezentowana w nagłówku.
         * @param existingChatId ID dokumentu z listy lub powiadomienia albo null przy wejściu z Search.
         * @return Intent kierujący do ChatActivity z danymi rozmówcy i opcjonalnym ID rozmowy.
         * @note Znany identyfikator nie pomija sprawdzenia stanu prośby ani blokady.
         */
        internal fun intent(context: Context, peerUid: String, name: String, existingChatId: String? = null) =
            Intent(context, ChatActivity::class.java)
                .putExtra(PEER_UID, peerUid)
                .putExtra(CONTACT_NAME, name)
                .putExtra(CHAT_ID, existingChatId)
    }
}
