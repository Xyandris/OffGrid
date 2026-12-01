package com.example.offgrid

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import com.example.offgrid.databinding.ActivityPrivacyBinding

class PrivacyActivity : BaseActivity() {
    private lateinit var binding: ActivityPrivacyBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        binding = ActivityPrivacyBinding.inflate(layoutInflater)
        showOffGridScreen(binding.root)
        binding.privacyBack.setOnClickListener { finish() }

        val authentication = DeviceAuthentication(
            this,
            onSuccess = {
                AppLock.setEnabled(this, true)
                updateBiometrics()
            },
            onMessage = { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        )
        binding.privacyBiometricsSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked == AppLock.isEnabled(this)) return@setOnCheckedChangeListener
            if (checked) {
                authentication.authenticate()
            } else {
                AppLock.setEnabled(this, false)
            }
            updateBiometrics()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized && !isFinishing) updateBiometrics()
    }

    private fun updateBiometrics() {
        val enabled = AppLock.isEnabled(this)
        val screen = binding
        screen.privacyBiometricsSwitch.isChecked = enabled
        screen.privacyBiometricsValue.setText(
            if (enabled) R.string.biometrics_on else R.string.biometrics_off
        )

        val secure = WindowManager.LayoutParams.FLAG_SECURE
        window.setFlags(if (enabled) secure else 0, secure)
    }

}
