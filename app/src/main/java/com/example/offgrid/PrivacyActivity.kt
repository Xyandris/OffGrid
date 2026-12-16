/**
 * @file offgrid/PrivacyActivity.kt
 * @brief Wyświetla ustawienia prywatności i blokady aplikacji.
 */
package com.example.offgrid

import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.auth.FirebaseAuth
import com.example.offgrid.databinding.ActivityPrivacyBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal enum class PrivacyAuthenticationAction {
    ENABLE_BIOMETRICS, ENABLE_THEFT_PROTECTION, DISABLE_THEFT_PROTECTION
}

/** Retain the requested change while the system authentication dialog survives rotation. */
internal class PrivacyAuthenticationState : ViewModel() {
    var pendingAction: PrivacyAuthenticationAction? = null
}

/**
 * @brief Wyświetla informacje o prywatności i umożliwia zmianę ustawienia blokady aplikacji.
 */
class PrivacyActivity : BaseActivity() {
    private lateinit var binding: ActivityPrivacyBinding
    private lateinit var authentication: DeviceAuthentication
    private val authenticationState by lazy {
        ViewModelProvider(this)[PrivacyAuthenticationState::class.java]
    }
    private val offGridApplication get() = application as OffGridApplication
    private var updatingSettings = false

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

        authentication = DeviceAuthentication(
            this,
            onSuccess = {
                val action = authenticationState.pendingAction
                authenticationState.pendingAction = null

                // A settings prompt can finish an ordinary background lock, but never a theft lock.
                // Some Android versions pause OffGrid while the device credential screen is shown.
                if (action != null && !TheftProtectionSettings.requiresAuthentication(this)) {
                    AppLock.unlock(this)
                }
                if (!AppLock.isLocked(this) && FirebaseAuth.getInstance().currentUser != null) {
                    when (action) {
                        PrivacyAuthenticationAction.ENABLE_BIOMETRICS -> AppLock.setEnabled(this, true)
                        PrivacyAuthenticationAction.ENABLE_THEFT_PROTECTION ->
                            TheftProtectionSettings.setEnabled(this, true)
                        PrivacyAuthenticationAction.DISABLE_THEFT_PROTECTION ->
                            TheftProtectionSettings.setEnabled(this, false)
                        null -> Unit
                    }
                }
                offGridApplication.updateTheftProtection()
                updatePrivacySettings()
                if (action != null) restoreContentAfterAuthentication()
            },
            onMessage = {
                val completed = !authentication.isRunning
                val wasPending = authenticationState.pendingAction != null
                if (completed) authenticationState.pendingAction = null
                Toast.makeText(this, it, Toast.LENGTH_SHORT).show()
                updatePrivacySettings()
                if (completed && wasPending) restoreContentAfterAuthentication()
            }
        )

        binding.privacyBiometricsSwitch.setOnCheckedChangeListener { _, checked ->
            if (updatingSettings || checked == AppLock.isEnabled(this)) return@setOnCheckedChangeListener
            if (checked) {
                requestAuthentication(PrivacyAuthenticationAction.ENABLE_BIOMETRICS)
            } else if (!AppLock.isLocked(this)) {
                AppLock.setEnabled(this, false)
            }
            updatePrivacySettings()
        }

        binding.privacyTheftProtectionSwitch.setOnCheckedChangeListener { _, checked ->
            if (updatingSettings || checked == TheftProtectionSettings.isEnabled(this)) {
                return@setOnCheckedChangeListener
            }
            if (!checked || offGridApplication.hasAccelerometer) {
                requestAuthentication(
                    if (checked) PrivacyAuthenticationAction.ENABLE_THEFT_PROTECTION
                    else PrivacyAuthenticationAction.DISABLE_THEFT_PROTECTION
                )
            }
            updatePrivacySettings()
        }
        updatePrivacySettings()
    }

    private fun requestAuthentication(action: PrivacyAuthenticationAction) {
        if (authentication.isRunning || AppLock.isLocked(this) ||
            FirebaseAuth.getInstance().currentUser == null) return
        authenticationState.pendingAction = action
        authentication.authenticate()
        if (!authentication.isRunning) authenticationState.pendingAction = null
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized && !isFinishing) updatePrivacySettings()
    }

    override fun deferLockScreenForAuthentication(): Boolean =
        !TheftProtectionSettings.requiresAuthentication(this) &&
            ::authentication.isInitialized && authentication.isRunning &&
            authenticationState.pendingAction != null

    override fun onAppLockRequired() {
        // Do not stack a settings prompt on top of the existing LockActivity prompt.
        authenticationState.pendingAction = null
        if (::authentication.isInitialized) authentication.cancel()
    }

    /** Keep both switches in sync with saved state, including canceled authentication. */
    private fun updatePrivacySettings() {
        val biometrics = AppLock.isEnabled(this)
        val theftProtection = TheftProtectionSettings.isEnabled(this)
        val busy = authenticationState.pendingAction != null || authentication.isRunning
        val canChange = !busy && !AppLock.isLocked(this) &&
            FirebaseAuth.getInstance().currentUser != null

        updatingSettings = true
        binding.privacyBiometricsSwitch.isChecked = biometrics
        binding.privacyBiometricsSwitch.isEnabled = canChange
        binding.privacyBiometricsValue.setText(
            if (biometrics) R.string.biometrics_on else R.string.biometrics_off
        )

        binding.privacyTheftProtectionSwitch.isChecked = theftProtection
        binding.privacyTheftProtectionSwitch.isEnabled =
            canChange && (offGridApplication.hasAccelerometer || theftProtection)
        binding.privacyTheftProtectionValue.setText(
            when {
                !offGridApplication.hasAccelerometer -> R.string.theft_protection_no_sensor
                theftProtection && !offGridApplication.isTheftMonitoring &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    !AppLock.isLocked(this) -> R.string.theft_protection_not_monitoring
                else -> R.string.theft_protection_description
            }
        )
        updatingSettings = false
        updateContentProtection()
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