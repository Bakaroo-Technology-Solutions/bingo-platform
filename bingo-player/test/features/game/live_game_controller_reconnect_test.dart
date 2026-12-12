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

LiveDrawEvent _draw({required int sequenceNo, required int numberDrawn}) {
  return LiveDrawEvent(
    sessionId: 42,
    sequenceNo: sequenceNo,
    numberDrawn: numberDrawn,
    drawnAt: DateTime.utc(2026, 1, 1),
    id: sequenceNo,
    operationId: 'op-$sequenceNo',
  );
}

PageResult<TicketResponse> _ticketPage() {
  return PageResult<TicketResponse>(
    content: [
      TicketResponse(
        id: 101,
        sessionId: 42,
        ownerId: 7,
        publicTicketCode: 'TICKET-101',
        eligibleClaimPatterns: const ['LINE', 'FULL_HOUSE'],
        operationId: 'ticket-op-101',
        grid: const [
          [1, 16, 31, 46, 61],
          [2, 17, 32, 47, 62],
          [3, 18, 0, 48, 63],
          [4, 19, 33, 49, 64],
          [5, 20, 34, 50, 65],
        ],
        purchasedAt: DateTime.utc(2026, 1, 1),
      ),
    ],
    page: 0,
    size: 10,
    totalElements: 1,
    totalPages: 1,
    first: true,
    last: true,
  );
}

PageResult<WinClaimRecord> _claimPage() {
  return PageResult<WinClaimRecord>(
    content: [],
    page: 0,
    size: 20,
    totalElements: 0,
    totalPages: 0,
    first: true,
    last: true,
  );
}

GameSession _session({required String state}) {
  return GameSession(
    id: 42,
    roomId: 8,
    roomName: 'Main Hall',
    sessionName: 'Friday Night',
    state: state,
    scheduledStartAt: DateTime.utc(2026, 1, 1, 12),
    startedAt: DateTime.utc(2026, 1, 1, 12),
    endedAt: state == 'CLOSED' ? DateTime.now().toUtc() : null,
    claimWindowSeconds: 86400,
    ticketPrice: 100,
    currency: 'ETB',
    sessionCapacity: 20,
    maxTicketsPerPlayer: 5,
    ticketSalesCloseOnSessionStart: true,
    allowMultipleWinnersPerPrize: true,
    configuredPatterns: const ['LINE', 'FULL_HOUSE'],
    configuredPrizes: const [],
    ticketCount: 1,
    drawCount: 1,
    createdAt: DateTime.utc(2026, 1, 1),
    updatedAt: DateTime.utc(2026, 1, 1),
  );
}

