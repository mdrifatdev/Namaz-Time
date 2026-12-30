package com.mdrifatdev.namaztime

import android.app.*
import android.content.*
import android.media.AudioManager
import android.os.Build
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.batoulapps.adhan.*
import com.batoulapps.adhan.data.DateComponents
import kotlinx.coroutines.flow.first
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.time.*
import java.util.*

internal const val APP_LANGUAGE_PREFERENCES = "namaz_language"
internal const val APP_LANGUAGE_KEY = "language"

val Context.appDataStore by preferencesDataStore("namaz_settings")

enum class Prayer(val title: String, val default: LocalTime) { Fajr("Fajr", LocalTime.of(5,0)), Dhuhr("Dhuhr", LocalTime.of(12,15)), Asr("Asr", LocalTime.of(16,0)), Maghrib("Maghrib", LocalTime.of(17,45)), Isha("Isha", LocalTime.of(19,30)) }

fun Prayer.localizedName(language: String): String = when {
    language != "bn" -> title
    this == Prayer.Fajr -> "ফজর"
    this == Prayer.Dhuhr -> "যোহর"
    this == Prayer.Asr -> "আসর"
    this == Prayer.Maghrib -> "মাগরিব"
    else -> "ইশা"
}
data class Reminder(
    val time: LocalTime,
    val offset: Int,
    val enabled: Boolean,
    val silentEnabled: Boolean = false,
    val silentMinutes: Int = 10,
    val quietMode: PrayerMode = PrayerMode.DND
)
enum class PrayerMode { DND, SILENT, VIBRATE }

internal fun effectivePrayerMode(modes: Collection<PrayerMode>): PrayerMode? =
    modes.maxByOrNull {
        when (it) {
            PrayerMode.DND -> 3
            PrayerMode.SILENT -> 2
            PrayerMode.VIBRATE -> 1
        }
    }

data class AppSettings(
    val reminders: Map<Prayer, Reminder>,
    val live: Boolean = true,
    val theme: String = "system",
    val soundStyle: String = "chime",
    val district: String = "Dhaka",
    val language: String = "en",
    val remindersPaused: Boolean = false,
    val phoneModesPaused: Boolean = false,
    val customLatitude: Double? = null,
    val customLongitude: Double? = null
)

fun AppSettings.customLocationOrNull(): Pair<Double, Double>? {
    val latitude = customLatitude ?: return null
    val longitude = customLongitude ?: return null
    if (!latitude.isFinite() || !longitude.isFinite()) return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return latitude to longitude
}

fun AppSettings.locationPoint(): Pair<Double, Double> =
    customLocationOrNull() ?: Districts.all[district] ?: Districts.all.getValue("Dhaka")
data class Waqt(val prayer: Prayer, val start: LocalTime, val end: LocalTime)
data class ForbiddenTime(val title: String, val time: LocalTime)
data class HijriDate(val day: Int, val month: Int, val year: Int, val monthName: String)

fun defaultAppSettings(): AppSettings = AppSettings(
    Prayer.values().associateWith { Reminder(it.default, 5, true) },
    language = Locale.getDefault().language.takeIf { it == "bn" } ?: "en"
)

object SettingsStore {
    private fun t(p: Prayer) = stringPreferencesKey("time_${p.name.lowercase()}")
    private fun o(p: Prayer) = intPreferencesKey("offset_${p.name.lowercase()}")
    private fun e(p: Prayer) = booleanPreferencesKey("enabled_${p.name.lowercase()}")
    private fun silentEnabled(p: Prayer) = booleanPreferencesKey("silent_enabled_${p.name.lowercase()}")
    private fun silentMinutes(p: Prayer) = intPreferencesKey("silent_minutes_${p.name.lowercase()}")
    private fun quietMode(p: Prayer) = stringPreferencesKey("quiet_mode_${p.name.lowercase()}")
    private val live = booleanPreferencesKey("live")
    private val theme = stringPreferencesKey("theme")
    private val soundStyle = stringPreferencesKey("sound_style")
    private val district = stringPreferencesKey("district")
    private val latitude = doublePreferencesKey("custom_latitude")
    private val longitude = doublePreferencesKey("custom_longitude")
    private val language = stringPreferencesKey("language")
    private val remindersPaused = booleanPreferencesKey("reminders_paused")
    private val phoneModesPaused = booleanPreferencesKey("phone_modes_paused")

