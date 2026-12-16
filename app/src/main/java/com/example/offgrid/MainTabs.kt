/**
 * @file app/src/main/java/com/example/offgrid/MainTabs.kt
 * @brief Nawigacja między głównymi zakładkami OffGrid.
 * @details Pokazuje osobno liczbę nieprzeczytanych wiadomości w Chats i odebranych próśb w Requests.
 */
package com.example.offgrid

import android.graphics.Typeface
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.example.offgrid.databinding.BottomNavigationBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration

/**
 * @brief Główne zakładki w kolejności odpowiadającej przyciskom od lewej do prawej.
 * @param activityClass Klasa aktywności otwieranej po wybraniu zakładki.
 */
internal enum class MainTab(val activityClass: Class<out AppCompatActivity>) {
    CHATS(MainActivity::class.java),
    SEARCH(SearchActivity::class.java),
    REQUESTS(RequestsActivity::class.java),
    SETTINGS(SettingsActivity::class.java)
}

/**
 * @brief Podłącza przyciski nawigacji i liczniki wiadomości oraz próśb.
 * @details Wspólny nasłuch próśb zasila licznik w pasku nawigacji oraz listę w RequestsActivity.
 *          Wysłane prośby nie powiększają licznika. Nasłuch działa wyłącznie na widocznym ekranie.
 * @param navigation Widoki dolnego paska nawigacji.
 * @param currentTab Zakładka powiązana z wyświetlanym ekranem.
 * @param onRequests Opcjonalny odbiorca migawki oczekujących próśb i błędu nasłuchu.
 * @see ChatRepository.listenConversations
 * @see UnreadMessages.observe
 */
internal fun AppCompatActivity.bindMainTabs(
    navigation: BottomNavigationBinding,
    currentTab: MainTab,
    onRequests: ((ChatSnapshot<Conversation>?, Exception?) -> Unit)? = null
) {
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        /**
         * @brief Rejestracja nasłuchu próśb bieżącej sesji albo null po jego odłączeniu.
         */
        private var listener: ListenerRegistration? = null

        /**
         * @brief Rozpoczyna obserwację próśb i wyświetla liczbę oczekujących decyzji.
         * @param owner Właściciel cyklu życia widocznej aktywności.
         */
        override fun onStart(owner: LifecycleOwner) {
            val auth = FirebaseAuth.getInstance()
            val uid = auth.currentUser?.uid ?: return
            val title = getString(R.string.tab_requests)
            navigation.tabRequests.text = title
            listener = ChatRepository.listenConversations(uid, requestsOnly = true) { data, error ->
                if (auth.currentUser?.uid != uid || isFinishing) return@listenConversations
                val count = data?.items?.count { it.state == ChatState.INCOMING } ?: 0
                navigation.tabRequests.text = if (count > 0) "$title ($count)" else title
                onRequests?.invoke(data, error)
            }
        }

        /**
         * @brief Usuwa nasłuch próśb po opuszczeniu zakładki.
         * @param owner Właściciel cyklu życia zatrzymanej aktywności.
         */
        override fun onStop(owner: LifecycleOwner) {
            listener?.remove()
            listener = null
        }
    })
    UnreadMessages.observe(this, this) { counts ->
        val total = counts.values.sumOf { it.toLong() }
        navigation.chatsUnreadCount.text = total.toString()
        navigation.chatsUnreadCount.visibility = if (total > 0) View.VISIBLE else View.GONE
        navigation.tabChats.contentDescription = if (total > 0) {
            resources.getQuantityString(R.plurals.chats_tab_unread, total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), total)
        } else getString(R.string.tab_chats)
    }
    val tabs = mapOf(
        MainTab.CHATS to navigation.tabChats,
        MainTab.SEARCH to navigation.tabSearch,
        MainTab.REQUESTS to navigation.tabRequests,
        MainTab.SETTINGS to navigation.tabSettings
    )
    tabs.forEach { (tab, button) ->
        button.isSelected = tab == currentTab
        button.setTypeface(
            Typeface.SANS_SERIF,
            if (button.isSelected) Typeface.BOLD else Typeface.NORMAL
        )
        button.setOnClickListener {
            openMainTab(currentTab, tab)
        }
    }
}