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
    ticketPrice: 100,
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

LiveDrawEvent _draw({required int sequenceNo, required int numberDrawn}) =>
    LiveDrawEvent(
      sessionId: 42,
      sequenceNo: sequenceNo,
      numberDrawn: numberDrawn,
      drawnAt: DateTime.utc(2026, 1, 1),
      id: sequenceNo,
      operationId: 'draw-$sequenceNo',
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

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUp(() => SharedPreferences.setMockInitialValues({}));

  for (final code in ['DUPLICATE_WIN_CLAIM', 'TICKET_PRIZE_ALREADY_AWARDED']) {
    test('server $code becomes an already-submitted result', () async {
      final repo = _FakeRepo()
        ..forcedError = ApiError(code: code, statusCode: 409);
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => const AuthSessionState(isLoading: false),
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
        selectedClaimPattern: 'LINE',
        ticketPage: PageResult(
          content: [_ticket()],
          page: 0,
          size: 10,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        ),
      );
      final outcome = await controller.submitClaim();
      expect(outcome, ClaimSubmissionOutcome.alreadySubmitted);
      expect(controller.state.infoMessage, 'CLAIM_ALREADY_SUBMITTED');
      expect(controller.state.apiError, isNull);
      expect(controller.state.isSubmittingClaim, false);
      expect(controller.canSubmitSelectedClaim, isFalse);
    });
  }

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
      expect(controller.state.canSubmitClaim, isTrue);
    },
  );

  test(
    'closed winning ticket can retry a previous failed validation',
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
      expect(controller.canSubmitSelectedClaim, isTrue);
    },
  );

  test(
    'retains the pending claim idempotency key after a failed submit and reuses it on retry',
    () async {
      final repo = _FakeRepo()..ownedTickets.add(_ticket());
      final transport = _NoopTransport();
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => AuthSessionState(
          isLoading: false,
          session: AuthSession(
            accessToken: 'token',
            expiresAt: DateTime.utc(2026, 1, 2),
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
        transport: transport,
      );

      controller.state = LiveGameState(
        isLoading: false,
        connectionState: LiveGameConnectionState.connected,
        session: _session(),
        ticketPageIndex: 0,
        selectedTicketIndex: 0,
        ticketPage: PageResult<TicketResponse>(
          content: [_ticket()],
          page: 0,
          size: 10,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        ),
        selectedClaimPattern: 'LINE',
      );

      await controller.submitClaim();
      final firstKey = controller.state.pendingClaimIdempotencyKey;
      expect(firstKey, isNotNull);
      expect(controller.state.apiError, isNotNull);
      expect(repo.submittedKeys, hasLength(1));
      expect(repo.submittedKeys.first, firstKey);

      repo.settlementEnabled = false;
      await controller.submitClaim();

      expect(repo.submittedKeys, hasLength(2));
      expect(repo.submittedKeys[1], firstKey);
      expect(controller.state.pendingClaimIdempotencyKey, isNull);
      expect(controller.state.infoMessage, 'CLAIM_SUBMITTED_SETTLEMENT_PAUSED');
      expect(controller.canSubmitSelectedClaim, isFalse);
      await controller.submitClaim();
      expect(repo.submittedKeys, hasLength(2));
      expect(controller.state.infoMessage, 'CLAIM_ALREADY_SUBMITTED');
      expect(controller.state.apiError, isNull);
    },
  );

  test(
    'restores an uncertain win claim key after controller recreation',
    () async {
      final repo = _FakeRepo()
        ..forcedError = ApiError(code: 'NETWORK_ERROR', outcomeUnknown: true);
      LiveGameController buildController() {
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
        controller.state = LiveGameState(
          isLoading: false,
          connectionState: LiveGameConnectionState.connected,
          session: _session(),
          ticketPageIndex: 0,
          selectedTicketIndex: 0,
          ticketPage: PageResult<TicketResponse>(
            content: [_ticket()],
            page: 0,
            size: 10,
            totalElements: 1,
            totalPages: 1,
            first: true,
            last: true,
          ),
          selectedClaimPattern: 'LINE',
        );
        return controller;
      }

      final firstController = buildController();
      addTearDown(firstController.dispose);
      await firstController.submitClaim();
      final pendingKey = firstController.state.pendingClaimIdempotencyKey;
      expect(pendingKey, isNotNull);
      expect(
        SharedPreferences.getInstance().then(
          (prefs) => prefs.getString('player.pendingWinClaim.7.42.101.LINE'),
        ),
        completion(pendingKey),
      );

      repo
        ..forcedError = null
        .._failNext = false;
      final retryController = buildController();
      addTearDown(retryController.dispose);
      expect(
        await retryController.submitClaim(),
        ClaimSubmissionOutcome.submitted,
      );
      expect(repo.submittedKeys, hasLength(2));
      expect(repo.submittedKeys.last, pendingKey);
      expect(
        (await SharedPreferences.getInstance()).getString(
          'player.pendingWinClaim.7.42.101.LINE',
        ),
        isNull,
      );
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
    expect(result.chargedAmountMinor, 0);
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
        ..authoritativeChargeMinor = 375;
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
      expect(result.chargedAmountMinor, 375);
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
      expect(result.chargedAmountMinor, 40000);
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
        expectedTicketPrice: 12.5,
        expectedCurrency: 'ETB',
      );
      expect(result.purchasedCount, 0);
      expect(result.ticketIds, isEmpty);
      expect(result.remainingCount, 2);
      expect(result.chargedAmountMinor, 0);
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
      expect(resolved.chargedAmountMinor, 20000);
      expect(repo.purchaseKeys, hasLength(2));
      expect(repo.purchaseKeys[1], repo.purchaseKeys.first);
      expect(repo.purchaseQuotes, [
        (price: 12.5, currency: 'ETB'),
        (price: 12.5, currency: 'ETB'),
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

  test('concurrent claim taps submit one individual claim', () async {
    final repo = _FakeRepo()
      ..ownedTickets.add(_ticket())
      .._failNext = false
      ..claimGate = Completer<void>();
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
      ticketPage: PageResult<TicketResponse>(
        content: [_ticket()],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1,
        first: true,
        last: true,
      ),
      selectedClaimPattern: 'LINE',
      draws: [_draw(sequenceNo: 1, numberDrawn: 1)],
    );

    final first = controller.submitClaim();
    await Future<void>.delayed(Duration.zero);
    expect(controller.state.isSubmittingClaim, true);
    expect(await controller.submitClaim(), ClaimSubmissionOutcome.notSubmitted);
    repo.claimGate!.complete();
    expect(await first, ClaimSubmissionOutcome.submitted);
    expect(repo.submittedKeys, hasLength(1));
  });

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
  final List<String> submittedKeys = <String>[];
  bool settlementEnabled = true;
  var _failNext = true;
  ApiError? forcedError;
  ApiError? purchaseError;
  ApiError? partialPurchaseFailure;
  int? purchaseErrorOnCall;
  bool commitBeforeUncertainError = false;
  int? returnedTicketCount;
  int? authoritativeChargeMinor;
  int _purchaseCalls = 0;
  final List<String> purchaseKeys = [];
  final List<({num? price, String? currency})> purchaseQuotes = [];
  final List<TicketResponse> ownedTickets = [];
  final Map<String, TicketPurchaseResponse> purchaseResponses = {};
  final Map<String, TicketBulkPurchaseResponse> bulkPurchaseResponses = {};
  Completer<void>? claimGate;
  Completer<void>? purchaseGate;
  Completer<void>? purchaseStarted;
  GameSession? sessionOverride;
  int? maxTicketPageSize;
  final List<int> ticketPageSizes = [];
  final List<int> ticketPages = [];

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
    return PageResult<WinClaimRecord>(
      content: knownClaims,
      page: page,
      size: size,
      totalElements: knownClaims.length,
      totalPages: knownClaims.isEmpty ? 0 : 1,
      first: true,
      last: true,
    );
  }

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
    num? expectedTicketPrice,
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
    num? expectedTicketPrice,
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
    num? expectedTicketPrice,
    String? expectedCurrency,
  }) => purchaseTickets(
    sessionId,
    count,
    idempotencyKey,
    expectedTicketPrice: expectedTicketPrice,
    expectedCurrency: expectedCurrency,
  );

  @override
  Future<WinClaimRecord> submitWinClaim(
    int ticketId,
    String claimedPattern,
    String idempotencyKey,
  ) async {
    submittedKeys.add(idempotencyKey);
    await claimGate?.future;
    if (forcedError != null) throw forcedError!;
    if (_failNext) {
      _failNext = false;
      throw StateError('temporary failure');
    }
    return WinClaimRecord(
      id: 501,
      ticketId: ticketId,
      sessionId: 42,
      claimantId: 7,
      claimedPattern: claimedPattern,
      status: 'APPROVED',
      serverValidationPassed: true,
      serverValidationCode: null,
      serverValidationMessage: null,
      drawSequenceSnapshot: 1,
      calledNumbersSnapshot: const [1, 2, 3, 4, 5],
      evidenceJson: '{}',
      operationId: idempotencyKey,
      settlementEnabled: settlementEnabled,
      reviewNote: null,
      reviewedBy: null,
      reviewedAt: null,
      entitlementId: null,
      createdAt: DateTime.utc(2026, 1, 1),
      updatedAt: DateTime.utc(2026, 1, 1),
    );
  }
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
    required void Function(Object error) onError,
    required void Function() onDisconnected,
  }) async {}

  @override
  Future<void> disconnect() async {}
}
