import 'dart:io';
import 'dart:ui' as ui;

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/navigation/active_game_navigation_scope.dart';
import 'package:bingo_player/src/core/theme/app_theme.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/core/storage/session_storage.dart';
import 'package:bingo_player/src/core/storage/player_preferences.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_transport.dart';
import 'package:bingo_player/src/features/game/data/game_repository.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/game/domain/ticket_models.dart';
import 'package:bingo_player/src/features/game/presentation/bingo_number_board.dart';
import 'package:bingo_player/src/features/game/presentation/session_detail_screen.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:bingo_player/src/features/player_content/presentation/notification_providers.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

const output = String.fromEnvironment('LIVE_LAYOUT_SCREENSHOT_DIR');
const captureKey = ValueKey('live-layout-capture');

GameSession game({
  String status = 'DRAWING',
  String name = 'Evening Bingo',
  int? maxTicketsPerPlayer,
  int ticketCount = 1,
  int sessionCapacity = 50,
  List<BingoPrizeConfig>? configuredPrizes,
}) => GameSession(
  id: 42,
  roomId: 8,
  roomName: 'Main Hall',
  sessionName: name,
  state: status,
  scheduledStartAt: DateTime.utc(2026, 11, 11),
  endedAt: status == 'CLOSED'
      ? DateTime.now().subtract(const Duration(minutes: 1))
      : null,
  claimWindowSeconds: 3600,
  ticketPrice: 5,
  currency: 'ETB',
  sessionCapacity: sessionCapacity,
  maxTicketsPerPlayer: maxTicketsPerPlayer,
  ticketCount: ticketCount,
  drawCount: 21,
  configuredPatterns: const ['LINE'],
  configuredPrizes:
      configuredPrizes ??
      const [
        BingoPrizeConfig(
          prizeType: 'LINE',
          amount: 100,
          settlementPath: 'WALLET',
        ),
        BingoPrizeConfig(
          prizeType: 'FULL_HOUSE',
          amount: 1600,
          settlementPath: 'WALLET',
        ),
      ],
  createdAt: DateTime.utc(2026, 11, 11),
  updatedAt: DateTime.utc(2026, 11, 11),
);

TicketResponse ticket({
  int id = 101,
  List<List<int>>? grid,
  List<String> eligibleClaimPatterns = const ['LINE'],
}) => TicketResponse(
  id: id,
  sessionId: 42,
  ownerId: 7,
  publicTicketCode: '123456789${id.toString().padLeft(3, '0')}',
  eligibleClaimPatterns: eligibleClaimPatterns,
  operationId: 'fixture',
  grid:
      grid ??
      const [
        [1, 16, 31, 46, 61],
        [2, 17, 32, 47, 62],
        [3, 18, 0, 48, 63],
        [4, 19, 33, 49, 64],
        [5, 20, 34, 50, 65],
      ],
  purchasedAt: DateTime.utc(2026, 11, 11),
);

List<LiveDrawEvent> calls(int count) => List.generate(
  count,
  (index) => LiveDrawEvent(
    sessionId: 42,
    sequenceNo: index + 1,
    numberDrawn: (index * 17 + 21) % 75 + 1,
    drawnAt: DateTime.now().subtract(
      Duration(seconds: (count - index) * 10 - 5),
    ),
  ),
);

LiveGameState state(
  int count, {
  int ownedCount = 1,
  String status = 'DRAWING',
  int soldTicketCount = 1,
  int sessionCapacity = 50,
  List<BingoPrizeConfig>? configuredPrizes,
}) => LiveGameState(
  isLoading: false,
  connectionState: LiveGameConnectionState.connected,
  ticketPageIndex: 0,
  selectedTicketIndex: 0,
  session: game(
    status: status,
    ticketCount: soldTicketCount,
    sessionCapacity: sessionCapacity,
    configuredPrizes: configuredPrizes,
  ),
  draws: calls(count),
  allTickets: [for (var id = 0; id < ownedCount; id++) ticket(id: 101 + id)],
  ticketPage: PageResult(
    content: [for (var id = 0; id < ownedCount; id++) ticket(id: 101 + id)],
    page: 0,
    size: 10,
    totalElements: ownedCount,
    totalPages: 1,
    first: true,
    last: true,
  ),
  selectedClaimPattern: 'LINE',
);

class _UnusedRepository implements LiveGameRepository {
  @override
  dynamic noSuchMethod(Invocation invocation) =>
      throw StateError('Layout fixtures must not access the backend');
}

class _Transport implements LiveGameTransport {
  @override
  bool get isConnected => true;
  @override
  Future<void> disconnect() async {}
  @override
  dynamic noSuchMethod(Invocation invocation) =>
      throw StateError('Layout fixtures must not connect');
}

Future<LiveGameController> mount(
  WidgetTester tester, {
  Size size = const Size(390, 844),
  int count = 21,
  Locale locale = const Locale('en'),
  double scale = 1,
  Brightness brightness = Brightness.light,
  int ownedCount = 1,
  bool disableAnimations = false,
  ValueChanged<bool>? onActiveGameChanged,
  String initialStatus = 'DRAWING',
  int soldTicketCount = 1,
  int sessionCapacity = 50,
  List<BingoPrizeConfig>? configuredPrizes,
  bool initialLoading = false,
  int? cardsOnBoard,
  List<TicketResponse> initialWinningTickets = const [],
  List<SpectatorWinningTicket>? spectatorWinningTickets,
  ValueNotifier<bool>? tabVisibility,
  LiveGameRepository? repository,
  AuthSessionState? authState,
}) async {
  tester.view.devicePixelRatio = 1;
  tester.view.physicalSize = size;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  final initialState = state(
    count,
    ownedCount: ownedCount,
    status: initialStatus,
    soldTicketCount: soldTicketCount,
    sessionCapacity: sessionCapacity,
    configuredPrizes: configuredPrizes,
  ).copyWith(winningTickets: initialWinningTickets);
  final controller =
      LiveGameController(
          sessionId: 42,
          repository: repository ?? _UnusedRepository(),
          transport: _Transport(),
          readAuthSession: () => const AuthSessionState(isLoading: false),
          clearAuthSession: ({String? reason}) async {},
          appConfig: const AppConfig(
            apiBaseUrl: 'https://example.invalid',
            apiBaseUrlLabel: 'API_BASE_URL',
          ),
        )
        ..state = initialLoading
            ? LiveGameState(
                isLoading: true,
                connectionState: initialState.connectionState,
                ticketPageIndex: initialState.ticketPageIndex,
                selectedTicketIndex: initialState.selectedTicketIndex,
                ticketPage: initialState.ticketPage,
                allTickets: initialState.allTickets,
                winningTickets: initialState.winningTickets,
                draws: initialState.draws,
                selectedClaimPattern: initialState.selectedClaimPattern,
              )
            : initialState;
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        liveGameControllerProvider(42).overrideWith((ref) => controller),
        if (authState != null)
          authSessionControllerProvider.overrideWith(
            (ref) => _LayoutAuthSessionController(authState),
          ),
        if (authState != null || cardsOnBoard != null)
          playerPreferencesProvider.overrideWith((ref) {
            final preferences = PlayerPreferences()
              ..loaded = cardsOnBoard != null;
            if (cardsOnBoard != null) {
              preferences.cardsOnBoard = cardsOnBoard;
            }
            return preferences;
          }),
        spectatorBoardProvider(42).overrideWith(
          (ref) async => SpectatorBoardResponse(
            grid: ticket().grid,
            winningPatterns: const ['LINE'],
            winningTickets:
                spectatorWinningTickets ??
                [
                  SpectatorWinningTicket(
                    grid: ticket().grid,
                    winningPatterns: const ['LINE'],
                  ),
                ],
          ),
        ),
        completedDrawHistoryProvider(
          42,
        ).overrideWith((ref) async => controller.state.draws),
        appConfigProvider.overrideWithValue(
          const AppConfig(
            apiBaseUrl: 'https://example.invalid',
            apiBaseUrlLabel: 'API_BASE_URL',
            playerTicketPurchasesEnabled: true,
          ),
        ),
      ],
      child: ActiveGameNavigationScope(
        onActiveGameChanged: onActiveGameChanged ?? (_) {},
        child: RepaintBoundary(
          key: captureKey,
          child: MaterialApp(
            debugShowCheckedModeBanner: false,
            theme: buildAppTheme(brightness: brightness),
            locale: locale,
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            builder: (context, child) => MediaQuery(
              data: MediaQuery.of(context).copyWith(
                textScaler: TextScaler.linear(scale),
                disableAnimations: disableAnimations,
              ),
              child: child!,
            ),
            home: tabVisibility == null
                ? SessionDetailScreen(session: game())
                : ValueListenableBuilder<bool>(
                    valueListenable: tabVisibility,
                    builder: (context, visible, child) =>
                        TickerMode(enabled: visible, child: child!),
                    child: SessionDetailScreen(session: game()),
                  ),
          ),
        ),
      ),
    ),
  );
  await tester.pump(const Duration(milliseconds: 300));
  final bingoPromptClose = find.byKey(
    const ValueKey('manual-bingo-claim-close'),
  );
  if (bingoPromptClose.evaluate().isNotEmpty) {
    await tester.tap(bingoPromptClose);
    await tester.pumpAndSettle();
  }
  return controller;
}

AuthSessionState _playerAuthState() => AuthSessionState(
  isLoading: false,
  session: AuthSession(
    accessToken: 'test-token',
    expiresAt: DateTime.utc(2030),
    user: UserProfile(
      id: 7,
      displayName: 'Player',
      phoneNumber: '251911000007',
      roles: const ['PLAYER'],
      status: 'ACTIVE',
      createdAt: DateTime.utc(2026),
      updatedAt: DateTime.utc(2026),
    ),
  ),
);

