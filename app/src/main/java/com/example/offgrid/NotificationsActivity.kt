package com.example.offgrid

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.app.ActivityCompat
import com.example.offgrid.databinding.ActivityNotificationsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class NotificationsActivity : BaseActivity() {
    private lateinit var binding: ActivityNotificationsBinding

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
        updateNotificationsSwitch()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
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
            updateNotificationsSwitch()
        }

        binding.notificationsSounds.setOnClickListener {
            showSoundPicker()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized && !isFinishing) {
            updateNotificationsSwitch()
            updateSoundValue()
            MessageNotifications.syncBackgroundState(this, allowStartService = true)
        }
    }

    override fun onStop() {
        NotificationSoundPlayer.stop()
        super.onStop()
    }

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

    private fun showOpenSystemSettingsDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.notifications_messages_title)
            .setMessage(R.string.notifications_permission_denied)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.notifications_open_settings) { _, _ ->
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }
                runCatching { startActivity(intent) }
            }
            .show()
    }

    private fun isNotificationsActive(): Boolean =
        NotificationSettings.isEnabled(this) && MessageNotifications.hasPermission(this)

    private fun updateNotificationsSwitch() {
        val enabled = isNotificationsActive()
        binding.notificationsMessagesSwitch.isChecked = enabled
        binding.notificationsMessagesValue.setText(
            if (enabled) R.string.notifications_on else R.string.notifications_off
        )
    }

    private fun updateSoundValue() {
        val sound = NotificationSettings.getSound(this)
        binding.notificationsSoundsValue.setText(sound.labelRes)
    }

    private fun showSoundPicker() {
        val sounds = NotificationSound.entries
        val labels = sounds.map { getString(it.labelRes) }.toTypedArray()
        var selectedIndex = sounds.indexOf(NotificationSettings.getSound(this)).coerceAtLeast(0)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.notifications_sounds_dialog_title)
            .setSingleChoiceItems(labels, selectedIndex) { _, which ->
                selectedIndex = which
                NotificationSoundPlayer.playPreview(this, sounds[which])
            }
            .setNeutralButton(R.string.notifications_sound_preview, null)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.notifications_sound_save) { _, _ ->
                NotificationSettings.setSound(this, sounds[selectedIndex])
                updateSoundValue()
            }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                NotificationSoundPlayer.playPreview(this, sounds[selectedIndex])
            }
        }
        dialog.setOnDismissListener {
            NotificationSoundPlayer.stop()
        }
        dialog.show()
    }
}
