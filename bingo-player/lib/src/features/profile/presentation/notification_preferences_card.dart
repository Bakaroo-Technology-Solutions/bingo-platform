import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/platform/player_notifications.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

class NotificationPreferencesCard extends ConsumerStatefulWidget {
  const NotificationPreferencesCard({
    super.key,
    this.compact = true,
    this.onManagePreferences,
  });

  final bool compact;
  final Future<void> Function()? onManagePreferences;

  @override
  ConsumerState<NotificationPreferencesCard> createState() =>
      _NotificationPreferencesCardState();
}

class _NotificationPreferencesCardState
    extends ConsumerState<NotificationPreferencesCard> {
  PlayerNotificationPreferences? _preferences;
  bool _loading = true;
  bool _saving = false;
  bool _permissionGranted = false;
  Object? _error;

  static final _categoryNames = <String, String Function(AppLocalizations)>{
    'FINANCIAL': (l) => l.notificationPreferenceFinancial,
    'CLAIMS_PRIZES': (l) => l.notificationPreferenceClaimsPrizes,
    'ACCOUNT_SECURITY': (l) => l.notificationPreferenceAccountSecurity,
    'GAME_REMINDERS': (l) => l.notificationPreferenceGameReminders,
    'PUBLIC_GAME_ANNOUNCEMENTS': (l) => l.notificationPreferencePublicGames,
    'PRIVATE_GAME_INVITATIONS': (l) => l.notificationPreferencePrivateGames,
    'REWARDS': (l) => l.notificationPreferenceRewards,
    'SUPPORT': (l) => l.notificationPreferenceSupport,
    'GENERAL_ANNOUNCEMENTS': (l) => l.notificationPreferenceAnnouncements,
  };
  static final _categoryDescriptions =
      <String, String Function(AppLocalizations)>{
        'FINANCIAL': (l) => l.notificationPreferenceFinancialDescription,
        'CLAIMS_PRIZES': (l) => l.notificationPreferenceClaimsPrizesDescription,
        'ACCOUNT_SECURITY': (l) =>
            l.notificationPreferenceAccountSecurityDescription,
        'GAME_REMINDERS': (l) =>
            l.notificationPreferenceGameRemindersDescription,
        'PUBLIC_GAME_ANNOUNCEMENTS': (l) =>
            l.notificationPublicOptInDescription,
        'PRIVATE_GAME_INVITATIONS': (l) =>
            l.notificationPreferencePrivateGamesDescription,
        'REWARDS': (l) => l.notificationPreferenceRewardsDescription,
        'SUPPORT': (l) => l.notificationPreferenceSupportDescription,
        'GENERAL_ANNOUNCEMENTS': (l) =>
            l.notificationPreferenceAnnouncementsDescription,
      };
  static final _categoryGroups =
      <String Function(AppLocalizations), List<String>>{
        (l) => l.notificationPreferenceGroupFinancial: ['FINANCIAL'],
        (l) => l.notificationPreferenceGroupGames: [
          'GAME_REMINDERS',
          'PUBLIC_GAME_ANNOUNCEMENTS',
          'PRIVATE_GAME_INVITATIONS',
        ],
        (l) => l.notificationPreferenceGroupRewards: [
          'CLAIMS_PRIZES',
          'REWARDS',
        ],
        (l) => l.notificationPreferenceGroupAccount: [
          'ACCOUNT_SECURITY',
          'SUPPORT',
        ],
        (l) => l.notificationPreferenceGroupNews: ['GENERAL_ANNOUNCEMENTS'],
      };

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final values = await Future.wait<Object>([
        ref.read(playerContentApiProvider).getNotificationPreferences(),
        PlayerNotifications.notificationPermissionGranted(),
        PlayerNotifications.getTimeZoneId(),
      ]);
      if (!mounted) return;
      var prefs = values[0] as PlayerNotificationPreferences;
      final deviceZone = values[2] as String;
      if (prefs.timezone == 'UTC' && deviceZone.isNotEmpty) {
        prefs = prefs.copyWith(timezone: deviceZone);
      }
      setState(() {
        _preferences = prefs;
        _permissionGranted = values[1] as bool;
        _loading = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _error = error;
        _loading = false;
      });
    }
  }

  Future<void> _save(PlayerNotificationPreferences next) async {
    final l = AppLocalizations.of(context)!;
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      final saved = await ref
          .read(playerContentApiProvider)
          .updateNotificationPreferences(next);
      if (!mounted) return;
      setState(() {
        _preferences = saved;
        _saving = false;
      });
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _saving = false;
        _error = l.notificationPreferencesSaveFailed;
      });
    }
  }

  Future<void> _setGlobalPush(bool enabled) async {
    var prefs = _preferences;
    if (prefs == null) return;
    if (enabled) {
      final granted = await PlayerNotifications.requestPermission();
      if (!mounted) return;
      setState(() => _permissionGranted = granted);
      if (!granted) return;
    }
    await _save(prefs.copyWith(pushEnabled: enabled));
  }

  Future<void> _openPreferences() async {
    await widget.onManagePreferences?.call();
    if (mounted) await _load();
  }

  Future<void> _setQuietHours(bool enabled) async {
    final prefs = _preferences;
    if (prefs == null) return;
    var next = prefs;
    if (enabled && (prefs.quietStart == null || prefs.quietEnd == null)) {
      next = prefs.copyWith(quietStart: '22:00:00', quietEnd: '07:00:00');
    }
    await _save(next.copyWith(quietHoursEnabled: enabled));
  }

  Future<void> _pickTime({required bool start}) async {
    final prefs = _preferences;
    if (prefs == null) return;
    final current = start ? prefs.quietStart : prefs.quietEnd;
    final parts = (current ?? (start ? '22:00' : '07:00')).split(':');
    final selected = await showTimePicker(
      context: context,
      initialTime: TimeOfDay(
        hour: int.tryParse(parts[0]) ?? 22,
        minute: int.tryParse(parts.length > 1 ? parts[1] : '0') ?? 0,
      ),
    );
    if (selected == null || !mounted) return;
    final value =
        '${selected.hour.toString().padLeft(2, '0')}:${selected.minute.toString().padLeft(2, '0')}:00';
    await _save(
      prefs.copyWith(
        quietStart: start ? value : prefs.quietStart,
        quietEnd: start ? prefs.quietEnd : value,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    final preferences = _preferences;
    if (_loading) {
      return SectionCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if (widget.compact)
              Text(
                l.notificationPreferencesTitle,
                style: Theme.of(context).textTheme.titleMedium,
              ),
            const SizedBox(height: 12),
            const LinearProgressIndicator(),
          ],
        ),
      );
    }
    if (_error != null || preferences == null) {
      return SectionCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if (widget.compact)
              Text(
                l.notificationPreferencesTitle,
                style: Theme.of(context).textTheme.titleMedium,
              ),
            const SizedBox(height: 6),
            Text(l.notificationPreferencesLoadFailed),
            Align(
              alignment: AlignmentDirectional.centerEnd,
              child: TextButton.icon(
                onPressed: _load,
                icon: const Icon(Icons.refresh),
                label: Text(l.retry),
              ),
            ),
          ],
        ),
      );
    }
    final theme = Theme.of(context);
    return SectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (widget.compact) ...[
            Row(
              children: [
                Icon(
                  Icons.notifications_active_outlined,
                  color: theme.colorScheme.primary,
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    l.notificationPreferencesTitle,
                    style: theme.textTheme.titleMedium,
                  ),
                ),
                if (_saving)
                  const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  ),
              ],
            ),
            const SizedBox(height: 4),
            Text(
              l.notificationPreferencesDescription,
              style: theme.textTheme.bodySmall,
            ),
            SwitchListTile.adaptive(
              contentPadding: EdgeInsets.zero,
              title: Text(l.notificationPushTitle),
              subtitle: Text(
                _permissionGranted
                    ? l.notificationPushPermissionGranted
                    : l.notificationPushPermissionRequired,
              ),
              value: preferences.pushEnabled,
              onChanged: _saving ? null : _setGlobalPush,
            ),
            if (preferences.pushEnabled)
              ListTile(
                contentPadding: EdgeInsets.zero,
                leading: const Icon(Icons.tune),
                title: Text(l.notificationManagePreferences),
                subtitle: Text(l.notificationManagePreferencesDescription),
                trailing: const Icon(Icons.chevron_right),
                onTap: _saving ? null : _openPreferences,
              ),
          ] else ...[
            Text(
              l.notificationPreferencesDescription,
              style: theme.textTheme.bodySmall,
            ),
            SwitchListTile.adaptive(
              key: const ValueKey('notification-global-push-toggle'),
              contentPadding: EdgeInsets.zero,
              title: Text(l.notificationPushTitle),
              subtitle: Text(
                _permissionGranted
                    ? l.notificationPushPermissionGranted
                    : l.notificationPushPermissionRequired,
              ),
              value: preferences.pushEnabled,
              onChanged: _saving ? null : _setGlobalPush,
            ),
          ],
          if (!widget.compact) ...[
            const Divider(height: 8),
            for (final group in _categoryGroups.entries) ...[
              Padding(
                padding: const EdgeInsets.only(top: 8, bottom: 4),
                child: Text(group.key(l), style: theme.textTheme.titleSmall),
              ),
              for (final key in group.value)
                SwitchListTile.adaptive(
                  key: ValueKey('notification-category-$key'),
                  contentPadding: EdgeInsets.zero,
                  title: Text(_categoryNames[key]!(l)),
                  subtitle: Text(_categoryDescriptions[key]!(l)),
                  value: preferences.categories[key] ?? false,
                  onChanged: _saving
                      ? null
                      : (value) {
                          final next = {...preferences.categories, key: value};
                          _save(preferences.copyWith(categories: next));
                        },
                ),
            ],
            Text(
              l.notificationEmailUnavailable,
              style: theme.textTheme.bodySmall,
            ),
            const Divider(height: 16),
            SwitchListTile.adaptive(
              contentPadding: EdgeInsets.zero,
              title: Text(l.notificationQuietHoursTitle),
              subtitle: Text(
                l.notificationQuietHoursDescription(preferences.timezone),
              ),
              value: preferences.quietHoursEnabled,
              onChanged: _saving ? null : _setQuietHours,
            ),
            if (preferences.quietHoursEnabled)
              Wrap(
                spacing: 8,
                children: [
                  OutlinedButton.icon(
                    onPressed: _saving ? null : () => _pickTime(start: true),
                    icon: const Icon(Icons.nights_stay_outlined),
                    label: Text(
                      '${l.notificationQuietStart}: ${(preferences.quietStart ?? '22:00').substring(0, 5)}',
                    ),
                  ),
                  OutlinedButton.icon(
                    onPressed: _saving ? null : () => _pickTime(start: false),
                    icon: const Icon(Icons.wb_sunny_outlined),
                    label: Text(
                      '${l.notificationQuietEnd}: ${(preferences.quietEnd ?? '07:00').substring(0, 5)}',
                    ),
                  ),
                ],
              ),
            const SizedBox(height: 8),
            DropdownButtonFormField<int>(
              initialValue: preferences.frequencyLimitHours,
              decoration: InputDecoration(
                labelText: l.notificationFrequencyLimitTitle,
                helperText: l.notificationFrequencyLimitDescription,
              ),
              items: [0, 1, 2, 4, 8, 24]
                  .map(
                    (hours) => DropdownMenuItem(
                      value: hours,
                      child: Text(
                        hours == 0
                            ? l.notificationFrequencyLimitOff
                            : l.notificationFrequencyLimitHours(hours),
                      ),
                    ),
                  )
                  .toList(),
              onChanged: _saving
                  ? null
                  : (value) {
                      if (value != null) {
                        _save(preferences.copyWith(frequencyLimitHours: value));
                      }
                    },
            ),
          ],
          if (_error is String) ...[
            const SizedBox(height: 8),
            Text(
              _error! as String,
              style: TextStyle(color: theme.colorScheme.error),
            ),
            Align(
              alignment: AlignmentDirectional.centerEnd,
              child: TextButton.icon(
                onPressed: () => _save(preferences),
                icon: const Icon(Icons.refresh),
                label: Text(l.retry),
              ),
            ),
          ],
        ],
      ),
    );
  }
}
