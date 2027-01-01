package com.music.bitchord.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal enum class AdhanPrayer(val label: String) {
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

internal enum class AdhanLocation(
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
internal object DesktopAdhan {
    private const val FAJR_ANGLE = 19.5
    private const val ISHA_ANGLE = 17.5
    private const val SUNRISE_SUNSET_ANGLE = -50.0 / 60.0
    private const val ASR_SHADOW_FACTOR = 1.0
    private const val DHUHR_ADJUSTMENT_MINUTES = 1L

    data class PrayerTimes(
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

/** User preferences for the opt-in adhan feature; off unless the listener switches it on. */
internal object DesktopAdhanSettings {
    private const val KEY_ENABLED = "adhan_enabled"
    private const val KEY_FILE = "adhan_file"
    private const val KEY_RESUME = "adhan_resume_after"
    private const val KEY_LOCATION = "adhan_location"
    private const val KEY_PRAYERS = "adhan_prayers"

    private val persistence = DesktopPersistence()

    var enabled: Boolean by mutableStateOf(persistence.boolean(KEY_ENABLED, false))
        private set
    var filePath: String by mutableStateOf(persistence.string(KEY_FILE, ""))
        private set
    var resumeAfter: Boolean by mutableStateOf(persistence.boolean(KEY_RESUME, true))
        private set
    var location: AdhanLocation by mutableStateOf(
        AdhanLocation.fromStored(persistence.string(KEY_LOCATION, AdhanLocation.CAIRO.name)),
    )
        private set
    var prayers: Set<AdhanPrayer> by mutableStateOf(
        AdhanPrayer.parseSet(persistence.string(KEY_PRAYERS, "")),
    )
        private set

    fun updateEnabled(value: Boolean) {
        if (enabled == value) return
        persistence.saveBoolean(KEY_ENABLED, value)
        enabled = value
    }

    fun chooseFile(value: String) {
        val trimmed = value.trim()
        if (filePath == trimmed) return
        persistence.saveString(KEY_FILE, trimmed)
        filePath = trimmed
    }

    fun updateResumeAfter(value: Boolean) {
        if (resumeAfter == value) return
        persistence.saveBoolean(KEY_RESUME, value)
        resumeAfter = value
    }

    fun cycleLocation() {
        val next = AdhanLocation.entries[(location.ordinal + 1) % AdhanLocation.entries.size]
        persistence.saveString(KEY_LOCATION, next.name)
        location = next
    }

    fun setPrayer(prayer: AdhanPrayer, active: Boolean) {
        val next = if (active) prayers + prayer else prayers - prayer
        persistence.saveString(KEY_PRAYERS, next.joinToString(",") { it.name })
        prayers = next
    }

    fun resolvedFile(): File? {
        val raw = filePath.trim()
        if (raw.isEmpty()) return null
        val expanded = if (raw.startsWith("~/")) {
            System.getProperty("user.home").trimEnd('/') + raw.drop(1)
        } else {
            raw
        }
        return File(expanded).takeIf { it.isFile }
    }
}

/**
 * Ticks a few times a minute, and when a prayer time arrives pauses whatever is playing, plays the
 * configured adhan file through the system audio stack, then optionally resumes the music.
 */
internal class DesktopAdhanScheduler(
    private val playbackService: DesktopPlaybackService?,
    private val clock: () -> ZonedDateTime = { ZonedDateTime.now() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val launchProcess: (List<String>) -> Process = ::startProcess,
) {
    private var job: Job? = null
    @Volatile private var activeProcess: Process? = null
    @Volatile private var lastFiredKey: String? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                runCatching { tick() }.onFailure {
                    DesktopTrackLog.log("adhan scheduler tick failed: ${it.message}")
                }
                delay(15_000L)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        activeProcess?.let { proc ->
            runCatching { proc.destroy() }
        }
        activeProcess = null
    }

    internal suspend fun tick() {
        if (!DesktopAdhanSettings.enabled) return
        val now = clock()
        val times = DesktopAdhan.prayerTimes(now.toLocalDate(), DesktopAdhanSettings.location)
        val prayer = DesktopAdhan.duePrayer(
            times = times,
            now = now,
            enabled = DesktopAdhanSettings.prayers,
            lastFiredKey = lastFiredKey,
        ) ?: return
        lastFiredKey = "${now.toLocalDate()}|${prayer.name}"
        fire(prayer)
    }

    private fun fire(prayer: AdhanPrayer) {
        val file = DesktopAdhanSettings.resolvedFile()
        if (file == null) {
            DesktopTrackLog.log("adhan time (${prayer.label}) but no adhan audio file is configured")
            return
        }
        val service = playbackService
        val wasPlaying = service?.engine?.state?.value?.isPlaying == true
        DesktopTrackLog.log("adhan time: ${prayer.label} — pausing music and playing ${file.name}")
        service?.pause()
        DesktopPlayerHost.showMessage("${prayer.label} — adhan")
        try {
            playFile(file)
        } finally {
            if (wasPlaying && DesktopAdhanSettings.resumeAfter) {
                service?.play()
            }
        }
    }

    private fun playFile(file: File) {
        val commands = adhanCommands(file)
        if (commands.isEmpty()) {
            DesktopTrackLog.log("adhan playback failed: no audio player found (mpv, ffplay, paplay, pw-play, aplay)")
            return
        }
        for (command in commands) {
            val process = runCatching { launchProcess(command) }.getOrNull() ?: continue
            activeProcess = process
            try {
                if (!process.waitFor(MAX_ADHAN_MINUTES, TimeUnit.MINUTES)) {
                    process.destroy()
                }
            } catch (_: InterruptedException) {
                process.destroy()
                Thread.currentThread().interrupt()
            } finally {
                activeProcess = null
            }
            return
        }
        DesktopTrackLog.log("adhan playback failed: no audio player could start")
    }

    private fun adhanCommands(file: File): List<List<String>> {
        val path = file.absolutePath
        val isWav = file.extension.equals("wav", ignoreCase = true)
        val candidates = mutableListOf<List<String>>()
        if (DesktopPlatform.isMac) candidates += listOf("afplay", path)
        if (isWav) {
            candidates += listOf("paplay", path)
            candidates += listOf("pw-play", path)
            candidates += listOf("aplay", "-q", path)
        }
        candidates += listOf("mpv", "--no-video", "--really-quiet", path)
        candidates += listOf("ffplay", "-nodisp", "-autoexit", "-loglevel", "quiet", "-i", path)
        if (!isWav) {
            candidates += listOf("paplay", path)
            candidates += listOf("pw-play", path)
        }
        return candidates.filter { executableOnPath(it.first()) }
    }

    private fun executableOnPath(name: String): Boolean {
        val path = System.getenv("PATH").orEmpty()
        return path.split(File.pathSeparator).any { dir ->
            val candidate = File(dir, name)
            candidate.isFile && candidate.canExecute()
        }
    }

    companion object {
        private const val MAX_ADHAN_MINUTES = 10L

        private fun startProcess(command: List<String>): Process =
            ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
    }
}
