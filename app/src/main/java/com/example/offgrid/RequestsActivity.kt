/**
 * @file offgrid/RequestsActivity.kt
 * @brief Wyświetla główną zakładkę próśb.
 */
package com.example.offgrid

import android.os.Bundle
import com.example.offgrid.databinding.ActivityRequestsBinding

/**
 * @brief Aktywność zakładki próśb z dolnym paskiem nawigacji.
 */
class RequestsActivity : BaseActivity() {
    /**
     * @brief Przygotowuje widok próśb i podłącza dolny pasek nawigacji oraz przycisk powrotu.
     * @param savedInstanceState Zapisany stan aktywności lub null, jeśli nie ma zapisanego stanu.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        val binding = ActivityRequestsBinding.inflate(layoutInflater)
        showOffGridScreen(binding.root)
        bindMainTabs(binding.requestsScreen.bottomNavigation, MainTab.REQUESTS)
        binding.requestsScreen.requestsBack.setOnClickListener { finish() }
    }
}