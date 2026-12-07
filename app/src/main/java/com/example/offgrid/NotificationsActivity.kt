package com.example.offgrid

import android.os.Bundle
import com.example.offgrid.databinding.ActivityNotificationsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class NotificationsActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        val binding = ActivityNotificationsBinding.inflate(layoutInflater)
        showOffGridScreen(binding.root)
        binding.notificationsBack.setOnClickListener { finish() }
        bindMainTabs(binding.bottomNavigation, MainTab.SETTINGS)
        binding.bottomNavigation.tabSettings.setOnClickListener { finish() }
        binding.notificationsMessages.setOnClickListener {
            showNotificationInfo(R.string.notifications_messages_title, R.string.notifications_messages_message)
        }
        binding.notificationsSounds.setOnClickListener {
            showNotificationInfo(R.string.notifications_sounds_title, R.string.notifications_sounds_message)
        }
    }

    private fun showNotificationInfo(titleRes: Int, messageRes: Int) {
        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setMessage(messageRes)
            .setPositiveButton(R.string.action_ok, null)
            .show()
    }
}
