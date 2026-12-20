import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/game/data/game_api.dart';
import 'package:bingo_player/src/features/game/data/game_api_provider.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/lobby/data/lobby_api.dart';
import 'package:bingo_player/src/features/lobby/data/lobby_repository.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:bingo_player/src/features/player_content/data/player_content_api.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:bingo_player/src/features/player_content/presentation/game_history_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('groups games and summarizes claims and prize entitlements', (
    tester,
  ) async {
    final historyApi = _HistoryApi()
      ..entries = [
        _entry(1, 'DRAWING', ticketCode: 'LIVE-1'),
        _entry(1, 'DRAWING', ticketCode: 'LIVE-2'),
        _entry(2, 'CLOSED', ticketCode: 'HISTORY-1'),
        _entry(2, 'CLOSED', ticketCode: 'HISTORY-2'),
      ]
      ..entitlements = [
        _entitlement('PENDING', 'PENDING'),
        _entitlement('SETTLED', 'SETTLED'),
        _entitlement('VOID', 'VOID'),
        _entitlement('PENDING', 'EXPIRED'),
      ];
    final claimsApi = _ClaimsApi()
      ..claims = [
        _claim(1, validationPassed: true, prizeStatus: 'SETTLED'),
        _claim(2, validationPassed: false, prizeStatus: 'PENDING'),
      ];
    final container = await _mount(tester, historyApi, claimsApi);
    addTearDown(container.dispose);
    final l = AppLocalizations.of(
      tester.element(find.byType(GameHistoryScreen)),
    )!;

    expect(find.text('Active game'), findsOneWidget);
    expect(find.textContaining('${l.ticketCountLabel}: 2'), findsOneWidget);
    expect(find.text('History game'), findsNWidgets(2));
    expect(
      find.descendant(
        of: find.byKey(const ValueKey('player-game-statistics')),
        matching: find.text('1'),
      ),
      findsNWidgets(2),
    );
    expect(find.text('100.00 ETB'), findsOneWidget);
    expect(find.textContaining('LINE · 100.00 ETB'), findsOneWidget);
    expect(find.textContaining('TWO_LINES · 50.00 ETB'), findsOneWidget);
    expect(find.text(l.myPrizeEntitlements), findsOneWidget);
    expect(find.textContaining('PENDING'), findsNWidgets(2));
    expect(find.textContaining(l.claimStatus(l.statusPending)), findsOneWidget);
    expect(find.textContaining(l.prizePaid), findsNWidgets(2));
    expect(find.textContaining(l.prizeVoid), findsOneWidget);
    expect(find.textContaining(l.prizeExpired), findsOneWidget);
    expect(historyApi.requestedPages, [0, 0]);
    expect(claimsApi.requestedPages, [0]);

    await tester.tap(find.text('Active game'));
    await tester.pumpAndSettle();
    expect(find.text(l.errorGeneric), findsOneWidget);
  });

  testWidgets('shows an empty state when all history endpoints are empty', (
    tester,
  ) async {
    final container = await _mount(tester, _HistoryApi(), _ClaimsApi());
    addTearDown(container.dispose);
    final l = AppLocalizations.of(
      tester.element(find.byType(GameHistoryScreen)),
    )!;

    expect(find.text(l.gameHistoryEmpty), findsOneWidget);
  });

  testWidgets('retries a history load error', (tester) async {
    final historyApi = _HistoryApi()..failHistory = true;
    final container = await _mount(tester, historyApi, _ClaimsApi());
    addTearDown(container.dispose);
    final l = AppLocalizations.of(
      tester.element(find.byType(GameHistoryScreen)),
    )!;

    expect(find.text(l.gameHistoryLoadError), findsOneWidget);
    historyApi.failHistory = false;
    await tester.tap(find.text(l.retry));
    await tester.pumpAndSettle();
    expect(find.text(l.gameHistoryEmpty), findsOneWidget);
    expect(historyApi.requestedPages, [0, 0, 0]);
  });
}

