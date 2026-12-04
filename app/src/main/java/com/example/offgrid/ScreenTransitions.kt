package com.example.offgrid

import android.app.Activity
import android.content.Intent
import android.os.Build
import androidx.appcompat.app.AppCompatActivity

private const val TAB_ORIGIN = "com.example.offgrid.navigation.origin_tab"
private const val TAB_RETURN = "com.example.offgrid.navigation.return_tab"

internal data class ScreenAnimation(val enter: Int, val exit: Int)

// Kolejność MainTab odpowiada kolejności przycisków od lewej do prawej.
internal fun tabScreenAnimation(from: Int, to: Int): ScreenAnimation = when {
    to > from -> ScreenAnimation(R.anim.tab_enter_from_right, R.anim.tab_exit_to_left)
    to < from -> ScreenAnimation(R.anim.tab_enter_from_left, R.anim.tab_exit_to_right)
    else -> ScreenAnimation(R.anim.screen_hold, R.anim.screen_hold)
}

private fun AppCompatActivity.mainScreenTab(): MainTab? =
    MainTab.entries.firstOrNull { it.activityClass == javaClass }

private fun AppCompatActivity.returnScreenTab(): MainTab =
    MainTab.entries.getOrNull(intent.getIntExtra(TAB_RETURN, MainTab.CHATS.ordinal))
        ?: MainTab.CHATS

internal fun AppCompatActivity.openMainTab(currentTab: MainTab, targetTab: MainTab) {
    if (targetTab == currentTab || isFinishing) return
    // Gdy nawigujemy z Privacy, Settings pozostaje pod nową zakładką.
    val returnTab = if (mainScreenTab() == null) currentTab else returnScreenTab()
    startActivity(Intent(this, targetTab.activityClass).apply {
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        putExtra(TAB_ORIGIN, currentTab.ordinal)
        putExtra(TAB_RETURN, returnTab.ordinal)
    })
    if (currentTab != MainTab.CHATS) finish()
    // Po finish(): także CLEAR_TOP i ponowne użycie zakładki mają wybrany kierunek.
    applyPendingScreenAnimation(tabScreenAnimation(currentTab.ordinal, targetTab.ordinal))
}

internal fun AppCompatActivity.closingScreenAnimation(): ScreenAnimation? {
    val tab = mainScreenTab()
    if (tab == MainTab.CHATS) return null
    return if (tab != null) {
        tabScreenAnimation(tab.ordinal, returnScreenTab().ordinal)
    } else {
        ScreenAnimation(R.anim.screen_hold, R.anim.popup_exit)
    }
}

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

// Jawne kliknięcie zakładki musi zastąpić również animację zamykania poprzedniej.
@Suppress("DEPRECATION")
internal fun AppCompatActivity.applyPendingScreenAnimation(animation: ScreenAnimation) {
    overridePendingTransition(animation.enter, animation.exit)
}
