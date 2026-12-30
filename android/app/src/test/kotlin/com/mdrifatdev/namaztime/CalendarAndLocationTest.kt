package com.mdrifatdev.namaztime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    fun presetDistrictCoordinatesAreUsedWithoutCustomLocation() {
        val settings = defaultAppSettings().copy(district = "Sylhet")

        assertEquals(Districts.all.getValue("Sylhet"), settings.locationPoint())
    }

    @Test
    fun customLocationOverridesPresetDistrict() {
        val settings = defaultAppSettings().copy(
            district = "Dhaka",
            customLatitude = 51.5074,
            customLongitude = -0.1278
        )

        assertEquals(51.5074 to -0.1278, settings.customLocationOrNull())
        assertEquals(51.5074 to -0.1278, settings.locationPoint())
    }

    @Test
    fun invalidOrIncompleteCustomLocationFallsBackToDistrict() {
        val outOfRange = defaultAppSettings().copy(customLatitude = 91.0, customLongitude = -0.1278)
        val incomplete = defaultAppSettings().copy(customLatitude = 23.8, customLongitude = null)

        assertEquals(null, outOfRange.customLocationOrNull())
        assertEquals(Districts.all.getValue("Dhaka"), outOfRange.locationPoint())
        assertEquals(Districts.all.getValue("Dhaka"), incomplete.locationPoint())
    }

    @Test
    fun internationalLocationCalculatesWaqtForThoseCoordinates() {
        val date = LocalDate.of(2026, 6, 21)
        val dhaka = calculateWaqt(defaultAppSettings(), date)
        val newYork = calculateWaqt(
            defaultAppSettings().copy(customLatitude = 40.7128, customLongitude = -74.0060),
            date
        )

        assertEquals(listOf(Prayer.Fajr, Prayer.Dhuhr, Prayer.Asr, Prayer.Maghrib, Prayer.Isha), newYork.map { it.prayer })
        assertNotEquals(dhaka, newYork)
    }
}
