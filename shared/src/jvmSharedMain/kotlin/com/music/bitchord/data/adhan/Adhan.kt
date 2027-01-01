package com.music.bitchord.data.adhan

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.tan

public enum class AdhanPrayer(val label: String) {
    FAJR("Fajr"),
    DHUHR("Dhuhr"),
    ASR("Asr"),
    MAGHRIB("Maghrib"),
    ISHA("Isha"),
    ;

    companion object {
        fun parseSet(raw: String): Set<AdhanPrayer> {
            val stored = raw.split(',').map(String::trim).filter(String::isNotEmpty)
                .mapNotNull { name -> entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
                .toSet()
            return stored.ifEmpty { entries.toSet() }
        }
    }
}

public enum class AdhanLocation(
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val zoneId: ZoneId = ZoneId.of("Africa/Cairo"),
) {
    CAIRO("Cairo", 30.0444, 31.2357),
    MANSOURA("Mansoura", 31.0439, 31.3765),
    ALEXANDRIA("Alexandria", 31.2001, 29.9187),
    ASWAN("Aswan", 24.0889, 32.8998),
    ;

    companion object {
        fun fromStored(value: String): AdhanLocation =
            entries.firstOrNull { it.name == value } ?: CAIRO
    }
}

/**
 * Offline prayer times using the Egyptian General Authority of Survey parameters — the same
 * convention as the widely used Adhan libraries (Aladhan method 5):
 * Fajr 19.5°, Isha 17.5°, Maghrib at sunset, Asr shadow factor 1, Dhuhr +1 minute.
 * The astronomy follows Jean Meeus / adhan-js.
 */

public data class PrayerTimes(
    val date: LocalDate,
    val fajr: LocalDateTime,
    val sunrise: LocalDateTime,
    val dhuhr: LocalDateTime,
    val asr: LocalDateTime,
    val maghrib: LocalDateTime,
    val isha: LocalDateTime,
) {
    fun timeOf(prayer: AdhanPrayer): LocalDateTime = when (prayer) {
        AdhanPrayer.FAJR -> fajr
        AdhanPrayer.DHUHR -> dhuhr
        AdhanPrayer.ASR -> asr
        AdhanPrayer.MAGHRIB -> maghrib
        AdhanPrayer.ISHA -> isha
    }
}

public object Adhan {

    private const val FAJR_ANGLE = 19.5
    private const val ISHA_ANGLE = 17.5
    private const val SUNRISE_SUNSET_ANGLE = -50.0 / 60.0
    private const val ASR_SHADOW_FACTOR = 1.0
    private const val DHUHR_ADJUSTMENT_MINUTES = 1L


    private data class SolarPosition(
        val declination: Double,
        val rightAscension: Double,
        val siderealTime: Double,
    )

    private fun unwind(angle: Double): Double {
        val wrapped = angle % 360.0
        return if (wrapped < 0.0) wrapped + 360.0 else wrapped
    }

    private fun closestAngle(angle: Double): Double =
        if (angle in -180.0..180.0) angle else angle - 360.0 * round(angle / 360.0)

    private fun julianDay(year: Int, month: Int, day: Int): Double {
        var y = year
        var m = month
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = y / 100
        val b = 2 - a + a / 4
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
    }

