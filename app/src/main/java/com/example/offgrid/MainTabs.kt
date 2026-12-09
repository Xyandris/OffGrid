/**
 * @file offgrid/MainTabs.kt
 * @brief Definiuje główne zakładki i konfiguruje dolny pasek nawigacji.
 */
package com.example.offgrid

import android.graphics.Typeface
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.example.offgrid.databinding.BottomNavigationBinding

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
 * @brief Podłącza przyciski nawigacji, zaznacza bieżącą zakładkę i aktualizuje licznik nieprzeczytanych wiadomości.
 * @param navigation Widoki dolnego paska nawigacji.
 * @param currentTab Zakładka powiązana z wyświetlanym ekranem.
 * @details Aktualizuje także opis przycisku rozmów dla usług dostępności.
 */
internal fun AppCompatActivity.bindMainTabs(
    navigation: BottomNavigationBinding,
    currentTab: MainTab
) {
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