    private fun legacyString(prefs: android.content.SharedPreferences, key: String, default: String): String = prefs.all[key]?.toString() ?: default
    private fun legacyBoolean(prefs: android.content.SharedPreferences, key: String, default: Boolean): Boolean = (prefs.all[key] as? Boolean) ?: default
    suspend fun hasSavedSettings(context: Context): Boolean =
        context.appDataStore.data.first().asMap().isNotEmpty() ||
            context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE).all.isNotEmpty() ||
            context.getSharedPreferences(APP_LANGUAGE_PREFERENCES, Context.MODE_PRIVATE).contains(APP_LANGUAGE_KEY)

    suspend fun load(context: Context): AppSettings {
        val d = context.appDataStore.data.first()
        val old = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        val map = Prayer.values().associateWith { p ->
            val key = p.name.lowercase()
            val oldTime = old.all["flutter.prayer_time_$key"]?.toString()
            val time = runCatching { LocalTime.parse(d[t(p)] ?: oldTime ?: p.default.toString()) }.getOrDefault(p.default)
            val oldOffset = when (val value = old.all["flutter.prayer_offset_$key"]) {
                is Number -> value.toInt()
                is String -> value.toIntOrNull() ?: 5
                else -> 5
            }
            Reminder(
                time = time,
                offset = (d[o(p)] ?: oldOffset).coerceIn(0,120),
                enabled = d[e(p)] ?: legacyBoolean(old, "flutter.prayer_reminder_enabled_$key", true),
                silentEnabled = d[silentEnabled(p)] ?: false,
                silentMinutes = (d[silentMinutes(p)] ?: 10).coerceIn(1, SilentScheduler.MAX_DURATION_MINUTES),
                quietMode = d[quietMode(p)]?.let { savedMode ->
                    PrayerMode.entries.firstOrNull { it.name == savedMode }
                } ?: PrayerMode.DND
            )
        }
        val savedDistrict = d[district] ?: legacyString(old, "district", "Dhaka")
        val savedLatitude = d[latitude]
        val savedLongitude = d[longitude]
        val customLocation = if (savedLatitude != null && savedLongitude != null &&
            savedLatitude.isFinite() && savedLongitude.isFinite() &&
            savedLatitude in -90.0..90.0 && savedLongitude in -180.0..180.0
        ) savedLatitude to savedLongitude else null
        val deviceLanguage = Locale.getDefault().language.takeIf { it == "bn" } ?: "en"
        val savedLanguage = d[language]
            ?: context.getSharedPreferences(APP_LANGUAGE_PREFERENCES, Context.MODE_PRIVATE).getString(APP_LANGUAGE_KEY, deviceLanguage)
            ?: deviceLanguage
        val savedTheme = (d[theme] ?: legacyString(old, "flutter.theme_mode", "system")).takeIf { it in setOf("system", "light", "dark") } ?: "system"
        return AppSettings(
            reminders = map,
            live = d[live] ?: legacyBoolean(old, "flutter.live_notification", true),
            theme = savedTheme,
            soundStyle = (d[soundStyle] ?: legacyString(old, "flutter.reminder_sound_style", "chime"))
                .let { if (it in setOf("chime", "bell", "tone", "reminder")) it else "chime" },
            district = savedDistrict.takeIf { it in Districts.all } ?: "Dhaka",
            language = savedLanguage.takeIf { it in setOf("en", "bn") } ?: "en",
            remindersPaused = d[remindersPaused] ?: false,
            phoneModesPaused = d[phoneModesPaused] ?: false,
            customLatitude = customLocation?.first,
            customLongitude = customLocation?.second
        )
    }

    suspend fun save(context: Context, settings: AppSettings) {
        context.appDataStore.edit { p -> settings.reminders.forEach { (pr, r) ->
            p[t(pr)] = r.time.toString()
            p[o(pr)] = r.offset
            p[e(pr)] = r.enabled
            p[silentEnabled(pr)] = r.silentEnabled
            p[silentMinutes(pr)] = r.silentMinutes.coerceIn(1, SilentScheduler.MAX_DURATION_MINUTES)
            p[quietMode(pr)] = r.quietMode.name
        }; p[live]=settings.live; p[theme]=settings.theme; p[soundStyle]=settings.soundStyle; p[district]=settings.district; p[language]=settings.language
            p[remindersPaused]=settings.remindersPaused; p[phoneModesPaused]=settings.phoneModesPaused
            val customLocation = settings.customLocationOrNull()
            if (customLocation != null) {
                p[latitude] = customLocation.first
                p[longitude] = customLocation.second
            } else {
                p.remove(latitude)
                p.remove(longitude)
            }
        }
        context.getSharedPreferences(APP_LANGUAGE_PREFERENCES, Context.MODE_PRIVATE)
            .edit().putString(APP_LANGUAGE_KEY, settings.language).apply()
    }
}

