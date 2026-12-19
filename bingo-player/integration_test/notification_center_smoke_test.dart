import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/player_content/data/player_content_api.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:bingo_player/src/features/player_content/presentation/messages_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('notification inbox opens localized server-backed details', (tester) async {
    await tester.pumpWidget(ProviderScope(
      overrides: [playerContentApiProvider.overrideWithValue(_InboxApi())],
      child: MaterialApp(
        localizationsDelegates: const [
          AppLocalizations.delegate,
          GlobalMaterialLocalizations.delegate,
          GlobalWidgetsLocalizations.delegate,
          GlobalCupertinoLocalizations.delegate,
        ],
        supportedLocales: AppLocalizations.supportedLocales,
        home: const MessagesScreen(),
      ),
    ));
    await tester.pumpAndSettle();
    expect(find.text('Game open'), findsOneWidget);
    await tester.tap(find.text('Game open'));
    await tester.pumpAndSettle();
    expect(find.text('Your room is ready for registration.'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}

class _InboxApi extends PlayerContentApi {
  _InboxApi() : super(Dio());
  final item = PlayerNotificationItem(
    id: 5,
    category: 'GAME',
    priority: 'NORMAL',
    title: 'Game open',
    body: 'Your room is ready for registration.',
    actionLabel: null,
    deepLink: null,
    createdAt: DateTime.utc(2026, 12, 17),
    read: false,
  );

  @override
  Future<PageResult<PlayerNotificationItem>> getNotifications({required int page, int size = 20, String? category, bool? read}) async => PageResult(
    content: [item], page: page, size: size, totalElements: 1, totalPages: 1, first: true, last: true,
  );

  @override
  Future<PlayerNotificationItem> getNotification(int id) async => item;

  @override
  Future<void> markNotificationRead(int id) async {}
}
