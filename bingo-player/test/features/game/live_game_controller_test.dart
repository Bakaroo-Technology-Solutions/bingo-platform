import 'dart:async';

import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_transport.dart';
import 'package:bingo_player/src/features/game/data/game_repository.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/game/domain/ticket_models.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

GameSession _session({
  String state = 'STARTED',
  DateTime? endedAt,
  int maxTicketsPerPlayer = 5,
}) {
  return GameSession(
    id: 42,
    roomId: 8,
    roomName: 'Main Hall',
    sessionName: 'Friday Night',
    state: state,
    scheduledStartAt: DateTime.utc(2026, 1, 1, 12),
    startedAt: DateTime.utc(2026, 1, 1, 12),
    endedAt: endedAt,
    ticketPrice: '100',
    currency: 'ETB',
    sessionCapacity: 20,
    maxTicketsPerPlayer: maxTicketsPerPlayer,
    ticketSalesCloseOnSessionStart: true,
    allowMultipleWinnersPerPrize: true,
    claimWindowSeconds: 3600,
    configuredPatterns: const ['LINE', 'FULL_HOUSE'],
    configuredPrizes: const [],
    ticketCount: 1,
    drawCount: 1,
    createdAt: DateTime.utc(2026, 1, 1),
    updatedAt: DateTime.utc(2026, 1, 1),
  );
}

AuthSessionState _authState({int userId = 7}) => AuthSessionState(
  isLoading: false,
  session: AuthSession(
    accessToken: 'token',
    expiresAt: DateTime.utc(2030, 1, 1),
    user: UserProfile(
      id: userId,
      displayName: 'Player',
      phoneNumber: '+251900000000',
      roles: const ['PLAYER'],
      status: 'ACTIVE',
      createdAt: DateTime.utc(2026, 1, 1),
      updatedAt: DateTime.utc(2026, 1, 1),
    ),
  ),
);

TicketResponse _ticket({
  int id = 101,
  List<String> eligibleClaimPatterns = const ['LINE', 'FULL_HOUSE'],
}) {
  return TicketResponse(
    id: id,
    sessionId: 42,
    ownerId: 7,
    publicTicketCode: 'TICKET-$id',
    eligibleClaimPatterns: eligibleClaimPatterns,
    operationId: 'ticket-op-101',
    grid: const [
      [1, 16, 31, 46, 61],
      [2, 17, 32, 47, 62],
      [3, 18, 0, 48, 63],
      [4, 19, 33, 49, 64],
      [5, 20, 34, 50, 65],
    ],
    purchasedAt: DateTime.utc(2026, 1, 1),
  );
}

