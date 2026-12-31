package com.applify.signalatlas.service

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.applify.signalatlas.data.LocalSignalStore
import com.applify.signalatlas.data.LocationPrecision
import com.applify.signalatlas.data.RecordingInterval
import com.applify.signalatlas.data.SignalMetricDto
import com.applify.signalatlas.data.SignalReading
import com.applify.signalatlas.location.AreaCellProvider
import com.applify.signalatlas.telephony.TelephonySignalManager
import com.applify.signalatlas.ui.MainActivity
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
        areaCellProvider = AreaCellProvider(this)
        signalStore = LocalSignalStore(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) {
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = createNotification("Signal Atlas logging active", "Saving readings on this device")
        val foregroundServiceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }

        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                foregroundServiceType
            )
            isRunning = true
        } catch (e: SecurityException) {
            Log.w(TAG, "Foreground service rejected: ${e.javaClass.simpleName}")
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        } catch (e: IllegalStateException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                Log.w(TAG, "Foreground service start disallowed: ${e.javaClass.simpleName}")
                isRunning = false
                stopSelf()
                return START_NOT_STICKY
            }
            throw e
        }

        val interval = signalStore.recordingInterval()
        val precision = signalStore.locationPrecision()
        telephonySignalManager.startListening()
        areaCellProvider.start(precision, interval.seconds * 1000L)

        loggingJob?.cancel()
        loggingJob = startTelemetryLoggingLoop()

        return if (interval == RecordingInterval.MANUAL) START_NOT_STICKY else START_STICKY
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
        loggingJob?.cancel()
        telephonySignalManager.stopListening()
        areaCellProvider.stop()
        serviceJob.cancel()
        super.onDestroy()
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
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, SignalLoggerForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_STOP_SERVICE,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop",
                stopPendingIntent
            )
            .build()
    }

    companion object {
        private const val TAG = "SignalLoggerFGS"
        const val CHANNEL_ID = "signal_logger_channel"
        const val NOTIFICATION_ID = 1001
        private const val REQUEST_OPEN_APP = 100
        private const val REQUEST_STOP_SERVICE = 101
        const val ACTION_STOP = "com.applify.signalatlas.ACTION_STOP"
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
