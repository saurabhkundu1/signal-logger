package com.applify.signalatlas.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.applify.signalatlas.data.LocationPrecision
import java.util.Locale

/** Collects only a coarse, approximately 5 km grid cell; exact coordinates never leave the phone. */
class AreaCellProvider(private val context: Context) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @Volatile
    var currentAreaCell: String? = null
        private set

    @Volatile
    var currentMapCenter: Pair<Double, Double>? = null
        private set

    @Volatile
    var currentExactLocation: Pair<Double, Double>? = null
        private set

    private val listener = LocationListener { updateLocation(it) }

    private fun updateLocation(location: Location) {
        val cell = GeoCell.encode(location)
        currentAreaCell = cell
        currentMapCenter = GeoCell.center(cell)
        currentExactLocation = location.latitude to location.longitude
    }

    fun start() {
        start(LocationPrecision.APPROXIMATE, DEFAULT_INTERVAL_MS)
    }

    fun start(precision: LocationPrecision, intervalMs: Long) {
        if (intervalMs <= 0L) {
            stop()
            return
        }
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCoarse && !hasFine) {
            stop()
            return
        }

        val provider = when {
            precision == LocationPrecision.EXACT_GPS && hasFine && isProviderEnabledSafe(LocationManager.GPS_PROVIDER) ->
                LocationManager.GPS_PROVIDER
            isProviderEnabledSafe(LocationManager.NETWORK_PROVIDER) ->
                LocationManager.NETWORK_PROVIDER
            isProviderEnabledSafe(LocationManager.PASSIVE_PROVIDER) ->
                LocationManager.PASSIVE_PROVIDER
            else -> {
                stop()
                return
            }
        }
        val minTimeMs = intervalMs.coerceAtLeast(LOCATION_INTERVAL_MS)
        stop()

        try {
            locationManager.getLastKnownLocation(provider)?.let {
                if (System.currentTimeMillis() - it.time < MAX_LOCATION_AGE_MS) updateLocation(it)
            }
            if (currentExactLocation == null && isProviderEnabledSafe(LocationManager.NETWORK_PROVIDER)) {
                locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)?.let {
                    if (System.currentTimeMillis() - it.time < MAX_LOCATION_AGE_MS) updateLocation(it)
                }
            }
            locationManager.requestLocationUpdates(
                provider,
                minTimeMs,
                LOCATION_DISTANCE_METERS,
                listener,
                Looper.getMainLooper()
            )
        } catch (_: SecurityException) {
            currentAreaCell = null
            currentMapCenter = null
            currentExactLocation = null
        } catch (_: IllegalArgumentException) {
            currentAreaCell = null
            currentMapCenter = null
            currentExactLocation = null
        }
    }

    private fun isProviderEnabledSafe(provider: String): Boolean =
        runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)

    fun stop() {
        try {
            locationManager.removeUpdates(listener)
        } catch (_: SecurityException) {
            // Permission may have been revoked while logging was active.
        }
    }

    companion object {
        private const val MAX_LOCATION_AGE_MS = 30 * 60 * 1000L
        private const val LOCATION_INTERVAL_MS = 15_000L
        private const val DEFAULT_INTERVAL_MS = 60_000L
        private const val LOCATION_DISTANCE_METERS = 0f
    }
}

private object GeoCell {
    private const val ALPHABET = "0123456789bcdefghjkmnpqrstuvwxyz"

    fun encode(location: Location): String {
        var latMin = -90.0
        var latMax = 90.0
        var lonMin = -180.0
        var lonMax = 180.0
        var evenBit = true
        var value = 0
        var bitCount = 0
        val result = StringBuilder(5)

        while (result.length < 5) {
            val midpoint = if (evenBit) (lonMin + lonMax) / 2 else (latMin + latMax) / 2
            val coordinate = if (evenBit) location.longitude else location.latitude
            val upperHalf = coordinate >= midpoint
            value = (value shl 1) or if (upperHalf) 1 else 0
            if (evenBit) {
                if (upperHalf) lonMin = midpoint else lonMax = midpoint
            } else {
                if (upperHalf) latMin = midpoint else latMax = midpoint
            }
            evenBit = !evenBit
            bitCount++
            if (bitCount == 5) {
                result.append(ALPHABET[value])
                value = 0
                bitCount = 0
            }
        }
        return result.toString().lowercase(Locale.ROOT)
    }

    fun center(cell: String): Pair<Double, Double> {
        var latMin = -90.0
        var latMax = 90.0
        var lonMin = -180.0
        var lonMax = 180.0
        var evenBit = true
        for (character in cell) {
            val value = ALPHABET.indexOf(character)
            require(value >= 0) { "Invalid area cell" }
            for (bit in 4 downTo 0) {
                val upper = (value shr bit) and 1 == 1
                if (evenBit) {
                    val midpoint = (lonMin + lonMax) / 2
                    if (upper) lonMin = midpoint else lonMax = midpoint
                } else {
                    val midpoint = (latMin + latMax) / 2
                    if (upper) latMin = midpoint else latMax = midpoint
                }
                evenBit = !evenBit
            }
        }
        return (latMin + latMax) / 2 to (lonMin + lonMax) / 2
    }
}