WinClaimRecord _claim({
  required int id,
  required int ticketId,
  required int sessionId,
  String status = 'PENDING_REVIEW',
  String? prizeStatus,
  bool playerInitiated = true,
}) => WinClaimRecord.fromJson({
  'id': id,
  'ticketId': ticketId,
  'sessionId': sessionId,
  'claimantId': 7,
  'claimedPattern': 'LINE',
  'status': status,
  'serverValidationPassed': true,
  'playerInitiated': playerInitiated,
  'prizeStatus': prizeStatus,
  'drawSequenceSnapshot': 20,
  'createdAt': '2026-01-01T00:00:00Z',
  'updatedAt': '2026-01-02T00:00:00Z',
});

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUp(() => SharedPreferences.setMockInitialValues({}));

  test(
    'claim records include a newly submitted claim alongside the snapshot list',
    () {
      final previouslyLoaded = _claim(id: 1, ticketId: 101, sessionId: 42);
      final failedBingo = WinClaimRecord.fromJson({
        'id': 2,
        'ticketId': 102,
        'sessionId': 42,
        'claimantId': 7,
        'claimedPattern': 'LINE',
        'status': 'DISQUALIFIED',
        'serverValidationPassed': false,
        'playerInitiated': true,
        'drawSequenceSnapshot': 20,
        'createdAt': '2026-01-02T00:00:00Z',
        'updatedAt': '2026-01-02T00:00:00Z',
      });
      final gameState = LiveGameState(
        isLoading: false,
        connectionState: LiveGameConnectionState.connected,
        ticketPageIndex: 0,
        selectedTicketIndex: 0,
        claims: [previouslyLoaded],
        claimPage: PageResult(
          content: [failedBingo],
          page: 0,
          size: 20,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        ),
      );

      expect(gameState.claimRecords, contains(previouslyLoaded));
      expect(gameState.claimRecords, contains(failedBingo));
    },
  );

  test('a fresh claim response wins over the stale snapshot copy', () {
    final staleAutomatic = _claim(
      id: 10,
      ticketId: 101,
      sessionId: 42,
      playerInitiated: false,
    );
    final freshPlayerClaim = _claim(
      id: 10,
      ticketId: 101,
      sessionId: 42,
      playerInitiated: true,
    );
    final gameState = LiveGameState(
      isLoading: false,
      connectionState: LiveGameConnectionState.connected,
      ticketPageIndex: 0,
      selectedTicketIndex: 0,
      claims: [freshPlayerClaim],
      claimPage: PageResult(
        content: [staleAutomatic],
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
        first: true,
        last: true,
      ),
    );

    expect(gameState.claimRecords, [freshPlayerClaim]);
  });

  test(
    'refreshes every owned ticket when an OPEN session page is incomplete',
    () async {
      final repo = _FakeRepo()
        ..sessionOverride = _session(state: 'OPEN')
        ..maxTicketPageSize = 1
        ..ownedTickets.addAll([_ticket(id: 101), _ticket(id: 102)]);
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => _authState(),
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);
      // Simulate a stale cache with a matching count but an incomplete page.
      controller.state = LiveGameState(
        isLoading: false,
        connectionState: LiveGameConnectionState.connected,
        session: _session(state: 'OPEN'),
        ticketPageIndex: 0,
        selectedTicketIndex: 0,
        allTickets: [_ticket(id: 101), _ticket(id: 101)],
      );

      await controller.refresh();

      expect(controller.state.ticketPage?.totalElements, 2);
      expect(controller.state.allTickets.map((ticket) => ticket.id), [
        101,
        102,
      ]);
      expect(repo.ticketPageSizes, contains(100));
      expect(repo.ticketPages, contains(1));
    },
  );

  test(
    'selects an unclaimed winning ticket when reopening a closed game',
    () async {
      final repo = _FakeRepo()
        ..sessionOverride = _session(
          state: 'CLOSED',
          endedAt: DateTime.now().subtract(const Duration(minutes: 1)),
        )
        ..ownedTickets.addAll([
          _ticket(id: 101, eligibleClaimPatterns: const []),
          _ticket(id: 102, eligibleClaimPatterns: const ['LINE']),
        ]);
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);

      await controller.start();

      expect(controller.state.selectedTicket?.id, 102);
      expect(controller.state.selectedClaimPattern, 'LINE');
      expect(controller.state.selectedTicketIsWinner, isTrue);
    },
  );

  test(
    'a failed historical claim is not treated as an accepted server claim',
    () async {
      final repo = _FakeRepo()
        ..sessionOverride = _session(
          state: 'CLOSED',
          endedAt: DateTime.now().subtract(const Duration(minutes: 1)),
        )
        ..ownedTickets.add(_ticket(eligibleClaimPatterns: const ['LINE']))
        ..knownClaims.add(
          WinClaimRecord(
            id: 1,
            ticketId: 101,
            sessionId: 42,
            claimantId: 7,
            claimedPattern: 'LINE',
            status: 'FAILED_SERVER_VALIDATION',
            serverValidationPassed: false,
            drawSequenceSnapshot: 0,
            calledNumbersSnapshot: const [],
            operationId: 'failed-claim',
            createdAt: DateTime.now(),
            updatedAt: DateTime.now(),
          ),
        );
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);
      await controller.start();
      expect(controller.state.selectedTicket?.id, 101);
      expect(controller.selectedClaimAlreadySubmitted, isFalse);
    },
  );

  test(
    'loads automatic claims across pages and refreshes approval outcomes',
    () async {
      final targetClaim = _claim(
        id: 101,
        ticketId: 101,
        sessionId: 42,
        playerInitiated: false,
      );
      final repo = _FakeRepo()..ownedTickets.add(_ticket());
      repo.knownClaims.addAll([
        for (var index = 0; index < 100; index++)
          _claim(
            id: index + 1,
            ticketId: 1000 + index,
            sessionId: 1000 + index,
          ),
        targetClaim,
      ]);
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);

      await controller.start();

      expect(repo.claimPages, contains(1));
      expect(controller.state.claimPage?.content, hasLength(100));
      expect(controller.state.claims, hasLength(101));
      expect(controller.selectedClaimAlreadySubmitted, isFalse);
      expect(controller.selectedClaim?.status, 'PENDING_REVIEW');

      repo.knownClaims[100] = _claim(
        id: 101,
        ticketId: 101,
        sessionId: 42,
        status: 'APPROVED',
        prizeStatus: 'SETTLED',
        playerInitiated: false,
      );
      await controller.refreshClaims();
      expect(controller.selectedClaim?.status, 'APPROVED');
      expect(controller.selectedClaim?.prizeStatus, 'SETTLED');

      repo.knownClaims[100] = _claim(
        id: 101,
        ticketId: 101,
        sessionId: 42,
        status: 'REJECTED',
        playerInitiated: false,
      );
      await controller.refreshClaims();
      expect(controller.selectedClaim?.status, 'REJECTED');
      expect(controller.selectedClaimAlreadySubmitted, isFalse);
    },
  );

  test('returns the ticket-limit error for the purchase dialog', () async {
    final repo = _FakeRepo()
      ..purchaseError = ApiError(
        code: 'PLAYER_TICKET_LIMIT_REACHED',
        statusCode: 409,
      );
    final controller = LiveGameController(
      sessionId: 42,
      repository: repo,
      readAuthSession: () => AuthSessionState(
        isLoading: false,
        session: AuthSession(
          accessToken: 'token',
          expiresAt: DateTime.utc(2027, 1, 2),
          user: UserProfile(
            id: 7,
            displayName: 'Player',
            phoneNumber: '+251911000000',
            roles: const ['PLAYER'],
            status: 'ACTIVE',
            createdAt: DateTime.utc(2026, 1, 1),
            updatedAt: DateTime.utc(2026, 1, 1),
          ),
        ),
      ),
      clearAuthSession: ({String? reason}) async {},
      appConfig: const AppConfig(
        apiBaseUrl: 'https://example.com',
        apiBaseUrlLabel: 'API_BASE_URL',
      ),
      transport: _NoopTransport(),
    );
    addTearDown(controller.dispose);
    controller.state = LiveGameState(
      isLoading: false,
      connectionState: LiveGameConnectionState.connected,
      session: _session(),
      ticketPageIndex: 0,
      selectedTicketIndex: 0,
    );

    final error = await controller.purchaseTicket();

    expect(error?.code, 'PLAYER_TICKET_LIMIT_REACHED');
    expect(controller.state.apiError?.code, 'PLAYER_TICKET_LIMIT_REACHED');
    expect(controller.state.isPurchasingTicket, false);
  });

  test('bulk purchase failure reports no unconfirmed tickets', () async {
    final repo = _FakeRepo()
      ..purchaseErrorOnCall = 1
      ..purchaseError = ApiError(code: 'INSUFFICIENT_BALANCE', statusCode: 409);
    final controller = LiveGameController(
      sessionId: 42,
      repository: repo,
      readAuthSession: _authState,
      clearAuthSession: ({String? reason}) async {},
      appConfig: const AppConfig(
        apiBaseUrl: 'https://example.com',
        apiBaseUrlLabel: 'API_BASE_URL',
      ),
      transport: _NoopTransport(),
    );
    addTearDown(controller.dispose);
    controller.state = LiveGameState(
      isLoading: false,
      connectionState: LiveGameConnectionState.connected,
      session: _session(),
      ticketPageIndex: 0,
      selectedTicketIndex: 0,
    );

    final result = await controller.purchaseTickets(3);

    expect(result.purchasedCount, 0);
    expect(result.ticketIds, isEmpty);
    expect(result.remainingCount, 3);
    expect(result.chargedAmountMinor, BigInt.zero);
    expect(result.error?.code, 'INSUFFICIENT_BALANCE');
    expect(repo.ownedTickets, isEmpty);
    expect(repo.purchaseKeys, hasLength(1));
    expect(controller.state.isPurchasingTicket, false);
  });

  test(
    'bulk purchase accepts quantities above ten within session limits',
    () async {
      final repo = _FakeRepo();
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);
      controller.state = LiveGameState(
        isLoading: false,
        connectionState: LiveGameConnectionState.connected,
        session: _session(maxTicketsPerPlayer: 20),
        ticketPageIndex: 0,
        selectedTicketIndex: 0,
      );

      final result = await controller.purchaseTickets(11);

      expect(result.purchasedCount, 11);
      expect(repo.ownedTickets, hasLength(11));
      expect(repo.purchaseKeys, hasLength(1));
    },
  );

  test(
    'purchase summary uses returned ticket count and authoritative charge',
    () async {
      final repo = _FakeRepo()
        ..returnedTicketCount = 2
        ..authoritativeChargeMinor = BigInt.from(375);
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);
      controller.state = LiveGameState(
        isLoading: false,
        connectionState: LiveGameConnectionState.connected,
        session: _session(),
        ticketPageIndex: 0,
        selectedTicketIndex: 0,
      );

      final result = await controller.purchaseTickets(3);

      expect(result.purchasedCount, 2);
      expect(result.ticketIds, hasLength(2));
      expect(result.remainingCount, 1);
      expect(result.chargedAmountMinor, BigInt.from(375));
      expect(result.currency, 'ETB');
    },
  );

  test(
    'reports confirmed fallback tickets when the rest of a batch fails',
    () async {
      final repo = _FakeRepo()
        ..returnedTicketCount = 1
        ..partialPurchaseFailure = ApiError(
          code: 'SESSION_CAPACITY_REACHED',
          statusCode: 409,
        );
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);
      controller.state = LiveGameState(
        isLoading: false,
        connectionState: LiveGameConnectionState.connected,
        session: _session(),
        ticketPageIndex: 0,
        selectedTicketIndex: 0,
      );

      final result = await controller.purchaseTickets(2);

      expect(result.purchasedCount, 1);
      expect(result.ticketIds, [200]);
      expect(result.remainingCount, 1);
      expect(result.error?.code, 'SESSION_CAPACITY_REACHED');
      expect(controller.state.allTickets.map((ticket) => ticket.id), [200]);
    },
  );

  test(
    'keeps both tickets after buying one, then another, during stale reads',
    () async {
      final repo = _FakeRepo()..maxTicketPageSize = 1;
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);
      controller.state = LiveGameState(
        isLoading: false,
        connectionState: LiveGameConnectionState.connected,
        session: _session(),
        ticketPageIndex: 0,
        selectedTicketIndex: 0,
      );

      final first = await controller.purchaseTickets(1);
      final second = await controller.purchaseTickets(1);

      expect(first.purchasedCount, 1);
      expect(second.purchasedCount, 1);
      expect(controller.state.ticketPage?.totalElements, 2);
      expect(controller.state.allTickets.map((ticket) => ticket.id), [
        200,
        201,
      ]);
    },
  );

  test(
    'bulk purchase commits all selected tickets with one idempotency key',
    () async {
      final repo = _FakeRepo();
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);
      controller.state = LiveGameState(
        isLoading: false,
        connectionState: LiveGameConnectionState.connected,
        session: _session(),
        ticketPageIndex: 0,
        selectedTicketIndex: 0,
      );

      final result = await controller.purchaseTickets(4);

      expect(result.error, isNull);
      expect(result.purchasedCount, 4);
      expect(result.ticketIds, [200, 201, 202, 203]);
      expect(result.remainingCount, 0);
      expect(result.chargedAmountMinor, BigInt.from(40000));
      expect(repo.ownedTickets, hasLength(4));
      expect(controller.state.allTickets, hasLength(4));
      expect(repo.purchaseKeys, hasLength(1));
    },
  );

  test('duplicate purchase taps do not start a second request', () async {
    final repo = _FakeRepo()
      ..purchaseGate = Completer<void>()
      ..purchaseStarted = Completer<void>();
    final controller = LiveGameController(
      sessionId: 42,
      repository: repo,
      readAuthSession: _authState,
      clearAuthSession: ({String? reason}) async {},
      appConfig: const AppConfig(
        apiBaseUrl: 'https://example.com',
        apiBaseUrlLabel: 'API_BASE_URL',
      ),
      transport: _NoopTransport(),
    );
    addTearDown(controller.dispose);
    controller.state = LiveGameState(
      isLoading: false,
      connectionState: LiveGameConnectionState.connected,
      session: _session(),
      ticketPageIndex: 0,
      selectedTicketIndex: 0,
    );

    final firstRequest = controller.purchaseTickets(2);
    await repo.purchaseStarted!.future;
    final duplicateRequest = await controller.purchaseTickets(2);

    expect(duplicateRequest.error?.code, 'PURCHASE_IN_PROGRESS');
    expect(repo.purchaseKeys, hasLength(1));
    repo.purchaseGate!.complete();
    final result = await firstRequest;

    expect(result.purchasedCount, 2);
    expect(repo.purchaseKeys, hasLength(1));
  });

  test(
    'network timeout keeps the key and duplicate response confirms the batch once',
    () async {
      final repo = _FakeRepo()
        ..purchaseErrorOnCall = 1
        ..purchaseError = ApiError(
          code: 'OUTCOME_UNKNOWN',
          outcomeUnknown: true,
        )
        ..commitBeforeUncertainError = true;
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);
      controller.state = LiveGameState(
        isLoading: false,
        connectionState: LiveGameConnectionState.connected,
        session: _session(),
        ticketPageIndex: 0,
        selectedTicketIndex: 0,
      );

      final result = await controller.purchaseTickets(
        2,
        expectedTicketPrice: '12.50',
        expectedCurrency: 'ETB',
      );
      expect(result.purchasedCount, 0);
      expect(result.ticketIds, isEmpty);
      expect(result.remainingCount, 2);
      expect(result.chargedAmountMinor, BigInt.zero);
      expect(result.error?.outcomeUnknown, true);
      expect(controller.state.purchaseOutcomeUncertain, true);
      expect(repo.purchaseKeys, hasLength(1));
      expect(
        (await SharedPreferences.getInstance()).getString(
          'player.pendingPurchase.7.42',
        ),
        repo.purchaseKeys.single,
      );
      final prefs = await SharedPreferences.getInstance();
      expect(prefs.getString('player.pendingPurchase.7.42.price'), '12.50');
      expect(prefs.getString('player.pendingPurchase.7.42.currency'), 'ETB');

      final resolved = await controller.resolvePendingPurchase();
      expect(resolved.error, isNull);
      expect(resolved.purchasedCount, 2);
      expect(resolved.ticketIds, [200, 201]);
      expect(resolved.chargedAmountMinor, BigInt.from(20000));
      expect(repo.purchaseKeys, hasLength(2));
      expect(repo.purchaseKeys[1], repo.purchaseKeys.first);
      expect(repo.purchaseQuotes, [
        (price: '12.50', currency: 'ETB'),
        (price: '12.50', currency: 'ETB'),
      ]);
      expect(repo.ownedTickets, hasLength(2));
      expect(repo.bulkPurchaseResponses, hasLength(1));
      expect(controller.state.purchaseOutcomeUncertain, false);
      expect(
        (await SharedPreferences.getInstance()).getString(
          'player.pendingPurchase.7.42',
        ),
        isNull,
      );
    },
  );

  test(
    'purchase recovery returns confirmed tickets with the remaining error',
    () async {
      final repo = _FakeRepo()
        ..purchaseErrorOnCall = 1
        ..purchaseError = ApiError(
          code: 'OUTCOME_UNKNOWN',
          outcomeUnknown: true,
        );
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      addTearDown(controller.dispose);
      controller.state = LiveGameState(
        isLoading: false,
        connectionState: LiveGameConnectionState.connected,
        session: _session(),
        ticketPageIndex: 0,
        selectedTicketIndex: 0,
      );

      await controller.purchaseTickets(2);
      repo.purchaseError = null;
      repo.partialPurchaseFailure = ApiError(
        code: 'SESSION_CAPACITY_REACHED',
        statusCode: 409,
      );
      repo.returnedTicketCount = 1;

      final result = await controller.resolvePendingPurchase();

      expect(result.purchasedCount, 1);
      expect(result.ticketIds, [200]);
      expect(result.remainingCount, 1);
      expect(result.error?.code, 'SESSION_CAPACITY_REACHED');
      expect(controller.state.purchaseOutcomeUncertain, isFalse);
    },
  );

  test(
    'restores uncertain purchase keys per account and session before purchase',
    () async {
      SharedPreferences.setMockInitialValues({
        'player.pendingPurchase.7.42': 'account-seven-key',
        'player.pendingPurchase.8.42': 'account-eight-key',
      });
      final repo = _FakeRepo();
      LiveGameController buildController(int accountId) => LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => _authState(userId: accountId),
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _NoopTransport(),
      );
      final accountSeven = buildController(7);
      final accountEight = buildController(8);
      addTearDown(accountSeven.dispose);
      addTearDown(accountEight.dispose);

      await accountSeven.start();
      await accountEight.start();
      expect(
        accountSeven.state.pendingPurchaseIdempotencyKey,
        'account-seven-key',
      );
      expect(
        accountEight.state.pendingPurchaseIdempotencyKey,
        'account-eight-key',
      );
      expect(accountSeven.state.purchaseOutcomeUncertain, true);
      expect((await accountSeven.purchaseTickets(1)).purchasedCount, 0);
      expect(repo.purchaseKeys, isEmpty);
    },
  );
}

