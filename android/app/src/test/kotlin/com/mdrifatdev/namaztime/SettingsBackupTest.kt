package com.mdrifatdev.namaztime

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalTime

class SettingsBackupTest {
    private fun sampleSettings(): AppSettings {
        val reminders = Prayer.entries.associateWith { prayer ->
            Reminder(
                time = LocalTime.of(6, 30),
                offset = 10,
                enabled = true,
                silentEnabled = true,
                silentMinutes = 15,
                quietMode = PrayerMode.SILENT
            )
        } + (Prayer.Isha to Reminder(LocalTime.of(20, 0), 0, false, true, 45, PrayerMode.DND))
        return AppSettings(
            reminders = reminders,
            live = false,
            theme = "dark",
            soundStyle = "bell",
            district = "Sylhet",
            language = "bn",
            remindersPaused = true,
            phoneModesPaused = true,
            customLatitude = 40.7128,
            customLongitude = -74.0060
        )
    }

    private fun mutateBackup(settings: AppSettings = defaultAppSettings(), transform: (JSONObject) -> Unit): String {
        val root = JSONObject(SettingsBackup.encode(settings))
        transform(root)
        return root.toString()
    }

    @Test
    fun roundTripPreservesAllSettings() {
        val original = sampleSettings()

        val restored = SettingsBackup.decode(SettingsBackup.encode(original))

        assertEquals(original, restored)
    }

    @Test
    fun encodeRejectsMissingPrayerSettings() {
        val reminders = defaultAppSettings().reminders - Prayer.Fajr

        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.encode(defaultAppSettings().copy(reminders = reminders))
        }
    }

    @Test
    fun decodeRejectsUnsupportedVersion() {
        val json = mutateBackup { it.put("version", 2) }

        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(json) }
    }

    @Test
    fun decodeRejectsInvalidDistrict() {
        val json = mutateBackup { it.put("district", "Atlantis") }

        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(json) }
    }

    @Test
    fun decodeAcceptsLegacyBackupWithoutCustomLocation() {
        val json = mutateBackup(defaultAppSettings()) {
            it.remove("latitude")
            it.remove("longitude")
        }

        val restored = SettingsBackup.decode(json)

        assertEquals(null, restored.customLatitude)
        assertEquals(null, restored.customLongitude)
        assertEquals("Dhaka", restored.district)
    }

    @Test
    fun decodeRejectsInvalidOrIncompleteCustomLocation() {
        val oneCoordinate = mutateBackup(sampleSettings()) { it.remove("longitude") }
        val outOfRange = mutateBackup(sampleSettings()) { it.put("latitude", 95.0) }
        val wrongType = mutateBackup(sampleSettings()) { it.put("latitude", "north") }

        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(oneCoordinate) }
        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(outOfRange) }
        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(wrongType) }
    }

    @Test
    fun decodeRejectsMissingPrayer() {
        val json = mutateBackup { it.getJSONObject("prayers").remove("Fajr") }

        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(json) }
    }

    @Test
    fun decodeRejectsInvalidReminderValues() {
        val invalidTime = mutateBackup {
            it.getJSONObject("prayers").getJSONObject("Fajr").put("time", "25:99")
        }
        val invalidOffset = mutateBackup {
            it.getJSONObject("prayers").getJSONObject("Fajr").put("offset", 121)
        }
        val invalidMode = mutateBackup {
            it.getJSONObject("prayers").getJSONObject("Fajr").put("quietMode", "LOUD")
        }

        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(invalidTime) }
        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(invalidOffset) }
        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(invalidMode) }
    }
}
