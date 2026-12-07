package com.example.offgrid

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/** Pojedynczy świeży pomiar. Nie rejestruje ciągłych ani działających w tle aktualizacji. */
internal class CurrentLocationRequest(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val signals = mutableListOf<CancellationSignal>()
    private var timeout: Runnable? = null
    private var generation = 0

    @SuppressLint("MissingPermission") // Oba uprawnienia są sprawdzane przed wywołaniem API.
    fun start(onSuccess: (ChatLocation) -> Unit, onFailure: (Int) -> Unit) {
        cancel()
        val fine = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!fine && !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            onFailure(R.string.chat_location_permission_denied)
            return
        }
        val manager = context.getSystemService(LocationManager::class.java)
        if (manager == null || !LocationManagerCompat.isLocationEnabled(manager)) {
            onFailure(R.string.chat_location_disabled)
            return
        }
        val providers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            manager.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
            listOf(LocationManager.FUSED_PROVIDER)
        } else {
            buildList {
                if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
                if (fine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            }
        }
        if (providers.isEmpty()) {
            onFailure(R.string.chat_location_unavailable)
            return
        }

        val request = ++generation
        var remaining = providers.size
        fun fail(message: Int) {
            if (request != generation) return
            cancel()
            onFailure(message)
        }
        fun accept(location: Location?) {
            if (request != generation) return
            val point = location?.let { freshPoint(it) }
            if (point != null) {
                // Pierwszy poprawny wynik kończy również pozostałe jednorazowe żądania.
                cancel()
                onSuccess(point)
            } else if (--remaining == 0) {
                fail(R.string.chat_location_unavailable)
            }
        }
        timeout = Runnable { fail(R.string.chat_location_unavailable) }.also {
            handler.postDelayed(it, TIMEOUT_MILLIS)
        }
        val cancellations = providers.map { CancellationSignal() }
        signals.addAll(cancellations)
        providers.forEachIndexed { index, provider ->
            if (request != generation) return@forEachIndexed
            try {
                LocationManagerCompat.getCurrentLocation(
                    manager, provider, cancellations[index], ContextCompat.getMainExecutor(context)
                ) { accept(it) }
            } catch (_: SecurityException) {
                fail(R.string.chat_location_permission_denied)
            } catch (_: IllegalArgumentException) {
                accept(null)
            }
        }
    }

    /** Wywoływane także z onStop: żaden późniejszy callback nie może wysłać punktu. */
    fun cancel() {
        generation++
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
        signals.forEach { it.cancel() }
        signals.clear()
    }

    private fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun freshPoint(location: Location): ChatLocation? {
        val ageNanos = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
        if (ageNanos < 0 || ageNanos > TIMEOUT_MILLIS * 1_000_000L) return null
        return runCatching {
            ChatLocation(
                latitude = location.latitude,
                longitude = location.longitude,
                capturedAtMillis = location.time,
                accuracyMeters = if (location.hasAccuracy()) location.accuracy.toDouble() else null
            )
        }.getOrNull()
    }

    companion object {
        private const val TIMEOUT_MILLIS = 30_000L
    }
}