AuthSessionState _authenticatedState({DateTime? expiresAt}) {
  return AuthSessionState(
    isLoading: false,
    session: AuthSession(
      accessToken: 'token',
      expiresAt: expiresAt ?? DateTime.utc(2030, 1, 2),
      user: UserProfile(
        id: 7,
        displayName: 'Player',
        phoneNumber: '+251900000000',
        roles: const ['PLAYER'],
        status: 'ACTIVE',
        createdAt: DateTime.utc(2026, 1, 1),
        updatedAt: DateTime.utc(2026, 1, 1),
      ),
    ),
  );
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUp(() => SharedPreferences.setMockInitialValues({}));

  test(
    'initial snapshot starts independent requests before session resolves',
    () async {
      final repo = _ConcurrentSnapshotRepository();
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => _authenticatedState(),
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: FakeLiveGameTransport(),
      );
      addTearDown(controller.dispose);
      final started = controller.start();
      try {
        await repo.allStarted.future.timeout(const Duration(seconds: 2));
        expect(
          repo.requests,
          containsAll(['session', 'tickets', 'claims', 'draws']),
        );
        expect(controller.state.isLoading, isTrue);
      } finally {
        repo.sessionReady.complete(_session(state: 'OPEN'));
        await started;
      }
      expect(controller.state.isLoading, isFalse);
      expect(controller.state.session?.id, 42);
    },
  );

  test(
    'celebration aggregates winning tickets beyond the selected page',
    () async {
      final repo = _PagedWinningRepository();
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => _authenticatedState(),
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: FakeLiveGameTransport(),
      );
      addTearDown(controller.dispose);
      await controller.start();
      expect(controller.state.ticketPage?.content, hasLength(10));
      expect(controller.state.ticketPage?.totalElements, 11);
      expect(controller.state.winningTickets.map((ticket) => ticket.id), [111]);
      expect(controller.state.winningTickets.single.totalWinningMinor, 501);
    },
  );

  test('selects an owned ticket on later pages by its stable ID', () async {
    final controller = LiveGameController(
      sessionId: 42,
      repository: _PagedWinningRepository(),
      readAuthSession: () => _authenticatedState(),
      clearAuthSession: ({String? reason}) async {},
      appConfig: const AppConfig(
        apiBaseUrl: 'https://example.com',
        apiBaseUrlLabel: 'API_BASE_URL',
      ),
      transport: FakeLiveGameTransport(),
    );
    addTearDown(controller.dispose);
    await controller.start();

    expect(controller.state.allTickets, hasLength(11));
    expect(await controller.selectTicketById(111), true);
    expect(controller.state.ticketPageIndex, 1);
    expect(controller.state.selectedTicket?.id, 111);
  });

  testWidgets(
    'session polling updates OPEN to DRAWING and preserves the closed claim window',
    (tester) async {
      final repo = FakeLiveGameRepository(
        session: _session(state: 'OPEN'),
        ticketPage: _ticketPage(),
        claimPage: _claimPage(),
        drawResponses: {
          0: [_draw(sequenceNo: 1, numberDrawn: 7)],
        },
      );
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => _authenticatedState(),
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: FakeLiveGameTransport(),
      );

      await controller.start();
      expect(controller.state.canSubmitClaim, false);
      repo.session = _session(state: 'DRAWING');
      await tester.pump(const Duration(seconds: 5));
      await tester.pump();
      expect(controller.state.session?.state, 'DRAWING');
      expect(controller.state.canSubmitClaim, true);
      repo.session = _session(state: 'CLOSED');
      await tester.pump(const Duration(seconds: 5));
      await tester.pump();
      expect(
        controller.state.connectionState,
        LiveGameConnectionState.finished,
      );
      expect(controller.state.canSubmitClaim, true);
      final requestsAtClosure = repo.sessionRequests;
      await tester.pump(const Duration(seconds: 5));
      await tester.pump();
      expect(repo.sessionRequests, greaterThan(requestsAtClosure));
      await controller.pause();
      final requestsAtPause = repo.sessionRequests;
      await tester.pump(const Duration(seconds: 5));
      expect(repo.sessionRequests, requestsAtPause);
      await controller.resume();
      expect(repo.sessionRequests, greaterThan(requestsAtPause));
      final requestsAtResume = repo.sessionRequests;
      await tester.pump(const Duration(seconds: 5));
      await tester.pump();
      expect(repo.sessionRequests, greaterThan(requestsAtResume));
      controller.dispose();
    },
  );

  test(
    'closed game loads history and claim eligibility without a live socket',
    () async {
      final repo = FakeLiveGameRepository(
        session: _session(state: 'CLOSED'),
        ticketPage: _ticketPage(),
        claimPage: _claimPage(),
        drawResponses: {
          0: [_draw(sequenceNo: 1, numberDrawn: 7)],
        },
      );
      final transport = FakeLiveGameTransport();
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => _authenticatedState(),
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: transport,
      );
      addTearDown(controller.dispose);
      await controller.start();
      expect(transport.connectCount, 0);
      expect(controller.state.isLoading, false);
      expect(controller.state.calledNumbers, [7]);
      expect(controller.state.selectedTicket?.id, 101);
      expect(controller.state.selectedClaimPattern, 'LINE');
      expect(controller.state.canSubmitClaim, true);
      expect(
        controller.state.connectionState,
        LiveGameConnectionState.finished,
      );
    },
  );

  test(
    'socket failure still leaves calls, tickets and claims available',
    () async {
      final repo = FakeLiveGameRepository(
        session: _session(state: 'DRAWING'),
        ticketPage: _ticketPage(),
        claimPage: _claimPage(),
        drawResponses: {
          0: [_draw(sequenceNo: 1, numberDrawn: 7)],
        },
      );
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => _authenticatedState(),
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: _FailingTransport(),
      );
      addTearDown(controller.dispose);
      await controller.start();
      expect(controller.state.isLoading, false);
      expect(controller.state.calledNumbers, [7]);
      expect(controller.state.selectedTicket?.id, 101);
      expect(controller.state.canSubmitClaim, true);
    },
  );

  test(
    'replays missing draws after a sequence gap and ignores duplicates',
    () async {
      final repo = FakeLiveGameRepository(
        session: _session(state: 'STARTED'),
        ticketPage: _ticketPage(),
        claimPage: _claimPage(),
        drawResponses: {
          0: [_draw(sequenceNo: 1, numberDrawn: 7)],
          1: [
            _draw(sequenceNo: 2, numberDrawn: 18),
            _draw(sequenceNo: 3, numberDrawn: 44),
          ],
        },
      );
      final transport = FakeLiveGameTransport();
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => _authenticatedState(),
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: transport,
      );

      await controller.start();
      expect(controller.state.draws.map((event) => event.sequenceNo), [1]);

      transport.emitDraw(_draw(sequenceNo: 3, numberDrawn: 44));
      await Future<void>.delayed(Duration.zero);

      expect(controller.state.draws.map((event) => event.sequenceNo), [
        1,
        2,
        3,
      ]);
      expect(repo.drawRequests.take(2), [0, 1]);
    },
  );

  test('ignores realtime events belonging to another session', () async {
    final repo = FakeLiveGameRepository(
      session: _session(state: 'DRAWING'),
      ticketPage: _ticketPage(),
      claimPage: _claimPage(),
      drawResponses: {
        0: [_draw(sequenceNo: 1, numberDrawn: 7)],
      },
    );
    final transport = FakeLiveGameTransport();
    final controller = LiveGameController(
      sessionId: 42,
      repository: repo,
      readAuthSession: () => _authenticatedState(),
      clearAuthSession: ({String? reason}) async {},
      appConfig: const AppConfig(
        apiBaseUrl: 'https://example.com',
        apiBaseUrlLabel: 'API_BASE_URL',
      ),
      transport: transport,
    );
    addTearDown(controller.dispose);
    await controller.start();

    transport.emitDraw(
      LiveDrawEvent(
        sessionId: 43,
        sequenceNo: 2,
        numberDrawn: 18,
        drawnAt: DateTime.utc(2026, 1, 1, 0, 0, 2),
        id: 2,
        operationId: 'other-session-draw',
      ),
    );
    await Future<void>.delayed(Duration.zero);

    expect(controller.state.draws.map((event) => event.numberDrawn), [7]);
    expect(controller.state.session?.id, 42);
  });

  test(
    'reconnects and never announces a server-rejected claim as submitted',
    () async {
      final submittedClaims = <WinClaimRecord>[];
      final repo = FakeLiveGameRepository(
        session: _session(state: 'STARTED'),
        ticketPage: _ticketPage(),
        claimPage: _claimPage(),
        drawResponses: {
          0: [_draw(sequenceNo: 1, numberDrawn: 7)],
          1: const [],
        },
        onSubmitClaim: (claim) {
          submittedClaims.add(claim);
        },
      );
      final transport = FakeLiveGameTransport();
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => _authenticatedState(),
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: transport,
      );

      await controller.start();
      expect(transport.connectCount, 1);

      transport.triggerDisconnect();
      await Future<void>.delayed(Duration.zero);

      expect(transport.connectCount, 2);

      controller.selectClaimPattern('FULL_HOUSE');
      final outcome = await controller.submitClaim();
      expect(outcome, ClaimSubmissionOutcome.notSubmitted);
      expect(
        controller.state.apiError?.code,
        'CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS',
      );
      expect(controller.state.infoMessage, isNot('CLAIM_SUBMITTED'));
      await controller.refresh();

      expect(submittedClaims, hasLength(1));
      expect(submittedClaims.first.status, 'REJECTED');
      expect(controller.state.claimPage?.content.first.status, 'REJECTED');
      expect(controller.state.pendingClaimIdempotencyKey, isNull);
    },
  );

  test(
    'pauses the live connection in background and resyncs on resume',
    () async {
      final repo = FakeLiveGameRepository(
        session: _session(state: 'STARTED'),
        ticketPage: _ticketPage(),
        claimPage: _claimPage(),
        drawResponses: {0: const []},
      );
      final transport = FakeLiveGameTransport();
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authenticatedState,
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: transport,
      );
      addTearDown(controller.dispose);

      await controller.start();
      expect(transport.connectCount, 1);
      expect(transport.isConnected, isTrue);

      await controller.pause();
      expect(controller.state.connectionState, LiveGameConnectionState.paused);
      expect(transport.isConnected, isFalse);

      await controller.resume();
      expect(transport.connectCount, 2);
      expect(
        controller.state.connectionState,
        LiveGameConnectionState.connected,
      );
    },
  );

  test(
    'expires the session instead of reconnecting with an expired token',
    () async {
      final repo = FakeLiveGameRepository(
        session: _session(state: 'STARTED'),
        ticketPage: _ticketPage(),
        claimPage: _claimPage(),
        drawResponses: {0: const []},
      );
      final transport = FakeLiveGameTransport();
      final clearedSessionReasons = <String?>[];
      var authState = _authenticatedState();
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: () => authState,
        clearAuthSession: ({String? reason}) async {
          clearedSessionReasons.add(reason);
        },
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: transport,
      );
      addTearDown(controller.dispose);

      await controller.start();
      authState = _authenticatedState(expiresAt: DateTime.utc(2020));

      await controller.pause();
      await controller.resume();

      expect(controller.state.connectionState, LiveGameConnectionState.expired);
      expect(clearedSessionReasons, ['SESSION_EXPIRED']);
      expect(transport.connectCount, 1);
      expect(transport.isConnected, isFalse);
    },
  );

  test(
    'ends a live game when the server reports a replaced player session',
    () async {
      final repo =
          FakeLiveGameRepository(
              session: _session(state: 'STARTED'),
              ticketPage: _ticketPage(),
              claimPage: _claimPage(),
              drawResponses: {0: const []},
            )
            ..getSessionError = ApiError(
              code: 'PLAYER_SESSION_REPLACED',
              statusCode: 401,
            );
      final transport = FakeLiveGameTransport();
      final clearedSessionReasons = <String?>[];
      final controller = LiveGameController(
        sessionId: 42,
        repository: repo,
        readAuthSession: _authenticatedState,
        clearAuthSession: ({String? reason}) async {
          clearedSessionReasons.add(reason);
        },
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.com',
          apiBaseUrlLabel: 'API_BASE_URL',
        ),
        transport: transport,
      );
      addTearDown(controller.dispose);

      await controller.start();

      expect(controller.state.connectionState, LiveGameConnectionState.expired);
      expect(clearedSessionReasons, ['PLAYER_SESSION_REPLACED']);
      expect(transport.connectCount, 0);
      expect(transport.isConnected, isFalse);
    },
  );
}

