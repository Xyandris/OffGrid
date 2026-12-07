package com.example.offgrid

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** Potwierdzenie → uprawnienie → jeden pomiar → wysłanie niezmiennego punktu. */
internal class ChatLocationSharing(
    private val activity: AppCompatActivity,
    private val canSend: () -> Boolean,
    private val onSelected: (ChatLocation) -> Unit,
    private val onBusyChanged: () -> Unit
) {
    private val request = CurrentLocationRequest(activity)
    private var confirmation: AlertDialog? = null
    private var confirmed = false
    var isBusy = false
        private set

    // Rejestracja następuje w onCreate, przed uruchomieniem aktywności.
    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (confirmed && canSend()) {
            if (hasPermission()) capture() else fail(R.string.chat_location_permission_denied)
        } else {
            cancel()
        }
    }

    fun confirm() {
        if (!canSend() || isBusy || confirmation?.isShowing == true) return
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.chat_location_confirm_title)
            .setMessage(R.string.chat_location_confirm_body)
            .setNegativeButton(R.string.chat_location_cancel, null)
            .setPositiveButton(R.string.chat_location_confirm_send) { _, _ ->
                if (canSend()) {
                    confirmed = true
                    setBusy(true)
                    if (hasPermission()) capture() else permissionLauncher.launch(arrayOf(
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ))
                }
            }.create()
        confirmation = dialog
        dialog.setOnDismissListener { confirmation = null }
        dialog.window?.setWindowAnimations(R.style.Animation_OffGrid_Popup)
        dialog.show()
    }

    fun cancel() {
        confirmed = false
        request.cancel()
        confirmation?.dismiss()
        confirmation = null
        setBusy(false)
    }

    private fun capture() {
        if (!confirmed || !canSend()) {
            cancel()
            return
        }
        request.start(onSuccess = { point ->
            val allowed = confirmed && canSend()
            confirmed = false
            setBusy(false)
            if (allowed) onSelected(point)
        }, onFailure = { fail(it) })
    }

    private fun fail(message: Int) {
        val showError = confirmed && canSend()
        confirmed = false
        setBusy(false)
        if (showError) Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }

    private fun hasPermission() = listOf(Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.ACCESS_FINE_LOCATION).any {
        ContextCompat.checkSelfPermission(activity, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun setBusy(value: Boolean) {
        if (isBusy == value) return
        isBusy = value
        onBusyChanged()
    }
}