class _FakeRepo implements LiveGameRepository {
  final List<WinClaimRecord> knownClaims = [];
  ApiError? forcedError;
  ApiError? purchaseError;
  ApiError? partialPurchaseFailure;
  int? purchaseErrorOnCall;
  bool commitBeforeUncertainError = false;
  int? returnedTicketCount;
  BigInt? authoritativeChargeMinor;
  int _purchaseCalls = 0;
  final List<String> purchaseKeys = [];
  final List<({String? price, String? currency})> purchaseQuotes = [];
  final List<TicketResponse> ownedTickets = [];
  final Map<String, TicketPurchaseResponse> purchaseResponses = {};
  final Map<String, TicketBulkPurchaseResponse> bulkPurchaseResponses = {};
  Completer<void>? purchaseGate;
  Completer<void>? purchaseStarted;
  GameSession? sessionOverride;
  int? maxTicketPageSize;
  final List<int> ticketPageSizes = [];
  final List<int> ticketPages = [];
  final List<int> claimPages = [];

  @override
  Future<GameSession> getSession(int sessionId) async =>
      sessionOverride ?? _session();

  @override
  Future<List<LiveDrawEvent>> getDraws(
    int sessionId, {
    int? afterSequence,
  }) async => const [];

  @override
  Future<PageResult<WinClaimRecord>> getMyWinClaims({
    required int page,
    required int size,
  }) async {
    claimPages.add(page);
    final start = page * size;
    final end = (start + size).clamp(0, knownClaims.length);
    final content = start >= knownClaims.length
        ? <WinClaimRecord>[]
        : knownClaims.sublist(start, end);
    final totalPages = (knownClaims.length / size).ceil();
    return PageResult<WinClaimRecord>(
      content: content,
      page: page,
      size: size,
      totalElements: knownClaims.length,
      totalPages: totalPages,
      first: page == 0,
      last: page + 1 >= totalPages,
    );
  }

