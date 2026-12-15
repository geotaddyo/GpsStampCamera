package com.example.gpsstampcamera

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper

/**
 * Listens to the GPS and network location providers while started and keeps the best fix.
 * Uses the platform LocationManager, so the app needs no Google Play Services.
 */
class LocationTracker(context: Context, private val onUpdate: (Location) -> Unit) {

    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @Volatile
    var best: Location? = null
        private set

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (isBetter(location, best)) {
                best = location
                onUpdate(location)
            }
        }

        // These must be implemented: they are abstract on Android 10 and older.
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    /** Caller must hold ACCESS_FINE_LOCATION or ACCESS_COARSE_LOCATION. */
    @SuppressLint("MissingPermission")
    fun start() {
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (!manager.allProviders.contains(provider)) continue
            try {
                manager.getLastKnownLocation(provider)?.let { listener.onLocationChanged(it) }
                manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
            } catch (_: SecurityException) {
                // e.g. only coarse permission granted: GPS provider refuses, network still works
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    fun stop() {
        manager.removeUpdates(listener)
    }

    companion object {
        private const val TWO_MINUTES_MS = 2 * 60 * 1000L

        fun isBetter(candidate: Location, current: Location?): Boolean {
            if (current == null) return true
            val ageDiff = candidate.time - current.time
            if (ageDiff > TWO_MINUTES_MS) return true
            if (ageDiff < -TWO_MINUTES_MS) return false
            val accuracyDiff = candidate.accuracy - current.accuracy
            return when {
                accuracyDiff < 0 -> true                          // more accurate
                ageDiff > 0 && accuracyDiff <= 0 -> true          // newer and as accurate
                ageDiff > 0 && accuracyDiff <= 50 -> true         // newer, only slightly worse
                else -> false
            }
        }
    }
}
