/**
 * @file offgrid/ScreenTransitions.kt
 * @brief Dobiera animacje nawigacji między ekranami aplikacji.
 */
package com.example.offgrid

import android.app.Activity
import android.content.Intent
import android.os.Build
import androidx.appcompat.app.AppCompatActivity

private const val TAB_ORIGIN = "com.example.offgrid.navigation.origin_tab"
private const val TAB_RETURN = "com.example.offgrid.navigation.return_tab"

/**
 * @brief Para zasobów animacji do zastosowania podczas przejścia między ekranami.
 * @param enter Identyfikator animacji wchodzącej aktywności.
 * @param exit Identyfikator animacji wychodzącej aktywności.
 */
internal data class ScreenAnimation(val enter: Int, val exit: Int)

/**
 * @brief Dobiera kierunek przejścia zgodnie z kolejnością zakładek od lewej do prawej.
 * @param from Pozycja zakładki źródłowej w MainTab.
 * @param to Pozycja zakładki docelowej w MainTab.
 * @return Animacje przewijania we właściwym kierunku lub animacje zatrzymania dla tej samej pozycji.
 */
internal fun tabScreenAnimation(from: Int, to: Int): ScreenAnimation = when {
    to > from -> ScreenAnimation(R.anim.tab_enter_from_right, R.anim.tab_exit_to_left)
    to < from -> ScreenAnimation(R.anim.tab_enter_from_left, R.anim.tab_exit_to_right)
    else -> ScreenAnimation(R.anim.screen_hold, R.anim.screen_hold)
}

/**
 * @brief Odczytuje zakładkę odpowiadającą klasie bieżącej aktywności.
 * @return Powiązana zakładka albo null dla ekranu podrzędnego.
 */
private fun AppCompatActivity.mainScreenTab(): MainTab? =
    MainTab.entries.firstOrNull { it.activityClass == javaClass }

/**
 * @brief Odczytuje zakładkę powrotu z intencji aktywności.
 * @return Zapamiętana zakładka lub CHATS w razie braku poprawnej wartości.
 */
private fun AppCompatActivity.returnScreenTab(): MainTab =
    MainTab.entries.getOrNull(intent.getIntExtra(TAB_RETURN, MainTab.CHATS.ordinal))
        ?: MainTab.CHATS

/**
 * @brief Przechodzi do wskazanej zakładki i ustawia kierunek animacji.
 * @param currentTab Zakładka powiązana z bieżącym ekranem.
 * @param targetTab Zakładka wybrana przez użytkownika.
 * @details Przy przejściu z ekranu podrzędnego, takiego jak Prywatność, zapamiętuje zakładkę nadrzędną jako cel powrotu.
 * Nakłada animację po ewentualnym zamknięciu poprzedniego ekranu, także przy ponownym użyciu aktywności przez FLAG_ACTIVITY_CLEAR_TOP.
 */
internal fun AppCompatActivity.openMainTab(currentTab: MainTab, targetTab: MainTab) {
    if (targetTab == currentTab || isFinishing) return
    val returnTab = if (mainScreenTab() == null) currentTab else returnScreenTab()
    startActivity(Intent(this, targetTab.activityClass).apply {
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        putExtra(TAB_ORIGIN, currentTab.ordinal)
        putExtra(TAB_RETURN, returnTab.ordinal)
    })
    if (currentTab != MainTab.CHATS) finish()
    applyPendingScreenAnimation(tabScreenAnimation(currentTab.ordinal, targetTab.ordinal))
}

/**
 * @brief Oblicza animację zamykania zakładki lub ekranu podrzędnego.
 * @return Animacja powrotu do zapamiętanej zakładki, animacja zamknięcia ekranu podrzędnego lub null dla CHATS.
 */
internal fun AppCompatActivity.closingScreenAnimation(): ScreenAnimation? {
    val tab = mainScreenTab()
    if (tab == MainTab.CHATS) return null
    return if (tab != null) {
        tabScreenAnimation(tab.ordinal, returnScreenTab().ordinal)
    } else {
        ScreenAnimation(R.anim.screen_hold, R.anim.popup_exit)
    }
}

/**
 * @brief Konfiguruje animacje otwierania i zamykania aktywności na Androidzie 14 lub nowszym.
 */
internal fun AppCompatActivity.configureScreenTransitions() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    val tab = mainScreenTab()
    val opening = when {
        tab == null -> ScreenAnimation(R.anim.popup_enter, R.anim.screen_hold)
        intent.hasExtra(TAB_ORIGIN) -> tabScreenAnimation(
            intent.getIntExtra(TAB_ORIGIN, tab.ordinal), tab.ordinal
        )
        else -> null
    }
    opening?.let {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, it.enter, it.exit)
    }
    closingScreenAnimation()?.let {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, it.enter, it.exit)
    }
}

/**
 * @brief Ustawia animację ostatniego przejścia, zastępując animację zamknięcia poprzedniej aktywności po kliknięciu zakładki.
 * @param animation Zasoby animacji wejścia i wyjścia.
 */
@Suppress("DEPRECATION")
internal fun AppCompatActivity.applyPendingScreenAnimation(animation: ScreenAnimation) {
    overridePendingTransition(animation.enter, animation.exit)
}