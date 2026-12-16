import 'dart:async';

import 'package:flutter/material.dart';

import '../models/prayer.dart';
import '../services/live_notification_service.dart';
import '../services/notification_service.dart';
import '../services/prayer_store.dart';
import 'settings_page.dart';

/// The one and only screen: next-prayer countdown, the five prayer times
/// (tap a time to change it), each prayer's reminder offset, and the live
/// notification switch.
class HomePage extends StatefulWidget {
  const HomePage({super.key});

  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends State<HomePage> with WidgetsBindingObserver {
  PrayerSettings _settings = defaultSettings();
  bool _liveEnabled = PrayerStore.liveDefault;
  bool _canScheduleExact = true;
  bool _notificationsEnabled = true;
  Timer? _ticker;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _load();
    // Ask for the notification permission once, after the first frame —
    // never at launch, so the permission dialog can never stall the UI.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _maybeRequestNotificationPermission();
    });
    _startTicker();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _ticker?.cancel();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // The 1-second countdown ticker must not run while the app is in the
    // background: it would rebuild the whole screen every second for
    // nothing and keep the isolate busy (battery drain).
    if (state == AppLifecycleState.resumed) {
      _startTicker();
      if (mounted) setState(() {});
      // The user may have just granted a permission in system settings;
      // refresh the warning banners instead of showing stale ones.
      _refreshPermissions();
    } else {
      _ticker?.cancel();
      _ticker = null;
    }
  }

  void _startTicker() {
    _ticker?.cancel();
    // Refresh the countdown text every second while on screen.
    _ticker = Timer.periodic(const Duration(seconds: 1), (_) {
      if (mounted) setState(() {});
    });
  }

  Future<void> _load() async {
    try {
      final settings = await PrayerStore.load();
      final liveEnabled = await PrayerStore.loadLiveEnabled();
      final canExact = await NotificationService.canScheduleExact();
      final notificationsEnabled =
          await NotificationService.areNotificationsEnabled();
      if (!mounted) return;
      setState(() {
        _settings = settings;
        _liveEnabled = liveEnabled;
        _canScheduleExact = canExact;
        _notificationsEnabled = notificationsEnabled;
      });
    } catch (_) {
      // Defaults stay on screen; a storage failure must not blank the UI.
    }
  }

  Future<void> _refreshPermissions() async {
    try {
      final canExact = await NotificationService.canScheduleExact();
      final notificationsEnabled =
          await NotificationService.areNotificationsEnabled();
      if (!mounted) return;
      setState(() {
        _canScheduleExact = canExact;
        _notificationsEnabled = notificationsEnabled;
      });
    } catch (_) {}
  }

  Future<void> _maybeRequestNotificationPermission() async {
    try {
      if (await PrayerStore.loadNotificationsAsked()) return;
      // init() is serialized (see NotificationService), so this waits for
      // any in-flight startup init instead of racing it. The flag is saved
      // only AFTER the request ran: if init or the request fails, the
      // prompt is tried again on the next launch instead of being lost.
      await NotificationService.init();
      await NotificationService.requestPermissions();
      await PrayerStore.saveNotificationsAsked();
    } catch (_) {
      // Permission is best-effort; a failure here must never affect the UI.
    }
  }

  Future<void> _applyChange() async {
    try {
      await NotificationService.scheduleAll(_settings);
      await LiveNotificationService.update();
    } catch (_) {
      // Re-scheduling is best-effort; it also runs on every app start.
    }
  }

  /// Switches one prayer's reminder on or off. The prayer time itself
  /// stays; only that prayer's alarm is silenced or restored.
  Future<void> _toggleReminder(Prayer prayer, bool enabled) async {
    setState(() {
      _settings = {
        ..._settings,
        prayer: _settings[prayer]!.copyWith(reminderEnabled: enabled),
      };
    });
    await PrayerStore.save(prayer, _settings[prayer]!);
    await _applyChange();
  }

  Future<void> _pickTime(Prayer prayer) async {
    final picked = await showTimePicker(
      context: context,
      initialTime: _settings[prayer]!.time,
      helpText: 'Set ${prayer.label} time',
    );
    if (picked == null || !mounted) return;
    setState(() {
      _settings = {
        ..._settings,
        prayer: _settings[prayer]!.copyWith(time: picked),
      };
    });
    await PrayerStore.save(prayer, _settings[prayer]!);
    await _applyChange();
    // Times are set by hand and can end up out of order (e.g. Fajr after
    // Dhuhr), which makes the next-prayer countdown misleading — warn
    // instead of silently accepting it. The time is still saved: the
    // user's choice stands.
    if (!isChronological(_settings) && mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text(
            'Prayer times are out of order — they should run Fajr, Dhuhr, Asr, Maghrib, Isha. The next-prayer countdown may look wrong.',
          ),
        ),
      );
    }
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

  /// Lets the user type any reminder offset (e.g. 7 minutes before)
  /// instead of only the 0/5/10/15/30 presets.
  Future<void> _customOffset(Prayer prayer) async {
    final current = _settings[prayer]!.offsetMinutes;
    final controller = TextEditingController(text: '$current');
    final picked = await showDialog<int>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('${prayer.label} reminder'),
        content: TextField(
          controller: controller,
          keyboardType: TextInputType.number,
          autofocus: true,
          decoration: const InputDecoration(
            labelText: 'Minutes before prayer',
            hintText: 'e.g. 7',
            suffixText: 'min',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () {
              final value = int.tryParse(controller.text.trim());
              if (value == null || value < 0 || value > maxOffsetMinutes) {
                return;
              }
              Navigator.of(context).pop(value);
            },
            child: const Text('Save'),
          ),
        ],
      ),
    );
    controller.dispose();
    if (picked != null) await _changeOffset(prayer, picked);
  }

  Future<void> _toggleLive(bool enabled) async {
    setState(() => _liveEnabled = enabled);
    await PrayerStore.saveLiveEnabled(enabled);
    if (enabled) {
      await LiveNotificationService.start();
      // The service can fail to start (e.g. missing manifest entry) — the
      // switch must not claim to be on when nothing is actually running.
      if (!await LiveNotificationService.isRunning) {
        if (!mounted) return;
        setState(() => _liveEnabled = false);
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('Live notification could not be started.'),
          ),
        );
        await PrayerStore.saveLiveEnabled(false);
      }
    } else {
      await LiveNotificationService.stop();
    }
  }

  Future<void> _requestExactAlarm() async {
    await NotificationService.requestPermissions();
    final canExact = await NotificationService.canScheduleExact();
    if (mounted) setState(() => _canScheduleExact = canExact);
    // Permission granted: re-schedule with exact alarms straight away.
    if (canExact) await NotificationService.scheduleAll(_settings);
  }

  /// Re-asks for the notification permission from the warning banner.
  /// Android stops showing the dialog after repeated denials, so if it
  /// is still off afterwards, point the user at the system settings.
  Future<void> _requestNotifications() async {
    await NotificationService.requestPermissions();
    final enabled = await NotificationService.areNotificationsEnabled();
    if (!mounted) return;
    setState(() => _notificationsEnabled = enabled);
    if (enabled) {
      await NotificationService.scheduleAll(_settings);
    } else {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text(
            'Still off — turn it on in phone Settings → Apps → '
            'Namaz Time → Notifications.',
          ),
        ),
      );
    }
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
            Flexible(
              child: Text('Namaz Time', overflow: TextOverflow.ellipsis),
            ),
          ],
        ),
        centerTitle: true,
        actions: [
          IconButton(
            icon: const Icon(Icons.settings_outlined),
            tooltip: 'Settings',
            onPressed: () {
              Navigator.of(
                context,
              ).push(MaterialPageRoute(builder: (_) => const SettingsPage()));
            },
          ),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 24),
        children: [
          if (!_notificationsEnabled) _notificationsBanner(context),
          if (!_notificationsEnabled) const SizedBox(height: 8),
          if (!_canScheduleExact) _exactAlarmBanner(context),
          if (!_canScheduleExact) const SizedBox(height: 8),
          // Next prayer hero card.
          Card(
            color: colorScheme.primaryContainer,
            clipBehavior: Clip.antiAlias,
            child: Stack(
              children: [
                Positioned(
                  right: -16,
                  top: -16,
                  child: Icon(
                    Icons.mosque_outlined,
                    size: 128,
                    color: colorScheme.onPrimaryContainer.withValues(
                      alpha: 0.08,
                    ),
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 24,
                    vertical: 24,
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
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
                      const SizedBox(height: 16),
                      // Tabular figures so the countdown never jitters
                      // as the digits change every second.
                      Semantics(
                        label:
                            'Next prayer ${next.prayer.label} in ${formatCountdown(countdown)}',
                        excludeSemantics: true,
                        child: Text(
                          'in ${formatCountdown(countdown)}',
                          style: theme.textTheme.headlineMedium?.copyWith(
                            color: colorScheme.onPrimaryContainer,
                            fontWeight: FontWeight.w600,
                            fontFeatures: const [FontFeature.tabularFigures()],
                          ),
                        ),
                      ),
                      const SizedBox(height: 16),
                      _dayProgressRow(context),
                      const SizedBox(height: 8),
                      Text(
                        _settings[next.prayer]!.reminderEnabled
                            ? 'Reminder ${_settings[next.prayer]!.offsetLabel.toLowerCase()}'
                            : 'Reminder off for ${next.prayer.label}',
                        style: theme.textTheme.bodyMedium?.copyWith(
                          color: colorScheme.onPrimaryContainer.withValues(
                            alpha: 0.8,
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ],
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
          for (final prayer in Prayer.values)
            _prayerCard(prayer, isNext: prayer == next.prayer),
          const SizedBox(height: 16),
          Card(
            child: SwitchListTile(
              secondary: Icon(
                Icons.notifications_active_outlined,
                color: colorScheme.primary,
              ),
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
            'Times are set manually and repeat every day. '
            'Shown in local time (${utcOffsetLabel()}). '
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

  /// Warning when the notification permission is off: reminders are
  /// scheduled but Android silently drops them, so nothing ever rings.
  Widget _notificationsBanner(BuildContext context) {
    final colorScheme = Theme.of(context).colorScheme;
    return Card(
      color: colorScheme.errorContainer,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
        child: Row(
          children: [
            Icon(
              Icons.notifications_off_outlined,
              size: 20,
              color: colorScheme.onErrorContainer,
            ),
            const SizedBox(width: 8),
            Expanded(
              child: Text(
                'Notifications are off — reminders will not ring.',
                style: Theme.of(context).textTheme.bodySmall?.copyWith(
                  color: colorScheme.onErrorContainer,
                ),
              ),
            ),
            TextButton(
              onPressed: _requestNotifications,
              child: const Text('Allow'),
            ),
          ],
        ),
      ),
    );
  }

  /// Compact one-line warning when exact alarms are off. The old version
  /// was a full card with a title, subtitle and button that ate a lot of
  /// vertical space; this is a single row.
  Widget _exactAlarmBanner(BuildContext context) {
    final colorScheme = Theme.of(context).colorScheme;
    return Card(
      color: colorScheme.errorContainer,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
        child: Row(
          children: [
            Icon(
              Icons.alarm_off_outlined,
              size: 20,
              color: colorScheme.onErrorContainer,
            ),
            const SizedBox(width: 8),
            Expanded(
              child: Text(
                'Exact alarms are off — reminders may be late.',
                style: Theme.of(context).textTheme.bodySmall?.copyWith(
                  color: colorScheme.onErrorContainer,
                ),
              ),
            ),
            TextButton(
              onPressed: _requestExactAlarm,
              child: const Text('Allow'),
            ),
          ],
        ),
      ),
    );
  }

  /// Progress from the previous prayer to the next one. The caption names
  /// the stretch ("From Asr to Fajr") so the bar cannot be mistaken for
  /// "today's progress".
  Widget _dayProgressRow(BuildContext context) {
    final now = DateTime.now();
    final prev = previousPrayer(_settings, now);
    final next = nextPrayer(_settings, now);
    final progress = prayerDayProgress(_settings, now);
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    final labelStyle = theme.textTheme.labelMedium?.copyWith(
      color: colorScheme.onPrimaryContainer.withValues(alpha: 0.8),
    );
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(
          'From ${prev.prayer.label} to ${next.prayer.label}',
          style: theme.textTheme.labelSmall?.copyWith(
            color: colorScheme.onPrimaryContainer.withValues(alpha: 0.7),
          ),
        ),
        const SizedBox(height: 4),
        Row(
          children: [
            Text(prev.prayer.label, style: labelStyle),
            const SizedBox(width: 8),
            Expanded(
              child: ClipRRect(
                borderRadius: BorderRadius.circular(999),
                child: LinearProgressIndicator(
                  value: progress,
                  minHeight: 6,
                  backgroundColor: colorScheme.onPrimaryContainer.withValues(
                    alpha: 0.2,
                  ),
                  valueColor: AlwaysStoppedAnimation<Color>(
                    colorScheme.onPrimaryContainer,
                  ),
                ),
              ),
            ),
            const SizedBox(width: 8),
            Text(next.prayer.label, style: labelStyle),
          ],
        ),
      ],
    );
  }

  /// One card per prayer, two rows: icon + name (+ NEXT pill) + reminder
  /// switch, then reminder menu + time button. A single row overflowed
  /// on 360dp-wide phones once the switch was added. The five cards form
  /// one M3 grouped list: big outer corners, small inner corners.
  Widget _prayerCard(Prayer prayer, {required bool isNext}) {
    final setting = _settings[prayer]!;
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    final enabled = setting.reminderEnabled;
    final isFirst = prayer == Prayer.values.first;
    final isLast = prayer == Prayer.values.last;

    return Card(
      margin: const EdgeInsets.only(bottom: 4),
      color: isNext ? colorScheme.secondaryContainer : null,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(
          top: Radius.circular(isFirst ? 28 : 8),
          bottom: Radius.circular(isLast ? 28 : 8),
        ),
      ),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 12, 12, 12),
        child: Column(
          children: [
            Row(
              children: [
                Container(
                  width: 40,
                  height: 40,
                  decoration: BoxDecoration(
                    color: enabled
                        ? colorScheme.primaryContainer
                        : colorScheme.surfaceContainerHighest,
                    borderRadius: BorderRadius.circular(14),
                  ),
                  child: Icon(
                    prayer.icon,
                    color: enabled
                        ? colorScheme.onPrimaryContainer
                        : colorScheme.onSurfaceVariant,
                  ),
                ),
                const SizedBox(width: 12),
                Flexible(
                  child: Text(
                    prayer.label,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.titleMedium?.copyWith(
                      fontWeight: FontWeight.w600,
                      color: enabled ? null : colorScheme.onSurfaceVariant,
                    ),
                  ),
                ),
                if (isNext) ...[
                  const SizedBox(width: 8),
                  Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 8,
                      vertical: 2,
                    ),
                    decoration: BoxDecoration(
                      color: colorScheme.tertiaryContainer,
                      borderRadius: BorderRadius.circular(999),
                    ),
                    child: Text(
                      'NEXT',
                      style: theme.textTheme.labelSmall?.copyWith(
                        color: colorScheme.onTertiaryContainer,
                        fontWeight: FontWeight.w700,
                        letterSpacing: 1,
                      ),
                    ),
                  ),
                ],
                const Spacer(),
                Semantics(
                  label: '${prayer.label} reminder',
                  child: Switch(
                    value: enabled,
                    onChanged: (value) => _toggleReminder(prayer, value),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 8),
            Row(
              children: [
                const SizedBox(width: 52),
                Flexible(
                  child: PopupMenuButton<int>(
                    tooltip: 'Change reminder for ${prayer.label}',
                    padding: EdgeInsets.zero,
                    enabled: enabled,
                    onSelected: (value) => value < 0
                        ? _customOffset(prayer)
                        : _changeOffset(prayer, value),
                    itemBuilder: (context) => [
                      for (final offset in reminderOffsets)
                        PopupMenuItem(
                          value: offset,
                          child: Row(
                            children: [
                              Expanded(
                                child: Text(
                                  offset == 0
                                      ? 'At prayer time'
                                      : '$offset min before',
                                ),
                              ),
                              if (setting.offsetMinutes == offset)
                                const Icon(Icons.check, size: 18),
                            ],
                          ),
                        ),
                      const PopupMenuDivider(),
                      PopupMenuItem(
                        value: -1,
                        child: Row(
                          children: [
                            const Expanded(child: Text('Custom…')),
                            if (!reminderOffsets
                                .contains(setting.offsetMinutes))
                              Text('${setting.offsetMinutes} min'),
                          ],
                        ),
                      ),
                    ],
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(
                          enabled
                              ? Icons.notifications_outlined
                              : Icons.notifications_off_outlined,
                          size: 16,
                          color: colorScheme.onSurfaceVariant,
                        ),
                        const SizedBox(width: 4),
                        Flexible(
                          child: Text(
                            setting.reminderLabel,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.bodySmall?.copyWith(
                              color: enabled
                                  ? null
                                  : colorScheme.onSurfaceVariant,
                            ),
                          ),
                        ),
                        if (enabled)
                          Icon(
                            Icons.arrow_drop_down,
                            size: 18,
                            color: colorScheme.onSurfaceVariant,
                          ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                Semantics(
                  label:
                      'Change ${prayer.label} time, currently ${setting.time.format(context)}',
                  button: true,
                  child: FilledButton.tonal(
                    onPressed: () => _pickTime(prayer),
                    style: FilledButton.styleFrom(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 16,
                        vertical: 10,
                      ),
                    ),
                    child: Text(
                      setting.time.format(context),
                      style: theme.textTheme.titleMedium?.copyWith(
                        fontWeight: FontWeight.w600,
                        fontFeatures: const [FontFeature.tabularFigures()],
                      ),
                    ),
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
