/// How long the prayer reminder sound plays. The user picks one in
/// Settings; each choice is a bundled sound file in res/raw and its own
/// notification channel (a channel's sound is fixed when Android first
/// creates the channel, so different sounds need different channels).
enum ReminderSound {
  // Channel ids carry a _v2 suffix: v1.0.7 created the original
  // namaz_reminders_s* channels while its sound files were missing from
  // the APK, so those channels may be stuck on the default short ping.
  // Fresh ids guarantee the bundled sound is what actually plays.
  short5('5', '5s', 5, 'namaz_reminders_s5_v2', 'prayer_reminder_5'),
  medium15('15', '15s', 15, 'namaz_reminders_s15_v2', 'prayer_reminder_15'),
  long26('26', '26s', 26, 'namaz_reminders_s26_v2', 'prayer_reminder_long'),
  extraLong45(
    '45',
    '45s',
    45,
    'namaz_reminders_s45_v2',
    'prayer_reminder_45',
  );

  const ReminderSound(
    this.key,
    this.label,
    this.seconds,
    this.channelId,
    this.resourceName,
  );

  /// Value stored in SharedPreferences.
  final String key;

  /// Short label for the Settings choices, e.g. '26s'.
  final String label;

  final int seconds;

  /// Notification channel that plays this sound.
  final String channelId;

  /// Raw resource name in res/raw, without the .mp3 extension.
  final String resourceName;

  /// Default until the user picks something else: the long sound.
  static const ReminderSound defaultSound = ReminderSound.long26;

  /// Unknown or missing stored values fall back to [defaultSound].
  static ReminderSound fromKey(String? key) {
    for (final sound in values) {
      if (sound.key == key) return sound;
    }
    return defaultSound;
  }
}
