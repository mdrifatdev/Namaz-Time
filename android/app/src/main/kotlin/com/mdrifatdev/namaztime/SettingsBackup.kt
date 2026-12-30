package com.mdrifatdev.namaztime

import org.json.JSONException
import org.json.JSONObject
import java.time.LocalTime

internal object SettingsBackup {
    private const val VERSION = 1

    fun encode(settings: AppSettings): String {
        val prayers = JSONObject()
        Prayer.entries.forEach { prayer ->
            val reminder = settings.reminders[prayer]
                ?: throw IllegalArgumentException("Missing settings for ${prayer.name}")
            prayers.put(
                prayer.name,
                JSONObject()
                    .put("jamaatTime", reminder.time.toString())
                    .put("time", reminder.time.toString())
                    .put("offset", reminder.offset)
                    .put("enabled", reminder.enabled)
                    .put("silentEnabled", reminder.silentEnabled)
                    .put("silentMinutes", reminder.silentMinutes)
                    .put("quietMode", reminder.quietMode.name)
            )
        }
        return JSONObject()
            .put("version", VERSION)
            .put("live", settings.live)
            .put("theme", settings.theme)
            .put("soundStyle", settings.soundStyle)
            .put("district", settings.district)
            .put("language", settings.language)
            .put("calculationMethod", "KARACHI")
            .put("madhab", "HANAFI")
            .put("remindersPaused", settings.remindersPaused)
            .put("phoneModesPaused", settings.phoneModesPaused)
            .apply {
                settings.customLocationOrNull()?.let { customLocation ->
                    put("latitude", customLocation.first)
                    put("longitude", customLocation.second)
                }
            }
            .put("prayers", prayers)
            .toString(2)
    }

    fun decode(json: String): AppSettings {
        try {
            val root = JSONObject(json)
            require(root.getInt("version") == VERSION) { "Unsupported backup version" }
            require(root.getString("calculationMethod") == "KARACHI") { "Unsupported calculation method" }
            require(root.getString("madhab") == "HANAFI") { "Unsupported madhab" }
            val theme = root.getString("theme")
            require(theme in setOf("system", "light", "dark")) { "Invalid theme" }
            val soundStyle = root.getString("soundStyle")
            require(soundStyle in setOf("chime", "bell", "tone", "reminder")) { "Invalid sound style" }
            val district = root.getString("district")
            require(district in Districts.all) { "Invalid district" }
            val language = root.getString("language")
            require(language in setOf("en", "bn")) { "Invalid language" }
            val hasLatitude = root.has("latitude") && !root.isNull("latitude")
            val hasLongitude = root.has("longitude") && !root.isNull("longitude")
            require(hasLatitude == hasLongitude) { "Incomplete custom location" }
            val customLatitude = if (hasLatitude) root.getDouble("latitude") else null
            val customLongitude = if (hasLongitude) root.getDouble("longitude") else null
            if (customLatitude != null && customLongitude != null) {
                require(customLatitude.isFinite() && customLongitude.isFinite()) { "Invalid custom location" }
                require(customLatitude in -90.0..90.0 && customLongitude in -180.0..180.0) { "Invalid custom location" }
            }

            val prayers = root.getJSONObject("prayers")
            require(Prayer.entries.all { prayers.has(it.name) }) { "Backup is missing prayer settings" }
            val reminders = Prayer.entries.associateWith { prayer ->
                val saved = prayers.getJSONObject(prayer.name)
                val time = LocalTime.parse(saved.getString("time"))
                require(saved.getString("jamaatTime") == time.toString()) { "Invalid Jamaat time for ${prayer.name}" }
                val offset = saved.getInt("offset")
                require(offset in 0..120) { "Invalid notify-before value for ${prayer.name}" }
                val silentMinutes = saved.getInt("silentMinutes")
                require(silentMinutes in 1..SilentScheduler.MAX_DURATION_MINUTES) {
                    "Invalid phone-mode duration for ${prayer.name}"
                }
                val quietMode = PrayerMode.entries.firstOrNull { it.name == saved.getString("quietMode") }
                    ?: throw IllegalArgumentException("Invalid phone mode for ${prayer.name}")
                Reminder(
                    time = time,
                    offset = offset,
                    enabled = saved.getBoolean("enabled"),
                    silentEnabled = saved.getBoolean("silentEnabled"),
                    silentMinutes = silentMinutes,
                    quietMode = quietMode
                )
            }
            return AppSettings(
                reminders = reminders,
                live = root.getBoolean("live"),
                theme = theme,
                soundStyle = soundStyle,
                district = district,
                language = language,
                remindersPaused = root.getBoolean("remindersPaused"),
                phoneModesPaused = root.getBoolean("phoneModesPaused"),
                customLatitude = customLatitude,
                customLongitude = customLongitude
            )
        } catch (error: JSONException) {
            throw IllegalArgumentException("Backup file is invalid or incomplete", error)
        } catch (error: java.time.DateTimeException) {
            throw IllegalArgumentException("Backup contains an invalid time", error)
        }
    }
}
