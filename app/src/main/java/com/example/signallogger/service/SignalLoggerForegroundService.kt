package com.example.signallogger.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.signallogger.data.LocationPrecision
import com.example.signallogger.data.LocalSignalStore
import com.example.signallogger.data.RecordingInterval
import com.example.signallogger.data.SignalMetricDto
import com.example.signallogger.data.SignalReading
import com.example.signallogger.location.AreaCellProvider
import com.example.signallogger.telephony.TelephonySignalManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SignalLoggerForegroundService : Service() {

    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)

    private lateinit var telephonySignalManager: TelephonySignalManager
    private lateinit var areaCellProvider: AreaCellProvider
    private lateinit var signalStore: LocalSignalStore
    private var loggingJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        telephonySignalManager = TelephonySignalManager(this)
        telephonySignalManager.startListening()
        areaCellProvider = AreaCellProvider(this)
        areaCellProvider.start()
        signalStore = LocalSignalStore(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isRunning = true
        val notification = createNotification("Signal Logging Active", "Saving readings on this device")
        startForeground(NOTIFICATION_ID, notification)

        loggingJob?.cancel()
        loggingJob = startTelemetryLoggingLoop()

        return START_STICKY
    }

    private var lastLoggedCoords: Pair<Double, Double>? = null

    private fun startTelemetryLoggingLoop(): Job = serviceScope.launch {
        while (isActive) {
            val interval = signalStore.recordingInterval()
            if (interval != RecordingInterval.MANUAL) {
                val areaCell = areaCellProvider.currentAreaCell
                val center = areaCellProvider.currentMapCenter
                val exact = areaCellProvider.currentExactLocation
                val chosenCoords = when (signalStore.locationPrecision()) {
                    LocationPrecision.EXACT_GPS -> exact ?: center
                    LocationPrecision.APPROXIMATE -> center
                }
                if (areaCell != null && chosenCoords != null) {
                    val minDist = signalStore.minDistanceFilter().meters
                    val prev = lastLoggedCoords
                    val shouldLog = if (minDist <= 0 || prev == null) {
                        true
                    } else {
                        val results = FloatArray(1)
                        Location.distanceBetween(prev.first, prev.second, chosenCoords.first, chosenCoords.second, results)
                        results[0] >= minDist
                    }
                    if (shouldLog) {
                        val metric = telephonySignalManager.fetchCurrentMetricNow().copy(areaCell = areaCell)
                        signalStore.append(
                            SignalReading(
                                metric.operatorName,
                                metric.networkType,
                                metric.signalStrengthDbm,
                                areaCell,
                                chosenCoords.first,
                                chosenCoords.second,
                                metric.timestamp
                            )
                        )
                        lastLoggedCoords = chosenCoords
                        _latestLoggedMetric.value = metric
                    }
                }
            }
            val delaySec = interval.seconds.coerceAtLeast(15)
            delay(delaySec * 1000L)
        }
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
        telephonySignalManager.stopListening()
        areaCellProvider.stop()
        serviceJob.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Signal Logger Service",
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    private fun createNotification(title: String, content: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "signal_logger_channel"
        const val NOTIFICATION_ID = 1001
        private val _isRunningFlow = MutableStateFlow(false)
        val isRunningFlow: StateFlow<Boolean> = _isRunningFlow.asStateFlow()

        @Volatile var isRunning = false
            private set(value) {
                field = value
                _isRunningFlow.value = value
            }
        private val _latestLoggedMetric = MutableStateFlow<SignalMetricDto?>(null)
        val latestLoggedMetric: StateFlow<SignalMetricDto?> = _latestLoggedMetric.asStateFlow()
    }
}
