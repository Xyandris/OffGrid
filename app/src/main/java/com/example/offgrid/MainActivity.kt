/**
 * @file app/src/main/java/com/example/offgrid/MainActivity.kt
 * @brief Ekran głównej listy prywatnych rozmów OffGrid.
 * @details Łączy listę RecyclerView z nasłuchem Firestore, filtrem nazw i nawigacją do wyszukiwarki oraz czatu.
 */

package com.example.offgrid

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.offgrid.databinding.ActivityMainBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration

/**
 * @brief Wyświetla prywatne rozmowy zalogowanego użytkownika.
 * @details Obsługuje lokalne filtrowanie nazw, rozpoczęcie nowej rozmowy przez Search oraz otwarcie istniejącego czatu.
 *          Nasłuch Firestore jest aktywny w cyklu onStart/onStop, a spóźnione odpowiedzi są odrzucane.
 * @see ChatRepository.listenConversations
 * @see ChatActivity
 */
class MainActivity : BaseActivity() {
    /**
     * @brief Powiązanie głównego układu activity_main.
     */
    private lateinit var binding: ActivityMainBinding
    /**
     * @brief Powiązanie osadzonego ekranu listy screen_contact_list.
     */
    private val screen get() = binding.chatList
    /**
     * @brief Sesja Firebase używana do ograniczenia rozmów do bieżącego UID.
     */
    private val auth get() = FirebaseAuth.getInstance()
    /**
     * @brief Adapter otwierający klikniętą rozmowę według UID rozmówcy i ID dokumentu.
     */
    private val conversationsAdapter = ConversationAdapter { conversation ->
        startActivity(ChatActivity.intent(this, conversation.peerUid, conversation.peerName, conversation.id))
    }
    /**
     * @brief Uchwyt aktualnego nasłuchu listy rozmów albo null po jego odpięciu.
     */
    private var registration: ListenerRegistration? = null
    /**
     * @brief Niefiltrowane podglądy rozmów z ostatniej odebranej migawki.
     */
    private var conversations = emptyList<Conversation>()
    /**
     * @brief Numer obserwacji unieważniający spóźnione odpowiedzi po jej zastąpieniu lub zatrzymaniu.
     */
    private var generation = 0
    /**
     * @brief Informacja, czy ostatnia migawka listy pochodziła z pamięci podręcznej.
     */
    private var fromCache = false
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        MessageNotifications.onPermissionResult(this, granted)
    }

    /**
     * @brief Przygotowuje ekran listy oraz obsługę filtrowania, ponowienia i nowej rozmowy.
     * @details Ustawia RecyclerView, adapter i wspólną nawigację z zaznaczoną kartą Chats.
     * @param savedInstanceState Stan poprzedniej instancji aktywności albo null.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        binding = ActivityMainBinding.inflate(layoutInflater)
        showOffGridScreen(binding.root)
        bindMainTabs(screen.bottomNavigation, MainTab.CHATS)
        UnreadMessages.observe(this, this) { counts -> conversationsAdapter.submitUnreadCounts(counts) }
        screen.contactsList.layoutManager = LinearLayoutManager(this)
        screen.contactsList.adapter = conversationsAdapter
        screen.contactsNewMessage.setOnClickListener {
            openMainTab(MainTab.CHATS, MainTab.SEARCH)
        }
        screen.contactsSearch.doAfterTextChanged { showConversations() }
        screen.contactsRetry.setOnClickListener { observeConversations() }
    }

    /**
     * @brief Rozpoczyna obserwację rozmów po pokazaniu przygotowanego ekranu.
     */
    override fun onStart() {
        super.onStart()
        if (::binding.isInitialized && !isFinishing) observeConversations()
    }

    override fun onResume() {
        super.onResume()
        if (!::binding.isInitialized || isFinishing || AppLock.isLocked(this)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            MessageNotifications.shouldRequestInitialPermission(this)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            MessageNotifications.syncBackgroundState(this, allowStartService = true)
        }
    }

    /**
     * @brief Odpina nasłuch i unieważnia jego odpowiedzi po zatrzymaniu aktywności.
     */
    override fun onStop() {
        generation++
        registration?.remove()
        registration = null
        super.onStop()
    }

    /**
     * @brief Podłącza aktualny nasłuch rozmów bieżącego konta.
     * @details Zastępuje poprzednią obserwację i pokazuje stan ładowania.
     *          Callback sprawdza generację i UID; przy błędzie udostępnia ponowienie, a po sukcesie odświeża listę.
     */
    private fun observeConversations() {
        val uid = auth.currentUser?.uid ?: return
        registration?.remove()
        val request = ++generation
        screen.contactsProgress.visibility = View.VISIBLE
        screen.contactsRetry.visibility = View.GONE
        screen.contactsStatus.setText(R.string.chats_loading)
        registration = ChatRepository.listenConversations(uid) { snapshot, error ->
            if (request != generation || auth.currentUser?.uid != uid || isFinishing) {
                return@listenConversations
            }
            screen.contactsProgress.visibility = View.GONE
            if (error != null) {
                Log.w("OffGridChats", "Could not load conversations", error)
                screen.contactsStatus.setText(R.string.chats_load_failed)
                screen.contactsRetry.visibility = View.VISIBLE
            } else if (snapshot != null) {
                conversations = snapshot.items
                fromCache = snapshot.fromCache
                screen.contactsRetry.visibility = View.GONE
                showConversations()
            }
        }
    }

    /**
     * @brief Filtruje rozmowy po znormalizowanej nazwie i aktualizuje komunikat listy.
     * @details Przekazuje wynik do adaptera i rozróżnia pusty katalog rozmów, brak dopasowań oraz dane z pamięci podręcznej.
     */
    private fun showConversations() {
        val query = UserSearchText.normalize(screen.contactsSearch.text.toString())
        val filtered = conversations.filter { UserSearchText.normalize(it.peerName).contains(query) }
        conversationsAdapter.submitList(filtered)
        screen.contactsStatus.setText(when {
            fromCache -> R.string.chats_cached
            conversations.isEmpty() -> R.string.chats_empty
            filtered.isEmpty() -> R.string.chats_no_matches
            else -> R.string.chats_ready
        })
    }
}
