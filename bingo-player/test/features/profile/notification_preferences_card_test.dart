import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/player_content/data/player_content_api.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:bingo_player/src/features/profile/presentation/notification_preferences_card.dart';
import 'package:bingo_player/src/features/profile/presentation/notification_preferences_screen.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:dio/dio.dart';
import 'package:flutter/services.dart';

class _PreferencesApi extends PlayerContentApi {
  _PreferencesApi() : super(Dio());
  int reads = 0;
  bool pushEnabled = false;
  final updates = <PlayerNotificationPreferences>[];
  @override
  Future<PlayerNotificationPreferences> getNotificationPreferences() async {
    reads++;
    return PlayerNotificationPreferences.fromJson({
      'pushEnabled': pushEnabled,
      'timezone': 'UTC',
      'quietHoursEnabled': false,
      'frequencyLimitHours': 0,
      'publicGamePushEnabled': false,
      'emailSupported': false,
      'categories': [
        {'key': 'FINANCIAL', 'pushEnabled': true},
      ],
    });
  }

  @override
  Future<PlayerNotificationPreferences> updateNotificationPreferences(
    PlayerNotificationPreferences preferences,
  ) async {
    updates.add(preferences);
    return preferences;
  }
}

class _Harness extends StatefulWidget {
  const _Harness();
  @override
  State<_Harness> createState() => _HarnessState();
}

class _HarnessState extends State<_Harness> {
  int accountId = 1;
  @override
  Widget build(BuildContext context) => Scaffold(
    body: ListView(
      children: [
        TextButton(
          onPressed: () => setState(() => accountId = 2),
          child: const Text('switch'),
        ),
        NotificationPreferencesCard(
          key: ValueKey('account-$accountId'),
          onManagePreferences: () => Navigator.of(context).push<void>(
            MaterialPageRoute<void>(
              builder: (_) => const NotificationPreferencesScreen(),
            ),
          ),
        ),
      ],
    ),
  );
}

void _mockNotificationPlatform() {
  TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
      .setMockMethodCallHandler(
        const MethodChannel('bingo_player/notifications'),
        (call) async {
          if (call.method == 'notificationPermissionGranted') return false;
          if (call.method == 'getTimeZoneId') return 'Africa/Addis_Ababa';
          return null;
        },
      );
}

void main() {
  testWidgets('reloads server preferences after the active account changes', (
    tester,
  ) async {
    _mockNotificationPlatform();
    final api = _PreferencesApi();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [playerContentApiProvider.overrideWithValue(api)],
        child: MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: const _Harness(),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(api.reads, 1);
    await tester.tap(find.text('switch'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));
    expect(api.reads, 2);
  });

  testWidgets(
    'keeps category choices off Profile and opens the dedicated page',
    (tester) async {
      _mockNotificationPlatform();
      final api = _PreferencesApi()..pushEnabled = true;
      await tester.pumpWidget(
        ProviderScope(
          overrides: [playerContentApiProvider.overrideWithValue(api)],
          child: MaterialApp(
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            home: const _Harness(),
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('Financial transactions'), findsNothing);
      await tester.tap(find.text('Choose push alert types'));
      await tester.pumpAndSettle();

      expect(find.text('Financial transactions'), findsOneWidget);
      expect(find.text('Games'), findsOneWidget);
      expect(api.reads, 2);
    },
  );

  testWidgets(
    'preserves selected categories when push notifications are disabled',
    (tester) async {
      _mockNotificationPlatform();
      final api = _PreferencesApi()..pushEnabled = true;
      await tester.pumpWidget(
        ProviderScope(
          overrides: [playerContentApiProvider.overrideWithValue(api)],
          child: MaterialApp(
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            home: const _Harness(),
          ),
        ),
      );
      await tester.pumpAndSettle();

      await tester.tap(
        find.ancestor(
          of: find.text('Receive push notifications'),
          matching: find.byType(SwitchListTile),
        ),
      );
      await tester.pumpAndSettle();

      expect(api.updates, hasLength(1));
      expect(api.updates.single.pushEnabled, isFalse);
      expect(api.updates.single.categories['FINANCIAL'], isTrue);
    },
  );
}
