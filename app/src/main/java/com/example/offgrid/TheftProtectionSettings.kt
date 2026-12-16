package com.example.offgrid

import android.content.Context
import com.google.firebase.auth.FirebaseAuth

/** Stores the opt-in and outstanding motion lock separately for each signed-in account. */
internal object TheftProtectionSettings {
    private const val PREFS = "offgrid_theft_protection"
    private const val ENABLED = "enabled:"
    private const val LOCKED = "locked:"

    private fun userId() = FirebaseAuth.getInstance().currentUser?.uid

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean {
        val uid = userId() ?: return false
        return preferences(context).getBoolean(ENABLED + uid, false)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val uid = userId() ?: return
        preferences(context).edit().putBoolean(ENABLED + uid, enabled).apply()
    }

    fun requiresAuthentication(context: Context): Boolean {
        val uid = userId() ?: return false
        return preferences(context).getBoolean(LOCKED + uid, false)
    }

    /** Persist the lock immediately so closing/restarting the app cannot dismiss it. */
    fun markLocked(context: Context): Boolean {
        val uid = userId() ?: return false
        val prefs = preferences(context)
        if (!prefs.getBoolean(ENABLED + uid, false)) return false
        prefs.edit().putBoolean(LOCKED + uid, true).commit()
        return true
    }

    /** Only call after successful device authentication, never on a preference change. */
    fun clearLock(context: Context) {
        val uid = userId() ?: return
        preferences(context).edit().remove(LOCKED + uid).commit()
    }
}
