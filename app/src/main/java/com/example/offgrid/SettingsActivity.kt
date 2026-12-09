/**
 * @file offgrid/SettingsActivity.kt
 * @brief Wyświetla główny ekran ustawień oraz informacje o koncie.
 */
package com.example.offgrid

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import com.example.offgrid.databinding.ActivitySettingsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth

/**
 * @brief Obsługuje ustawienia wyglądu, nawigację do ustawień szczegółowych i wylogowanie.
 */
class SettingsActivity : BaseActivity() {
    private lateinit var binding: ActivitySettingsBinding
    private val auth by lazy { FirebaseAuth.getInstance() }
    /**
     * @brief Aktualizuje nazwę, adres e-mail i literę awatara na podstawie bieżącego stanu konta Firebase.
     */
    private val accountListener = FirebaseAuth.AuthStateListener { firebase ->
        val user = firebase.currentUser
        val email = user?.email.orEmpty()
        val name = user?.displayName?.takeIf { it.isNotBlank() }
        val profile = binding.settingsScreen

        profile.settingsProfileName.text = when {
            user == null -> getString(R.string.settings_account_signed_out)
            name != null -> name
            else -> "Name not set"
        }

        profile.settingsProfileEmail.text = email
        profile.settingsProfileEmail.visibility =
            if (email.isBlank()) View.GONE else View.VISIBLE

        profile.settingsProfileAvatar.text =
            (name ?: email).firstOrNull()?.uppercase() ?: "?"
    }

    /**
     * @brief Rejestruje nasłuch zmian stanu konta, gdy ekran ustawień jest aktywny.
     */
    override fun onStart() {
        super.onStart()
        if (!isFinishing) auth.addAuthStateListener(accountListener)
    }

    /**
     * @brief Wyrejestrowuje nasłuch zmian stanu konta przy opuszczaniu ekranu.
     */
    override fun onStop() {
        auth.removeAuthStateListener(accountListener)
        super.onStop()
    }

    /**
     * @brief Konfiguruje widok ustawień, wybór motywu oraz akcje związane z nawigacją i kontem.
     * @param savedInstanceState Zapisany stan aktywności lub null, jeśli nie ma zapisanego stanu.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        showOffGridScreen(binding.root)
        bindMainTabs(binding.settingsScreen.bottomNavigation, MainTab.SETTINGS)

        val screen = binding.settingsScreen
        screen.settingsPrivacy.setOnClickListener {
            startActivity(Intent(this, PrivacyActivity::class.java))
        }
        screen.settingsNotifications.setOnClickListener {
            startActivity(Intent(this, NotificationsActivity::class.java))
        }
        screen.settingsHelp.setOnClickListener {
            showSettingsInfo(
                R.string.settings_help_title,
                getString(R.string.settings_help_message)
            )
        }
        screen.settingsAbout.setOnClickListener {
            @Suppress("DEPRECATION")
            val versionName = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

            showSettingsInfo(
                R.string.settings_about_title,
                getString(R.string.settings_about_message, getString(R.string.app_name), versionName)
            )
        }
        val app = application as OffGridApplication
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK

        val options = arrayOf(
            getString(R.string.appearance_light),
            getString(R.string.appearance_dark),
            getString(R.string.appearance_automatic)
        )

        var selected = when {
            app.isAutomaticTheme -> 2
            nightMode == Configuration.UI_MODE_NIGHT_YES -> 1
            else -> 0
        }

        screen.settingsThemeValue.text = options[selected]

        screen.settingsAppearance.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.appearance_title)
                .setSingleChoiceItems(options, selected) { dialog, which ->
                    dialog.dismiss()
                    selected = which
                    screen.settingsThemeValue.text = options[which]

                    if (which == 2) {
                        app.saveAutomaticTheme()
                    } else {
                        OffGridApplication.saveTheme(this, dark = which == 1)
                    }
                }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
        }

        binding.settingsScreen.btnLogin.setOnClickListener {
            startActivity(Intent(this, LoginActivity::class.java).putExtra(DEVELOPER_SCREEN, true))
        }
        binding.settingsScreen.btnRegister.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java).putExtra(DEVELOPER_SCREEN, true))
        }
        binding.settingsScreen.settingsBack.setOnClickListener { finish() }
        binding.settingsScreen.settingsLogout.setOnClickListener {
            auth.signOut()
            AppLock.lock()
            openLogin()
        }
    }

    /**
     * @brief Wyświetla okno informacji w ustawieniach.
     * @param titleRes Identyfikator zasobu tekstowego tytułu.
     * @param message Tekst komunikatu.
     */
    private fun showSettingsInfo(titleRes: Int, message: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setMessage(message)
            .setPositiveButton(R.string.action_ok, null)
            .show()
    }
}