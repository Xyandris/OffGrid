/**
 * @file offgrid/BaseActivity.kt
 * @brief Bazowa aktywność aplikacji OffGrid egzekwująca logowanie, blokadę ekranu i ochronę zawartości.
 * @details Nadzoruje obecność sesji Firebase, ustawia flagę `FLAG_SECURE` dla zablokowanych kont
 * oraz przekierowuje użytkownika do `LoginActivity` lub `LockActivity` w razie potrzeby.
 */
package com.example.offgrid

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth

/**
 * @brief Bazowa klasa dla aktywności wymagających wspólnej obsługi sesji i zabezpieczeń okna.
 */
open class BaseActivity : AppCompatActivity() {
    /**
     * @brief Określa, czy aktywność wymaga aktywnej sesji zalogowanego użytkownika.
     */
    protected open val requiresLogin = true

    /**
     * @brief Inicjalizuje aktywność i przekierowuje niezalogowanego użytkownika do ekranu logowania.
     * @param savedInstanceState Zapisany stan instancji aktywności lub `null`.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureScreenTransitions()
        if (requiresLogin && FirebaseAuth.getInstance().currentUser == null) openLogin()
    }

    /**
     * @brief Weryfikuje uwierzytelnienie użytkownika, blokadę aplikacji oraz widoczność interfejsu po wznowieniu.
     * @details Ustawia lub usuwa flagę `FLAG_SECURE`, ukrywa widok `android.R.id.content` podczas
     * przekierowania do `LoginActivity` lub `LockActivity`, a po odblokowaniu przywraca jego widoczność.
     */
    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        val content = findViewById<View>(android.R.id.content)
        if (requiresLogin && FirebaseAuth.getInstance().currentUser == null) {
            content.visibility = View.INVISIBLE
            openLogin()
            return
        }
        updateContentProtection()

        if (!enforceAppLock()) content.visibility = View.VISIBLE
    }

    /** Applies the privacy settings without changing whether authentication is required. */
    internal fun updateContentProtection() {
        if (AppLock.protectsContent(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    /** Also called immediately from the motion listener, not only onResume. */
    internal fun enforceAppLock(): Boolean {
        if (!AppLock.isLocked(this) || isFinishing || isDestroyed) return false
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        findViewById<View>(android.R.id.content).visibility = View.INVISIBLE
        if (deferLockScreenForAuthentication()) return true
        onAppLockRequired()
        startActivity(Intent(this, LockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
        return true
    }

    /** A screen already verifying device credentials can keep its content hidden until the result. */
    protected open fun deferLockScreenForAuthentication(): Boolean = false

    /** Gives a screen a chance to close any in-progress authentication or UI. */
    protected open fun onAppLockRequired() = Unit

    protected fun restoreContentAfterAuthentication() {
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) &&
            !isFinishing && !isDestroyed && !enforceAppLock()) {
            findViewById<View>(android.R.id.content).visibility = View.VISIBLE
        }
    }

    /**
     * @brief Zachowuje animację powrotu także na Androidzie starszym niż API 34.
     */
    override fun finish() {
        val animation = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            closingScreenAnimation()
        } else null
        super.finish()
        animation?.let { applyPendingScreenAnimation(it) }
    }

    /**
     * @brief Zabezpiecza podgląd aktywności w przełączniku zadań przy włączonej blokadzie aplikacji.
     * @details Dodaje flagę `FLAG_SECURE` i ukrywa główny widok zawartości przed wstrzymaniem aktywności.
     */
    override fun onPause() {
        if (AppLock.protectsContent(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            findViewById<View>(android.R.id.content).visibility = View.INVISIBLE
        }
        super.onPause()
    }
}
