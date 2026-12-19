package com.mdrifatdev.namaztime

import android.app.*
import android.content.*
import android.os.Build
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.batoulapps.adhan.*
import com.batoulapps.adhan.data.DateComponents
import kotlinx.coroutines.flow.first
import java.time.*
import java.util.*

val Context.appDataStore by preferencesDataStore("namaz_settings")

enum class Prayer(val title: String, val default: LocalTime) { Fajr("Fajr", LocalTime.of(5,0)), Dhuhr("Dhuhr", LocalTime.of(12,15)), Asr("Asr", LocalTime.of(16,0)), Maghrib("Maghrib", LocalTime.of(17,45)), Isha("Isha", LocalTime.of(19,30)) }
data class Reminder(val time: LocalTime, val offset: Int, val enabled: Boolean)
data class AppSettings(val reminders: Map<Prayer, Reminder>, val live: Boolean = true, val theme: String = "system", val format: String = "system", val soundStyle: String = "chime", val soundLength: String = "26", val district: String = "Dhaka")
data class Waqt(val prayer: Prayer, val start: LocalTime, val end: LocalTime)
data class ForbiddenTime(val title: String, val time: LocalTime)
data class HijriDate(val day: Int, val month: Int, val year: Int, val monthName: String)

fun defaultAppSettings(): AppSettings = AppSettings(
    Prayer.values().associateWith { Reminder(it.default, 5, true) }
)

object SettingsStore {
    private fun t(p: Prayer) = stringPreferencesKey("time_${p.name.lowercase()}")
    private fun o(p: Prayer) = intPreferencesKey("offset_${p.name.lowercase()}")
    private fun e(p: Prayer) = booleanPreferencesKey("enabled_${p.name.lowercase()}")
    private val live = booleanPreferencesKey("live")
    private val theme = stringPreferencesKey("theme")
    private val format = stringPreferencesKey("format")
    private val soundStyle = stringPreferencesKey("sound_style")
    private val soundLength = stringPreferencesKey("sound_length")
    private val district = stringPreferencesKey("district")

    private fun legacyString(prefs: android.content.SharedPreferences, key: String, default: String): String = prefs.all[key]?.toString() ?: default
    private fun legacyBoolean(prefs: android.content.SharedPreferences, key: String, default: Boolean): Boolean = (prefs.all[key] as? Boolean) ?: default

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
            Reminder(time, (d[o(p)] ?: oldOffset).coerceIn(0,120), d[e(p)] ?: legacyBoolean(old, "flutter.prayer_reminder_enabled_$key", true))
        }
        val savedDistrict = d[district] ?: legacyString(old, "district", "Dhaka")
        return AppSettings(map, d[live] ?: legacyBoolean(old, "flutter.live_notification", true), d[theme] ?: legacyString(old, "flutter.theme_mode", "system"), d[format] ?: legacyString(old, "flutter.time_format", "system"), (d[soundStyle] ?: legacyString(old, "flutter.reminder_sound_style", "chime")).let { if (it in setOf("chime", "bell", "tone", "reminder")) it else "chime" }, d[soundLength] ?: legacyString(old, "flutter.reminder_sound_length", "26"), savedDistrict.takeIf { it in Districts.all } ?: "Dhaka")
    }

    suspend fun save(context: Context, settings: AppSettings) {
        context.appDataStore.edit { p -> settings.reminders.forEach { (pr, r) -> p[t(pr)] = r.time.toString(); p[o(pr)] = r.offset; p[e(pr)] = r.enabled }; p[live]=settings.live; p[theme]=settings.theme; p[format]=settings.format; p[soundStyle]=settings.soundStyle; p[soundLength]=settings.soundLength; p[district]=settings.district }
    }
}

object Districts { val all = mapOf("Dhaka" to Pair(23.8103,90.4125), "Rangpur" to Pair(25.7439,89.2752), "Chattogram" to Pair(22.3569,91.7832), "Rajshahi" to Pair(24.3745,88.6042), "Khulna" to Pair(22.8456,89.5403), "Sylhet" to Pair(24.8949,91.8687), "Barishal" to Pair(22.7010,90.3535), "Mymensingh" to Pair(24.7471,90.4203)) }

private fun prayerTimes(settings: AppSettings, date: LocalDate): PrayerTimes {
    val point = Districts.all[settings.district] ?: Districts.all.getValue("Dhaka")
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

private val hijriMonths = listOf("Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani", "Jumada al-Awwal", "Jumada al-Thani", "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah")

fun approximateHijri(date: LocalDate): HijriDate {
    val jd = date.toEpochDay() + 2440588L
    var l = jd - 1948440L + 10632L
    val n = (l - 1L) / 10631L
    l = l - 10631L * n + 354L
    val j = ((10985L - l) / 5316L) * ((50L * l) / 17719L) + (l / 5670L) * ((43L * l) / 15238L)
    l = l - ((30L - j) / 15L) * ((17719L * j) / 50L) - (j / 16L) * ((15238L * j) / 43L) + 29L
    val month = (24L * l) / 709L
    val day = l - (709L * month) / 24L
    val year = 30L * n + j - 30L
    return HijriDate(day.toInt(), month.toInt(), year.toInt(), hijriMonths[(month.toInt() - 1).coerceIn(0, 11)])
}

object ReminderScheduler {
    fun reschedule(context: Context, settings: AppSettings) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        Prayer.values().forEach { p ->
            val r=settings.reminders[p]!!; val intent=Intent(context, ReminderReceiver::class.java).putExtra("prayer",p.name).putExtra("offset",r.offset)
            val pi=PendingIntent.getBroadcast(context,p.ordinal,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE); alarm.cancel(pi)
            if (!r.enabled) return@forEach
            var at=LocalDateTime.of(LocalDate.now(),r.time).minusMinutes(r.offset.toLong()); if (!at.isAfter(LocalDateTime.now())) at=at.plusDays(1)
            val trigger = at.atZone(ZoneId.systemDefault()).toEpochSecond() * 1000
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