Future<ProviderContainer> _mount(
  WidgetTester tester,
  _HistoryApi historyApi,
  _ClaimsApi claimsApi,
) async {
  tester.view.physicalSize = const Size(1000, 2800);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  final container = ProviderContainer(
    overrides: [
      playerContentApiProvider.overrideWithValue(historyApi),
      gameApiProvider.overrideWithValue(claimsApi),
      lobbyRepositoryProvider.overrideWithValue(_HistoryLobbyRepository()),
    ],
  );
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(
        localizationsDelegates: const [
          AppLocalizations.delegate,
          GlobalMaterialLocalizations.delegate,
          GlobalWidgetsLocalizations.delegate,
          GlobalCupertinoLocalizations.delegate,
        ],
        supportedLocales: AppLocalizations.supportedLocales,
        home: const GameHistoryScreen(),
      ),
    ),
  );
  await tester.pumpAndSettle();
  return container;
}

PlayerGameHistoryItem _entry(
  int sessionId,
  String state, {
  required String ticketCode,
}) => PlayerGameHistoryItem(
  ticketId: ticketCode.hashCode,
  sessionId: sessionId,
  roomName: 'Room $sessionId',
  sessionName: sessionId == 1 ? 'Active game' : 'History game',
  sessionState: state,
  ticketCode: ticketCode,
  purchasedAt: DateTime.utc(2026),
);

WinClaimRecord _claim(
  int id, {
  required bool validationPassed,
  required String prizeStatus,
}) => WinClaimRecord(
  id: id,
  ticketId: 10 + id,
  sessionId: id,
  claimantId: 42,
  claimedPattern: id == 1 ? 'LINE' : 'TWO_LINES',
  status: prizeStatus,
  serverValidationPassed: validationPassed,
  drawSequenceSnapshot: 10,
  calledNumbersSnapshot: const [],
  operationId: 'claim-$id',
  createdAt: DateTime.utc(2026),
  updatedAt: DateTime.utc(2026),
  prizeAmount: id == 1 ? 100 : 50,
  prizeCurrency: 'ETB',
  prizeStatus: prizeStatus,
  nextAction: 'NO_ACTION',
);

PlayerPrizeEntitlement _entitlement(String status, String claimStatus) =>
    PlayerPrizeEntitlement(
      id: status.hashCode + claimStatus.hashCode,
      sessionName: 'History game',
      ticketCode: 'PRIZE-$status-$claimStatus',
      prizeType: 'LINE',
      status: status,
      claimStatus: claimStatus,
      amount: 25,
      currency: 'ETB',
    );

class _HistoryApi extends PlayerContentApi {
  _HistoryApi() : super(Dio());

  final requestedPages = <int>[];
  List<PlayerGameHistoryItem> entries = const [];
  List<PlayerPrizeEntitlement> entitlements = const [];
  bool failHistory = false;

  @override
  Future<PageResult<PlayerGameHistoryItem>> getGameHistory({
    required int page,
    required int size,
  }) async {
    requestedPages.add(page);
    if (failHistory) throw StateError('history unavailable');
    return PageResult(
      content: entries,
      page: page,
      size: size,
      totalElements: entries.length,
      totalPages: 1,
      first: true,
      last: true,
    );
  }

  @override
  Future<PageResult<PlayerPrizeEntitlement>> getPrizeEntitlements({
    required int page,
    required int size,
  }) async {
    requestedPages.add(page);
    return PageResult(
      content: entitlements,
      page: page,
      size: size,
      totalElements: entitlements.length,
      totalPages: 1,
      first: true,
      last: true,
    );
  }
}

class _ClaimsApi extends GameApi {
  _ClaimsApi() : super(Dio());

  final requestedPages = <int>[];
  List<WinClaimRecord> claims = const [];

  @override
  Future<PageResult<WinClaimRecord>> getMyWinClaims({
    required int page,
    required int size,
  }) async {
    requestedPages.add(page);
    return PageResult(
      content: claims,
      page: page,
      size: size,
      totalElements: claims.length,
      totalPages: 1,
      first: true,
      last: true,
    );
  }
}

class _HistoryLobbyRepository extends LobbyRepository {
  _HistoryLobbyRepository() : super(LobbyApi(Dio()));

  @override
  Future<GameSession> getSession(int sessionId) async =>
      throw StateError('session unavailable');
}