class _LayoutAuthSessionController extends AuthSessionController {
  _LayoutAuthSessionController(AuthSessionState value)
    : super(const SessionStorage(), restoreOnInit: false) {
    super.state = value;
  }
}

class _NotificationRefreshRepository implements LiveGameRepository {
  int claimRequests = 0;

  @override
  Future<GameSession> getSession(int sessionId) async => game();

  @override
  Future<PageResult<TicketResponse>> getMyTickets(
    int sessionId, {
    required int page,
    required int size,
  }) async => PageResult(
    content: [ticket()],
    page: 0,
    size: 10,
    totalElements: 1,
    totalPages: 1,
    first: true,
    last: true,
  );

  @override
  Future<PageResult<WinClaimRecord>> getMyWinClaims({
    required int page,
    required int size,
  }) async {
    claimRequests++;
    return PageResult(
      content: const <WinClaimRecord>[],
      page: 0,
      size: size,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    );
  }

  @override
  Future<List<LiveDrawEvent>> getDraws(
    int sessionId, {
    int? afterSequence,
  }) async => const [];

  @override
  dynamic noSuchMethod(Invocation invocation) =>
      throw StateError('Notification refresh test called an unexpected API.');
}

Future<void> capture(WidgetTester tester, String name) async {
  if (output.isEmpty) return;
  await tester.pump(const Duration(milliseconds: 250));
  final boundary = tester.renderObject<RenderRepaintBoundary>(
    find.byKey(captureKey),
  );
  await tester.runAsync(() async {
    final image = await boundary.toImage(pixelRatio: 2);
    final data = await image.toByteData(format: ui.ImageByteFormat.png);
    final file = File('$output/$name.png');
    await file.parent.create(recursive: true);
    await file.writeAsBytes(data!.buffer.asUint8List());
    image.dispose();
  });
}

