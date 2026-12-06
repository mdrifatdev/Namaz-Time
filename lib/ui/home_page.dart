import 'dart:async';

import 'package:flutter/material.dart';

import '../models/prayer.dart';
import '../services/live_notification_service.dart';
import '../services/notification_service.dart';
import '../services/prayer_store.dart';

/// The one and only screen: next-prayer countdown, the five prayer times
/// (tap a time to change it), each prayer's reminder offset, and the live
/// notification switch.
class HomePage extends StatefulWidget {
  const HomePage({super.key});

  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends State<HomePage> {
  PrayerSettings _settings = defaultSettings();
  bool _liveEnabled = PrayerStore.liveDefault;
  bool _canScheduleExact = true;
  Timer? _ticker;

  @override
  void initState() {
    super.initState();
    _load();
    // Refresh the countdown text every second while on screen.
    _ticker = Timer.periodic(const Duration(seconds: 1), (_) {
      if (mounted) setState(() {});
    });
  }

  @override
  void dispose() {
    _ticker?.cancel();
    super.dispose();
  }

  Future<void> _load() async {
    final settings = await PrayerStore.load();
    final liveEnabled = await PrayerStore.loadLiveEnabled();
    final canExact = await NotificationService.canScheduleExact();
    if (!mounted) return;
    setState(() {
      _settings = settings;
      _liveEnabled = liveEnabled;
      _canScheduleExact = canExact;
    });
  }

  Future<void> _applyChange() async {
    await NotificationService.scheduleAll(_settings);
    await LiveNotificationService.update();
  }

  Future<void> _pickTime(Prayer prayer) async {
    final picked = await showTimePicker(
      context: context,
      initialTime: _settings[prayer]!.time,
      helpText: 'Set ${prayer.label} time',
    );
    if (picked == null || !mounted) return;
    setState(() {
      _settings = {..._settings, prayer: _settings[prayer]!.copyWith(time: picked)};
    });
    await PrayerStore.save(prayer, _settings[prayer]!);
    await _applyChange();
  }

  Future<void> _changeOffset(Prayer prayer, int? offset) async {
    if (offset == null) return;
    setState(() {
      _settings = {
        ..._settings,
        prayer: _settings[prayer]!.copyWith(offsetMinutes: offset),
      };
    });
    await PrayerStore.save(prayer, _settings[prayer]!);
    await _applyChange();
  }

  Future<void> _toggleLive(bool enabled) async {
    setState(() => _liveEnabled = enabled);
    await PrayerStore.saveLiveEnabled(enabled);
    if (enabled) {
      await LiveNotificationService.start();
    } else {
      await LiveNotificationService.stop();
    }
  }

  Future<void> _requestExactAlarm() async {
    await NotificationService.requestPermissions();
    final canExact = await NotificationService.canScheduleExact();
    if (mounted) setState(() => _canScheduleExact = canExact);
  }

  @override
  Widget build(BuildContext context) {
    final now = DateTime.now();
    final next = nextPrayer(_settings, now);
    final countdown = next.dateTime.difference(now);
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;

    return Scaffold(
      appBar: AppBar(
        title: const Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(Icons.mosque_outlined),
            SizedBox(width: 10),
            Text('Namaz Time'),
          ],
        ),
        centerTitle: true,
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
        children: [
          if (!_canScheduleExact)
            Card(
              color: colorScheme.errorContainer,
              child: ListTile(
                leading: Icon(
                  Icons.alarm_off_outlined,
                  color: colorScheme.onErrorContainer,
                ),
                title: Text(
                  'Exact alarms are off',
                  style: TextStyle(color: colorScheme.onErrorContainer),
                ),
                subtitle: Text(
                  'Reminders may be late. Allow exact alarms for on-time notifications.',
                  style: TextStyle(color: colorScheme.onErrorContainer),
                ),
                trailing: FilledButton(
                  onPressed: _requestExactAlarm,
                  child: const Text('Allow'),
                ),
              ),
            ),
          if (!_canScheduleExact) const SizedBox(height: 12),
          // Next prayer hero card.
          Card(
            color: colorScheme.primaryContainer,
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 28),
              child: Column(
                children: [
                  Text(
                    'NEXT PRAYER',
                    style: theme.textTheme.labelLarge?.copyWith(
                      color: colorScheme.onPrimaryContainer,
                      letterSpacing: 2,
                    ),
                  ),
                  const SizedBox(height: 8),
                  Text(
                    next.prayer.label,
                    style: theme.textTheme.displayMedium?.copyWith(
                      color: colorScheme.onPrimaryContainer,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    'at ${_settings[next.prayer]!.time.format(context)}',
                    style: theme.textTheme.titleLarge?.copyWith(
                      color: colorScheme.onPrimaryContainer,
                    ),
                  ),
                  const SizedBox(height: 12),
                  Text(
                    'in ${formatCountdown(countdown)}',
                    style: theme.textTheme.headlineMedium?.copyWith(
                      color: colorScheme.onPrimaryContainer,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                  const SizedBox(height: 8),
                  Text(
                    'Reminder ${_settings[next.prayer]!.offsetLabel.toLowerCase()}',
                    style: theme.textTheme.bodyMedium?.copyWith(
                      color: colorScheme.onPrimaryContainer.withValues(
                        alpha: 0.8,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 16),
          Text(
            'Prayer times',
            style: theme.textTheme.titleMedium?.copyWith(
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 8),
          ...Prayer.values.map(_prayerCard),
          const SizedBox(height: 16),
          Card(
            child: SwitchListTile(
              title: const Text('Live notification'),
              subtitle: const Text(
                'Keep an ongoing notification showing the next prayer and countdown',
              ),
              value: _liveEnabled,
              onChanged: _toggleLive,
            ),
          ),
          const SizedBox(height: 16),
          Text(
            'Times are set manually and reminders repeat every day. '
            'The live notification updates every minute.',
            style: theme.textTheme.bodySmall?.copyWith(
              color: colorScheme.onSurfaceVariant,
            ),
            textAlign: TextAlign.center,
          ),
        ],
      ),
    );
  }

  Widget _prayerCard(Prayer prayer) {
    final setting = _settings[prayer]!;
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    final isNext = nextPrayer(_settings, DateTime.now()).prayer == prayer;

    return Card(
      margin: const EdgeInsets.only(bottom: 10),
      color: isNext ? colorScheme.secondaryContainer : null,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
        child: Column(
          children: [
            ListTile(
              leading: CircleAvatar(
                backgroundColor: colorScheme.primary,
                foregroundColor: colorScheme.onPrimary,
                child: Icon(prayer.icon),
              ),
              title: Text(
                prayer.label,
                style: theme.textTheme.titleMedium?.copyWith(
                  fontWeight: FontWeight.w600,
                ),
              ),
              subtitle: Text(
                isNext ? 'Next prayer' : 'Daily reminder',
              ),
              trailing: FilledButton.tonal(
                onPressed: () => _pickTime(prayer),
                child: Text(
                  setting.time.format(context),
                  style: theme.textTheme.titleMedium?.copyWith(
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 0, 16, 10),
              child: Row(
                children: [
                  Icon(
                    Icons.notifications_outlined,
                    size: 18,
                    color: colorScheme.onSurfaceVariant,
                  ),
                  const SizedBox(width: 8),
                  Text(
                    'Remind me',
                    style: theme.textTheme.bodyMedium,
                  ),
                  const Spacer(),
                  DropdownButton<int>(
                    value: setting.offsetMinutes,
                    underline: const SizedBox.shrink(),
                    borderRadius: BorderRadius.circular(16),
                    items: [
                      for (final offset in reminderOffsets)
                        DropdownMenuItem(
                          value: offset,
                          child: Text(
                            offset == 0
                                ? 'At prayer time'
                                : '$offset min before',
                          ),
                        ),
                    ],
                    onChanged: (value) => _changeOffset(prayer, value),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