    private fun solarPosition(julianDay: Double): SolarPosition {
        val t = (julianDay - 2451545.0) / 36525.0
        val l0 = unwind(280.4664567 + 36000.76983 * t + 0.0003032 * t * t)
        val lp = unwind(218.3165 + 481267.8813 * t)
        val omega = unwind(125.04452 - 1934.136261 * t + 0.0020708 * t * t + (t * t * t) / 450000.0)
        val m = unwind(357.52911 + 35999.05029 * t - 0.0001537 * t * t)
        val c = (1.914602 - 0.004817 * t - 0.000014 * t * t) * sin(Math.toRadians(m)) +
            (0.019993 - 0.000101 * t) * sin(Math.toRadians(2 * m)) +
            0.000289 * sin(Math.toRadians(3 * m))
        val trueLongitude = l0 + c
        val node = 125.04 - 1934.136 * t
        val apparentLongitude = Math.toRadians(
            unwind(trueLongitude - 0.00569 - 0.00478 * sin(Math.toRadians(node))),
        )
        val dPsi = -(17.2 / 3600.0) * sin(Math.toRadians(omega)) -
            (1.32 / 3600.0) * sin(Math.toRadians(2 * l0)) -
            (0.23 / 3600.0) * sin(Math.toRadians(2 * lp)) +
            (0.21 / 3600.0) * sin(Math.toRadians(2 * omega))
        val dEps = (9.2 / 3600.0) * cos(Math.toRadians(omega)) +
            (0.57 / 3600.0) * cos(Math.toRadians(2 * l0)) +
            (0.10 / 3600.0) * cos(Math.toRadians(2 * lp)) -
            (0.09 / 3600.0) * cos(Math.toRadians(2 * omega))
        val eps0 = 23.439291 - 0.013004167 * t - 0.0000001639 * t * t + 0.0000005036 * t * t * t
        val eps = Math.toRadians(eps0 + 0.00256 * cos(Math.toRadians(node)))
        val declination = Math.toDegrees(asin(sin(eps) * sin(apparentLongitude)))
        val rightAscension = unwind(
            Math.toDegrees(atan2(cos(eps) * sin(apparentLongitude), cos(apparentLongitude))),
        )
        val meanSidereal = unwind(
            280.46061837 + 360.98564736629 * (julianDay - 2451545.0) +
                0.000387933 * t * t - (t * t * t) / 38710000.0,
        )
        val apparentSidereal = unwind(
            meanSidereal + dPsi * cos(Math.toRadians(eps0 + dEps)),
        )
        return SolarPosition(declination, rightAscension, apparentSidereal)
    }

    private fun interpolate(y2: Double, y1: Double, y3: Double, n: Double): Double {
        val a = y2 - y1
        val b = y3 - y2
        val c = b - a
        return y2 + (n / 2.0) * (a + b + n * c)
    }

    private fun interpolateAngles(y2: Double, y1: Double, y3: Double, n: Double): Double {
        val a = unwind(y2 - y1)
        val b = unwind(y3 - y2)
        val c = b - a
        return y2 + (n / 2.0) * (a + b + n * c)
    }

    private fun altitude(latitude: Double, declination: Double, hourAngle: Double): Double =
        Math.toDegrees(
            asin(
                sin(Math.toRadians(latitude)) * sin(Math.toRadians(declination)) +
                    cos(Math.toRadians(latitude)) * cos(Math.toRadians(declination)) *
                    cos(Math.toRadians(hourAngle)),
            ),
        )

    private class SolarDay(
        private val latitude: Double,
        private val longitude: Double,
        day: LocalDate,
    ) {
        private val theta0: Double
        private val rightAscension: DoubleArray
        private val declination: DoubleArray
        private val m0: Double
        val transit: Double

        init {
            val jd = julianDay(day.year, day.monthValue, day.dayOfMonth)
            val prev = solarPosition(jd - 1)
            val cur = solarPosition(jd)
            val next = solarPosition(jd + 1)
            theta0 = cur.siderealTime
            rightAscension = doubleArrayOf(prev.rightAscension, cur.rightAscension, next.rightAscension)
            declination = doubleArrayOf(prev.declination, cur.declination, next.declination)
            val approx = (rightAscension[1] - longitude - theta0) / 360.0
            m0 = approx - floor(approx)
            val theta = unwind(theta0 + 360.985647 * m0)
            val ra = unwind(interpolateAngles(rightAscension[1], rightAscension[0], rightAscension[2], m0))
            val hourAngle = closestAngle(theta + longitude - ra)
            val deltaM = hourAngle / -360.0
            transit = (m0 + deltaM) * 24.0
        }

        fun hourAngleTime(targetAltitude: Double, afterTransit: Boolean): Double? {
            val dec2 = declination[1]
            val latRad = Math.toRadians(latitude)
            val decRad = Math.toRadians(dec2)
            val numerator = sin(Math.toRadians(targetAltitude)) - sin(latRad) * sin(decRad)
            val denominator = cos(latRad) * cos(decRad)
            val ratio = numerator / denominator
            if (ratio !in -1.0..1.0) return null
            val h0 = Math.toDegrees(acos(ratio))
            val m = m0 + (if (afterTransit) h0 / 360.0 else -h0 / 360.0)
            val theta = unwind(theta0 + 360.985647 * m)
            val ra = unwind(interpolateAngles(rightAscension[1], rightAscension[0], rightAscension[2], m))
            val dec = interpolate(declination[1], declination[0], declination[2], m)
            val hourAngle = theta + longitude - ra
            val sunAltitude = altitude(latitude, dec, hourAngle)
            val deltaM = (sunAltitude - targetAltitude) /
                (360.0 * cos(Math.toRadians(dec)) * cos(latRad) * sin(Math.toRadians(hourAngle)))
            return (m + deltaM) * 24.0
        }

        fun asrTime(shadowFactor: Double): Double? {
            val dec = declination[1]
            val noonZenithTan = tan(Math.toRadians(abs(latitude - dec)))
            val inverse = shadowFactor + noonZenithTan
            val targetAltitude = Math.toDegrees(atan(1.0 / inverse))
            return hourAngleTime(targetAltitude, afterTransit = true)
        }

        fun sunrise(): Double? = hourAngleTime(SUNRISE_SUNSET_ANGLE, afterTransit = false)
        fun sunset(): Double? = hourAngleTime(SUNRISE_SUNSET_ANGLE, afterTransit = true)
    }