  @override
  Future<WinClaimRecord> submitWinClaim(
    int ticketId,
    String pattern,
    String idempotencyKey,
  ) async => throw StateError('Not used by this fake');

  @override
  Future<PageResult<TicketResponse>> getMyTickets(
    int sessionId, {
    required int page,
    required int size,
  }) async {
    ticketPageSizes.add(size);
    ticketPages.add(page);
    final effectiveSize = maxTicketPageSize == null || maxTicketPageSize! > size
        ? size
        : maxTicketPageSize!;
    final start = page * effectiveSize;
    final end = (start + effectiveSize).clamp(0, ownedTickets.length);
    final content = start >= ownedTickets.length
        ? <TicketResponse>[]
        : ownedTickets.sublist(start, end);
    final pages = ownedTickets.isEmpty
        ? 0
        : (ownedTickets.length / effectiveSize).ceil();
    return PageResult<TicketResponse>(
      content: content,
      page: page,
      size: effectiveSize,
      totalElements: ownedTickets.length,
      totalPages: pages,
      first: page == 0,
      last: page >= pages - 1,
    );
  }

  @override
  Future<TicketPurchaseResponse> purchaseTicket(
    int sessionId,
    String idempotencyKey, {
    String? expectedTicketPrice,
    String? expectedCurrency,
  }) async {
    purchaseQuotes.add((
      price: expectedTicketPrice,
      currency: expectedCurrency,
    ));
    purchaseKeys.add(idempotencyKey);
    _purchaseCalls++;
    final saved = purchaseResponses[idempotencyKey];
    if (saved != null) return saved;
    final shouldFail =
        purchaseError != null &&
        (purchaseErrorOnCall == null || purchaseErrorOnCall == _purchaseCalls);
    if (shouldFail && !commitBeforeUncertainError) throw purchaseError!;
    final id = 200 + ownedTickets.length;
    final ticket = TicketResponse(
      id: id,
      sessionId: 42,
      ownerId: 7,
      publicTicketCode: 'T-$id',
      operationId: 'operation-$idempotencyKey',
      grid: _ticket().grid,
      purchasedAt: DateTime.utc(2026, 1, 1),
    );
    final response = TicketPurchaseResponse(ticket: ticket);
    ownedTickets.add(ticket);
    purchaseResponses[idempotencyKey] = response;
    if (shouldFail) throw purchaseError!;
    return response;
  }

