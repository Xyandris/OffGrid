/**
 * @file offgrid/LockActivity.kt
 * @brief Wyświetla ekran blokady aplikacji i obsługuje jej odblokowanie.
 */
package com.example.offgrid

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import com.example.offgrid.databinding.ActivityLockBinding
import com.google.firebase.auth.FirebaseAuth

/**
 * @brief Zasłania aplikację do czasu uwierzytelnienia użytkownika przy użyciu zabezpieczeń urządzenia.
 */
class LockActivity : AppCompatActivity() {
    private lateinit var authentication: DeviceAuthentication

    /**
     * @brief Sprawdza sesję i stan blokady oraz przygotowuje chroniony ekran uwierzytelniania.
     * @param savedInstanceState Zapisany stan aktywności lub null, jeśli nie ma zapisanego stanu.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (FirebaseAuth.getInstance().currentUser == null) {
            openLogin()
            return
        }
        if (!AppLock.isLocked(this)) {
            finish()
            return
        }

        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val binding = ActivityLockBinding.inflate(layoutInflater)
        showOffGridScreen(binding.root)
        if (TheftProtectionSettings.requiresAuthentication(this)) {
            binding.lockDescription.setText(R.string.theft_protection_lock_description)
        }
        authentication = DeviceAuthentication(this,
            onSuccess = {
                AppLock.unlockAfterDeviceAuthentication(this)
                if (!AppLock.isLocked(this)) finish()
            },
            onMessage = { binding.lockStatus.text = it }
        )
        binding.lockRetry.setOnClickListener { authentication.authenticate() }
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
    }

    /**
     * @brief Po powrocie na ekran ponownie sprawdza sesję i blokadę, a w razie potrzeby uruchamia pierwszą próbę uwierzytelnienia.
     */
    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        if (FirebaseAuth.getInstance().currentUser == null) {
            openLogin()
        } else if (!AppLock.isLocked(this)) {
            finish()
        } else if (::authentication.isInitialized && !authentication.hasAttempted) {
            window.decorView.post {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    !isFinishing && !authentication.hasAttempted) {
                    authentication.authenticate()
                }
            }
        }
    }

    /**
     * @brief Przy opuszczaniu ekranu przygotowuje uwierzytelnianie na kolejne otwarcie, z pominięciem zmian konfiguracji.
     */
    override fun onStop() {
        if (!isChangingConfigurations && ::authentication.isInitialized) {
            authentication.prepareForNextOpen()
        }
        super.onStop()
    }
}