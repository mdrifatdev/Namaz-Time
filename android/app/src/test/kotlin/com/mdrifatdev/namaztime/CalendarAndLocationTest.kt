package com.mdrifatdev.namaztime

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField

class CalendarAndLocationTest {
    @Test
    fun hijriDateUsesThePlatformHijrahCalendar() {
        val date = LocalDate.of(2026, 12, 29)
        val expected = HijrahDate.from(date)
        val actual = approximateHijri(date)

        assertEquals(expected.get(ChronoField.DAY_OF_MONTH), actual.day)
        assertEquals(expected.get(ChronoField.MONTH_OF_YEAR), actual.month)
        assertEquals(expected.get(ChronoField.YEAR), actual.year)
        assertEquals(
            listOf("Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani", "Jumada al-Awwal", "Jumada al-Thani", "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah")[actual.month - 1],
            actual.monthName
        )
    }

    @Test
    fun nearestDistrictMatchesKnownDistrictCoordinates() {
        assertEquals("Dhaka", nearestDistrict(23.8103, 90.4125))
        assertEquals("Sylhet", nearestDistrict(24.8949, 91.8687))
    }
}
