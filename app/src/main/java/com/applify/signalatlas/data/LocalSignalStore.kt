package com.applify.signalatlas.data

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class SignalReading(
    val operatorName: String,
    val networkType: String,
    val signalStrengthDbm: Int,
    val areaCell: String,
    val latitude: Double,
    val longitude: Double,
    val timestamp: Long
)

data class NamedAreaSignalSummary(
    val name: String,
    val operatorName: String,
    val medianDbm: Int,
    val readingCount: Int,
    val latestReadingAt: Long,
    val dailyTrend: List<NamedAreaDailySignal>,
)

enum class RecordingInterval(val seconds: Int, val label: String) {
    MANUAL(0, "Manual only"),
    SEC_15(15, "15 sec"),
    SEC_30(30, "30 sec"),
    MIN_1(60, "1 min"),
    MIN_5(300, "5 min"),
    MIN_15(900, "15 min"),
    MIN_30(1800, "30 min");

    companion object {
        fun fromSeconds(seconds: Int): RecordingInterval =
            entries.firstOrNull { it.seconds == seconds } ?: MIN_1
    }
}

enum class MinDistanceFilter(val meters: Int, val label: String) {
    OFF(0, "Off"),
    M_25(25, "25 m"),
    M_50(50, "50 m"),
    M_100(100, "100 m");

    companion object {
        fun fromMeters(meters: Int): MinDistanceFilter =
            entries.firstOrNull { it.meters == meters } ?: OFF
    }
}

enum class LocationPrecision(val key: String, val label: String) {
    APPROXIMATE("approximate", "Approximate 5 km area"),
    EXACT_GPS("exact", "Exact GPS (local map)");

    companion object {
        fun fromKey(key: String?): LocationPrecision =
            entries.firstOrNull { it.key == key } ?: APPROXIMATE
    }
}

enum class AppThemeMode(val id: Int, val label: String) {
    LIGHT(0, "Light"),
    DARK(1, "Dark"),
    SYSTEM(2, "System");

