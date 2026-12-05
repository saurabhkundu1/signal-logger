package com.example.signallogger.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReadingGroupingTest {

    @Test
    fun groupsByDateNewestFirstAndClubsByOperator() {
        val zone = ZoneId.of("UTC")
        val day1Morning = LocalDate.of(2026, 11, 27).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val day2Morning = LocalDate.of(2026, 11, 28).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val day2Noon = LocalDate.of(2026, 11, 28).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val day2Afternoon = LocalDate.of(2026, 11, 28).atTime(14, 0).atZone(zone).toInstant().toEpochMilli()

        val readings = listOf(
            SignalReading("Airtel 5G", "5G", -80, "a1b2c", 12.0, 77.0, day1Morning),
            SignalReading("Jio True5G", "5G", -90, "a1b2c", 12.0, 77.0, day2Morning),
            SignalReading("Jio True5G", "5G", -96, "a1b2c", 12.0, 77.0, day2Noon),
            SignalReading("Airtel 5G", "LTE", -100, "a1b2c", 12.0, 77.0, day2Afternoon),
        )

        val sections = groupReadingsByDateAndOperator(readings, zone)
        assertEquals(2, sections.size)
        assertEquals(LocalDate.of(2026, 11, 28), sections[0].date)
        assertEquals(LocalDate.of(2026, 11, 27), sections[1].date)

        val nov28Groups = sections[0].groups
        assertEquals(2, nov28Groups.size)
        assertEquals("Airtel 5G", nov28Groups[0].operatorName)
        assertEquals(1, nov28Groups[0].readings.size)

        assertEquals("Jio True5G", nov28Groups[1].operatorName)
        assertEquals(2, nov28Groups[1].readings.size)
        assertEquals(-93, nov28Groups[1].avgDbm)
        assertEquals("5G", nov28Groups[1].primaryNetworkType)
    }

    @Test
    fun signalStrengthTiersMapCorrectly() {
        assertEquals(SignalStrengthTier.EXCELLENT, SignalStrengthTier.fromDbm(-85))
        assertEquals(SignalStrengthTier.GOOD, SignalStrengthTier.fromDbm(-90))
        assertEquals(SignalStrengthTier.FAIR, SignalStrengthTier.fromDbm(-100))
        assertEquals(SignalStrengthTier.POOR, SignalStrengthTier.fromDbm(-110))
    }
}
