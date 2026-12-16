/**
 * @file app/src/main/java/com/example/offgrid/RequestsActivity.kt
 * @brief Zakładka otrzymanych i wysłanych próśb o rozmowę.
 * @details Wyświetla podgląd pierwszej wiadomości i otwiera tę samą rozmowę co Search.
 *          Adresat podejmuje decyzję na ekranie ChatActivity.
 */

package com.example.offgrid

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.offgrid.databinding.ActivityRequestsBinding

/**
 * @brief Przygotowuje listę w istniejącym układzie screen_contact_requests.
 * @details Nagłówek i dolny pasek zachowują swoje położenie. Dotychczasowe pole opisu
 *          wyświetla stan listy, a pozostałą część ekranu zajmuje RecyclerView.
 * @param binding Powiązanie układu activity_requests.
 * @param adapter Adapter podglądów otwierający wybraną rozmowę.
 * @see ConversationAdapter
 */
internal fun setupRequestList(binding: ActivityRequestsBinding, adapter: ConversationAdapter) {
    val screen = binding.requestsScreen
    val status = screen.requestsContent
    status.layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    )
    status.text = "Loading requests…"
    status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    val list = RecyclerView(status.context).apply {
        layoutManager = LinearLayoutManager(context)
        this.adapter = adapter
        setPaddingRelative(status.paddingStart, 0, status.paddingEnd, 0)
    }
    screen.root.addView(list, screen.root.indexOfChild(status) + 1,
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
}

/**
 * @brief Obsługuje zakładkę Requests dla zalogowanego użytkownika.
 * @details Lista i licznik korzystają z jednego nasłuchu podłączanego przez bindMainTabs.
 *          Po akceptacji, odmowie lub blokadzie pozycja znika z listy próśb.
 * @see ChatRepository.listenConversations
 * @see ChatActivity
 */
class RequestsActivity : BaseActivity() {
    /**
     * @brief Powiązanie głównego układu zakładki próśb.
     */
    private lateinit var binding: ActivityRequestsBinding

    /**
     * @brief Adapter przekazujący UID, nazwę rozmówcy i identyfikator dokumentu do ChatActivity.
     */
    private val requests = ConversationAdapter { chat ->
        startActivity(ChatActivity.intent(this, chat.peerUid, chat.peerName, chat.id))
    }

    /**
     * @brief Przygotowuje listę, przycisk powrotu oraz wspólną nawigację.
     * @param savedInstanceState Stan poprzedniej instancji aktywności albo null.
     * @see setupRequestList
     * @see showRequests
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        binding = ActivityRequestsBinding.inflate(layoutInflater)
        setupRequestList(binding, requests)
        showOffGridScreen(binding.root)
        binding.requestsScreen.requestsBack.setOnClickListener { finish() }
        bindMainTabs(binding.requestsScreen.bottomNavigation, MainTab.REQUESTS, ::showRequests)
    }

    /**
     * @brief Aktualizuje podglądy i komunikaty zakładki Requests.
     * @details Odebrane prośby wyświetla przed wysłanymi. Oznaczenie wysłanej wiadomości
     *          dodaje tylko do podglądu. Po błędzie dotknięcie komunikatu ponawia nasłuch.
     * @param snapshot Migawka oczekujących próśb albo null w razie błędu.
     * @param error Błąd pobierania danych albo null po udanym odczycie.
     */
    private fun showRequests(snapshot: ChatSnapshot<Conversation>?, error: Exception?) {
        val status = binding.requestsScreen.requestsContent
        if (error != null || snapshot == null) {
            requests.submitList(emptyList())
            status.text = "Could not load requests. Tap to retry."
            status.setOnClickListener { recreate() }
            return
        }
        status.setOnClickListener(null)
        status.isClickable = false
        val pending = snapshot.items.sortedBy { it.state == ChatState.OUTGOING }.map { chat ->
            if (chat.state == ChatState.OUTGOING) {
                chat.copy(lastMessageText = "Sent · " + chat.lastMessageText)
            } else chat
        }
        requests.submitList(pending)
        status.text = when {
            snapshot.fromCache -> "Syncing requests…"
            pending.isEmpty() -> "No pending requests."
            else -> "Open a request to read the message."
        }
    }
}
