package com.example.offgrid

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.example.offgrid.databinding.ActivityNotificationsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class NotificationsActivity : BaseActivity() {
    private lateinit var binding: ActivityNotificationsBinding

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            NotificationSettings.setEnabled(this, true)
        } else {
            NotificationSettings.setEnabled(this, false)
            Toast.makeText(this, R.string.notifications_permission_denied, Toast.LENGTH_LONG).show()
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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !MessageNotifications.hasPermission(this)
                ) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    NotificationSettings.setEnabled(this, true)
                }
            } else {
                NotificationSettings.setEnabled(this, false)
                MessageNotifications.cancelAll(this)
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
        }
    }

    override fun onStop() {
        NotificationSoundPlayer.stop()
        super.onStop()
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
