package com.music.bitchord.desktop

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopAdhanTest {

    private val cairo = ZoneId.of("Africa/Cairo")

    private fun minutesBetween(actual: LocalDateTime, hour: Int, minute: Int): Long {
        val expected = LocalDateTime.of(actual.toLocalDate(), java.time.LocalTime.of(hour, minute))
        return java.time.Duration.between(expected, actual).toMinutes()
    }

    @Test
    fun cairoDecemberTwentyFifthMatchesEgyptianAuthority() {
        val times = DesktopAdhan.prayerTimes(LocalDate.of(2026, 12, 25), AdhanLocation.CAIRO)
        // Verified reference for Cairo on 25 Dec 2026.
        assertTrue(kotlin.math.abs(minutesBetween(times.fajr, 5, 16)) <= 2, "fajr=${times.fajr}")
        assertTrue(kotlin.math.abs(minutesBetween(times.dhuhr, 11, 56)) <= 2, "dhuhr=${times.dhuhr}")
        assertTrue(kotlin.math.abs(minutesBetween(times.asr, 14, 43)) <= 2, "asr=${times.asr}")
        assertTrue(kotlin.math.abs(minutesBetween(times.maghrib, 17, 2)) <= 2, "maghrib=${times.maghrib}")
        assertTrue(kotlin.math.abs(minutesBetween(times.isha, 18, 25)) <= 2, "isha=${times.isha}")
    }

    @Test
    fun prayerOrderIsAlwaysValid() {
        for (day in listOf(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 6, 21), LocalDate.of(2026, 12, 31))) {
            val times = DesktopAdhan.prayerTimes(day, AdhanLocation.CAIRO)
            assertTrue(times.fajr.isBefore(times.sunrise), "$day fajr<sunrise")
            assertTrue(times.sunrise.isBefore(times.dhuhr), "$day sunrise<dhuhr")
            assertTrue(times.dhuhr.isBefore(times.asr), "$day dhuhr<asr")
            assertTrue(times.asr.isBefore(times.maghrib), "$day asr<maghrib")
            assertTrue(times.maghrib.isBefore(times.isha), "$day maghrib<isha")
        }
    }

    @Test
    fun mansouraAlexandriaAndAswanAllCompute() {
        val day = LocalDate.of(2026, 12, 31)
        for (location in AdhanLocation.entries) {
            val times = DesktopAdhan.prayerTimes(day, location)
            assertTrue(times.fajr.isBefore(times.isha), "${location.label} order")
        }
    }

    @Test
    fun duePrayerFiresOnlyInsideWindowAndOnce() {
        val times = DesktopAdhan.prayerTimes(LocalDate.of(2026, 12, 25), AdhanLocation.CAIRO)
        val atDhuhr = times.dhuhr.atZone(cairo)
        assertEquals(AdhanPrayer.DHUHR, DesktopAdhan.duePrayer(times, atDhuhr))
        assertEquals(
            AdhanPrayer.DHUHR,
            DesktopAdhan.duePrayer(times, atDhuhr.plusSeconds(30), windowSeconds = 60),
        )
        assertNull(DesktopAdhan.duePrayer(times, atDhuhr.plusSeconds(61), windowSeconds = 60))
        assertNull(DesktopAdhan.duePrayer(times, atDhuhr.minusSeconds(1)))
        // Already fired: deduped.
        assertNull(
            DesktopAdhan.duePrayer(
                times,
                atDhuhr.plusSeconds(5),
                lastFiredKey = "2026-12-25|DHUHR",
            ),
        )
        // Disabled prayer does not fire.
        assertNull(DesktopAdhan.duePrayer(times, atDhuhr, enabled = setOf(AdhanPrayer.FAJR)))
    }

    @Test
    fun nextPrayerRollsIntoTomorrow() {
        val times = DesktopAdhan.prayerTimes(LocalDate.of(2026, 12, 25), AdhanLocation.CAIRO)
        val afterIsha = times.isha.atZone(cairo).plusMinutes(10)
        val next = DesktopAdhan.nextPrayer(afterIsha, AdhanLocation.CAIRO)
        assertNotNull(next)
        assertEquals(AdhanPrayer.FAJR, next.first)
        assertEquals(LocalDate.of(2026, 12, 26), next.second.toLocalDate())
        val beforeFajr = times.fajr.atZone(cairo).minusMinutes(10)
        val upcoming = DesktopAdhan.nextPrayer(beforeFajr, AdhanLocation.CAIRO)
        assertNotNull(upcoming)
        assertEquals(AdhanPrayer.FAJR, upcoming.first)
        assertEquals(LocalDate.of(2026, 12, 25), upcoming.second.toLocalDate())
    }

    @Test
    fun prayerSetParsingDefaultsToAllWhenMissing() {
        assertEquals(AdhanPrayer.entries.toSet(), AdhanPrayer.parseSet(""))
        assertEquals(setOf(AdhanPrayer.FAJR, AdhanPrayer.ISHA), AdhanPrayer.parseSet("fajr, ISHA"))
        assertEquals(AdhanPrayer.entries.toSet(), AdhanPrayer.parseSet("bogus"))
    }

    @Test
    fun duePrayerHandlesZonedClockInEgypt() {
        val times = DesktopAdhan.prayerTimes(LocalDate.of(2026, 12, 25), AdhanLocation.CAIRO)
        val now = ZonedDateTime.of(times.maghrib, cairo)
        assertEquals(AdhanPrayer.MAGHRIB, DesktopAdhan.duePrayer(times, now))
        assertFalse(DesktopAdhan.duePrayer(times, now.minusMinutes(5)) == AdhanPrayer.MAGHRIB)
    }
}
