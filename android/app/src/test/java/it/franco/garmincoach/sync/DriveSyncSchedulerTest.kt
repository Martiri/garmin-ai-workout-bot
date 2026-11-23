package it.franco.garmincoach.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime

class DriveSyncSchedulerTest {

    private val romeZone: ZoneId = ZoneId.of("Europe/Rome")

    @Test
    fun `wake poll waits every 20 min before noon when today sleep is missing`() {
        val sixFifteen = ZonedDateTime.of(2026, 11, 23, 6, 15, 0, 0, romeZone)
        assertTrue(DriveSyncScheduler.shouldContinueWaitingForWakeup(sixFifteen, hasTodaySleepData = false, pollAttempt = 0))
        assertTrue(DriveSyncScheduler.shouldContinueWaitingForWakeup(sixFifteen, hasTodaySleepData = false, pollAttempt = 5))
    }

    @Test
    fun `wake poll stops immediately once today sleep data is available`() {
        val sevenMorning = ZonedDateTime.of(2026, 11, 23, 7, 0, 0, 0, romeZone)
        assertFalse(DriveSyncScheduler.shouldContinueWaitingForWakeup(sevenMorning, hasTodaySleepData = true, pollAttempt = 2))
    }

    @Test
    fun `wake poll stops at noon cutoff or max attempts`() {
        val noon = ZonedDateTime.of(2026, 11, 23, 12, 0, 0, 0, romeZone)
        assertFalse(DriveSyncScheduler.shouldContinueWaitingForWakeup(noon, hasTodaySleepData = false, pollAttempt = 3))

        val eightMorning = ZonedDateTime.of(2026, 11, 23, 8, 0, 0, 0, romeZone)
        assertFalse(
            DriveSyncScheduler.shouldContinueWaitingForWakeup(
                eightMorning,
                hasTodaySleepData = false,
                pollAttempt = DriveSyncScheduler.MAX_WAKE_POLL_ATTEMPTS
            )
        )
    }

    @Test
    fun `quiet night hours and periodic delay behave as expected`() {
        val threeAm = ZonedDateTime.of(2026, 11, 23, 3, 30, 0, 0, romeZone)
        assertTrue(DriveSyncScheduler.isQuietNightHours(threeAm))
        assertEquals(Duration.ofMinutes(150), DriveSyncScheduler.calculateInitialDelayForPeriodicSync(threeAm))

        val twoPm = ZonedDateTime.of(2026, 11, 23, 14, 0, 0, 0, romeZone)
        assertFalse(DriveSyncScheduler.isQuietNightHours(twoPm))
        assertEquals(Duration.ZERO, DriveSyncScheduler.calculateInitialDelayForPeriodicSync(twoPm))
    }

    @Test
    fun `delay before 0600 points to same day at 0600`() {
        val now = ZonedDateTime.of(2026, 11, 22, 4, 30, 0, 0, romeZone)
        val delay = DriveSyncScheduler.calculateInitialDelayToSixAm(now)
        assertEquals(Duration.ofMinutes(90), delay)
    }

    @Test
    fun `delay at exact 0600 or after points to next day at 0600`() {
        val exactSix = ZonedDateTime.of(2026, 11, 22, 6, 0, 0, 0, romeZone)
        assertEquals(Duration.ofHours(24), DriveSyncScheduler.calculateInitialDelayToSixAm(exactSix))

        val morning = ZonedDateTime.of(2026, 11, 22, 8, 15, 0, 0, romeZone)
        assertEquals(Duration.ofHours(21).plusMinutes(45), DriveSyncScheduler.calculateInitialDelayToSixAm(morning))
    }

    @Test
    fun `delay crosses spring DST transition cleanly to local 0600`() {
        // Ultima domenica di marzo 2026: 29 marzo 2026 alle 02:00 CET -> 03:00 CEST (giorno da 23h)
        val beforeSpringDst = ZonedDateTime.of(2026, 3, 28, 22, 0, 0, 0, romeZone)
        val delay = DriveSyncScheduler.calculateInitialDelayToSixAm(beforeSpringDst)
        assertEquals(Duration.ofHours(7), delay)
        assertEquals(6, beforeSpringDst.plus(delay).hour)
    }

    @Test
    fun `delay crosses autumn DST transition cleanly to local 0600`() {
        // Ultima domenica di ottobre 2026: 25 ottobre 2026 alle 03:00 CEST -> 02:00 CET (giorno da 25h)
        val beforeAutumnDst = ZonedDateTime.of(2026, 10, 24, 22, 0, 0, 0, romeZone)
        val delay = DriveSyncScheduler.calculateInitialDelayToSixAm(beforeAutumnDst)
        assertEquals(Duration.ofHours(9), delay)
        assertEquals(6, beforeAutumnDst.plus(delay).hour)
    }
}