  @override
  Future<TicketBulkPurchaseResponse> purchaseTickets(
    int sessionId,
    int count,
    String idempotencyKey, {
    String? expectedTicketPrice,
    String? expectedCurrency,
  }) async {
    purchaseQuotes.add((
      price: expectedTicketPrice,
      currency: expectedCurrency,
    ));
    purchaseKeys.add(idempotencyKey);
    _purchaseCalls++;
    purchaseStarted?.complete();
    await purchaseGate?.future;
    final saved = bulkPurchaseResponses[idempotencyKey];
    if (saved != null) return saved;
    final shouldFail =
        purchaseError != null &&
        (purchaseErrorOnCall == null || purchaseErrorOnCall == _purchaseCalls);
    if (shouldFail && !commitBeforeUncertainError) throw purchaseError!;

    final tickets = List<TicketResponse>.generate(
      returnedTicketCount ?? count,
      (index) {
        final id = 200 + ownedTickets.length + index;
        return TicketResponse(
          id: id,
          sessionId: 42,
          ownerId: 7,
          publicTicketCode: 'T-$id',
          operationId: 'operation-$idempotencyKey-$index',
          grid: _ticket().grid,
          purchasedAt: DateTime.utc(2026, 1, 1),
        );
      },
    );
    ownedTickets.addAll(tickets);
    final response = TicketBulkPurchaseResponse(
      tickets: tickets,
      chargedAmountMinor: authoritativeChargeMinor,
      currency: 'ETB',
      failure: partialPurchaseFailure,
    );
    bulkPurchaseResponses[idempotencyKey] = response;
    if (shouldFail) throw purchaseError!;
    return response;
  }

  @override
  Future<TicketBulkPurchaseResponse> purchaseTicketsWithStrategy(
    int sessionId,
    int count,
    String idempotencyKey, {
    String strategy = 'auto',
    String? expectedTicketPrice,
    String? expectedCurrency,
  }) => purchaseTickets(
    sessionId,
    count,
    idempotencyKey,
    expectedTicketPrice: expectedTicketPrice,
    expectedCurrency: expectedCurrency,
  );
}

class _NoopTransport implements LiveGameTransport {
  @override
  bool get isConnected => true;

  @override
  Future<void> connect({
    required Uri uri,
    required String accessToken,
    required int sessionId,
    required void Function(LiveDrawEvent event) onDraw,
    void Function()? onSessionChanged,
    required void Function(Object error) onError,
    required void Function() onDisconnected,
  }) async {}

  @override
  Future<void> disconnect() async {}
}
