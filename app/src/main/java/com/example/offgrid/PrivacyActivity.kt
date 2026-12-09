/**
 * @file offgrid/PrivacyActivity.kt
 * @brief Wyświetla ustawienia prywatności i blokady aplikacji.
 */
package com.example.offgrid

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import com.example.offgrid.databinding.ActivityPrivacyBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * @brief Wyświetla informacje o prywatności i umożliwia zmianę ustawienia blokady aplikacji.
 */
class PrivacyActivity : BaseActivity() {
    private lateinit var binding: ActivityPrivacyBinding

    /**
     * @brief Inicjalizuje ekran i wymaga uwierzytelnienia przy włączaniu blokady aplikacji.
     * @param savedInstanceState Zapisany stan aktywności lub null, jeśli nie ma zapisanego stanu.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        binding = ActivityPrivacyBinding.inflate(layoutInflater)
        showOffGridScreen(binding.root)
        binding.privacyBack.setOnClickListener { finish() }
        bindMainTabs(binding.bottomNavigation, MainTab.SETTINGS)
        binding.bottomNavigation.tabSettings.setOnClickListener { finish() }
        binding.privacyLastSeen.setOnClickListener {
            showPrivacyInfo(R.string.privacy_last_seen_title, R.string.privacy_last_seen_message)
        }
        binding.privacyReadReceipts.setOnClickListener {
            showPrivacyInfo(R.string.privacy_read_receipts_title, R.string.privacy_read_receipts_message)
        }

        val authentication = DeviceAuthentication(
            this,
            onSuccess = {
                AppLock.setEnabled(this, true)
                updateBiometrics()
            },
            onMessage = { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        )
        binding.privacyBiometricsSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked == AppLock.isEnabled(this)) return@setOnCheckedChangeListener
            if (checked) {
                authentication.authenticate()
            } else {
                AppLock.setEnabled(this, false)
            }
            updateBiometrics()
        }
    }

    /**
     * @brief Po wznowieniu synchronizuje widok z aktualnym stanem blokady aplikacji.
     */
    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized && !isFinishing) updateBiometrics()
    }

    /**
     * @brief Aktualizuje przełącznik, etykietę i flagę FLAG_SECURE zgodnie z ustawieniem blokady.
     */
    private fun updateBiometrics() {
        val enabled = AppLock.isEnabled(this)
        val screen = binding
        screen.privacyBiometricsSwitch.isChecked = enabled
        screen.privacyBiometricsValue.setText(
            if (enabled) R.string.biometrics_on else R.string.biometrics_off
        )

        val secure = WindowManager.LayoutParams.FLAG_SECURE
        window.setFlags(if (enabled) secure else 0, secure)
    }

    /**
     * @brief Wyświetla dialog z informacją o wybranej opcji prywatności.
     * @param titleRes Identyfikator zasobu tekstowego tytułu.
     * @param messageRes Identyfikator zasobu tekstowego wiadomości.
     */
    private fun showPrivacyInfo(titleRes: Int, messageRes: Int) {
        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setMessage(messageRes)
            .setPositiveButton(R.string.action_ok, null)
            .show()
    }
}