    companion object {
        fun fromId(id: Int): AppThemeMode =
            entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

enum class RetentionPeriod(val days: Int, val label: String) {
    DAYS_7(7, "7 days"),
    DAYS_30(30, "30 days"),
    FOREVER(0, "Keep forever");

    companion object {
        fun fromDays(days: Int): RetentionPeriod =
            entries.firstOrNull { it.days == days } ?: FOREVER
    }
}

class LocalSignalStore(context: Context) {
    private val preferences = context.getSharedPreferences("signal_atlas_readings", Context.MODE_PRIVATE)
    private val settingsPrefs = context.getSharedPreferences("signal_atlas_settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    @SuppressLint("UseKtx")
    fun append(reading: SignalReading) = synchronized(storeLock) {
        val items = pruneByRetention(read()).toMutableList().apply {
            add(reading)
            if (size > 2000) removeAt(0)
        }
        // Keep the commit result so a full storage failure is not reported as a successful save.
        check(preferences.edit().putString(KEY, json.encodeToString(items)).commit()) {
            "Could not save reading locally"
        }
    }

    fun read(): List<SignalReading> = synchronized(storeLock) {
        val raw = preferences.getString(KEY, null)
        if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            try {
                json.decodeFromString<List<SignalReading>>(raw)
            } catch (e: Exception) {
                Log.w(TAG, "Corrupt readings JSON backed up: ${e.javaClass.simpleName}")
                preferences.edit { putString(KEY_CORRUPTED_BACKUP, raw) }
                emptyList()
            }
        }
    }

    @SuppressLint("UseKtx")
    fun deleteReading(timestamp: Long) = synchronized(storeLock) {
        val items = read().filterNot { it.timestamp == timestamp }
        check(preferences.edit().putString(KEY, json.encodeToString(items)).commit()) {
            "Could not delete reading"
        }
    }

    @SuppressLint("UseKtx")
    fun clearAllReadings() = synchronized(storeLock) {
        check(preferences.edit().remove(KEY).commit()) {
            "Could not clear readings"
        }
    }

    fun pruneExpiredReadings() = synchronized(storeLock) {
        val current = read()
        val pruned = pruneByRetention(current)
        if (pruned.size != current.size) {
            preferences.edit { putString(KEY, json.encodeToString(pruned)) }
        }
    }

    private fun pruneByRetention(items: List<SignalReading>): List<SignalReading> {
        val days = retentionPeriod().days
        if (days <= 0) return items
        val cutoff = System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
        return items.filter { it.timestamp >= cutoff }
    }

    fun areaLabels(): Map<String, String> = synchronized(storeLock) {
        runCatching {
            json.decodeFromString<Map<String, String>>(preferences.getString(AREA_LABELS_KEY, "{}") ?: "{}")
        }.getOrDefault(emptyMap())
    }

    fun namedAreaSummaries(): List<NamedAreaSignalSummary> = synchronized(storeLock) {
        val now = System.currentTimeMillis()
        summarizeNamedAreas(read(), areaLabels(), now)
    }

    @SuppressLint("UseKtx")
    fun setAreaLabel(areaCell: String, label: String) = synchronized(storeLock) {
        val normalizedCell = areaCell.trim()
        if (normalizedCell.length != 5) return@synchronized
        val labels = areaLabels().toMutableMap()
        // shortcut: area names stop at 32 characters, raise the limit if users need longer labels.
        val name = label.trim().take(32)
        if (name.isEmpty()) labels.remove(normalizedCell) else labels[normalizedCell] = name
        check(preferences.edit().putString(AREA_LABELS_KEY, json.encodeToString(labels)).commit()) {
            "Could not save area name locally"
        }
    }

    fun autoRecordingEnabled(): Boolean = settingsPrefs.getBoolean(KEY_AUTO_RECORDING, false)
    fun setAutoRecordingEnabled(enabled: Boolean) {
        settingsPrefs.edit { putBoolean(KEY_AUTO_RECORDING, enabled) }
    }

    fun recordingInterval(): RecordingInterval =
        RecordingInterval.fromSeconds(settingsPrefs.getInt(KEY_RECORDING_INTERVAL, RecordingInterval.MIN_1.seconds))
    fun setRecordingInterval(interval: RecordingInterval) {
        settingsPrefs.edit { putInt(KEY_RECORDING_INTERVAL, interval.seconds) }
    }

    fun minDistanceFilter(): MinDistanceFilter =
        MinDistanceFilter.fromMeters(settingsPrefs.getInt(KEY_MIN_DISTANCE, MinDistanceFilter.OFF.meters))
    fun setMinDistanceFilter(filter: MinDistanceFilter) {
        settingsPrefs.edit { putInt(KEY_MIN_DISTANCE, filter.meters) }
    }

    fun locationPrecision(): LocationPrecision =
        LocationPrecision.fromKey(settingsPrefs.getString(KEY_LOCATION_PRECISION, null))
    fun setLocationPrecision(precision: LocationPrecision) {
        settingsPrefs.edit { putString(KEY_LOCATION_PRECISION, precision.key) }
    }

    fun themeMode(): AppThemeMode =
        AppThemeMode.fromId(settingsPrefs.getInt(KEY_THEME_MODE, AppThemeMode.SYSTEM.id))
    fun setThemeMode(mode: AppThemeMode) {
        settingsPrefs.edit { putInt(KEY_THEME_MODE, mode.id) }
    }

    fun retentionPeriod(): RetentionPeriod =
        RetentionPeriod.fromDays(settingsPrefs.getInt(KEY_RETENTION_DAYS, RetentionPeriod.FOREVER.days))
    fun setRetentionPeriod(period: RetentionPeriod) {
        settingsPrefs.edit { putInt(KEY_RETENTION_DAYS, period.days) }
        pruneExpiredReadings()
    }

    @Synchronized
    fun toCsv(): String = signalReadingsCsv(read())

    @Synchronized
    fun toJson(): String = signalReadingsJson(read())

    @Synchronized
    fun toGeoJson(): String = JsonObject(mapOf(
        "type" to JsonPrimitive("FeatureCollection"),
        "features" to JsonArray(read().map { reading ->
            JsonObject(mapOf(
                "type" to JsonPrimitive("Feature"),
                "geometry" to JsonObject(mapOf(
                    "type" to JsonPrimitive("Point"),
                    "coordinates" to JsonArray(listOf(JsonPrimitive(reading.longitude), JsonPrimitive(reading.latitude)))
                )),
                "properties" to JsonObject(mapOf(
                    "operator" to JsonPrimitive(reading.operatorName),
                    "networkType" to JsonPrimitive(reading.networkType),
                    "signalStrengthDbm" to JsonPrimitive(reading.signalStrengthDbm),
                    "areaCell" to JsonPrimitive(reading.areaCell),
                    "timestamp" to JsonPrimitive(reading.timestamp)
                ))
            ))
        })
    )).toString()

    companion object {
        private const val TAG = "LocalSignalStore"
        private const val KEY = "readings"
        private const val KEY_CORRUPTED_BACKUP = "readings_corrupted_backup"
        private val storeLock = Any()
        private const val AREA_LABELS_KEY = "area_labels"
        private const val KEY_AUTO_RECORDING = "auto_recording"
        private const val KEY_RECORDING_INTERVAL = "recording_interval_sec"
        private const val KEY_MIN_DISTANCE = "min_distance_m"
        private const val KEY_LOCATION_PRECISION = "location_precision"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_RETENTION_DAYS = "retention_days"
    }
}