class FakeLiveGameRepository implements LiveGameRepository {
  FakeLiveGameRepository({
    required this.session,
    required this.ticketPage,
    required this.claimPage,
    required this.drawResponses,
    this.onSubmitClaim,
  }) : _claims = List<WinClaimRecord>.from(claimPage.content);

  GameSession session;
  final PageResult<TicketResponse> ticketPage;
  final PageResult<WinClaimRecord> claimPage;
  final Map<int?, List<LiveDrawEvent>> drawResponses;
  final void Function(WinClaimRecord claim)? onSubmitClaim;
  final List<int?> drawRequests = <int?>[];
  final List<WinClaimRecord> _claims;
  Object? getSessionError;
  int sessionRequests = 0;

  @override
  Future<GameSession> getSession(int sessionId) async {
    sessionRequests++;
    if (getSessionError != null) throw getSessionError!;
    return session;
  }

  @override
  Future<List<LiveDrawEvent>> getDraws(
    int sessionId, {
    int? afterSequence,
  }) async {
    drawRequests.add(afterSequence);
    return drawResponses[afterSequence] ?? const [];
  }

  @override
  Future<PageResult<WinClaimRecord>> getMyWinClaims({
    required int page,
    required int size,
  }) async {
    return PageResult<WinClaimRecord>(
      content: List<WinClaimRecord>.from(_claims),
      page: page,
      size: size,
      totalElements: _claims.length,
      totalPages: _claims.isEmpty ? 0 : 1,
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
    return ticketPage;
  }

  @override
  Future<TicketPurchaseResponse> purchaseTicket(
    int sessionId,
    String idempotencyKey, {
    num? expectedTicketPrice,
    String? expectedCurrency,
  }) {
    throw UnimplementedError();
  }

  @override
  Future<TicketBulkPurchaseResponse> purchaseTickets(
    int sessionId,
    int count,
    String idempotencyKey, {
    num? expectedTicketPrice,
    String? expectedCurrency,
  }) async => TicketBulkPurchaseResponse(tickets: const []);

  @override
  Future<TicketBulkPurchaseResponse> purchaseTicketsWithFallback(
    int sessionId,
    int count,
    String idempotencyKey, {
    required Future<void> Function() onSequentialFallback,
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
    final claim = WinClaimRecord(
      id: 501,
      ticketId: ticketId,
      sessionId: session.id,
      claimantId: 7,
      claimedPattern: claimedPattern,
      status: 'REJECTED',
      serverValidationPassed: false,
      serverValidationCode: 'CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS',
      serverValidationMessage:
          'The ticket does not satisfy the claimed pattern at the recorded draw sequence',
      drawSequenceSnapshot: 1,
      calledNumbersSnapshot: const [7],
      evidenceJson: '{}',
      operationId: idempotencyKey,
      reviewNote: null,
      reviewedBy: null,
      reviewedAt: null,
      entitlementId: null,
      createdAt: DateTime.utc(2026, 1, 1),
      updatedAt: DateTime.utc(2026, 1, 1),
    );
    _claims.insert(0, claim);
    onSubmitClaim?.call(claim);
    return claim;
  }
}

class FakeLiveGameTransport implements LiveGameTransport {
  int connectCount = 0;
  bool _isConnected = false;
  void Function(LiveDrawEvent event)? _onDraw;
  void Function(Object error)? _onError;
  void Function()? _onDisconnected;

  @override
  bool get isConnected => _isConnected;

  @override
  Future<void> connect({
    required Uri uri,
    required String accessToken,
    required int sessionId,
    required void Function(LiveDrawEvent event) onDraw,
    required void Function(Object error) onError,
    required void Function() onDisconnected,
  }) async {
    connectCount += 1;
    _isConnected = true;
    _onDraw = onDraw;
    _onError = onError;
    _onDisconnected = onDisconnected;
  }

  @override
  Future<void> disconnect() async {
    _isConnected = false;
  }

  void emitDraw(LiveDrawEvent event) {
    _onDraw?.call(event);
  }

  void triggerDisconnect() {
    _isConnected = false;
    _onDisconnected?.call();
  }

  void triggerError(Object error) {
    _onError?.call(error);
  }
}

class _FailingTransport extends FakeLiveGameTransport {
  @override
  Future<void> connect({
    required Uri uri,
    required String accessToken,
    required int sessionId,
    required void Function(LiveDrawEvent event) onDraw,
    required void Function(Object error) onError,
    required void Function() onDisconnected,
  }) async {
    throw StateError('socket unavailable');
  }
}

class _PagedWinningRepository extends FakeLiveGameRepository {
  _PagedWinningRepository()
    : super(
        session: _session(state: 'DRAWING'),
        ticketPage: _ticketPage(),
        claimPage: _claimPage(),
        drawResponses: {0: []},
      );

  @override
  Future<PageResult<TicketResponse>> getMyTickets(
    int sessionId, {
    required int page,
    required int size,
  }) async {
    final all = List.generate(
      11,
      (index) => TicketResponse.fromJson({
        'id': 101 + index,
        'sessionId': 42,
        'grid': _ticketPage().content.first.grid,
        'eligibleClaimPatterns': index == 10 ? ['LINE'] : [],
        'winningPrizeAmounts': index == 10 ? {'LINE': 5.01} : {},
        'prizeCurrency': 'ETB',
      }),
    );
    return PageResult(
      content: all.skip(page * size).take(size).toList(),
      page: page,
      size: size,
      totalElements: 11,
      totalPages: (11 / size).ceil(),
      first: page == 0,
      last: (page + 1) * size >= 11,
    );
  }
}

class _ConcurrentSnapshotRepository extends FakeLiveGameRepository {
  _ConcurrentSnapshotRepository()
    : super(
        session: _session(state: 'OPEN'),
        ticketPage: _ticketPage(),
        claimPage: _claimPage(),
        drawResponses: {},
      );
  final requests = <String>{};
  final allStarted = Completer<void>();
  final sessionReady = Completer<GameSession>();
  void record(String request) {
    requests.add(request);
    if (requests.length == 4 && !allStarted.isCompleted) allStarted.complete();
  }

  @override
  Future<GameSession> getSession(int sessionId) {
    record('session');
    return sessionReady.future;
  }

  @override
  Future<PageResult<TicketResponse>> getMyTickets(
    int sessionId, {
    required int page,
    required int size,
  }) {
    record('tickets');
    return super.getMyTickets(sessionId, page: page, size: size);
  }

  @override
  Future<PageResult<WinClaimRecord>> getMyWinClaims({
    required int page,
    required int size,
  }) {
    record('claims');
    return super.getMyWinClaims(page: page, size: size);
  }

  @override
  Future<List<LiveDrawEvent>> getDraws(int sessionId, {int? afterSequence}) {
    record('draws');
    return super.getDraws(sessionId, afterSequence: afterSequence);
  }
}