    private fun tzOffsetHours(day: LocalDate, zone: ZoneId): Double {
        val noon = day.atTime(12, 0).atZone(zone)
        return noon.offset.totalSeconds / 3600.0
    }

    private fun toLocal(
        day: LocalDate,
        utHours: Double?,
        offsetHours: Double,
        zone: ZoneId,
    ): LocalDateTime {
        requireNotNull(utHours) { "Sun does not reach the requested altitude on $day" }
        val localHours = utHours + offsetHours
        val totalMinutes = floor(localHours * 60.0 + 0.5).toLong()
        return day.atStartOfDay(zone).plusMinutes(totalMinutes).toLocalDateTime()
    }

    fun prayerTimes(day: LocalDate, location: AdhanLocation = AdhanLocation.CAIRO): PrayerTimes {
        val solarDay = SolarDay(location.latitude, location.longitude, day)
        val offset = tzOffsetHours(day, location.zoneId)
        val sunrise = toLocal(day, solarDay.sunrise(), offset, location.zoneId)
        val maghrib = toLocal(day, solarDay.sunset(), offset, location.zoneId)
        val fajr = toLocal(day, solarDay.hourAngleTime(-FAJR_ANGLE, afterTransit = false), offset, location.zoneId)
        val isha = toLocal(day, solarDay.hourAngleTime(-ISHA_ANGLE, afterTransit = true), offset, location.zoneId)
        val asr = toLocal(day, solarDay.asrTime(ASR_SHADOW_FACTOR), offset, location.zoneId)
        val dhuhr = toLocal(day, solarDay.transit, offset, location.zoneId)
            .plusMinutes(DHUHR_ADJUSTMENT_MINUTES)
        return PrayerTimes(
            date = day,
            fajr = fajr,
            sunrise = sunrise,
            dhuhr = dhuhr,
            asr = asr,
            maghrib = maghrib,
            isha = isha,
        )
    }

    /**
     * The prayer whose time has just arrived, when it is inside the firing window and was not
     * already fired. A sleeping machine that wakes hours later does not ring a stale adhan.
     */
    fun duePrayer(
        times: PrayerTimes,
        now: ZonedDateTime,
        enabled: Set<AdhanPrayer> = AdhanPrayer.entries.toSet(),
        lastFiredKey: String? = null,
        windowSeconds: Long = 60L,
    ): AdhanPrayer? {
        val zone = now.zone
        for (prayer in AdhanPrayer.entries) {
            if (prayer !in enabled) continue
            val at = times.timeOf(prayer).atZone(zone)
            if (now.isBefore(at)) continue
            if (!now.isBefore(at.plusSeconds(windowSeconds))) continue
            val key = "${times.date}|${prayer.name}"
            if (key == lastFiredKey) continue
            return prayer
        }
        return null
    }

    fun nextPrayer(
        now: ZonedDateTime,
        location: AdhanLocation = AdhanLocation.CAIRO,
        enabled: Set<AdhanPrayer> = AdhanPrayer.entries.toSet(),
    ): Pair<AdhanPrayer, ZonedDateTime>? {
        if (enabled.isEmpty()) return null
        for (dayOffset in 0L..1L) {
            val date = now.toLocalDate().plusDays(dayOffset)
            val times = prayerTimes(date, location)
            for (prayer in AdhanPrayer.entries) {
                if (prayer !in enabled) continue
                val at = times.timeOf(prayer).atZone(now.zone)
                if (at.isAfter(now)) return prayer to at
            }
        }
        return null
    }
}