void main() {
  setUpAll(() async {
    for (final font in [
      ('Roboto', const String.fromEnvironment('LIVE_LAYOUT_FONT')),
      ('MaterialIcons', const String.fromEnvironment('LIVE_LAYOUT_ICONS')),
    ]) {
      if (font.$2.isEmpty) continue;
      final loader = FontLoader(font.$1)
        ..addFont(File(font.$2).readAsBytes().then(ByteData.sublistView));
      await loader.load();
    }
  });

  testWidgets('refreshes claim state after a realtime claim notification', (
    tester,
  ) async {
    final repository = _NotificationRefreshRepository();
    final authState = AuthSessionState(
      isLoading: false,
      session: AuthSession(
        accessToken: 'test-token',
        expiresAt: DateTime.utc(2030),
        user: UserProfile(
          id: 7,
          displayName: 'Player',
          phoneNumber: '251911000007',
          roles: const ['PLAYER'],
          status: 'ACTIVE',
          createdAt: DateTime.utc(2026),
          updatedAt: DateTime.utc(2026),
        ),
      ),
    );
    await mount(tester, repository: repository, authState: authState);
    final container = ProviderScope.containerOf(
      tester.element(find.byType(SessionDetailScreen)),
    );

    container
        .read(notificationRealtimeEventProvider.notifier)
        .state = const NotificationRealtimeEvent(
      userId: 7,
      type: 'NOTIFICATION_CREATED',
      notificationId: 901,
      unreadCount: 1,
      sequence: 1,
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));

    expect(repository.claimRequests, 1);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  setUp(() => SharedPreferences.setMockInitialValues({}));

  testWidgets(
    'ticket position stays fixed as the call history grows from zero to 75',
    (tester) async {
      final controller = await mount(tester, count: 0);
      await tester.pump(const Duration(milliseconds: 300));
      final grid = find.byKey(const ValueKey('live-ticket-grid-101'));
      final initial = tester.getRect(grid);
      for (final count in [1, 5, 21, 75]) {
        controller.state = state(count);
        await tester.pump(const Duration(milliseconds: 300));
        expect(tester.getRect(grid), initial);
        expect(
          find.byWidgetPredicate(
            (widget) =>
                widget.key is ValueKey<String> &&
                (widget.key! as ValueKey<String>).value.startsWith(
                  'recent-call-',
                ),
          ),
          findsNothing,
        );
        expect(tester.takeException(), isNull);
      }
      controller.state = state(21);
      await tester.pump(const Duration(milliseconds: 300));
      await capture(tester, 'live-game-phone');
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'live layout scrolls when the compact board cannot fit at narrow width',
    (tester) async {
      await mount(tester, size: const Size(320, 800), scale: 1.15);

      expect(
        tester.widget<SingleChildScrollView>(
          find.byKey(const ValueKey('live-play-screen')),
        ),
        isNotNull,
      );
      expect(
        find.byKey(const ValueKey('live-ticket-list-scroll')),
        findsNothing,
      );
      expect(tester.takeException(), isNull);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets('flashes the last number needed for a configured line', (
    tester,
  ) async {
    final semantics = tester.ensureSemantics();
    final controller = await mount(
      tester,
      count: 0,
      brightness: Brightness.dark,
    );
    controller.state = state(0).copyWith(
      draws: [
        for (var number = 1; number <= 4; number++)
          LiveDrawEvent(
            sessionId: 42,
            sequenceNo: number,
            numberDrawn: number,
            drawnAt: DateTime.utc(2026, 11, 11),
          ),
      ],
    );
    await tester.pump();

    final nearWinCell = find.byKey(const ValueKey('ticket-one-away-101-5'));
    expect(nearWinCell, findsOneWidget);
    expect(find.byKey(const ValueKey('ticket-one-away-101-16')), findsNothing);
    final cell = find.byKey(const ValueKey('ticket-cell-4-0'));
    expect(
      tester.getSemantics(cell).label,
      'B 5, One number away from completing a winning pattern.',
    );
    BoxDecoration cellForeground() =>
        tester
                .widget<AnimatedContainer>(
                  find.descendant(
                    of: nearWinCell,
                    matching: find.byType(AnimatedContainer),
                  ),
                )
                .foregroundDecoration!
            as BoxDecoration;
    Color? cellBackground() =>
        (tester
                    .widget<AnimatedContainer>(
                      find.descendant(
                        of: nearWinCell,
                        matching: find.byType(AnimatedContainer),
                      ),
                    )
                    .decoration!
                as BoxDecoration)
            .color;
    final initialBorderColor = cellForeground().border!.top.color;
    final initialBackgroundColor = cellBackground();
    final initialTextColor = tester
        .widget<Text>(
          find.descendant(of: nearWinCell, matching: find.text('5')),
        )
        .style!
        .color;
    await tester.pump(const Duration(milliseconds: 400));
    expect(cellForeground().border!.top.color, isNot(initialBorderColor));
    expect(cellBackground(), initialBackgroundColor);
    expect(
      tester
          .widget<Text>(
            find.descendant(of: nearWinCell, matching: find.text('5')),
          )
          .style!
          .color,
      initialTextColor,
    );
    expect(tester.takeException(), isNull);
    semantics.dispose();
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('ticket quantity dialog scrolls with the keyboard open', (
    tester,
  ) async {
    addTearDown(tester.view.resetViewInsets);
    final controller = await mount(
      tester,
      size: const Size(320, 480),
      scale: 1.4,
      count: 0,
    );
    controller.state = state(
      0,
    ).copyWith(session: game(status: 'OPEN', maxTicketsPerPlayer: 20));
    await tester.pump();
    final buy = find.byKey(const ValueKey('buy-ticket-button'));
    await tester.ensureVisible(buy);
    await tester.tap(buy);
    await tester.pumpAndSettle();

    tester.view.viewInsets = const FakeViewPadding(bottom: 280);
    await tester.pumpAndSettle();

    final dialog = find.byType(AlertDialog);
    expect(tester.widget<AlertDialog>(dialog).scrollable, isTrue);
    expect(find.byKey(const ValueKey('ticket-quantity-input')), findsOneWidget);
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('one-away screen-reader hint remains with reduced motion', (
    tester,
  ) async {
    final semantics = tester.ensureSemantics();
    final controller = await mount(
      tester,
      count: 0,
      brightness: Brightness.dark,
      disableAnimations: true,
    );
    controller.state = state(0).copyWith(
      draws: [
        for (var number = 1; number <= 4; number++)
          LiveDrawEvent(
            sessionId: 42,
            sequenceNo: number,
            numberDrawn: number,
            drawnAt: DateTime.utc(2026, 11, 11),
          ),
      ],
    );
    await tester.pump();

    expect(
      tester.getSemantics(find.byKey(const ValueKey('ticket-cell-4-0'))).label,
      'B 5, One number away from completing a winning pattern.',
    );
    semantics.dispose();
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('completed results wait until the game tab is visible', (
    tester,
  ) async {
    final tabVisibility = ValueNotifier(true);
    final controller = await mount(
      tester,
      count: 0,
      tabVisibility: tabVisibility,
    );
    tabVisibility.value = false;
    await tester.pumpAndSettle();

    controller.state = state(0, status: 'CLOSED');
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('completed-game-summary')), findsNothing);

    tabVisibility.value = true;
    await tester.pumpAndSettle();
    expect(
      find.byKey(const ValueKey('completed-game-summary')),
      findsOneWidget,
    );
    await tester.pumpWidget(const SizedBox.shrink());
    tabVisibility.dispose();
  });

  testWidgets('completed results wait until the game route is current', (
    tester,
  ) async {
    final controller = await mount(tester, count: 0);
    final gameContext = tester.element(find.byType(SessionDetailScreen));
    Navigator.of(gameContext).push<void>(
      MaterialPageRoute<void>(
        builder: (_) => const Scaffold(body: Text('Covering route')),
      ),
    );
    await tester.pumpAndSettle();

    controller.state = state(0, status: 'CLOSED');
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('completed-game-summary')), findsNothing);

    Navigator.of(tester.element(find.text('Covering route'))).pop();
    await tester.pumpAndSettle();
    expect(
      find.byKey(const ValueKey('completed-game-summary')),
      findsOneWidget,
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('live layout gives the ticket cards more space', (tester) async {
    await mount(tester, ownedCount: 5);

    expect(find.byKey(const ValueKey('live-session-overview')), findsNothing);
    expect(find.byKey(const ValueKey('live-session-prize')), findsNothing);
    expect(find.byKey(const ValueKey('live-your-ticket-count')), findsNothing);
    expect(find.text('Ticket price'), findsOneWidget);
    expect(find.byKey(const ValueKey('live-ticket-card-101')), findsOneWidget);
    expect(find.byKey(const ValueKey('live-game-rules')), findsNothing);
    expect(find.byKey(const ValueKey('current-call-area')), findsOneWidget);
    expect(find.byKey(const ValueKey('view-all-calls')), findsNothing);
    expect(
      find.byWidgetPredicate(
        (widget) =>
            widget.key is ValueKey<String> &&
            (widget.key! as ValueKey<String>).value.startsWith('recent-call-'),
      ),
      findsNothing,
    );
    await tester.tap(find.byKey(const ValueKey('live-game-details')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Game details').last);
    await tester.pumpAndSettle();
    expect(find.text('Game details & rules'), findsNWidgets(2));
    expect(
      find.text('Prizes: LINE: 100 ETB · FULL HOUSE: 1,600 ETB'),
      findsOneWidget,
    );
    expect(find.text('How to play'), findsNothing);
    expect(find.text('Important rules'), findsNothing);
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('live game board is visible by default and collapsible', (
    tester,
  ) async {
    await mount(tester, size: const Size(320, 800), count: 5);

    final board = find.byKey(const ValueKey('live-game-number-board'));
    final overview = find.byKey(const ValueKey('live-game-overview'));
    expect(tester.widget<ExpansionTile>(overview).initiallyExpanded, isTrue);
    expect(board.hitTestable(), findsOneWidget);
    expect(tester.getRect(board).right, lessThanOrEqualTo(320));
    expect(
      tester.getRect(find.byKey(const ValueKey('spectator-number-75'))).right,
      lessThanOrEqualTo(320),
    );
    final title = find.byKey(const ValueKey('live-game-overview-title'));
    final ticketCount = find.byKey(const ValueKey('live-game-ticket-count'));
    final ticketPrice = find.byKey(const ValueKey('live-game-ticket-price'));
    final prize = find.byKey(const ValueKey('live-game-prize'));
    expect(tester.getRect(prize).right, lessThanOrEqualTo(320));
    expect(
      find.descendant(of: ticketCount, matching: find.text('Tickets')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: ticketCount, matching: find.text('1/1')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: prize, matching: find.text('2 ETB · 32 ETB')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: title, matching: find.textContaining('FULL HOUSE')),
      findsNothing,
    );
    expect(
      find.descendant(of: title, matching: find.textContaining('LINE')),
      findsNothing,
    );
    expect(find.byKey(const ValueKey('live-game-draw-count')), findsNothing);
    expect(ticketPrice, findsOneWidget);
    expect(find.text('Ticket price'), findsOneWidget);
    expect(find.text('5 ETB'), findsOneWidget);
    final summaryLabels = [
      find.descendant(of: ticketCount, matching: find.text('Tickets')),
      find.descendant(of: ticketPrice, matching: find.text('Ticket price')),
      find.descendant(of: prize, matching: find.text('Prize')),
    ];
    for (final label in summaryLabels) {
      expect(tester.widget<Text>(label).maxLines, 1);
    }
    expect(
      tester.getTopLeft(ticketCount).dx,
      lessThan(tester.getTopLeft(prize).dx),
    );
    expect(
      tester.getTopLeft(prize).dx,
      greaterThan(tester.getTopLeft(ticketCount).dx),
    );
    expect(find.text('Bonus'), findsNothing);
    expect(
      find.byKey(const ValueKey('live-game-board-progress')),
      findsNothing,
    );
    expect(find.textContaining('Session status'), findsNothing);
    expect(find.textContaining('My tickets'), findsNothing);
    expect(find.textContaining('Price:'), findsNothing);
    final currentCall = find.byKey(const ValueKey('current-call-area'));
    expect(currentCall, findsOneWidget);
    expect(find.byKey(const ValueKey('live-ticket-card-101')), findsOneWidget);

    expect(
      tester
          .widget<Table>(
            find.byKey(const ValueKey('ticket-transparency-number-board')),
          )
          .children,
      hasLength(5),
    );
    expect(board.hitTestable(), findsOneWidget);
    expect(
      tester.getTopLeft(currentCall).dy,
      lessThan(tester.getTopLeft(board).dy),
    );
    expect(
      tester.getTopLeft(board).dy,
      lessThan(
        tester
            .getTopLeft(find.byKey(const ValueKey('live-ticket-card-101')))
            .dy,
      ),
    );
    await tester.tap(
      find.descendant(of: overview, matching: find.byType(ListTile)).first,
    );
    await tester.pumpAndSettle();
    expect(board.hitTestable(), findsNothing);
    expect(find.byKey(const ValueKey('current-call-area')), findsOneWidget);
    expect(find.byKey(const ValueKey('live-ticket-card-101')), findsOneWidget);
    expect(
      tester.getRect(find.byKey(const ValueKey('live-ticket-card-101'))).right,
      lessThanOrEqualTo(320),
    );
    await tester.tap(
      find.descendant(of: overview, matching: find.byType(ListTile)).first,
    );
    await tester.pumpAndSettle();
    expect(board.hitTestable(), findsOneWidget);
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('live game content fits narrow viewports at larger text scales', (
    tester,
  ) async {
    for (final (width, scale) in [(320.0, 1.0), (360.0, 1.3), (390.0, 1.6)]) {
      await mount(tester, size: Size(width, 740), scale: scale, count: 3);

      expect(
        tester
            .getRect(find.byKey(const ValueKey('live-game-number-board')))
            .right,
        lessThanOrEqualTo(width),
      );
      expect(
        tester.getRect(find.byKey(const ValueKey('live-game-prize'))).right,
        lessThanOrEqualTo(width),
      );
      expect(
        tester
            .getRect(find.byKey(const ValueKey('live-ticket-card-101')))
            .right,
        lessThanOrEqualTo(width),
      );
      expect(tester.takeException(), isNull);
      await tester.pumpWidget(const SizedBox.shrink());
    }
  });

  testWidgets('live prize scales to the number of tickets sold', (
    tester,
  ) async {
    await mount(
      tester,
      soldTicketCount: 15,
      sessionCapacity: 20,
      configuredPrizes: const [
        BingoPrizeConfig(
          prizeType: 'BIG_Z',
          amount: 800,
          settlementPath: 'WALLET',
        ),
      ],
    );

    expect(
      find.descendant(
        of: find.byKey(const ValueKey('live-game-prize')),
        matching: find.text('600 ETB'),
      ),
      findsOneWidget,
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('wide live game shows the current call, board, then tickets', (
    tester,
  ) async {
    await mount(tester, size: const Size(1024, 1366), count: 5);

    final board = find.byKey(const ValueKey('live-game-number-board'));
    final currentCall = find.byKey(const ValueKey('current-call-area'));
    final ticket = find.byKey(const ValueKey('live-ticket-card-101'));
    expect(board, findsOneWidget);
    expect(find.byKey(const ValueKey('spectator-number-75')), findsOneWidget);
    expect(
      tester.getTopLeft(currentCall).dy,
      lessThan(tester.getTopLeft(board).dy),
    );
    expect(
      tester.getTopLeft(currentCall).dy,
      lessThan(tester.getTopLeft(ticket).dy),
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('ticket list scrolls while call and board stay fixed', (
    tester,
  ) async {
    await mount(
      tester,
      size: const Size(320, 800),
      count: 5,
      ownedCount: 6,
      cardsOnBoard: 6,
    );

    final list = find.byKey(const ValueKey('live-ticket-list-scroll'));
    final currentCall = find.byKey(const ValueKey('current-call-area'));
    final board = find.byKey(const ValueKey('live-game-number-board'));
    final firstTicket = find.byKey(const ValueKey('live-ticket-card-101'));
    final initialCurrentCallRect = tester.getRect(currentCall);
    final initialBoardRect = tester.getRect(board);
    final initialTicketRect = tester.getRect(firstTicket);

    await tester.drag(list, const Offset(0, -300));
    await tester.pumpAndSettle();

    expect(tester.getRect(currentCall), initialCurrentCallRect);
    expect(tester.getRect(board), initialBoardRect);
    expect(tester.getTopLeft(firstTicket).dy, lessThan(initialTicketRect.top));
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('selected eligible ticket keeps its trophy indicator', (
    tester,
  ) async {
    await mount(tester);

    final card = find.byKey(const ValueKey('live-ticket-card-101'));
    expect(
      find.descendant(of: card, matching: find.byIcon(Icons.emoji_events)),
      findsOneWidget,
    );
    expect(
      find.descendant(of: card, matching: find.byIcon(Icons.check_circle)),
      findsNothing,
    );

    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('ticket grid settings change the number of visible columns', (
    tester,
  ) async {
    await mount(tester, size: const Size(900, 1100), count: 21, ownedCount: 6);

    final boardFinder = find.byKey(const ValueKey('multi-ticket-board'));
    SliverGridDelegateWithFixedCrossAxisCount gridDelegate() =>
        tester.widget<GridView>(boardFinder).gridDelegate
            as SliverGridDelegateWithFixedCrossAxisCount;
    expect(gridDelegate().crossAxisCount, 2);

    await tester.tap(find.byKey(const ValueKey('live-game-details')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Game Settings'));
    await tester.pumpAndSettle();
    final columnSetting = find.byKey(
      const ValueKey('ticket-grid-columns-setting'),
    );
    await tester.tap(
      find.descendant(of: columnSetting, matching: find.text('3')),
    );
    await tester.pumpAndSettle();

    expect(gridDelegate().crossAxisCount, 3);
    await tester.tap(
      find.descendant(of: columnSetting, matching: find.text('4')),
    );
    await tester.pumpAndSettle();
    expect(gridDelegate().crossAxisCount, 4);
    expect(
      (await SharedPreferences.getInstance()).getInt(
        'player.ticketGridColumns',
      ),
      4,
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('ticket grid keeps two columns on narrow mobile screens', (
    tester,
  ) async {
    SharedPreferences.setMockInitialValues({'player.ticketGridColumns': 4});
    await mount(tester, size: const Size(320, 800), count: 21, ownedCount: 6);

    final boardFinder = find.byKey(const ValueKey('multi-ticket-board'));
    final grid =
        tester.widget<GridView>(boardFinder).gridDelegate
            as SliverGridDelegateWithFixedCrossAxisCount;
    expect(grid.crossAxisCount, 2);
    expect(
      tester.getSize(find.byKey(const ValueKey('live-ticket-card-101'))).width,
      greaterThanOrEqualTo(136),
    );
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets(
    'call history uses five columns on narrow screens at large text',
    (tester) async {
      await tester.pumpWidget(
        MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          builder: (context, child) => MediaQuery(
            data: MediaQuery.of(
              context,
            ).copyWith(textScaler: TextScaler.linear(1.6)),
            child: child!,
          ),
          home: Scaffold(
            body: Center(
              child: SizedBox(
                width: 320,
                child: SingleChildScrollView(
                  child: BingoNumberBoard(
                    calledNumbers: const {1, 16, 75},
                    compactRows: true,
                  ),
                ),
              ),
            ),
          ),
        ),
      );

      final board = tester.widget<Table>(
        find.byKey(const ValueKey('ticket-transparency-number-board')),
      );
      expect(board.children, hasLength(16));
      expect(
        tester.getSize(find.byKey(const ValueKey('spectator-number-75'))).width,
        greaterThanOrEqualTo(40),
      );
      expect(tester.takeException(), isNull);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets('current call is prominent without a duplicate count', (
    tester,
  ) async {
    await mount(tester, size: const Size(320, 800), count: 12, ownedCount: 2);

    expect(find.text('75-number game board'), findsNothing);
    expect(find.text('12/75'), findsOneWidget);
    final callDrawCount = tester.getRect(
      find.byKey(const ValueKey('current-call-draw-count')),
    );
    final currentCallBall = tester.getRect(
      find.byKey(const ValueKey('current-call-number-ball')),
    );
    expect(callDrawCount.left, greaterThan(currentCallBall.right));
    final drawCountText = tester.widget<Text>(
      find.byKey(const ValueKey('current-call-draw-count')),
    );
    expect(drawCountText.style?.fontSize, 24);
    expect(find.byKey(const ValueKey('call-count-progress')), findsNothing);
    expect(find.byKey(const ValueKey('view-all-calls')), findsNothing);
    final currentNumber = tester.widget<Text>(
      find.byKey(const ValueKey('current-call-number')),
    );
    expect(currentNumber.style?.fontSize, greaterThanOrEqualTo(28));
    expect(currentNumber.style?.fontWeight, FontWeight.w900);
    expect(
      tester
          .getSize(find.byKey(const ValueKey('current-call-number-ball')))
          .width,
      greaterThan(48),
    );
    expect(
      find.byWidgetPredicate(
        (widget) =>
            widget.key is ValueKey<String> &&
            (widget.key! as ValueKey<String>).value.startsWith('recent-call-'),
      ),
      findsNothing,
    );
    expect(find.byKey(const ValueKey('ticket-progress-101')), findsNothing);
    expect(
      tester
          .widget<Text>(find.byKey(const ValueKey('ticket-identity-101')))
          .data,
      '789-101',
    );
    await tester.ensureVisible(
      find.byKey(const ValueKey('live-ticket-grid-101')),
    );
    await tester.pump();
    expect(
      find.byKey(const ValueKey('live-ticket-grid-101')).hitTestable(),
      findsOneWidget,
    );
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets(
    'completed games expand the board and show player tickets before Winner',
    (tester) async {
      final semantics = tester.ensureSemantics();
      final controller = await mount(tester, count: 0);
      controller.state = state(0, status: 'CLOSED').copyWith(
        draws: [
          LiveDrawEvent(
            sessionId: 42,
            sequenceNo: 1,
            numberDrawn: 1,
            drawnAt: DateTime.utc(2026, 11, 11),
          ),
          LiveDrawEvent(
            sessionId: 42,
            sequenceNo: 2,
            numberDrawn: 16,
            drawnAt: DateTime.utc(2026, 11, 11, 0, 1),
          ),
        ],
      );
      expect(controller.state.calledNumbers, [1, 16]);
      await tester.pump();
      await tester.pumpAndSettle();

      final summary = find.byKey(const ValueKey('completed-game-summary'));
      final winningTicket = find.byKey(
        const ValueKey('completed-winning-ticket'),
      );
      expect(summary, findsOneWidget);
      expect(find.text('Game results'), findsOneWidget);
      expect(winningTicket, findsOneWidget);
      await tester.tap(
        find.byKey(const ValueKey('completed-game-summary-close')),
      );
      await tester.pumpAndSettle();
      expect(summary, findsNothing);
      expect(
        find.byKey(const ValueKey('winner-celebration-dialog')),
        findsNothing,
      );
      expect(
        find.byKey(const ValueKey('live-ticket-card-101')),
        findsOneWidget,
      );
      expect(
        find.byKey(const ValueKey('current-call-number-ball')),
        findsNothing,
      );
      final numberBoard = find.byKey(const ValueKey('live-game-number-board'));
      final overview = find.byKey(const ValueKey('live-game-overview'));
      expect(tester.widget<ExpansionTile>(overview).initiallyExpanded, isTrue);
      expect(numberBoard, findsOneWidget);
      final overviewTile = find
          .descendant(of: overview, matching: find.byType(ListTile))
          .first;
      await tester.tap(overviewTile);
      await tester.pumpAndSettle();
      expect(numberBoard, findsNothing);
      await tester.tap(overviewTile);
      await tester.pumpAndSettle();
      expect(numberBoard, findsOneWidget);
      expect(
        tester.widget<Text>(find.byKey(const ValueKey('call-timing'))).data,
        'Completed',
      );
      expect(find.text('Current number'), findsNothing);
      expect(
        find.byKey(const ValueKey('completed-winner-link')),
        findsOneWidget,
      );
      await tester.tap(find.byKey(const ValueKey('completed-winner-link')));
      await tester.pumpAndSettle();

      expect(summary, findsOneWidget);
      expect(find.text('Game results'), findsOneWidget);
      expect(winningTicket, findsOneWidget);
      final boardSection = find.byKey(
        const ValueKey('completed-game-number-board'),
      );
      final boardTitle = find.byKey(
        const ValueKey('completed-number-board-title'),
      );
      final winningTicketTitle = find.byKey(
        const ValueKey('completed-winning-ticket-title'),
      );
      expect(boardSection, findsOneWidget);
      expect(find.text('75-Ball Number Board'), findsOneWidget);
      expect(
        find.descendant(of: summary, matching: find.text('Winning Tickets')),
        findsOneWidget,
      );
      Semantics ticketCellSemantics(String key) => tester.widget<Semantics>(
        find
            .descendant(
              of: find.byKey(ValueKey(key)),
              matching: find.byWidgetPredicate(
                (widget) =>
                    widget is Semantics && widget.properties.selected != null,
              ),
            )
            .first,
      );
      expect(
        ticketCellSemantics(
          'completed-winning-ticket-cell-0-0',
        ).properties.selected,
        isTrue,
      );
      expect(
        ticketCellSemantics(
          'completed-winning-ticket-cell-0-2',
        ).properties.selected,
        isFalse,
      );
      expect(boardTitle, findsOneWidget);
      expect(winningTicketTitle, findsOneWidget);
      expect(
        tester.widget<Text>(boardTitle).style?.fontWeight,
        FontWeight.w800,
      );
      expect(
        tester.widget<Text>(winningTicketTitle).style?.fontWeight,
        FontWeight.w800,
      );
      expect(
        find.descendant(
          of: boardSection,
          matching: find.byIcon(Icons.grid_view_rounded),
        ),
        findsOneWidget,
      );
      expect(
        find.descendant(
          of: winningTicket,
          matching: find.byIcon(Icons.emoji_events_rounded),
        ),
        findsOneWidget,
      );
      expect(
        tester
            .widget<Table>(
              find.descendant(
                of: boardSection,
                matching: find.byKey(
                  const ValueKey('ticket-transparency-number-board'),
                ),
              ),
            )
            .children,
        hasLength(5),
      );
      expect(
        tester.getTopLeft(boardSection).dy,
        lessThan(tester.getTopLeft(winningTicket).dy),
      );

      await tester.tap(
        find.byKey(const ValueKey('completed-game-summary-close')),
      );
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 300));
      expect(summary, findsNothing);
      expect(winningTicket, findsNothing);
      expect(
        find.byKey(const ValueKey('completed-game-number-board')),
        findsNothing,
      );

      final calls = find.byKey(const ValueKey('current-call-area'));
      expect(calls, findsOneWidget);
      expect(find.byKey(const ValueKey('view-all-calls')), findsNothing);
      expect(
        find.byKey(const ValueKey('live-game-number-board')),
        findsOneWidget,
      );
      expect(
        find.byKey(const ValueKey('live-ticket-card-101')),
        findsOneWidget,
      );
      expect(
        find.byKey(const ValueKey('current-call-number-ball')),
        findsNothing,
      );
      expect(tester.takeException(), isNull);
      semantics.dispose();
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets('a previously completed winner can open and close results', (
    tester,
  ) async {
    await mount(
      tester,
      count: 0,
      initialStatus: 'CLOSED',
      initialWinningTickets: [ticket(id: 1042)],
    );

    expect(
      find.byKey(const ValueKey('completed-winner-trophy')),
      findsOneWidget,
    );
    expect(find.byKey(const ValueKey('completed-winner-link')), findsOneWidget);
    expect(find.byKey(const ValueKey('completed-game-summary')), findsNothing);

    await tester.tap(find.byKey(const ValueKey('completed-winner-link')));
    await tester.pumpAndSettle();
    expect(
      find.byKey(const ValueKey('completed-game-summary')),
      findsOneWidget,
    );
    expect(find.text('Game results'), findsOneWidget);
    expect(
      find.byKey(const ValueKey('completed-winning-ticket')),
      findsOneWidget,
    );
    await tester.tap(
      find.byKey(const ValueKey('completed-game-summary-close')),
    );
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('completed-game-summary')), findsNothing);
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('results display every winning ticket', (tester) async {
    final controller = await mount(
      tester,
      count: 5,
      spectatorWinningTickets: [
        SpectatorWinningTicket(
          grid: ticket().grid,
          winningPatterns: const ['LINE'],
        ),
        SpectatorWinningTicket(
          grid: const [
            [3, 17, 32, 47, 62],
            [12, 28, 44, 59, 73],
            [5, 19, 0, 50, 68],
            [10, 22, 39, 52, 71],
            [14, 30, 45, 58, 75],
          ],
          winningPatterns: const ['FULL_HOUSE'],
        ),
      ],
    );
    controller.state = state(5, status: 'CLOSED');
    await tester.pump();
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('completed-winner-link')));
    await tester.pumpAndSettle();

    expect(find.text('Winning Tickets'), findsOneWidget);
    expect(
      find.byKey(const ValueKey('completed-winning-ticket-grid')),
      findsOneWidget,
    );
    expect(
      find.byKey(const ValueKey('completed-winning-ticket-grid-2')),
      findsOneWidget,
    );
    expect(
      find.byKey(const ValueKey('completed-winning-ticket-cell-0-0-2')),
      findsOneWidget,
    );
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('winning pattern cells use theme-specific high contrast colors', (
    tester,
  ) async {
    final drawn = [1, 16, 31, 46, 61, 6];
    final draws = [
      for (var index = 0; index < drawn.length; index++)
        LiveDrawEvent(
          sessionId: 42,
          sequenceNo: index + 1,
          numberDrawn: drawn[index],
          drawnAt: DateTime.utc(2026, 11, 11).add(Duration(seconds: index)),
        ),
    ];

    for (final (brightness, expectedColor) in [
      (Brightness.light, BingoGamePalette.winningPatternLight),
      (Brightness.dark, BingoGamePalette.winningPatternDark),
    ]) {
      final controller = await mount(
        tester,
        count: 0,
        brightness: brightness,
        spectatorWinningTickets: [
          SpectatorWinningTicket(
            grid: ticket().grid,
            winningPatterns: const ['LINE'],
          ),
        ],
      );
      controller.state = state(0, status: 'CLOSED').copyWith(draws: draws);
      await tester.pump();
      await tester.pumpAndSettle();
      if (find
          .byKey(const ValueKey('completed-winner-link'))
          .evaluate()
          .isNotEmpty) {
        await tester.tap(find.byKey(const ValueKey('completed-winner-link')));
        await tester.pumpAndSettle();
      }

      final cell = find.byKey(
        const ValueKey('completed-winning-ticket-cell-0-0'),
      );
      final container = tester.widget<AnimatedContainer>(
        find.descendant(of: cell, matching: find.byType(AnimatedContainer)),
      );
      expect((container.decoration! as BoxDecoration).color, expectedColor);
      expect(
        tester
            .widget<Text>(find.descendant(of: cell, matching: find.text('1')))
            .style
            ?.color,
        Colors.white,
      );
      await tester.pumpWidget(const SizedBox.shrink());
    }
  });

  testWidgets(
    'called ticket numbers use BINGO colors when auto-mark is disabled',
    (tester) async {
      SharedPreferences.setMockInitialValues({
        'player.boardSize': 1,
        'player.autoMark': false,
      });
      final controller = await mount(tester, count: 0);
      controller.state = state(0).copyWith(
        draws: [
          for (var column = 0; column < 5; column++)
            LiveDrawEvent(
              sessionId: 42,
              sequenceNo: column + 1,
              numberDrawn: column * 15 + 1,
              drawnAt: DateTime.utc(2026, 1, 1, 0, column),
            ),
        ],
      );
      await tester.pump();

      AnimatedContainer cell(String key) => tester.widget<AnimatedContainer>(
        find.descendant(
          of: find.byKey(ValueKey(key)),
          matching: find.byType(AnimatedContainer),
        ),
      );
      expect([
        for (var column = 0; column < 5; column++)
          (cell('ticket-cell-0-$column').decoration! as BoxDecoration).color,
      ], BingoNumberBoard.columnColors);
      expect(
        (cell('ticket-cell-0-4').decoration! as BoxDecoration)
            .border!
            .top
            .color,
        BingoNumberBoard.latestColor,
      );
      expect(
        tester
            .getSemantics(find.byKey(const ValueKey('ticket-cell-0-0')))
            .flagsCollection
            .isSelected,
        ui.Tristate.isFalse,
      );
      expect(tester.takeException(), isNull);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  for (final (locale, size) in [
    (const Locale('en'), const Size(320, 800)),
    (const Locale('am'), const Size(320, 800)),
    (const Locale('en'), const Size(1024, 768)),
    (const Locale('am'), const Size(1024, 768)),
  ]) {
    testWidgets(
      'four selected tickets remain readable at ${size.width.toInt()}px in ${locale.languageCode}',
      (tester) async {
        SharedPreferences.setMockInitialValues({'player.boardSize': 4});
        await mount(
          tester,
          size: size,
          count: 21,
          ownedCount: 6,
          locale: locale,
        );
        await tester.pump(const Duration(milliseconds: 350));
        final board = tester.widget<GridView>(
          find.byKey(const ValueKey('multi-ticket-board')),
        );
        expect(board.childrenDelegate.estimatedChildCount, 6);
        await tester.scrollUntilVisible(
          find.byKey(const ValueKey('live-ticket-grid-106')),
          120,
          scrollable: find.byType(Scrollable).first,
        );
        expect(tester.takeException(), isNull);
        await tester.pumpWidget(const SizedBox.shrink());
      },
    );
  }

  testWidgets(
    'drawing promotes the most-marked ticket without hiding other tickets',
    (tester) async {
      final controller = await mount(tester, count: 0, ownedCount: 0);
      final lessMarked = ticket(
        id: 102,
        grid: const [
          [51, 52, 53, 54, 55],
          [56, 57, 58, 59, 60],
          [61, 62, 0, 63, 64],
          [65, 66, 67, 68, 69],
          [70, 71, 72, 73, 74],
        ],
      );
      final mostMarked = ticket(id: 101);
      controller.state = state(0).copyWith(
        draws: [
          for (var number = 1; number <= 24; number++)
            LiveDrawEvent(
              sessionId: 42,
              sequenceNo: number,
              numberDrawn: number,
              drawnAt: DateTime.utc(2026, 11, 11),
            ),
        ],
        allTickets: [lessMarked, mostMarked],
        ticketPage: PageResult(
          content: [lessMarked, mostMarked],
          page: 0,
          size: 10,
          totalElements: 2,
          totalPages: 1,
          first: true,
          last: true,
        ),
      );
      await tester.pump(const Duration(milliseconds: 300));

      final mostMarkedGrid = find.byKey(const ValueKey('live-ticket-grid-101'));
      final lessMarkedGrid = find.byKey(const ValueKey('live-ticket-grid-102'));
      expect(mostMarkedGrid, findsOneWidget);
      expect(lessMarkedGrid, findsOneWidget);
      expect(
        tester.getTopLeft(mostMarkedGrid).dx,
        lessThan(tester.getTopLeft(lessMarkedGrid).dx),
      );
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets('manual marking is available when auto-mark is turned off', (
    tester,
  ) async {
    final semantics = tester.ensureSemantics();
    SharedPreferences.setMockInitialValues({
      'player.boardSize': 1,
      'player.autoMark': false,
    });
    final controller = await mount(tester, size: const Size(320, 800));
    controller.state = state(0).copyWith(
      draws: [
        LiveDrawEvent(
          sessionId: 42,
          sequenceNo: 1,
          numberDrawn: 1,
          drawnAt: DateTime.utc(2026, 1, 1),
        ),
      ],
    );
    await tester.pump();
    final cell = find.byKey(const ValueKey('ticket-cell-0-0'));
    await tester.ensureVisible(cell);
    final number = find.descendant(of: cell, matching: find.text('1'));
    expect(
      tester.getSemantics(cell).flagsCollection.isSelected,
      ui.Tristate.isFalse,
    );
    expect(tester.widget<Text>(number).style?.decoration, TextDecoration.none);
    await tester.tap(cell);
    await tester.pump();
    expect(
      tester.getSemantics(cell).flagsCollection.isSelected,
      ui.Tristate.isTrue,
    );
    expect(tester.widget<Text>(number).style?.decoration, TextDecoration.none);
    expect(
      find.descendant(of: cell, matching: find.byIcon(Icons.check_rounded)),
      findsNothing,
    );
    await tester.tap(cell);
    await tester.pump();
    expect(tester.widget<Text>(number).style?.decoration, TextDecoration.none);
    expect(
      find.descendant(of: cell, matching: find.byIcon(Icons.check_rounded)),
      findsNothing,
    );
    expect(tester.takeException(), isNull);
    semantics.dispose();
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('auto-mark selects a called number without a manual tap', (
    tester,
  ) async {
    final semantics = tester.ensureSemantics();
    SharedPreferences.setMockInitialValues({
      'player.boardSize': 1,
      'player.autoMark': true,
    });
    final controller = await mount(tester, size: const Size(320, 800));
    controller.state = state(0).copyWith(
      draws: [
        LiveDrawEvent(
          sessionId: 42,
          sequenceNo: 1,
          numberDrawn: 1,
          drawnAt: DateTime.utc(2026, 1, 1),
        ),
      ],
    );
    await tester.pump();
    final cell = find.byKey(const ValueKey('ticket-cell-0-0'));
    expect(
      tester.getSemantics(cell).flagsCollection.isSelected,
      ui.Tristate.isTrue,
    );
    expect(tester.takeException(), isNull);
    semantics.dispose();
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('clearing manual marks confirms without erasing call history', (
    tester,
  ) async {
    SharedPreferences.setMockInitialValues({
      'player.boardSize': 1,
      'player.autoMark': false,
    });
    final controller = await mount(tester, count: 0);
    controller.state = state(0).copyWith(
      draws: [
        LiveDrawEvent(
          sessionId: 42,
          sequenceNo: 1,
          numberDrawn: 1,
          drawnAt: DateTime.utc(2026, 1, 1),
        ),
      ],
    );
    await tester.pump();
    final cell = find.byKey(const ValueKey('ticket-cell-0-0'));
    await tester.ensureVisible(cell);
    await tester.tap(cell);
    await tester.pump();
    expect(controller.state.calledNumbers, [1]);
    expect(
      (await SharedPreferences.getInstance()).getStringList(
        'player.manualMarks.account-7-session-42.101',
      ),
      contains('1'),
    );

    await tester.tap(find.byKey(const ValueKey('live-game-details')));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 350));
    await tester.tap(find.text('Game Settings'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 350));
    final selectionColorTitle = find.text('Selection Color');
    expect(tester.getSize(selectionColorTitle).height, lessThan(40));
    final resetButton = find.widgetWithText(
      OutlinedButton,
      'Reset/Clear Marked Numbers',
    );
    await tester.drag(find.byType(ListView).last, const Offset(0, -1200));
    await tester.pumpAndSettle();
    expect(resetButton, findsOneWidget);
    await tester.tap(resetButton);
    await tester.pump();
    expect(
      find.text(
        'Clear all currently marked numbers on tickets in this game? New calls will still be auto-marked.',
      ),
      findsOneWidget,
    );
    await tester.tap(find.text('Cancel'));
    await tester.pump();
    expect(
      (await SharedPreferences.getInstance()).getStringList(
        'player.manualMarks.account-7-session-42.101',
      ),
      contains('1'),
    );

    await tester.tap(resetButton);
    await tester.pump();
    await tester.tap(
      find.widgetWithText(FilledButton, 'Reset/Clear Marked Numbers'),
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 350));
    expect(
      (await SharedPreferences.getInstance()).getStringList(
        'player.manualMarks.account-7-session-42.101',
      ),
      isNull,
    );
    expect(controller.state.calledNumbers, [1]);
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('75-ball board is visible without a separate All link', (
    tester,
  ) async {
    final controller = await mount(tester, count: 21);
    final board = find.byKey(const ValueKey('live-game-number-board'));
    final grid = find.byKey(const ValueKey('live-ticket-grid-101'));
    expect(board, findsOneWidget);
    expect(find.byKey(const ValueKey('spectator-number-75')), findsOneWidget);
    final initial = tester.getRect(grid);

    expect(board, findsOneWidget);
    expect(find.byKey(const ValueKey('view-all-calls')), findsNothing);

    Color boardNumberColor(int number) =>
        (tester
                    .widget<Container>(
                      find.descendant(
                        of: board,
                        matching: find.byKey(
                          ValueKey('spectator-number-$number'),
                        ),
                      ),
                    )
                    .decoration!
                as BoxDecoration)
            .color!;
    final latestNumber = controller.state.draws.last.numberDrawn;
    expect(
      boardNumberColor(latestNumber),
      BingoNumberBoard.columnColors[(latestNumber - 1) ~/ 15],
    );
    expect(boardNumberColor(1), BingoNumberBoard.columnColors[0]);

    controller.state = state(75);
    await tester.pump();
    expect(find.byKey(const ValueKey('spectator-number-75')), findsOneWidget);
    final boardNumbers = find.descendant(
      of: board,
      matching: find.byWidgetPredicate(
        (widget) =>
            widget.key is ValueKey<String> &&
            (widget.key! as ValueKey<String>).value.startsWith(
              'spectator-number-',
            ),
      ),
    );
    expect(boardNumbers, findsNWidgets(75));
    expect(find.text('Drawn 75/75'), findsNothing);
    expect(tester.takeException(), isNull);
    expect(tester.getRect(grid), initial);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('call timing never estimates a server deadline', (tester) async {
    final controller = await mount(tester, count: 1);
    expect(
      find.byKey(const ValueKey('current-call-draw-count')),
      findsOneWidget,
    );
    controller.state = state(21);
    await tester.pump();
    expect(
      find.byKey(const ValueKey('current-call-draw-count')),
      findsOneWidget,
    );
    expect(find.textContaining('Next call in about'), findsNothing);
    controller.state = state(
      21,
    ).copyWith(connectionState: LiveGameConnectionState.reconnecting);
    await tester.pump();
    expect(tester.takeException(), isNull);
    expect(find.byKey(const ValueKey('call-progress')), findsNothing);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('active navigation visibility follows live game status', (
    tester,
  ) async {
    final visibility = <bool>[];
    final controller = await mount(tester, onActiveGameChanged: visibility.add);
    expect(visibility, contains(true));

    controller.state = controller.state.copyWith(
      session: game(status: 'CLOSED'),
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));
    expect(visibility.last, isFalse);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('pregame purchase stays above the ticket and remains available', (
    tester,
  ) async {
    final controller = await mount(tester, count: 0);
    controller.state = state(0).copyWith(
      session: game(status: 'OPEN', name: 'TestRoom - 2026-12-13 09:51 EAT'),
    );
    await tester.pump();
    final buy = find.byKey(const ValueKey('buy-ticket-button'));
    expect(
      find.descendant(of: buy, matching: find.text('Buy more tickets')),
      findsOneWidget,
    );
    expect(
      tester.getTopLeft(buy).dy,
      lessThan(
        tester.getTopLeft(find.byKey(const ValueKey('live-tickets'))).dy,
      ),
    );
    expect(tester.widget<FilledButton>(buy).onPressed, isNotNull);
    expect(find.byKey(const ValueKey('live-call-panel')), findsNothing);
    expect(
      tester
          .getSize(find.byKey(const ValueKey('compact-session-summary')))
          .height,
      lessThan(205),
    );
    expect(
      tester.getTopLeft(find.byKey(const ValueKey('live-tickets'))).dy,
      lessThan(300),
    );
    expect(find.textContaining('Capacity:'), findsNothing);
    expect(tester.takeException(), isNull);
    await capture(tester, 'compact-pregame');
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('pregame summary starts expanded and can be collapsed', (
    tester,
  ) async {
    final controller = await mount(tester, count: 0);
    controller.state = state(0).copyWith(session: game(status: 'OPEN'));
    await tester.pump();

    expect(find.text('Max prize'), findsOneWidget);
    expect(find.text('Winning pattern'), findsOneWidget);
    expect(find.byKey(const ValueKey('live-tickets')), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('toggle-pregame-summary')));
    await tester.pump();

    expect(find.text('Max prize'), findsNothing);
    expect(find.text('Winning pattern'), findsNothing);
    expect(find.byKey(const ValueKey('live-tickets')), findsOneWidget);
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('purchase action label reflects owned ticket count', (
    tester,
  ) async {
    final controller = await mount(tester, count: 0, ownedCount: 0);
    controller.state = state(
      0,
      ownedCount: 0,
    ).copyWith(session: game(status: 'OPEN'));
    await tester.pump();

    final buy = find.byKey(const ValueKey('buy-ticket-button'));
    expect(
      find.descendant(of: buy, matching: find.text('Buy ticket')),
      findsOneWidget,
    );

    controller.state = state(
      0,
      ownedCount: 2,
    ).copyWith(session: game(status: 'OPEN'));
    await tester.pump();
    expect(
      find.descendant(of: buy, matching: find.text('Buy more tickets')),
      findsOneWidget,
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('pregame rules open in a bounded scroll sheet', (tester) async {
    final controller = await mount(tester, count: 0);
    controller.state = state(0).copyWith(session: game(status: 'OPEN'));
    await tester.pump();
    final rulesButton = find.byKey(const ValueKey('session-rules-button'));
    await tester.ensureVisible(rulesButton);
    await tester.tap(rulesButton);
    await tester.pumpAndSettle();

    final rulesScroll = find.byKey(
      const ValueKey('session-rules-sheet-scroll'),
    );
    expect(rulesScroll, findsOneWidget);
    final scrollable = tester.state<ScrollableState>(
      find.descendant(of: rulesScroll, matching: find.byType(Scrollable)).first,
    );
    expect(scrollable.position.maxScrollExtent.isFinite, isTrue);
    await tester.ensureVisible(find.text('Winning patterns'));
    expect(find.text('Winning patterns'), findsOneWidget);
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('buy ticket dialog accepts a validated numeric quantity', (
    tester,
  ) async {
    final controller = await mount(tester, count: 0);
    controller.state = state(
      0,
    ).copyWith(session: game(status: 'OPEN', maxTicketsPerPlayer: 20));
    await tester.pump();
    final buy = find.byKey(const ValueKey('buy-ticket-button'));
    await tester.ensureVisible(buy);
    await tester.tap(buy);
    await tester.pumpAndSettle();
    final quantityInput = find.byKey(const ValueKey('ticket-quantity-input'));
    expect(find.text('Maximum tickets you can buy: 19'), findsOneWidget);
    expect(find.text('Total: 5.00 ETB'), findsOneWidget);

    await tester.enterText(quantityInput, '0');
    await tester.pump();
    expect(find.text('Enter a whole number from 1 to 19.'), findsOneWidget);
    expect(
      tester
          .widget<FilledButton>(
            find.byKey(const ValueKey('confirm-ticket-purchase')),
          )
          .onPressed,
      isNull,
    );

    await tester.enterText(quantityInput, '19');
    await tester.pump();
    expect(find.text('Total: 95.00 ETB'), findsOneWidget);
    expect(
      tester
          .widget<FilledButton>(
            find.byKey(const ValueKey('confirm-ticket-purchase')),
          )
          .onPressed,
      isNotNull,
    );
    await tester.tap(find.text('Cancel'));
    await tester.pumpAndSettle();
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('two owned tickets both render in the live ticket list', (
    tester,
  ) async {
    await mount(tester, count: 0, ownedCount: 2);
    expect(find.byKey(const ValueKey('live-ticket-grid-101')), findsOneWidget);
    expect(find.byKey(const ValueKey('live-ticket-grid-102')), findsOneWidget);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('all-ticket view puts the confirmed winner first', (
    tester,
  ) async {
    final controller = await mount(tester, count: 0, ownedCount: 2);
    controller.state = state(0, ownedCount: 2, status: 'CLOSED').copyWith(
      draws: [
        for (var number = 1; number <= 5; number++)
          LiveDrawEvent(
            sessionId: 42,
            sequenceNo: number,
            numberDrawn: number,
            drawnAt: DateTime.utc(2026, 11, 11),
          ),
      ],
      allTickets: [
        ticket(id: 101, eligibleClaimPatterns: const []),
        ticket(id: 102),
      ],
    );
    await tester.pumpAndSettle();

    final winner = find.byKey(const ValueKey('live-ticket-card-102'));
    final otherTicket = find.byKey(const ValueKey('live-ticket-card-101'));
    expect(
      tester.getTopLeft(winner).dx,
      lessThan(tester.getTopLeft(otherTicket).dx),
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('ticket cards show purchase position over total owned tickets', (
    tester,
  ) async {
    await mount(tester, count: 0, ownedCount: 3);

    for (var index = 0; index < 3; index++) {
      final ticketId = 101 + index;
      final positionFinder = find.byKey(ValueKey('ticket-position-$ticketId'));
      final position = tester.widget<Text>(positionFinder);
      final identityFinder = find.byKey(ValueKey('ticket-identity-$ticketId'));
      final cardFinder = find.byKey(ValueKey('live-ticket-card-$ticketId'));
      final bingoHeader = find.descendant(
        of: cardFinder,
        matching: find.byKey(const ValueKey('bingo-header-B')),
      );
      expect(position.data, '${index + 1}/3');
      expect(
        tester.widget<Text>(identityFinder).data,
        '789-${ticketId.toString().padLeft(3, '0')}',
      );
      expect(
        tester.getRect(identityFinder).top - tester.getRect(cardFinder).top,
        lessThan(10),
      );
      expect(
        tester.getRect(bingoHeader).top - tester.getRect(positionFinder).bottom,
        lessThan(12),
      );
      expect(
        tester.getRect(positionFinder).right,
        closeTo(tester.getRect(cardFinder).right - 6, 1),
      );
    }
    expect(
      find.byWidgetPredicate(
        (widget) =>
            widget is Text &&
            RegExp(r'^\d+/\d+\s+[A-Z ]+$').hasMatch(widget.data ?? ''),
      ),
      findsNothing,
    );
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('two owned tickets both render before the game starts', (
    tester,
  ) async {
    final controller = await mount(tester, count: 0, ownedCount: 2);
    controller.state = state(
      0,
      ownedCount: 2,
    ).copyWith(session: game(status: 'OPEN'));
    await tester.pump();
    expect(find.byKey(const ValueKey('live-ticket-grid-101')), findsOneWidget);
    expect(find.byKey(const ValueKey('live-ticket-grid-102')), findsOneWidget);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('closed winning games omit the claim review section', (
    tester,
  ) async {
    final controller = await mount(tester, count: 0);
    controller.state = state(0).copyWith(session: game(status: 'CLOSED'));
    await tester.pump();
    expect(find.byKey(const ValueKey('eligible-claim-review')), findsNothing);
    expect(find.byKey(const ValueKey('claim-submit-button')), findsNothing);
    expect(
      find.byKey(const ValueKey('claim-auto-submission-message')),
      findsNothing,
    );
    expect(find.textContaining('Claim this prize by'), findsNothing);
    expect(
      find.textContaining('Winning claims are submitted automatically'),
      findsNothing,
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('active games hide the generic claim submission hint', (
    tester,
  ) async {
    final controller = await mount(tester, count: 0);
    controller.state = state(0).copyWith(selectedClaimPattern: null);
    await tester.pump();
    expect(
      find.text(
        'Your claim will be submitted automatically when you complete a winning pattern.',
      ),
      findsNothing,
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('BINGO headers use distinct colors and rounded corners', (
    tester,
  ) async {
    await mount(tester, count: 21);
    final headers = [
      for (final letter in ['B', 'I', 'N', 'G', 'O'])
        tester.widget<Container>(find.byKey(ValueKey('bingo-header-$letter'))),
    ];
    final headerDecorations = [
      for (final header in headers) header.decoration! as BoxDecoration,
    ];
    expect(
      headerDecorations.map((decoration) => decoration.color).toSet(),
      hasLength(5),
    );
    expect(
      headerDecorations.map((decoration) => decoration.borderRadius).toSet(),
      {BorderRadius.circular(7)},
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('ticket number cells are rounded and the free center is a star', (
    tester,
  ) async {
    await mount(tester, count: 21);
    final freeCell = tester.widget<AnimatedContainer>(
      find.descendant(
        of: find.byKey(const ValueKey('ticket-cell-2-2')),
        matching: find.byType(AnimatedContainer),
      ),
    );
    expect(
      (freeCell.decoration! as BoxDecoration).borderRadius,
      BorderRadius.circular(8),
    );
    expect(find.byKey(const ValueKey('ticket-free-star')), findsOneWidget);

    final calledCell = tester.widget<AnimatedContainer>(
      find.descendant(
        of: find.byKey(const ValueKey('ticket-cell-0-0')),
        matching: find.byType(AnimatedContainer),
      ),
    );
    final context = tester.element(
      find.byKey(const ValueKey('live-ticket-grid-101')),
    );
    final unmarkedCell = tester.widget<AnimatedContainer>(
      find.descendant(
        of: find.byKey(const ValueKey('ticket-cell-0-1')),
        matching: find.byType(AnimatedContainer),
      ),
    );
    expect(
      (unmarkedCell.decoration! as BoxDecoration).color,
      Theme.of(context).scaffoldBackgroundColor,
    );
    expect(
      (calledCell.decoration! as BoxDecoration).color,
      isNot(Theme.of(context).scaffoldBackgroundColor),
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets(
    'claimed live-game winners see one celebration without provisional prize amounts',
    (tester) async {
      final controller = await mount(
        tester,
        count: 21,
        authState: _playerAuthState(),
      );
      final winners = [
        for (final id in [1042, 1043, 1045])
          TicketResponse.fromJson({
            'id': id,
            'ownerId': 7,
            'grid': ticket().grid,
            'eligibleClaimPatterns': ['LINE'],
            'winningPrizeAmounts': {'LINE': 200},
            'prizeCurrency': 'ETB',
          }),
      ];
      final winnerState = state(21).copyWith(
        winningTickets: winners,
        claimPage: PageResult(
          content: [
            WinClaimRecord.fromJson({
              'id': 55,
              'ticketId': 1042,
              'sessionId': 42,
              'claimantId': 7,
              'claimedPattern': 'LINE',
              'status': 'PENDING_REVIEW',
              'serverValidationPassed': true,
              'playerInitiated': true,
              'drawSequenceSnapshot': 21,
            }),
          ],
          page: 0,
          size: 20,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        ),
        ticketPage: PageResult(
          content: [ticket()],
          page: 0,
          size: 10,
          totalElements: 5,
          totalPages: 1,
          first: true,
          last: true,
        ),
      );
      controller.state = winnerState;
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 350));
      expect(
        find.byKey(const ValueKey('winner-celebration-dialog')),
        findsOneWidget,
      );
      expect(
        find.byKey(const ValueKey('completed-game-number-board')),
        findsNothing,
      );
      expect(
        find.byKey(const ValueKey('completed-winning-ticket')),
        findsNothing,
      );
      expect(find.text('3 Winning Tickets!'), findsOneWidget);
      expect(find.text('200 ETB'), findsNothing);
      expect(find.text('600 ETB'), findsNothing);
      expect(
        find.byKey(const ValueKey('winner-celebration-close')),
        findsOneWidget,
      );
      expect(find.byKey(const ValueKey('claim-bingo-button')), findsNothing);
      expect(
        find.text('Your eligible claim is with staff for review.'),
        findsOneWidget,
      );
      await capture(tester, 'winner-celebration');
      await tester.tap(find.byKey(const ValueKey('winner-celebration-close')));
      await tester.pump();
      await tester.pumpAndSettle();
      expect(
        find.byKey(const ValueKey('winner-celebration-dialog')),
        findsNothing,
      );
      expect(
        find.byKey(const ValueKey('completed-game-summary')),
        findsNothing,
      );
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets('opening completed history does not replay a win celebration', (
    tester,
  ) async {
    final controller = await mount(
      tester,
      count: 21,
      initialStatus: 'CLOSED',
      initialWinningTickets: [
        TicketResponse.fromJson({
          'id': 1042,
          'grid': ticket().grid,
          'eligibleClaimPatterns': ['LINE'],
          'winningPrizeAmounts': {'LINE': 200},
          'prizeCurrency': 'ETB',
        }),
      ],
    );

    expect(
      find.byKey(const ValueKey('winner-celebration-dialog')),
      findsNothing,
    );
    expect(
      find.byKey(const ValueKey('completed-winner-trophy')),
      findsOneWidget,
    );
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox.shrink());
    controller.dispose();
  });

  testWidgets(
    'stale live navigation status does not celebrate wins while initial state loads',
    (tester) async {
      final controller = await mount(
        tester,
        count: 21,
        initialStatus: 'DRAWING',
        initialLoading: true,
      );
      controller.state = state(21, status: 'CLOSED').copyWith(
        winningTickets: [
          TicketResponse.fromJson({
            'id': 1042,
            'grid': ticket().grid,
            'eligibleClaimPatterns': ['LINE'],
            'winningPrizeAmounts': {'LINE': 200},
            'prizeCurrency': 'ETB',
          }),
        ],
      );

      await tester.pump();
      await tester.pump(const Duration(milliseconds: 350));

      expect(
        find.byKey(const ValueKey('winner-celebration-dialog')),
        findsNothing,
      );
      expect(tester.takeException(), isNull);
      await tester.pumpWidget(const SizedBox.shrink());
      controller.dispose();
    },
  );

  testWidgets('winning status presents the manual Bingo claim action', (
    tester,
  ) async {
    final controller = await mount(
      tester,
      count: 0,
      authState: _playerAuthState(),
    );
    final losingTicket = TicketResponse.fromJson({
      'id': 101,
      'sessionId': 42,
      'grid': ticket().grid,
      'eligibleClaimPatterns': <String>[],
    });
    for (final count in [0, 5, 21]) {
      controller.state = state(count).copyWith(
        ticketPage: PageResult(
          content: [losingTicket],
          page: 0,
          size: 10,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        ),
      );
      await tester.pump();
      expect(find.byKey(const ValueKey('claim-bingo-button')), findsNothing);
      expect(
        find.byKey(const ValueKey('winning-ticket-message')),
        findsNothing,
      );
    }
    final winningTicket = TicketResponse.fromJson({
      'id': 101,
      'ownerId': 7,
      'grid': ticket().grid,
      'eligibleClaimPatterns': ['LINE'],
      'winningPrizeAmounts': {'LINE': 200},
    });
    controller.state = state(21).copyWith(
      allTickets: [winningTicket],
      ticketPage: PageResult(
        content: [winningTicket],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1,
        first: true,
        last: true,
      ),
      winningTickets: [winningTicket],
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 350));
    expect(find.byKey(const ValueKey('claim-bingo-button')), findsOneWidget);
    expect(find.text('1 Winning Ticket!'), findsOneWidget);
    expect(find.textContaining('Press Bingo before'), findsNothing);
    expect(find.text('200 ETB'), findsNothing);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('server-generated claim displays its review status', (
    tester,
  ) async {
    final controller = await mount(tester, count: 21);
    final claim = WinClaimRecord.fromJson({
      'id': 900,
      'ticketId': 101,
      'sessionId': 42,
      'claimedPattern': 'LINE',
      'status': 'PENDING_REVIEW',
      'serverValidationPassed': true,
      'drawSequenceSnapshot': 20,
    });
    controller.state = state(21).copyWith(
      claimPage: PageResult(
        content: [claim],
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
        first: true,
        last: true,
      ),
    );
    await tester.pump();
    expect(find.byKey(const ValueKey('claim-submit-button')), findsNothing);
    expect(controller.selectedClaimAlreadySubmitted, isTrue);
    expect(
      find.text('Your eligible claim is with staff for review.'),
      findsOneWidget,
    );
    expect(
      find.byKey(const ValueKey('claim-already-submitted-dialog')),
      findsNothing,
    );
    await capture(tester, 'claim-auto-submission-message');

    final approvedClaim = WinClaimRecord.fromJson({
      'id': 901,
      'ticketId': 101,
      'sessionId': 42,
      'claimedPattern': 'LINE',
      'status': 'APPROVED',
      'serverValidationPassed': true,
      'prizeStatus': 'SETTLED',
      'drawSequenceSnapshot': 20,
    });
    controller.state = state(21).copyWith(
      claimPage: PageResult(
        content: [approvedClaim],
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
        first: true,
        last: true,
      ),
    );
    await tester.pump();
    expect(find.text('Status: Paid'), findsOneWidget);

    final rejectedClaim = WinClaimRecord.fromJson({
      'id': 902,
      'ticketId': 101,
      'sessionId': 42,
      'claimedPattern': 'LINE',
      'status': 'REJECTED',
      'serverValidationPassed': true,
      'drawSequenceSnapshot': 20,
    });
    controller.state = state(21).copyWith(
      claimPage: PageResult(
        content: [rejectedClaim],
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
        first: true,
        last: true,
      ),
    );
    await tester.pump();
    expect(find.text('Status: Rejected'), findsOneWidget);
    expect(
      find.text('Your eligible claim is with staff for review.'),
      findsNothing,
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('live play scrolls tickets and keeps details in a sheet', (
    tester,
  ) async {
    await mount(tester, count: 21);
    final scroll = tester.widget<ListView>(
      find.byKey(const ValueKey('live-ticket-list-scroll')),
    );
    expect(scroll.physics, isA<AlwaysScrollableScrollPhysics>());
    await tester.ensureVisible(
      find.byKey(const ValueKey('claim-auto-submission-message')),
    );
    await tester.pump();
    expect(
      tester
          .getBottomLeft(
            find.byKey(const ValueKey('claim-auto-submission-message')),
          )
          .dy,
      lessThanOrEqualTo(844),
    );
    expect(find.text('Main Hall'), findsNothing);
    expect(find.text('Claim history'), findsNothing);
    expect(find.textContaining('Approved prizes are paid'), findsNothing);
    await tester.tap(find.byKey(const ValueKey('live-game-details')));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 350));
    await tester.tap(find.text('Game details'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 400));
    expect(find.textContaining('Main Hall'), findsWidgets);
    expect(find.text('Claim history'), findsNothing);
    expect(find.textContaining('Approved prizes are paid'), findsNothing);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  for (final language in ['en', 'am']) {
    testWidgets(
      'celebration close remains reachable with large $language text on a short phone',
      (tester) async {
        final controller = await mount(
          tester,
          count: 21,
          size: const Size(320, 640),
          scale: 2,
          locale: Locale(language),
          authState: _playerAuthState(),
        );
        final win = TicketResponse.fromJson({
          'id': 1042,
          'ownerId': 7,
          'grid': ticket().grid,
          'eligibleClaimPatterns': ['LINE'],
          'winningPrizeAmounts': {'LINE': 5.01},
          'prizeCurrency': 'ETB',
        });
        controller.state = state(21).copyWith(
          winningTickets: [win],
          claimPage: PageResult(
            content: [
              WinClaimRecord.fromJson({
                'id': 55,
                'ticketId': 1042,
                'sessionId': 42,
                'claimantId': 7,
                'claimedPattern': 'LINE',
                'status': 'PENDING_REVIEW',
                'serverValidationPassed': true,
                'playerInitiated': true,
                'drawSequenceSnapshot': 21,
              }),
            ],
            page: 0,
            size: 20,
            totalElements: 1,
            totalPages: 1,
            first: true,
            last: true,
          ),
        );
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 350));
        expect(
          find.byKey(const ValueKey('winner-celebration-dialog')),
          findsOneWidget,
        );
        await tester.ensureVisible(
          find.byKey(const ValueKey('winner-celebration-close')),
        );
        await tester.tap(
          find.byKey(const ValueKey('winner-celebration-close')),
        );
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 350));
        expect(
          find.byKey(const ValueKey('winner-celebration-dialog')),
          findsNothing,
        );
        expect(tester.takeException(), isNull);
        await tester.pumpWidget(const SizedBox.shrink());
      },
    );
  }

  for (final locale in [const Locale('en'), const Locale('am')]) {
    testWidgets(
      'narrow large-text layout stays stable in ${locale.languageCode}',
      (tester) async {
        final controller = await mount(
          tester,
          size: const Size(320, 800),
          locale: locale,
          scale: 2,
        );
        final grid = find.byKey(const ValueKey('live-ticket-grid-101'));
        final initial = tester.getRect(grid);
        controller.state = state(75);
        await tester.pump(const Duration(milliseconds: 300));
        expect(tester.getRect(grid), initial);
        expect(tester.takeException(), isNull);
        await tester.pumpWidget(const SizedBox.shrink());
      },
    );
  }

  testWidgets('tablet dark theme retains the same bounded call area', (
    tester,
  ) async {
    final controller = await mount(
      tester,
      size: const Size(1024, 1366),
      brightness: Brightness.dark,
    );
    final initial = tester.getRect(
      find.byKey(const ValueKey('live-ticket-grid-101')),
    );
    final unmarkedCell = tester.widget<AnimatedContainer>(
      find.descendant(
        of: find.byKey(const ValueKey('ticket-cell-0-1')),
        matching: find.byType(AnimatedContainer),
      ),
    );
    final ticketTheme = Theme.of(
      tester.element(find.byKey(const ValueKey('live-ticket-grid-101'))),
    );
    final pageBackground = ticketTheme.scaffoldBackgroundColor;
    expect((unmarkedCell.decoration! as BoxDecoration).color, pageBackground);
    expect(
      tester
          .widget<Text>(
            find.descendant(
              of: find.byKey(const ValueKey('ticket-cell-0-1')),
              matching: find.text('16'),
            ),
          )
          .style
          ?.color,
      ticketTheme.colorScheme.onSurface,
    );
    controller.state = state(75);
    await tester.pump(const Duration(milliseconds: 300));
    expect(
      tester.getRect(find.byKey(const ValueKey('live-ticket-grid-101'))),
      initial,
    );
    expect(tester.takeException(), isNull);
    await capture(tester, 'live-game-tablet-dark');
    await tester.pumpWidget(const SizedBox.shrink());
  });
}
