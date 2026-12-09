/**
 * @file offgrid/ScreenInsets.kt
 * @brief Dopasowuje ekrany OffGrid do pasków systemowych i klawiatury.
 */
package com.example.offgrid

import android.graphics.Color
import android.view.View
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * @brief Włącza tryb edge-to-edge, ustawia widok ekranu i konfiguruje obsługę odstępów systemowych.
 * @param root Główny widok ekranu.
 */
internal fun AppCompatActivity.showOffGridScreen(root: View) {
    enableEdgeToEdge()
    setContentView(root)
    applyScreenInsets(root)
}

/**
 * @brief Dodaje odstępy wynikające z obecności pasków systemowych lub klawiatury ekranowej.
 * @param root Widok, którego początkowy padding stanowi podstawę kolejnych przeliczeń.
 */
internal fun applyScreenInsets(root: View) {
    val left = root.paddingLeft
    val top = root.paddingTop
    val right = root.paddingRight
    val bottom = root.paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
        val insets = windowInsets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
        )
        view.setPadding(
            left + insets.left, top + insets.top,
            right + insets.right, bottom + insets.bottom
        )
        windowInsets
    }
}