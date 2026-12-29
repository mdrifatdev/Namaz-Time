package com.mdrifatdev.namaztime

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class SilentSchedulerTest {
    @Test
    fun overlappingPrayerModesPreferDndThenSilentThenVibrate() {
        assertEquals(PrayerMode.DND, effectivePrayerMode(listOf(PrayerMode.VIBRATE, PrayerMode.DND)))
        assertEquals(PrayerMode.SILENT, effectivePrayerMode(listOf(PrayerMode.VIBRATE, PrayerMode.SILENT)))
        assertEquals(PrayerMode.VIBRATE, effectivePrayerMode(listOf(PrayerMode.VIBRATE)))
        assertEquals(null, effectivePrayerMode(emptyList()))
    }

    @Test
    fun beforeWindowSchedulesTodayStartAndEnd() {
        val now = LocalDateTime.of(2026, 12, 25, 13, 0, 0)
        val plan = computeSilentWindowPlan(now, LocalTime.of(13, 15), 10)

        assertFalse(plan.shouldBeActive)
        assertEquals(LocalDateTime.of(2026, 12, 25, 13, 15), plan.nextStart)
        assertEquals(LocalDateTime.of(2026, 12, 25, 13, 25), plan.nextEnd)
    }

    @Test
    fun duringWindowKeepsActiveAndSchedulesEndAndTomorrowStart() {
        val now = LocalDateTime.of(2026, 12, 25, 13, 20, 0)
        val plan = computeSilentWindowPlan(now, LocalTime.of(13, 15), 10)

        assertTrue(plan.shouldBeActive)
        assertEquals(LocalDateTime.of(2026, 12, 25, 13, 25), plan.nextEnd)
        assertEquals(LocalDateTime.of(2026, 12, 26, 13, 15), plan.nextStart)
    }

    @Test
    fun afterWindowSchedulesTomorrowStartAndEnd() {
        val now = LocalDateTime.of(2026, 12, 25, 13, 25, 0)
        val plan = computeSilentWindowPlan(now, LocalTime.of(13, 15), 10)

        assertFalse(plan.shouldBeActive)
        assertEquals(LocalDateTime.of(2026, 12, 26, 13, 15), plan.nextStart)
        assertEquals(LocalDateTime.of(2026, 12, 26, 13, 25), plan.nextEnd)
    }

    @Test
    fun midnightWraparoundKeepsYesterdayWindowActive() {
        val now = LocalDateTime.of(2026, 12, 26, 0, 5, 0)
        val plan = computeSilentWindowPlan(now, LocalTime.of(23, 55), 15)

        assertTrue(plan.shouldBeActive)
        assertEquals(LocalDateTime.of(2026, 12, 26, 0, 10), plan.nextEnd)
        assertEquals(LocalDateTime.of(2026, 12, 26, 23, 55), plan.nextStart)
    }

    @Test
    fun earlyOnAlarmWithinToleranceStartsWindowImmediately() {
        val now = LocalDateTime.of(2026, 12, 25, 13, 14, 59, 500_000_000)
        val plan = computeSilentWindowPlan(
            now = now,
            prayerTime = LocalTime.of(13, 15),
            silentMinutes = 10,
            triggeredAction = SilentScheduler.ACTION_ON
        )

        assertTrue(plan.shouldBeActive)
        assertEquals(LocalDateTime.of(2026, 12, 25, 13, 25), plan.nextEnd)
        assertEquals(LocalDateTime.of(2026, 12, 26, 13, 15), plan.nextStart)
    }

    @Test
    fun earlyOnAlarmBeforeMidnightStartsTomorrowWindow() {
        val now = LocalDateTime.of(2026, 12, 25, 23, 59, 58)
        val plan = computeSilentWindowPlan(
            now = now,
            prayerTime = LocalTime.of(0, 0),
            silentMinutes = 10,
            triggeredAction = SilentScheduler.ACTION_ON
        )

        assertTrue(plan.shouldBeActive)
        assertEquals(LocalDateTime.of(2026, 12, 26, 0, 10), plan.nextEnd)
        assertEquals(LocalDateTime.of(2026, 12, 27, 0, 0), plan.nextStart)
    }

    @Test
    fun earlyOffAlarmWithinToleranceEndsWindowImmediately() {
        val now = LocalDateTime.of(2026, 12, 25, 13, 24, 59, 200_000_000)
        val plan = computeSilentWindowPlan(
            now = now,
            prayerTime = LocalTime.of(13, 15),
            silentMinutes = 10,
            triggeredAction = SilentScheduler.ACTION_OFF
        )

        assertFalse(plan.shouldBeActive)
        assertEquals(LocalDateTime.of(2026, 12, 26, 13, 15), plan.nextStart)
        assertEquals(LocalDateTime.of(2026, 12, 26, 13, 25), plan.nextEnd)
    }

    @Test
    fun earlyOffAlarmOutsideToleranceStaysActive() {
        val now = LocalDateTime.of(2026, 12, 25, 13, 24, 30)
        val plan = computeSilentWindowPlan(
            now = now,
            prayerTime = LocalTime.of(13, 15),
            silentMinutes = 10,
            triggeredAction = SilentScheduler.ACTION_OFF
        )

        assertTrue(plan.shouldBeActive)
        assertEquals(LocalDateTime.of(2026, 12, 25, 13, 25), plan.nextEnd)
    }

    @Test
    fun sanitizedPreviousFilterReplacesUnknownWithAll() {
        assertEquals(
            NotificationManager.INTERRUPTION_FILTER_ALL,
            SilentModeController.sanitizedPreviousFilter(NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
        )
        assertEquals(
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            SilentModeController.sanitizedPreviousFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        )
    }

    @Test
    fun nextReminderSchedulesLaterTodayWhenInFuture() {
        val now = LocalDateTime.of(2026, 12, 25, 12, 0, 0)
        val next = nextReminderDateTime(now, LocalTime.of(12, 15), 5)

        assertEquals(LocalDateTime.of(2026, 12, 25, 12, 10), next)
    }

    @Test
    fun nextReminderSkipsToTomorrowWhenEarlyTriggerFires() {
        val now = LocalDateTime.of(2026, 12, 25, 12, 9, 59, 500_000_000)
        val next = nextReminderDateTime(now, LocalTime.of(12, 15), 5, justTriggered = true)

        assertEquals(LocalDateTime.of(2026, 12, 26, 12, 10), next)
    }

    @Test
    fun nextReminderKeepsTodayWhenEarlyTriggerIsOutsideTolerance() {
        val now = LocalDateTime.of(2026, 12, 25, 12, 9, 30)
        val next = nextReminderDateTime(now, LocalTime.of(12, 15), 5, justTriggered = true)

        assertEquals(LocalDateTime.of(2026, 12, 25, 12, 10), next)
    }
}
