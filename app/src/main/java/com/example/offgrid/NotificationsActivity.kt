/**
 * @file offgrid/NotificationsActivity.kt
 * @brief Wyświetla ustawienia powiadomień o wiadomościach.
 */
package com.example.offgrid

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.offgrid.databinding.ActivityNotificationsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton

/**
 * @brief Obsługuje preferencje powiadomień, uprawnienie systemowe, dźwięk i wibracje.
 */
class NotificationsActivity : BaseActivity() {
    private lateinit var binding: ActivityNotificationsBinding
    /**
     * @brief Wskazuje, czy po powrocie z ustawień systemowych należy włączyć powiadomienia po uzyskaniu dostępu.
     */
    private var awaitingEnableFromSettings = false

    /**
     * @brief Odbiera wynik prośby o uprawnienie, zapisuje preferencję powiadomień i odświeża ekran.
     */
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            NotificationSettings.setEnabled(this, true)
            MessageNotifications.onPermissionResult(this, true)
        } else {
            NotificationSettings.setEnabled(this, false)
            MessageNotifications.onPermissionResult(this, false)
            showOpenSystemSettingsDialog()
        }
        updateUi()
    }

    /**
     * @brief Przywraca stan oczekiwania na dostęp i konfiguruje kontrolki ustawień powiadomień.
     * @param savedInstanceState Zapisany stan aktywności lub null, jeśli nie ma zapisanego stanu.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        awaitingEnableFromSettings = savedInstanceState?.getBoolean(STATE_AWAITING_ENABLE) == true
        binding = ActivityNotificationsBinding.inflate(layoutInflater)
        showOffGridScreen(binding.root)
        binding.notificationsBack.setOnClickListener { finish() }
        bindMainTabs(binding.bottomNavigation, MainTab.SETTINGS)
        binding.bottomNavigation.tabSettings.setOnClickListener { finish() }

        binding.notificationsMessagesSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked == isNotificationsActive()) return@setOnCheckedChangeListener
            if (checked) {
                enableNotifications()
            } else {
                NotificationSettings.setEnabled(this, false)
                MessageNotifications.cancelAll(this)
                MessageNotifications.syncBackgroundState(this, allowStartService = false)
            }
            updateUi()
        }

        binding.notificationsSounds.setOnClickListener {
            showSoundPicker()
        }

        binding.notificationsHapticsSwitch.setOnCheckedChangeListener { view, checked ->
            if (checked == NotificationSettings.isHapticsEnabled(this)) return@setOnCheckedChangeListener
            NotificationSettings.setHapticsEnabled(this, checked)
            if (checked) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            MessageNotifications.ensureChannels(this)
            updateUi()
        }

        binding.notificationsRevokeAccess.setOnClickListener {
            handleRevokeAccessClick()
        }
    }

    /**
     * @brief Zachowuje informację o oczekiwaniu na powrót z ustawień systemowych.
     * @param outState Pakiet, do którego zapisywany jest stan aktywności.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_AWAITING_ENABLE, awaitingEnableFromSettings)
        super.onSaveInstanceState(outState)
    }

    /**
     * @brief Po wznowieniu sprawdza dostęp systemowy, synchronizuje obsługę powiadomień w tle i odświeża ustawienia.
     */
    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized && !isFinishing) {
            if (!MessageNotifications.hasPermission(this)) {
                awaitingEnableFromSettings = false
                NotificationSettings.setEnabled(this, false)
                MessageNotifications.cancelAll(this)
                MessageNotifications.syncBackgroundState(this, allowStartService = false)
            } else {
                if (awaitingEnableFromSettings) {
                    awaitingEnableFromSettings = false
                    NotificationSettings.setEnabled(this, true)
                }
                MessageNotifications.syncBackgroundState(this, allowStartService = true)
            }
            updateUi()
        }
    }

    /**
     * @brief Zatrzymuje odsłuch dźwięku powiadomień po opuszczeniu ekranu.
     */
    override fun onStop() {
        NotificationSoundPlayer.stop()
        super.onStop()
    }

    /**
     * @brief Włącza powiadomienia po uzyskaniu uprawnienia systemowego.
     * @details W razie braku dostępu prosi o uprawnienie, jeśli system na to pozwala, lub kieruje do jego ustawień.
     */
    private fun enableNotifications() {
        if (MessageNotifications.hasPermission(this)) {
            NotificationSettings.setEnabled(this, true)
            MessageNotifications.syncBackgroundState(this, allowStartService = true)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val canAsk = !MessageNotifications.wasPermissionRequested(this) ||
                    ActivityCompat.shouldShowRequestPermissionRationale(
                        this,
                        Manifest.permission.POST_NOTIFICATIONS
                    )
            if (canAsk) {
                MessageNotifications.markPermissionRequested(this)
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        showOpenSystemSettingsDialog()
    }

    /**
     * @brief Wyświetla informację o braku dostępu lub umożliwia przejście do ustawień systemowych w celu jego cofnięcia.
     */
    private fun handleRevokeAccessClick() {
        if (!MessageNotifications.hasPermission(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.notifications_revoke_title)
                .setMessage(R.string.notifications_no_access_message)
                .setPositiveButton(R.string.action_ok, null)
                .show()
            return
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.notifications_revoke_title)
            .setMessage(R.string.notifications_revoke_message)
            .setNeutralButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.notifications_open_settings) { _, _ ->
                awaitingEnableFromSettings = false
                openAppNotificationSettings()
            }
            .show()
    }

    /**
     * @brief Proponuje przejście do ustawień Androida w celu przyznania dostępu do powiadomień.
     */
    private fun showOpenSystemSettingsDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.notifications_messages_title)
            .setMessage(R.string.notifications_permission_denied)
            .setNeutralButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.notifications_open_settings) { _, _ ->
                awaitingEnableFromSettings = true
                openAppNotificationSettings()
            }
            .show()
    }

    /**
     * @brief Otwiera ustawienia powiadomień aplikacji, a w razie niepowodzenia jej ogólne ustawienia systemowe.
     */
    private fun openAppNotificationSettings() {
        val notificationSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        val opened = runCatching { startActivity(notificationSettings) }.isSuccess
        if (!opened) {
            val detailsSettings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            runCatching { startActivity(detailsSettings) }
        }
    }

    /**
     * @brief Sprawdza, czy powiadomienia mogą być wyświetlane.
     * @return true, jeśli preferencja konta jest włączona i system przyznaje dostęp do powiadomień.
     */
    private fun isNotificationsActive(): Boolean =
        NotificationSettings.isEnabled(this) && MessageNotifications.hasPermission(this)

    /**
     * @brief Aktualizuje wskazania przełączników, nazwę dźwięku i stan dostępu systemowego.
     */
    private fun updateUi() {
        updateNotificationsSwitch()
        updateSoundValue()
        updateHapticsSwitch()
        updateRevokeAccessValue()
    }

    /**
     * @brief Ustawia przełącznik i etykietę zgodnie z bieżącym stanem powiadomień.
     */
    private fun updateNotificationsSwitch() {
        val enabled = isNotificationsActive()
        binding.notificationsMessagesSwitch.isChecked = enabled
        binding.notificationsMessagesValue.setText(
            if (enabled) R.string.notifications_on else R.string.notifications_off
        )
    }

    /**
     * @brief Wyświetla nazwę wybranego dźwięku z osobną etykietą dla trybu cichego z wibracjami.
     */
    private fun updateSoundValue() {
        val sound = NotificationSettings.getSound(this)
        val hapticsEnabled = NotificationSettings.isHapticsEnabled(this)
        if (sound == NotificationSound.SILENT && hapticsEnabled) {
            binding.notificationsSoundsValue.setText(R.string.notifications_sound_silent_with_haptics)
        } else {
            binding.notificationsSoundsValue.setText(sound.labelRes)
        }
    }

    /**
     * @brief Synchronizuje przełącznik i etykietę wibracji z preferencją konta.
     */
    private fun updateHapticsSwitch() {
        val enabled = NotificationSettings.isHapticsEnabled(this)
        binding.notificationsHapticsSwitch.isChecked = enabled
        binding.notificationsHapticsValue.setText(
            if (enabled) R.string.notifications_on else R.string.notifications_off
        )
    }

    /**
     * @brief Wyświetla aktualny stan uprawnienia systemowego do powiadomień.
     */
    private fun updateRevokeAccessValue() {
        val hasAccess = MessageNotifications.hasPermission(this)
        binding.notificationsRevokeValue.setText(
            if (hasAccess) R.string.notifications_access_allowed else R.string.notifications_access_none
        )
    }

    /**
     * @brief Wyświetla listę dźwięków z możliwością odsłuchu.
     * @details Po zatwierdzeniu zapisuje wybrany dźwięk, aktualizuje kanały powiadomień i zmienia etykietę na ekranie.
     */
    private fun showSoundPicker() {
        val sounds = NotificationSound.entries
        var selectedIndex = sounds.indexOf(NotificationSettings.getSound(this)).coerceAtLeast(0)
        val hapticsEnabled = NotificationSettings.isHapticsEnabled(this)

        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val ripple = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        val textColor = ContextCompat.getColor(this, R.color.offgrid_text)
        val secondaryColor = ContextCompat.getColor(this, R.color.offgrid_text_secondary)

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }

        val radioButtons = mutableListOf<MaterialRadioButton>()
        var silentHapticsHint: TextView? = null

        sounds.forEachIndexed { index, sound ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(40)
                setPadding(dp(20), dp(2), dp(24), dp(2))
                isClickable = true
                isFocusable = true
                if (ripple.resourceId != 0) setBackgroundResource(ripple.resourceId)
            }

            val radio = MaterialRadioButton(this).apply {
                isChecked = index == selectedIndex
                isClickable = false
                isFocusable = false
                minWidth = 0
                minHeight = 0
                minimumWidth = 0
                minimumHeight = 0
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            radioButtons.add(radio)
            row.addView(
                radio,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )

            val label = TextView(this).apply {
                setText(sound.labelRes)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(textColor)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

            if (sound == NotificationSound.SILENT) {
                row.addView(
                    label,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginStart = dp(12) }
                )

                val hint = TextView(this).apply {
                    setText(R.string.notifications_silent_haptics_hint)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(secondaryColor)
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    visibility = if (index == selectedIndex && hapticsEnabled) {
                        View.VISIBLE
                    } else {
                        View.GONE
                    }
                }
                silentHapticsHint = hint
                row.addView(
                    hint,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = dp(12)
                    }
                )
            } else {
                row.addView(
                    label,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = dp(12)
                    }
                )
            }

            row.setOnClickListener {
                selectedIndex = index
                radioButtons.forEachIndexed { i, button ->
                    button.isChecked = i == index
                }
                NotificationSoundPlayer.playPreview(this, sound)
                silentHapticsHint?.visibility =
                    if (sound == NotificationSound.SILENT && hapticsEnabled) {
                        View.VISIBLE
                    } else {
                        View.GONE
                    }
            }

            listContainer.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val container = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(
                listContainer,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.notifications_sounds_dialog_title)
            .setView(container)
            .setNeutralButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.notifications_sound_save) { _, _ ->
                NotificationSettings.setSound(this, sounds[selectedIndex])
                MessageNotifications.ensureChannels(this)
                updateSoundValue()
            }
            .create()

        dialog.setOnDismissListener {
            NotificationSoundPlayer.stop()
        }
        dialog.show()
    }

    companion object {
        private const val STATE_AWAITING_ENABLE = "awaiting_enable_from_settings"
    }
}