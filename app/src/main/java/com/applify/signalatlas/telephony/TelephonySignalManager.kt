@file:Suppress("DEPRECATION")

package com.applify.signalatlas.telephony

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.CellInfo
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.applify.signalatlas.data.SignalMetricDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class TelephonySignalManager(private val context: Context) {

    private val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager

    private val _currentMetric = MutableStateFlow(
        SignalMetricDto(operatorName = "Unknown Operator", signalStrengthDbm = UNAVAILABLE_DBM, signalLevel = 0, networkType = "Cellular")
    )
    val currentMetric: StateFlow<SignalMetricDto> = _currentMetric.asStateFlow()

    private var telephonyCallback: Any? = null

    fun startListening() {
        if (telephonyCallback != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val callback = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
                override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                    val dbm = extractDbm(signalStrength)
                    val level = extractLevel(signalStrength)
                    _currentMetric.value = buildCurrentMetric(dbm, level)
                }
            }
            telephonyCallback = callback
            try {
                telephonyManager.registerTelephonyCallback(
                    context.mainExecutor,
                    callback
                )
            } catch (_: SecurityException) {
                telephonyCallback = null
            }
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) {
                    if (signalStrength != null) {
                        val dbm = extractDbm(signalStrength)
                        val level = extractLevel(signalStrength)
                        _currentMetric.value = buildCurrentMetric(dbm, level)
                    }
                }
            }
            telephonyCallback = listener
            try {
                @Suppress("DEPRECATION")
                telephonyManager.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
            } catch (_: SecurityException) {
                telephonyCallback = null
            }
        }
    }

    fun stopListening() {
        telephonyCallback?.let { callback ->
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && callback is TelephonyCallback) {
                    telephonyManager.unregisterTelephonyCallback(callback)
                } else if (callback is PhoneStateListener) {
                    @Suppress("DEPRECATION")
                    telephonyManager.listen(callback, PhoneStateListener.LISTEN_NONE)
                }
            } catch (_: SecurityException) {
                // Permission can be revoked while the listener is active.
            } finally {
                telephonyCallback = null
            }
        }
    }

    fun fetchCurrentMetricNow(): SignalMetricDto {
        return buildCurrentMetric(
            _currentMetric.value.signalStrengthDbm,
            _currentMetric.value.signalLevel
        )
    }

    private fun buildCurrentMetric(dbm: Int, level: Int): SignalMetricDto {
        return SignalMetricDto(
            operatorName = telephonyOr("Unknown Operator", ::getOperatorNameInternal),
            simOperatorName = telephonyOr("N/A", ::getSimOperatorNameInternal),
            countryIso = telephonyOr("", ::getCountryIsoInternal),
            signalStrengthDbm = dbm,
            signalLevel = level,
            networkType = getNetworkTypeInternal(),
            isRoaming = telephonyOr(false) { telephonyManager.isNetworkRoaming },
            dataState = telephonyOr("Disconnected", ::getDataStateInternal),
            simState = telephonyOr("Unknown", ::getSimStateInternal),
            timestamp = System.currentTimeMillis()
        )
    }

    private inline fun <T> telephonyOr(fallback: T, read: () -> T): T =
        try { read() } catch (_: SecurityException) { fallback }

    private fun getOperatorNameInternal(): String {
        val networkOperatorName = telephonyManager.networkOperatorName
        val simOperatorName = telephonyManager.simOperatorName

        return when {
            !networkOperatorName.isNullOrEmpty() -> networkOperatorName
            !simOperatorName.isNullOrEmpty() -> simOperatorName
            else -> "Unknown Operator"
        }
    }

    private fun getSimOperatorNameInternal(): String {
        val simOperatorName = telephonyManager.simOperatorName
        return if (!simOperatorName.isNullOrEmpty()) simOperatorName else "N/A"
    }

    private fun getCountryIsoInternal(): String {
        val iso = telephonyManager.networkCountryIso
        return if (!iso.isNullOrEmpty()) iso.uppercase() else ""
    }

    private fun getDataStateInternal(): String {
        return when (telephonyManager.dataState) {
            TelephonyManager.DATA_CONNECTED -> "Connected"
            TelephonyManager.DATA_CONNECTING -> "Connecting"
            TelephonyManager.DATA_SUSPENDED -> "Suspended"
            TelephonyManager.DATA_DISCONNECTED -> "Disconnected"
            else -> "Disconnected"
        }
    }

    private fun getSimStateInternal(): String {
        return when (telephonyManager.simState) {
            TelephonyManager.SIM_STATE_READY -> "Ready"
            TelephonyManager.SIM_STATE_ABSENT -> "Absent"
            TelephonyManager.SIM_STATE_PIN_REQUIRED -> "PIN Required"
            TelephonyManager.SIM_STATE_PUK_REQUIRED -> "PUK Required"
            TelephonyManager.SIM_STATE_NETWORK_LOCKED -> "Network Locked"
            else -> "Unknown"
        }
    }

    private fun getNetworkTypeInternal(): String {
        if (ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_PHONE_STATE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return "Cellular"
        }

        return try {
            @Suppress("DEPRECATION")
            when (telephonyManager.dataNetworkType) {
                TelephonyManager.NETWORK_TYPE_NR -> "5G"
                TelephonyManager.NETWORK_TYPE_LTE -> "LTE / 4G"
                TelephonyManager.NETWORK_TYPE_HSPAP,
                TelephonyManager.NETWORK_TYPE_HSPA,
                TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
                TelephonyManager.NETWORK_TYPE_EDGE,
                TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
                else -> "Cellular"
            }
        } catch (e: SecurityException) {
            "Cellular"
        }
    }

    private fun extractDbm(signalStrength: SignalStrength): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cellSignals = signalStrength.cellSignalStrengths
            cellSignals.firstOrNull { it.dbm != CellInfo.UNAVAILABLE && it.dbm in -160..-1 }?.let {
                return it.dbm
            }
        }
        return UNAVAILABLE_DBM
    }

    private fun extractLevel(signalStrength: SignalStrength): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return signalStrength.level
        }
        return 0
    }

    companion object {
        const val UNAVAILABLE_DBM: Int = Int.MIN_VALUE
    }
}