object Districts { val all = mapOf("Dhaka" to Pair(23.8103,90.4125), "Rangpur" to Pair(25.7439,89.2752), "Chattogram" to Pair(22.3569,91.7832), "Rajshahi" to Pair(24.3745,88.6042), "Khulna" to Pair(22.8456,89.5403), "Sylhet" to Pair(24.8949,91.8687), "Barishal" to Pair(22.7010,90.3535), "Mymensingh" to Pair(24.7471,90.4203)) }

private fun prayerTimes(settings: AppSettings, date: LocalDate): PrayerTimes {
    val point = settings.locationPoint()
    val params = CalculationMethod.KARACHI.getParameters().also { it.madhab = Madhab.HANAFI }
    return PrayerTimes(Coordinates(point.first, point.second), DateComponents(date.year, date.monthValue, date.dayOfMonth), params)
}

private fun localTime(date: Date): LocalTime = date.toInstant().atZone(ZoneId.systemDefault()).toLocalTime().withSecond(0).withNano(0)

fun calculateWaqt(settings: AppSettings, date: LocalDate = LocalDate.now()): List<Waqt> {
    val times = prayerTimes(settings, date)
    val fajr=localTime(times.fajr); val sunrise=localTime(times.sunrise); val dhuhr=localTime(times.dhuhr); val asr=localTime(times.asr); val sunset=localTime(times.maghrib); val isha=localTime(times.isha)
    return listOf(Waqt(Prayer.Fajr,fajr,sunrise), Waqt(Prayer.Dhuhr,dhuhr,asr), Waqt(Prayer.Asr,asr,sunset), Waqt(Prayer.Maghrib,sunset,isha), Waqt(Prayer.Isha,isha,fajr))
}

fun calculateForbiddenTimes(settings: AppSettings, date: LocalDate = LocalDate.now()): List<ForbiddenTime> {
    val times = prayerTimes(settings, date)
    return listOf(ForbiddenTime("Sunrise", localTime(times.sunrise)), ForbiddenTime("Solar noon", localTime(times.dhuhr)), ForbiddenTime("Sunset", localTime(times.maghrib)))
}

fun approximateHijri(date: LocalDate): HijriDate {
    val hijri = HijrahDate.from(date)
    val month = hijri.get(ChronoField.MONTH_OF_YEAR)
    return HijriDate(
        hijri.get(ChronoField.DAY_OF_MONTH),
        month,
        hijri.get(ChronoField.YEAR),
        listOf("Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani", "Jumada al-Awwal", "Jumada al-Thani", "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah")[month - 1]
    )
}

internal fun nextReminderDateTime(
    now: LocalDateTime,
    reminderTime: LocalTime,
    offsetMinutes: Int,
    justTriggered: Boolean = false,
    earlyTolerance: Duration = Duration.ofSeconds(5)
): LocalDateTime {
    var at = LocalDateTime.of(now.toLocalDate(), reminderTime).minusMinutes(offsetMinutes.toLong())
    val effectiveNow = if (justTriggered && now.isBefore(at) && Duration.between(now, at) <= earlyTolerance) at else now
    if (!at.isAfter(effectiveNow)) at = at.plusDays(1)
    return at
}

internal fun currentWaqtStart(now: LocalDateTime, waqt: Waqt): LocalDateTime {
    val start = LocalDateTime.of(now.toLocalDate(), waqt.start)
    return if (start.isAfter(now)) start.minusDays(1) else start
}

internal fun scheduledReminderTime(now: LocalDateTime, reminder: Reminder, waqt: Waqt): LocalDateTime {
    val start = currentWaqtStart(now, waqt)
    val base = LocalDateTime.of(start.toLocalDate(), reminder.time).minusMinutes(reminder.offset.toLong())
    return listOf(base.minusDays(1), base, base.plusDays(1)).minBy { candidate ->
        kotlin.math.abs(Duration.between(start, candidate).seconds)
    }
}

