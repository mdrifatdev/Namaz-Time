import 'package:flutter/material.dart';

import '../models/prayer.dart';
import '../models/reminder_sound.dart';
import '../services/app_settings.dart';
import '../services/notification_service.dart';
import '../services/prayer_store.dart';

/// Settings: theme, 12/24-hour time format, and about info.
///
/// Language is intentionally not here: the app is English only, per the
/// original spec. Location is not a setting either — times are set
/// manually, so there is nothing to configure.
class SettingsPage extends StatefulWidget {
  const SettingsPage({super.key});

  @override
  State<SettingsPage> createState() => _SettingsPageState();
}

class _SettingsPageState extends State<SettingsPage> {
  ThemeMode _themeMode = ThemeMode.system;
  String _timeFormat = 'system';
  ReminderSound _soundLength = ReminderSound.defaultSound;
  ReminderSoundStyle _soundStyle = ReminderSoundStyle.defaultStyle;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final theme = await PrayerStore.loadThemeMode();
      final format = await PrayerStore.loadTimeFormat();
      final sound = await PrayerStore.loadSoundLength();
      final style = await PrayerStore.loadSoundStyle();
      if (!mounted) return;
      setState(() {
        _themeMode = theme;
        _timeFormat = format;
        _soundLength = sound;
        _soundStyle = style;
      });
    } catch (_) {
      // Defaults stay on screen; a storage failure must not blank the UI.
    }
  }

  Future<void> _setTheme(ThemeMode mode) async {
    setState(() => _themeMode = mode);
    await PrayerStore.saveThemeMode(mode);
    AppSettings.notifyChanged();
  }

  Future<void> _setTimeFormat(String value) async {
    setState(() => _timeFormat = value);
    await PrayerStore.saveTimeFormat(value);
    AppSettings.notifyChanged();
  }

  /// Saves the new sound length and re-schedules the reminders so the
  /// next one already plays the chosen length.
  Future<void> _setSoundLength(ReminderSound sound) async {
    setState(() => _soundLength = sound);
    await PrayerStore.saveSoundLength(sound);
    await NotificationService.scheduleAll(await PrayerStore.load());
  }

  /// Saves the new sound style, re-schedules, and plays a preview so the
  /// user hears exactly what the next reminder will sound like.
  Future<void> _setSoundStyle(ReminderSoundStyle style) async {
    setState(() => _soundStyle = style);
    await PrayerStore.saveSoundStyle(style);
    await NotificationService.scheduleAll(await PrayerStore.load());
    await NotificationService.testSound();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final sectionStyle = theme.textTheme.titleSmall?.copyWith(
      fontWeight: FontWeight.w700,
      color: theme.colorScheme.primary,
      letterSpacing: 0.5,
    );
    return Scaffold(
      appBar: AppBar(title: const Text('Settings')),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 24),
        children: [
          Text('Appearance', style: sectionStyle),
          const SizedBox(height: 8),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text('Theme'),
                  const SizedBox(height: 8),
                  SegmentedButton<ThemeMode>(
                    segments: const [
                      ButtonSegment(
                        value: ThemeMode.system,
                        icon: Icon(Icons.brightness_auto_outlined),
                        label: Text('System'),
                      ),
                      ButtonSegment(
                        value: ThemeMode.light,
                        icon: Icon(Icons.light_mode_outlined),
                        label: Text('Light'),
                      ),
                      ButtonSegment(
                        value: ThemeMode.dark,
                        icon: Icon(Icons.dark_mode_outlined),
                        label: Text('Dark'),
                      ),
                    ],
                    selected: {_themeMode},
                    onSelectionChanged: (selected) => _setTheme(selected.first),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 16),
          Text('Time format', style: sectionStyle),
          const SizedBox(height: 8),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text('How prayer times are shown'),
                  const SizedBox(height: 8),
                  SegmentedButton<String>(
                    segments: const [
                      ButtonSegment(value: 'system', label: Text('System')),
                      ButtonSegment(value: '12', label: Text('12-hour')),
                      ButtonSegment(value: '24', label: Text('24-hour')),
                    ],
                    selected: {_timeFormat},
                    onSelectionChanged: (selected) =>
                        _setTimeFormat(selected.first),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 16),
          Text('Notifications', style: sectionStyle),
          const SizedBox(height: 8),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text(
                    'Prayer reminders play a sound and vibrate. The ongoing '
                    'live notification stays silent on purpose — it updates '
                    'every minute.',
                  ),
                  const SizedBox(height: 16),
                  const Text('Reminder sound'),
                  const SizedBox(height: 8),
                  Wrap(
                    spacing: 8,
                    children: [
                      for (final style in ReminderSoundStyle.values)
                        ChoiceChip(
                          label: Text(style.label),
                          selected: _soundStyle == style,
                          onSelected: (_) => _setSoundStyle(style),
                        ),
                    ],
                  ),
                  const SizedBox(height: 16),
                  const Text('Reminder sound length'),
                  const SizedBox(height: 8),
                  Wrap(
                    spacing: 8,
                    children: [
                      for (final sound in ReminderSound.values)
                        ChoiceChip(
                          label: Text(sound.label),
                          selected: _soundLength == sound,
                          onSelected: (_) => _setSoundLength(sound),
                        ),
                    ],
                  ),
                  const SizedBox(height: 12),
                  FilledButton.tonalIcon(
                    icon: const Icon(Icons.volume_up_outlined),
                    onPressed: () async {
                      await NotificationService.testSound();
                      if (!context.mounted) return;
                      ScaffoldMessenger.of(context).showSnackBar(
                        const SnackBar(
                          content: Text(
                            'Test notification sent — did you hear it?',
                          ),
                        ),
                      );
                    },
                    label: const Text('Test reminder sound'),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 16),
          Text('About', style: sectionStyle),
          const SizedBox(height: 8),
          Card(
            child: Column(
              children: [
                const ListTile(
                  dense: true,
                  visualDensity: VisualDensity.compact,
                  title: Text('Version'),
                  trailing: Text(appVersion),
                ),
                ListTile(
                  dense: true,
                  visualDensity: VisualDensity.compact,
                  title: const Text('Timezone'),
                  trailing: Text(utcOffsetLabel()),
                ),
              ],
            ),
          ),
          const SizedBox(height: 16),
          Text(
            'Prayer times are set manually. Reminders repeat every day. '
            'Times are shown in local time (${utcOffsetLabel()}).',
            style: theme.textTheme.bodySmall?.copyWith(
              color: theme.colorScheme.onSurfaceVariant,
            ),
            textAlign: TextAlign.center,
          ),
        ],
      ),
    );
  }
}
