package com.example.signallogger.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class SignalStrengthTier(val label: String, val thresholdText: String, val colorHex: Long) {
    EXCELLENT("Excellent", "≥ -85 dBm", 0xFF16A34A),
    GOOD("Good", "-86 to -95 dBm", 0xFF0D9488),
    FAIR("Fair", "-96 to -105 dBm", 0xFFD97706),
    POOR("Poor", "< -105 dBm", 0xFFDC2626);

    companion object {
        fun fromDbm(dbm: Int): SignalStrengthTier = when {
            dbm >= -85 -> EXCELLENT
            dbm >= -95 -> GOOD
            dbm >= -105 -> FAIR
            else -> POOR
        }
    }
}

data class OperatorDateGroup(
    val date: LocalDate,
    val operatorName: String,
    val readings: List<SignalReading>,
    val avgDbm: Int,
    val primaryNetworkType: String,
)

data class DateSection(
    val date: LocalDate,
    val groups: List<OperatorDateGroup>,
)

fun groupReadingsByDateAndOperator(
    readings: List<SignalReading>,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<DateSection> {
    if (readings.isEmpty()) return emptyList()
    return readings
        .groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zoneId).toLocalDate() }
        .entries
        .sortedByDescending { it.key }
        .map { (date, dayReadings) ->
            val groups = dayReadings
                .groupBy { it.operatorName.ifBlank { "Unknown Operator" } }
                .entries
                .sortedByDescending { entry -> entry.value.maxOf { it.timestamp } }
                .map { (operator, opReadings) ->
                    val sortedReadings = opReadings.sortedByDescending { it.timestamp }
                    val avg = (sortedReadings.sumOf { it.signalStrengthDbm }.toDouble() / sortedReadings.size).toInt()
                    val primaryNetwork = sortedReadings
                        .groupingBy { it.networkType }
                        .eachCount()
                        .maxByOrNull { it.value }
                        ?.key ?: "Cellular"
                    OperatorDateGroup(
                        date = date,
                        operatorName = operator,
                        readings = sortedReadings,
                        avgDbm = avg,
                        primaryNetworkType = primaryNetwork,
                    )
                }
            DateSection(date = date, groups = groups)
        }
}