object ReminderScheduler {
    fun reschedule(context: Context, settings: AppSettings, triggeredPrayer: String? = null) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val now = LocalDateTime.now()
        Prayer.values().forEach { p ->
            val r = settings.reminders[p]!!
            val intent = Intent(context, ReminderReceiver::class.java)
                .putExtra("prayer", p.name)
                .putExtra("offset", r.offset)
            val pi = PendingIntent.getBroadcast(
                context,
                p.ordinal,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarm.cancel(pi)
            if (settings.remindersPaused || !r.enabled) return@forEach
            val at = nextReminderDateTime(
                now = now,
                reminderTime = r.time,
                offsetMinutes = r.offset,
                justTriggered = triggeredPrayer == p.name
            )
            val trigger = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            try {
                if (Build.VERSION.SDK_INT >= 31 && !alarm.canScheduleExactAlarms()) {
                    alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                    return@forEach
                }
                alarm.setAlarmClock(AlarmManager.AlarmClockInfo(trigger, pi), pi)
            } catch (_: SecurityException) {
                // Keep reminders working if exact-alarm access is revoked by the OS.
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            }
        }
    }
}

object SilentModeController {
    private const val PREFS = "prayer_silent_state"
    private const val ACTIVE_PRAYERS = "active_prayers"
    private const val ACTIVE_MODES = "active_modes"
    private const val PREVIOUS_FILTER = "previous_filter"
    private const val LAST_APPLIED_FILTER = "last_applied_filter"
    private const val PREVIOUS_RINGER_MODE = "previous_ringer_mode"
    private const val LAST_APPLIED_RINGER_MODE = "last_applied_ringer_mode"
    private const val RINGER_MODE_OVERRIDDEN = "ringer_mode_overridden"
    private val lock = Any()

    internal fun sanitizedPreviousFilter(filter: Int): Int =
        if (filter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) {
            NotificationManager.INTERRUPTION_FILTER_ALL
        } else {
            filter
        }

