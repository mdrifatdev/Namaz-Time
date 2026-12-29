package com.mdrifatdev.namaztime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class ReminderTimingTest {
    private val isha = Waqt(Prayer.Isha, LocalTime.of(18, 50), LocalTime.of(5, 10))
    private val fajr = Waqt(Prayer.Fajr, LocalTime.of(5, 10), LocalTime.of(6, 30))

    @Test
    fun ishaReminderLaterTonightIsNotReportedAsSent() {
        val now = LocalDateTime.of(2026, 12, 29, 19, 0)
        val reminder = Reminder(LocalTime.of(19, 30), 5, true)

        val scheduled = scheduledReminderTime(now, reminder, isha)

        assertEquals(LocalDateTime.of(2026, 12, 29, 19, 25), scheduled)
        assertTrue(scheduled.isAfter(now))
    }

    @Test
    fun ishaReminderAfterMidnightBelongsToYesterdaysWaqt() {
        val now = LocalDateTime.of(2026, 12, 30, 0, 30)
        val reminder = Reminder(LocalTime.of(19, 30), 5, true)

        val scheduled = scheduledReminderTime(now, reminder, isha)

        assertEquals(LocalDateTime.of(2026, 12, 29, 19, 25), scheduled)
        assertFalse(scheduled.isAfter(now))
    }

    @Test
    fun ishaReminderJustAfterMidnightCanStillBeUpcoming() {
        val now = LocalDateTime.of(2026, 12, 30, 0, 5)
        val reminder = Reminder(LocalTime.of(0, 15), 0, true)

        val scheduled = scheduledReminderTime(now, reminder, isha)

        assertEquals(LocalDateTime.of(2026, 12, 30, 0, 15), scheduled)
        assertTrue(scheduled.isAfter(now))
    }

    @Test
    fun fajrReminderLaterTodayUsesTodaysOccurrence() {
        val now = LocalDateTime.of(2026, 12, 29, 5, 15)
        val reminder = Reminder(LocalTime.of(5, 25), 5, true)

        val scheduled = scheduledReminderTime(now, reminder, fajr)

        assertEquals(LocalDateTime.of(2026, 12, 29, 5, 20), scheduled)
        assertTrue(scheduled.isAfter(now))
    }

    @Test
    fun ishaReminderBeforeWaqtStartIsReportedAsSentWhenWaqtJustStarted() {
        val now = LocalDateTime.of(2026, 12, 29, 18, 55)
        val reminder = Reminder(LocalTime.of(19, 0), 10, true)

        val scheduled = scheduledReminderTime(now, reminder, isha)

        assertEquals(LocalDateTime.of(2026, 12, 29, 18, 50), scheduled)
        assertFalse(scheduled.isAfter(now))
    }

    @Test
    fun currentWaqtStartReturnsYesterdayForIshaAfterMidnight() {
        val now = LocalDateTime.of(2026, 12, 30, 0, 30)

        assertEquals(LocalDateTime.of(2026, 12, 29, 18, 50), currentWaqtStart(now, isha))
    }
}
