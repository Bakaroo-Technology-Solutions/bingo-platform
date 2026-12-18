import 'dart:async';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_client.dart';
import 'package:bingo_player/src/features/community/presentation/daily_challenges_screen.dart';
import 'package:bingo_player/src/features/community/presentation/leaderboard_screen.dart';
import 'features/community/community_actions_test.dart' show CommunityServer;
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/core/theme/app_theme.dart';
import 'package:bingo_player/src/features/game/data/game_api.dart';
import 'package:bingo_player/src/features/game/data/game_api_provider.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/player_content/data/player_content_api.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:bingo_player/src/features/player_content/presentation/game_history_screen.dart';
import 'package:bingo_player/src/features/player_content/presentation/messages_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

PageResult<T> page<T>(List<T> content, {bool last = true}) => PageResult(
  content: content,
  page: 0,
  size: 100,
  totalElements: content.length,
  totalPages: last ? 1 : 2,
  first: true,
  last: last,
);

class ContentApi extends PlayerContentApi {
  ContentApi() : super(Dio());
  int messageLoads = 0;
  int readCalls = 0;
  final readDone = Completer<void>();
  final historyDone = Completer<PageResult<PlayerGameHistoryItem>>();
  int historyCalls = 0;

  PlayerNotificationItem get item => PlayerNotificationItem(
    id: 1,
    category: 'GAME',
    priority: 'NORMAL',
    title: 'Welcome back',
    body: 'Your game is ready.',
    actionLabel: null,
    deepLink: null,
    createdAt: DateTime.utc(2026, 12, 4),
    read: false,
  );

  @override
  Future<PageResult<PlayerNotificationItem>> getNotifications({
    required int page,
    int size = 20,
    String? category,
    bool? read,
  }) async => PageResult(
    content: [item],
    page: 0,
    size: size,
    totalElements: 1,
    totalPages: 1,
    first: true,
    last: true,
  );

  @override
  Future<PlayerNotificationItem> getNotification(int id) async => item;

  @override
  Future<void> markNotificationRead(int id) {
    readCalls++;
    return readDone.future;
  }

  @override
  Future<List<PlayerAnnouncement>> getMessages() async {
    messageLoads++;
    return [
      PlayerAnnouncement(
        id: 1,
        titleEn: 'Welcome back',
        titleAm: null,
        bodyEn: 'Your game is ready.',
        bodyAm: null,
        imageUrl: null,
        published: true,
        read: false,
        createdAt: DateTime.utc(2026, 12, 4),
      ),
    ];
  }

  @override
  Future<void> markMessageRead(int id) {
    readCalls++;
    return readDone.future;
  }

  @override
  Future<PageResult<PlayerGameHistoryItem>> getGameHistory({
    required int page,
    required int size,
  }) {
    historyCalls++;
    return historyDone.future;
  }

  @override
  Future<PageResult<PlayerPrizeEntitlement>> getPrizeEntitlements({
    required int page,
    required int size,
  }) async => PageResult(
    content: const <PlayerPrizeEntitlement>[],
    page: page,
    size: size,
    totalElements: 0,
    totalPages: 0,
    first: page == 0,
    last: true,
  );
}

class ClaimsApi extends GameApi {
  ClaimsApi() : super(Dio());
  int calls = 0;
  final done = Completer<PageResult<WinClaimRecord>>();
  @override
  Future<PageResult<WinClaimRecord>> getMyWinClaims({
    required int page,
    required int size,
  }) {
    calls++;
    return done.future;
  }
}

Widget app(Widget screen, ContentApi content, {ClaimsApi? claims}) =>
    ProviderScope(
      overrides: [
        playerContentApiProvider.overrideWithValue(content),
        if (claims != null) gameApiProvider.overrideWithValue(claims),
      ],
      child: MaterialApp(
        theme: buildAppTheme(),
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: screen,
      ),
    );

void main() {
  for (final screen in [
    const DailyChallengesScreen(),
    const LeaderboardScreen(),
  ]) {
    testWidgets('${screen.runtimeType} fits a narrow phone with large text', (
      tester,
    ) async {
      tester.view.physicalSize = const Size(320, 568);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);
      final dio = Dio(BaseOptions(baseUrl: 'https://example.invalid'))
        ..httpClientAdapter = CommunityServer();
      await tester.pumpWidget(
        ProviderScope(
          overrides: [dioProvider.overrideWithValue(dio)],
          child: MaterialApp(
            theme: buildAppTheme(),
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            builder: (context, child) => MediaQuery(
              data: MediaQuery.of(
                context,
              ).copyWith(textScaler: const TextScaler.linear(2)),
              child: child!,
            ),
            home: screen,
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
      final scroll = find.byType(Scrollable).last;
      for (var i = 0; i < 8; i++) {
        await tester.drag(scroll, const Offset(0, -300));
        await tester.pumpAndSettle();
        expect(tester.takeException(), isNull);
      }
    });
  }

  testWidgets(
    'opening notification detail displays content and marks it read',
    (tester) async {
      final content = ContentApi();
      await tester.pumpWidget(app(const MessagesScreen(), content));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Welcome back'));
      await tester.pumpAndSettle();
      expect(content.readCalls, 1);
      // The preview remains in the list behind the detail sheet.
      expect(find.text('Your game is ready.'), findsNWidgets(2));
      content.readDone.complete();
      await tester.pumpAndSettle();
      expect(content.readCalls, 1);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'history starts both feeds together and builds long lists lazily',
    (tester) async {
      final content = ContentApi();
      final claims = ClaimsApi();
      await tester.pumpWidget(
        app(const GameHistoryScreen(), content, claims: claims),
      );
      await tester.pump();
      expect(content.historyCalls, 1);
      expect(claims.calls, 1); // The history request is still pending.
      content.historyDone.complete(
        page(
          List.generate(
            100,
            (index) => PlayerGameHistoryItem(
              ticketId: index,
              sessionId: index,
              roomName: 'Room',
              sessionName: 'Game $index',
              sessionState: 'COMPLETED',
              ticketCode: 'T$index',
              purchasedAt: DateTime.utc(2026, 12, 4),
            ),
          ),
        ),
      );
      claims.done.complete(page<WinClaimRecord>([]));
      await tester.pumpAndSettle();
      expect(
        find.byKey(const ValueKey('player-game-statistics')),
        findsOneWidget,
      );
      expect(find.text('Game 0'), findsOneWidget);
      expect(find.text('Game 99'), findsNothing);
      await tester.scrollUntilVisible(
        find.text('Game 99'),
        600,
        maxScrolls: 50,
      );
      expect(find.text('Game 99'), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('leaving history stops fetching additional pages', (
    tester,
  ) async {
    final content = ContentApi();
    final claims = ClaimsApi();
    await tester.pumpWidget(
      app(const GameHistoryScreen(), content, claims: claims),
    );
    await tester.pump();
    await tester.pumpWidget(const SizedBox());
    content.historyDone.complete(
      page([
        PlayerGameHistoryItem(
          ticketId: 1,
          sessionId: 1,
          roomName: 'Room',
          sessionName: 'Game',
          sessionState: 'COMPLETED',
          ticketCode: 'T1',
          purchasedAt: DateTime.utc(2026),
        ),
      ], last: false),
    );
    claims.done.complete(page<WinClaimRecord>([], last: false));
    await tester.pumpAndSettle();
    expect(content.historyCalls, 1);
    expect(claims.calls, 1);
    expect(tester.takeException(), isNull);
  });
}