    fun start(context: Context, prayer: String, mode: PrayerMode) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)

        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val active = prefs.getStringSet(ACTIVE_PRAYERS, emptySet()).orEmpty().toMutableSet()
            val modes = readActiveModes(prefs)
            val editor = prefs.edit()
            if (active.isEmpty()) {
                editor.putInt(PREVIOUS_RINGER_MODE, audio.ringerMode)
                if (manager.isNotificationPolicyAccessGranted) {
                    editor.putInt(PREVIOUS_FILTER, sanitizedPreviousFilter(manager.currentInterruptionFilter))
                } else {
                    editor.remove(PREVIOUS_FILTER)
                }
            }
            active.add(prayer)
            modes[prayer] = mode
            editor.putStringSet(ACTIVE_PRAYERS, active)
                .putStringSet(ACTIVE_MODES, modes.map { "${it.key}:${it.value.name}" }.toSet())
                .commit()
            applyActiveMode(context, modes)
        }
    }

    fun end(context: Context, prayer: String) {
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val active = prefs.getStringSet(ACTIVE_PRAYERS, emptySet()).orEmpty().toMutableSet()
            if (!active.remove(prayer)) return
            val modes = readActiveModes(prefs).apply { remove(prayer) }
            if (active.isNotEmpty()) {
                prefs.edit()
                    .putStringSet(ACTIVE_PRAYERS, active)
                    .putStringSet(ACTIVE_MODES, modes.map { "${it.key}:${it.value.name}" }.toSet())
                    .commit()
                applyActiveMode(context, modes)
                return
            }

            prefs.edit().putStringSet(ACTIVE_PRAYERS, emptySet()).putStringSet(ACTIVE_MODES, emptySet()).commit()
            applyActiveMode(context, emptyMap())
            prefs.edit()
                .remove(ACTIVE_PRAYERS).remove(ACTIVE_MODES).remove(PREVIOUS_FILTER)
                .remove(LAST_APPLIED_FILTER).remove(PREVIOUS_RINGER_MODE)
                .remove(LAST_APPLIED_RINGER_MODE).remove(RINGER_MODE_OVERRIDDEN)
                .commit()
        }
    }

    private fun readActiveModes(prefs: android.content.SharedPreferences): MutableMap<String, PrayerMode> =
        prefs.getStringSet(ACTIVE_MODES, emptySet()).orEmpty().mapNotNull { entry ->
            val separator = entry.indexOf(':')
            if (separator <= 0) return@mapNotNull null
            val mode = PrayerMode.entries.firstOrNull { it.name == entry.substring(separator + 1) }
                ?: return@mapNotNull null
            entry.substring(0, separator) to mode
        }.toMap().toMutableMap()

    private fun applyActiveMode(context: Context, modes: Map<String, PrayerMode>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val manager = context.getSystemService(NotificationManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)
        val desiredMode = effectivePrayerMode(modes.values)
        val dndGranted = manager.isNotificationPolicyAccessGranted

        if (desiredMode == PrayerMode.DND && dndGranted) {
            try {
                if (!prefs.contains(PREVIOUS_FILTER)) {
                    prefs.edit()
                        .putInt(PREVIOUS_FILTER, sanitizedPreviousFilter(manager.currentInterruptionFilter))
                        .commit()
                }
                manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                prefs.edit().putInt(LAST_APPLIED_FILTER, NotificationManager.INTERRUPTION_FILTER_PRIORITY).commit()
            } catch (error: SecurityException) {
                prefs.edit().remove(LAST_APPLIED_FILTER).commit()
                android.util.Log.w("SilentMode", "Do Not Disturb access was revoked before silent mode started", error)
            }
        } else {
            restoreDndIfNeeded(prefs, manager, dndGranted)
        }

        val desiredRingerMode = when (desiredMode) {
            PrayerMode.SILENT -> AudioManager.RINGER_MODE_SILENT
            PrayerMode.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
            else -> null
        }
        val overridden = prefs.getBoolean(RINGER_MODE_OVERRIDDEN, false)
        val lastApplied = prefs.getInt(LAST_APPLIED_RINGER_MODE, -1)
        val previous = prefs.getInt(PREVIOUS_RINGER_MODE, audio.ringerMode)
        if (desiredRingerMode != null && !overridden) {
            val expectedCurrent = if (lastApplied == -1) previous else lastApplied
            if (audio.ringerMode != expectedCurrent) {
                prefs.edit().putBoolean(RINGER_MODE_OVERRIDDEN, true).commit()
            } else {
                audio.ringerMode = desiredRingerMode
                prefs.edit().putInt(LAST_APPLIED_RINGER_MODE, audio.ringerMode).commit()
            }
        } else if (desiredRingerMode == null && lastApplied != -1) {
            if (!overridden && audio.ringerMode == lastApplied) {
                audio.ringerMode = previous
            } else if (!overridden && audio.ringerMode != lastApplied) {
                prefs.edit().putBoolean(RINGER_MODE_OVERRIDDEN, true).commit()
            }
            prefs.edit().remove(LAST_APPLIED_RINGER_MODE).commit()
        }
    }

    private fun restoreDndIfNeeded(
        prefs: android.content.SharedPreferences,
        manager: NotificationManager,
        dndGranted: Boolean
    ) {
        if (!dndGranted) {
            prefs.edit().remove(LAST_APPLIED_FILTER).commit()
            return
        }
        val lastApplied = prefs.getInt(LAST_APPLIED_FILTER, -1)
        if (lastApplied == -1) return
        try {
            if (Build.VERSION.SDK_INT >= 35) {
                manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            } else if (manager.currentInterruptionFilter == lastApplied) {
                manager.setInterruptionFilter(
                    sanitizedPreviousFilter(prefs.getInt(PREVIOUS_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL))
                )
            }
            prefs.edit().remove(LAST_APPLIED_FILTER).commit()
        } catch (error: SecurityException) {
            prefs.edit().remove(LAST_APPLIED_FILTER).commit()
            android.util.Log.w("SilentMode", "Do Not Disturb access was revoked before restoring the previous mode", error)
        }
    }
}

internal data class SilentWindowPlan(
    val shouldBeActive: Boolean,
    val nextStart: LocalDateTime,
    val nextEnd: LocalDateTime
)

