/// How the prayer reminder sounds: the user picks a style and a length
/// in Settings. Each combination is a bundled sound file in res/raw and
/// its own notification channel (a channel's sound is fixed when Android
/// first creates the channel, so different sounds need different
/// channels).
enum ReminderSoundStyle {
  chime('chime', 'Chime'),
  bell('bell', 'Bell'),
  tone('tone', 'Tone');

  const ReminderSoundStyle(this.key, this.label);

  /// Value stored in SharedPreferences.
  final String key;

  /// Label shown in Settings.
  final String label;

  static const ReminderSoundStyle defaultStyle = ReminderSoundStyle.chime;

  /// Unknown or missing stored values fall back to [defaultStyle].
  static ReminderSoundStyle fromKey(String? key) {
    for (final style in values) {
      if (style.key == key) return style;
    }
    return defaultStyle;
  }

  /// Raw resource name in res/raw, without the .mp3 extension.
  String resourceName(ReminderSound length) => switch (this) {
        // The original chime files keep their first names.
        ReminderSoundStyle.chime => switch (length) {
            ReminderSound.short5 => 'prayer_reminder_5',
            ReminderSound.medium15 => 'prayer_reminder_15',
            ReminderSound.long26 => 'prayer_reminder_long',
            ReminderSound.extraLong45 => 'prayer_reminder_45',
          },
        ReminderSoundStyle.bell => 'prayer_bell_${length.seconds}',
        ReminderSoundStyle.tone => 'prayer_tone_${length.seconds}',
      };

  /// Notification channel that plays this style at [length].
  String channelId(ReminderSound length) => switch (this) {
        // _v2: v1.0.7 created the original namaz_reminders_s* channels
        // while its sound files were missing from the APK, so those
        // channels may be stuck on the default short ping.
        ReminderSoundStyle.chime => 'namaz_reminders_s${length.seconds}_v2',
        ReminderSoundStyle.bell => 'namaz_reminders_bell_s${length.seconds}',
        ReminderSoundStyle.tone => 'namaz_reminders_tone_s${length.seconds}',
      };

  /// Channel name shown in system notification settings.
  String channelName(ReminderSound length) =>
      'Prayer reminders ($label ${length.label})';
}

/// How long the prayer reminder sound plays.
enum ReminderSound {
  short5('5', '5s', 5),
  medium15('15', '15s', 15),
  long26('26', '26s', 26),
  extraLong45('45', '45s', 45);

  const ReminderSound(this.key, this.label, this.seconds);

  /// Value stored in SharedPreferences.
  final String key;

  /// Short label for the Settings choices, e.g. '26s'.
  final String label;

  final int seconds;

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
