/**
 * @file offgrid/DeviceAuthentication.kt
 * @brief Obsługuje uwierzytelnianie za pomocą zabezpieczeń urządzenia.
 */
package com.example.offgrid

import android.app.KeyguardManager
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.auth.FirebaseAuth

/**
 * @brief Przechowuje stan próby uwierzytelnienia pomimo zmian konfiguracji aktywności.
 */
internal class AuthenticationState : ViewModel() {
    /**
     * @brief Wskazuje, czy trwa próba uwierzytelnienia.
     */
    var running = false
    /**
     * @brief Wskazuje, czy podczas bieżącego otwarcia ekranu podjęto już próbę uwierzytelnienia.
     */
    var hasAttempted = false
    var attemptedUserId: String? = null
}

/**
 * @brief Uruchamia systemowe uwierzytelnianie biometrią lub kodem, wzorem albo hasłem urządzenia.
 * @param activity Aktywność wyświetlająca systemowy dialog.
 * @param onSuccess Wywołanie zwrotne po udanym uwierzytelnieniu, gdy aktywność jest co najmniej w stanie STARTED.
 * @param onMessage Wywołanie zwrotne przekazujące komunikat do wyświetlenia.
 */
internal class DeviceAuthentication(
    private val activity: AppCompatActivity,
    private val onSuccess: () -> Unit,
    private val onMessage: (CharSequence) -> Unit
) {
    private val keyguard = activity.getSystemService(KeyguardManager::class.java)
    private val state = ViewModelProvider(activity)[AuthenticationState::class.java]
    /**
     * @brief Wskazuje, czy odnotowano już próbę uwierzytelnienia.
     */
    val hasAttempted: Boolean get() = state.hasAttempted
    val isRunning: Boolean get() = state.running

    fun cancel() {
        if (state.running) prompt.cancelAuthentication()
    }
    /**
     * @brief Wskazuje, czy system zgłasza skonfigurowaną bezpieczną blokadę urządzenia.
     */
    val hasDeviceLock: Boolean get() = keyguard?.isDeviceSecure == true

    private val prompt = BiometricPrompt(
        activity, ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                state.running = false
                state.hasAttempted = true
                if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                    state.attemptedUserId == FirebaseAuth.getInstance().currentUser?.uid) {
                    onSuccess()
                } else {
                    state.hasAttempted = false
                    onMessage(activity.getString(R.string.authentication_cancelled))
                }
            }

            override fun onAuthenticationFailed() {
                onMessage(activity.getString(R.string.authentication_not_recognized))
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                state.running = false
                state.hasAttempted = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                val message = when (errorCode) {
                    BiometricPrompt.ERROR_CANCELED,
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> R.string.authentication_cancelled
                    BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> R.string.biometrics_device_lock_required
                    BiometricPrompt.ERROR_LOCKOUT,
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> R.string.authentication_locked_out
                    else -> R.string.authentication_unavailable
                }
                onMessage(activity.getString(message))
            }
        }
    )

    /**
     * @brief Rozpoczyna uwierzytelnianie, gdy aktywność jest wznowiona i żadna próba nie trwa.
     * @details Jeśli urządzenie nie ma bezpiecznej blokady, przekazuje komunikat przez onMessage.
     */
    fun authenticate() {
        if (state.running || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        state.hasAttempted = true
        if (!hasDeviceLock) {
            onMessage(activity.getString(R.string.biometrics_device_lock_required))
            return
        }
        state.attemptedUserId = FirebaseAuth.getInstance().currentUser?.uid
        state.running = true
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.authentication_title))
            .setSubtitle(activity.getString(R.string.authentication_subtitle))
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build())
    }

    /**
     * @brief Zeruje informację o próbie przed kolejnym otwarciem ekranu, o ile uwierzytelnianie już się zakończyło.
     */
    fun prepareForNextOpen() {
        if (!state.running) state.hasAttempted = false
    }
}