internal fun computeSilentWindowPlan(
    now: LocalDateTime,
    prayerTime: LocalTime,
    silentMinutes: Int,
    triggeredAction: String? = null,
    earlyTolerance: Duration = Duration.ofSeconds(5)
): SilentWindowPlan {
    val duration = silentMinutes.coerceIn(1, SilentScheduler.MAX_DURATION_MINUTES).toLong()
    val startToday = LocalDateTime.of(now.toLocalDate(), prayerTime)
    val startYesterday = startToday.minusDays(1)
    val endYesterday = startYesterday.plusMinutes(duration)
    val endToday = startToday.plusMinutes(duration)
    val startTomorrow = startToday.plusDays(1)
    val endTomorrow = startTomorrow.plusMinutes(duration)

    val effectiveNow = when (triggeredAction) {
        SilentScheduler.ACTION_ON -> {
            val activeCandidate = listOf(startYesterday, startToday, startTomorrow).firstOrNull { start ->
                now.isBefore(start) && Duration.between(now, start) <= earlyTolerance
            }
            activeCandidate ?: now
        }
        SilentScheduler.ACTION_OFF -> {
            val endCandidate = listOf(endYesterday, endToday).firstOrNull { end ->
                now.isBefore(end) && Duration.between(now, end) <= earlyTolerance
            }
            endCandidate ?: now
        }
        else -> now
    }

    return when {
        !effectiveNow.isBefore(startYesterday) && effectiveNow.isBefore(endYesterday) -> {
            SilentWindowPlan(shouldBeActive = true, nextStart = startToday, nextEnd = endYesterday)
        }
        effectiveNow.isBefore(startToday) -> {
            SilentWindowPlan(shouldBeActive = false, nextStart = startToday, nextEnd = endToday)
        }
        effectiveNow.isBefore(endToday) -> {
            SilentWindowPlan(shouldBeActive = true, nextStart = startTomorrow, nextEnd = endToday)
        }
        !effectiveNow.isBefore(startTomorrow) && effectiveNow.isBefore(endTomorrow) -> {
            SilentWindowPlan(shouldBeActive = true, nextStart = startTomorrow.plusDays(1), nextEnd = endTomorrow)
        }
        else -> {
            SilentWindowPlan(shouldBeActive = false, nextStart = startTomorrow, nextEnd = endTomorrow)
        }
    }
}

object SilentScheduler {
    const val MAX_DURATION_MINUTES = 1439
    const val ACTION_ON = "com.mdrifatdev.namaztime.SILENT_ON"
    const val ACTION_OFF = "com.mdrifatdev.namaztime.SILENT_OFF"
    private val lock = Any()

    fun reschedule(
        context: Context,
        settings: AppSettings,
        triggeredPrayer: String? = null,
        triggeredAction: String? = null
    ) {
        synchronized(lock) {
            val alarm = context.getSystemService(AlarmManager::class.java)
            val now = LocalDateTime.now()
            if (settings.phoneModesPaused) {
                Prayer.values().forEach { prayer ->
                    alarm.cancel(pendingIntent(context, prayer, ACTION_ON))
                    alarm.cancel(pendingIntent(context, prayer, ACTION_OFF))
                    SilentModeController.end(context, prayer.name)
                }
                return
            }
            Prayer.values().forEach { prayer ->
                val reminder = settings.reminders.getValue(prayer)
                val startPending = pendingIntent(context, prayer, ACTION_ON)
                val endPending = pendingIntent(context, prayer, ACTION_OFF)
                alarm.cancel(startPending)
                alarm.cancel(endPending)

                if (!reminder.silentEnabled) {
                    SilentModeController.end(context, prayer.name)
                    return@forEach
                }

                val plan = computeSilentWindowPlan(
                    now = now,
                    prayerTime = reminder.time,
                    silentMinutes = reminder.silentMinutes,
                    triggeredAction = if (triggeredPrayer == prayer.name) triggeredAction else null
                )
                if (plan.shouldBeActive) {
                    SilentModeController.start(context, prayer.name, reminder.quietMode)
                    schedule(alarm, endPending, plan.nextEnd)
                    schedule(alarm, startPending, plan.nextStart)
                } else {
                    SilentModeController.end(context, prayer.name)
                    schedule(alarm, startPending, plan.nextStart)
                    schedule(alarm, endPending, plan.nextEnd)
                }
            }
        }
    }

    private fun schedule(alarm: AlarmManager, pending: PendingIntent, time: LocalDateTime) {
        val triggerAt = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        try {
            if (Build.VERSION.SDK_INT >= 31 && !alarm.canScheduleExactAlarms()) {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                return
            }
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        } catch (error: SecurityException) {
            android.util.Log.w("SilentMode", "Exact silent-mode alarm unavailable; using an inexact alarm", error)
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }

    private fun pendingIntent(context: Context, prayer: Prayer, action: String): PendingIntent {
        val intent = Intent(context, SilentReceiver::class.java)
            .setAction(action)
            .putExtra("prayer", prayer.name)
        val requestCode = prayer.ordinal * 2 + (if (action == ACTION_ON) 0 else 1)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
