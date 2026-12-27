import 'dart:async';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/features/lobby/data/lobby_api.dart';
import 'package:bingo_player/src/features/lobby/data/lobby_repository.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:bingo_player/src/features/lobby/presentation/lobby_screen.dart';
import 'package:bingo_player/src/features/lobby/presentation/game_rules_screen.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/core/storage/session_storage.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/game/data/game_api.dart';
import 'package:bingo_player/src/features/game/data/game_repository.dart';
import 'package:bingo_player/src/features/game/domain/ticket_models.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/game/application/live_game_transport.dart';
import 'package:bingo_player/src/features/lobby/presentation/ticket_preview_screen.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_api.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_repository.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:bingo_player/src/features/player_content/data/player_content_api.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:flutter/material.dart';
import 'package:dio/dio.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('My Games shows owned active games ordered by start time', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1000, 1800));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final repository = _LobbyRepository(
      sessions: [
        _session(1, 'OPEN', 4),
        _session(2, 'DRAWING', 1),
        _session(3, 'OPEN', 2),
        _session(4, 'STARTED', 3),
        _session(5, 'SETTLED', 0),
        _session(6, 'OPEN', 5),
      ],
    );
    final history = _PlayerContentApi([
      [
        _historyEntry(1),
        _historyEntry(2, ticketId: 20),
        _historyEntry(2, ticketId: 21),
      ],
      [_historyEntry(4), _historyEntry(5, sessionState: 'SETTLED')],
    ]);
    await tester.pumpWidget(_app(repository, history: history));
    await tester.pumpAndSettle();

    expect(find.text('My Games'), findsOneWidget);
    expect(find.text('Previous games'), findsNothing);
    expect(find.text('Game 2'), findsOneWidget);
    expect(find.text('Game 4'), findsOneWidget);
    expect(find.text('Game 1'), findsOneWidget);
    expect(find.text('Game 3'), findsNothing);
    expect(find.text('Game 5'), findsOneWidget);
    expect(find.text('Game 6'), findsNothing);
    expect(find.text('Room'), findsOneWidget);
    expect(find.text('Tickets: 2'), findsOneWidget);
    expect(find.textContaining('Ticket sales close:'), findsNothing);
    expect(find.textContaining('Available seats:'), findsNothing);
    expect(
      tester.getTopLeft(find.text('Game 2')).dy,
      lessThan(tester.getTopLeft(find.text('Game 4')).dy),
    );
    expect(
      tester.getTopLeft(find.text('Game 4')).dy,
      lessThan(tester.getTopLeft(find.text('Game 1')).dy),
    );
    expect(find.byKey(const ValueKey('live-game-1')), findsOneWidget);
    expect(history.pagesRequested, [0, 1]);

    expect(find.text('Game 5'), findsOneWidget);
    expect(find.text('Tickets: 1'), findsWidgets);

    await _openUpcomingGames(tester);
    expect(find.text('Game 3'), findsOneWidget);
    expect(find.text('Game 6'), findsOneWidget);
    expect(find.textContaining('Ticket sales close:'), findsNothing);
    expect(find.textContaining('Available seats:'), findsNothing);
  });

  testWidgets(
    'Completed games show claim action only for server-eligible wins and claim status',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(390, 844));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final history = _PlayerContentApi([
        [
          _historyEntry(50, ticketId: 50, sessionState: 'CLOSED'),
          _historyEntry(50, ticketId: 51, sessionState: 'CLOSED'),
          _historyEntry(51, ticketId: 52, sessionState: 'SETTLED'),
          _historyEntry(52, ticketId: 53, sessionState: 'CLOSED'),
        ],
      ]);
      await tester.pumpWidget(
        _app(
          _LobbyRepository(sessions: []),
          history: history,
          unclaimedWinSessionIds: {50},
          gameRepository: _FakeGameRepository(
            ownedTicketCount: 0,
            claims: [
              _winClaim(
                id: 1,
                ticketId: 52,
                ticketCode: 'T-52',
                pattern: 'LINE',
                status: 'PENDING_REVIEW',
                serverValidationPassed: true,
                prizeStatus: 'PENDING',
                sessionId: 51,
              ),
              _winClaim(
                id: 2,
                ticketId: 52,
                ticketCode: 'T-52',
                pattern: 'TWO_LINES',
                status: 'APPROVED',
                serverValidationPassed: true,
                prizeStatus: 'SETTLED',
                sessionId: 51,
              ),
            ],
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.byKey(const ValueKey('completed-game-50')), findsOneWidget);
      expect(find.text('Tickets: 2'), findsOneWidget);
      expect(
        find.byKey(const ValueKey('completed-game-action-50')),
        findsOneWidget,
      );
      expect(find.text('Claim prize'), findsNothing);
      expect(find.textContaining('Pending review'), findsOneWidget);
      expect(find.textContaining('Paid'), findsOneWidget);
      expect(
        find.byKey(const ValueKey('completed-game-action-51')),
        findsOneWidget,
      );
      Color? badgeColor(String key) =>
          (tester
                      .widget<Container>(
                        find
                            .descendant(
                              of: find.byKey(ValueKey(key)),
                              matching: find.byType(Container),
                            )
                            .first,
                      )
                      .decoration
                  as BoxDecoration)
              .color;
      expect(badgeColor('game-status-51-pending-0'), const Color(0xFFFFF3CD));
      expect(badgeColor('game-status-51-paid-1'), const Color(0xFFE6F4EA));
      expect(badgeColor('game-status-52-completed'), const Color(0xFFE8F0FE));
      expect(find.byTooltip('View game'), findsWidgets);
      expect(
        tester.getSize(find.byKey(const ValueKey('completed-game-50'))).height,
        lessThan(160),
      );
    },
  );

  testWidgets('win-claims failures do not misreport loaded game history', (
    tester,
  ) async {
    final history = _PlayerContentApi([
      [_historyEntry(81, sessionState: 'SETTLED')],
    ]);
    await tester.pumpWidget(
      _app(
        _LobbyRepository(sessions: []),
        history: history,
        gameRepository: _FakeGameRepository(
          ownedTicketCount: 0,
          failClaims: true,
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.byKey(const ValueKey('completed-game-81')), findsOneWidget);
    expect(find.text('Unable to load prize claims.'), findsOneWidget);
    expect(find.text('Unable to load game history.'), findsNothing);
  });

  testWidgets(
    'completed game shows only the latest claim state per ticket and prize',
    (tester) async {
      await tester.pumpWidget(
        _app(
          _LobbyRepository(sessions: []),
          history: _PlayerContentApi([
            [_historyEntry(90, ticketId: 900, sessionState: 'CLOSED')],
          ]),
          gameRepository: _FakeGameRepository(
            ownedTicketCount: 0,
            claims: [
              _winClaim(
                id: 1,
                ticketId: 900,
                ticketCode: 'T-900',
                pattern: 'LINE',
                status: 'FAILED_SERVER_VALIDATION',
                serverValidationPassed: false,
                sessionId: 90,
              ),
              _winClaim(
                id: 2,
                ticketId: 900,
                ticketCode: 'T-900',
                pattern: 'LINE',
                status: 'PENDING_REVIEW',
                serverValidationPassed: true,
                sessionId: 90,
              ),
            ],
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.textContaining('Pending review'), findsOneWidget);
      expect(find.textContaining('Server validation failed'), findsNothing);
    },
  );

  testWidgets(
    'My Games lists active games above only the last seven days of completed games',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1000, 2400));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final now = DateTime.now();
      await tester.pumpWidget(
        _app(
          _LobbyRepository(
            sessions: [
              _session(1, 'DRAWING', 0),
              _session(2, 'OPEN', 1),
              _session(3, 'DRAWING', 0),
            ],
          ),
          history: _PlayerContentApi([
            [
              _historyEntry(1),
              _historyEntry(2),
              _historyEntry(
                4,
                sessionState: 'CLOSED',
                endedAt: now.subtract(const Duration(days: 1)),
              ),
              _historyEntry(
                5,
                sessionState: 'SETTLED',
                endedAt: now.subtract(const Duration(days: 6)),
              ),
              _historyEntry(
                6,
                sessionState: 'CLOSED',
                endedAt: now.subtract(const Duration(days: 8)),
              ),
              _historyEntry(
                7,
                sessionState: 'CLOSED',
                endedAt: now.add(const Duration(days: 1)),
              ),
            ],
          ]),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.byType(ChoiceChip), findsNothing);
      expect(find.text('Bingo'), findsNothing);
      expect(find.text('Game 3'), findsNothing);
      expect(find.text('Game 6'), findsNothing);
      expect(find.text('Game 7'), findsNothing);
      expect(find.text('Game 4'), findsOneWidget);
      expect(find.text('Game 5'), findsOneWidget);
      expect(
        tester.getTopLeft(find.text('Game 2')).dy,
        lessThan(tester.getTopLeft(find.text('Game 4')).dy),
      );
      expect(
        tester.getTopLeft(find.text('Game 4')).dy,
        lessThan(tester.getTopLeft(find.text('Game 5')).dy),
      );
    },
  );

  testWidgets(
    'a failed historical claim does not offer a manual claim action',
    (tester) async {
      await tester.pumpWidget(
        _app(
          _LobbyRepository(sessions: []),
          history: _PlayerContentApi([
            [_historyEntry(50, sessionState: 'CLOSED')],
          ]),
          unclaimedWinSessionIds: {50},
          gameRepository: _FakeGameRepository(
            ownedTicketCount: 0,
            claims: [
              _winClaim(
                id: 1,
                ticketId: 50,
                ticketCode: 'T-50',
                pattern: 'LINE',
                status: 'FAILED_SERVER_VALIDATION',
                serverValidationPassed: false,
                sessionId: 50,
              ),
            ],
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('Claim prize'), findsNothing);
      expect(
        find.byKey(const ValueKey('completed-game-action-50')),
        findsOneWidget,
      );
    },
  );

  testWidgets('lobby exposes only My Games, Upcoming and Live tabs', (
    tester,
  ) async {
    await tester.pumpWidget(
      _app(_LobbyRepository(), history: _PlayerContentApi([])),
    );
    await tester.pumpAndSettle();
    expect(
      tester
          .widget<DefaultTabController>(find.byType(DefaultTabController))
          .length,
      3,
    );
    expect(find.text('Unsettled wins'), findsNothing);
    expect(find.byType(Tab), findsNWidgets(3));
  });

  testWidgets(
    'My Games offers a separate Buy more action when sales are open',
    (tester) async {
      final history = _PlayerContentApi([
        [_historyEntry(12), _historyEntry(12, ticketId: 13)],
      ]);
      await tester.pumpWidget(
        _app(_LobbyRepository(), history: history, enableTicketPurchases: true),
      );
      await tester.pumpAndSettle();

      expect(find.text('Tickets: 2'), findsOneWidget);
      expect(find.byKey(const ValueKey('buy-more-tickets-12')), findsOneWidget);
      expect(find.textContaining('Available seats:'), findsNothing);
    },
  );

  testWidgets('My Games reports ticket loading errors and retries', (
    tester,
  ) async {
    final history = _PlayerContentApi([])..fail = true;
    await tester.pumpWidget(_app(_LobbyRepository(), history: history));
    await tester.pumpAndSettle();
    expect(find.text('Try again'), findsOneWidget);
    await _openUpcomingGames(tester);
    expect(find.text('QA Scheduled Session'), findsOneWidget);
    await tester.tap(find.text('My Games'));
    await tester.pumpAndSettle();
    history.fail = false;
    await tester.tap(find.text('Try again'));
    await tester.pumpAndSettle();
    final localizations = AppLocalizations.of(
      tester.element(find.byType(LobbyScreen)),
    )!;
    expect(find.text(localizations.noMyGames), findsOneWidget);
    expect(find.text(localizations.noCompletedGames), findsOneWidget);
    expect(find.text(localizations.completedGamesEmptyBody), findsNothing);
    expect(
      tester.widget<Text>(find.text(localizations.noCompletedGames)).style,
      tester.widget<Text>(find.text(localizations.noMyGames)).style,
    );
  });

  testWidgets('history pagination stops on repeated pages and deduplicates', (
    tester,
  ) async {
    final item = _historyEntry(12, ticketId: 400);
    final history = _PlayerContentApi([
      [item],
      [item],
    ])..repeatPages = true;
    await tester.pumpWidget(_app(_LobbyRepository(), history: history));
    await tester.pumpAndSettle();

    expect(history.pagesRequested, [0, 1]);
    expect(find.text('Tickets: 1'), findsWidgets);
    expect(find.text('QA Scheduled Session'), findsOneWidget);
  });

  testWidgets('history stops on an empty page and retries a failed page', (
    tester,
  ) async {
    final history = _PlayerContentApi([
      [_historyEntry(12)],
      [],
      [_historyEntry(99)],
    ]);
    await tester.pumpWidget(_app(_LobbyRepository(), history: history));
    await tester.pumpAndSettle();
    expect(history.pagesRequested, [0, 1]);
    expect(find.text('QA Scheduled Session'), findsOneWidget);

    await tester.pumpWidget(const SizedBox.shrink());
    await tester.pumpAndSettle();
    final retryHistory = _PlayerContentApi([
      [_historyEntry(12)],
      [_historyEntry(99)],
    ])..failOnPage = 1;
    await tester.pumpWidget(_app(_LobbyRepository(), history: retryHistory));
    await tester.pumpAndSettle();
    expect(find.text('Try again'), findsOneWidget);
    retryHistory.failOnPage = null;
    await tester.tap(find.text('Try again'));
    await tester.pumpAndSettle();
    expect(find.text('QA Scheduled Session'), findsOneWidget);
    expect(retryHistory.pagesRequested, contains(1));
  });

  testWidgets('refresh updates ticket ownership in My Games', (tester) async {
    final history = _PlayerContentApi([]);
    await tester.pumpWidget(_app(_LobbyRepository(), history: history));
    await tester.pumpAndSettle();
    expect(find.text('You have no upcoming or live games.'), findsOneWidget);

    history.pages.add([_historyEntry(12)]);
    await tester.tap(find.byKey(const ValueKey('lobby-refresh-button')));
    await tester.pumpAndSettle();
    expect(find.text('QA Scheduled Session'), findsOneWidget);
    expect(find.byTooltip('My tickets'), findsOneWidget);
  });

  testWidgets('lobby lists active sessions', (tester) async {
    final repository = _LobbyRepository();
    await tester.pumpWidget(_app(repository));
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);

    expect(find.text('QA Scheduled Session'), findsOneWidget);
    expect(find.text('Room'), findsNothing);
    expect(find.byKey(const ValueKey('session-details-12')), findsOneWidget);
    expect(find.byKey(const ValueKey('buy-tickets-12')), findsOneWidget);
    expect(find.textContaining('Ticket sales close:'), findsNothing);
    expect(find.textContaining('Available seats:'), findsNothing);
    expect(find.textContaining('Game patterns:'), findsNothing);
    expect(find.text('Max prize'), findsOneWidget);
    expect(find.text('78 ETB'), findsOneWidget);
  });

  testWidgets(
    'upcoming prize estimate switches to the sold-ticket amount at start',
    (tester) async {
      final repository = _LobbyRepository(
        sessions: [
          _session(
            12,
            'OPEN',
            1,
            sessionName: 'Started on schedule',
            ticketCount: 2,
            ticketPrice: '3',
            prizePercentage: '50',
            scheduledStartAt: DateTime.now().add(const Duration(seconds: 30)),
          ),
        ],
      );
      await tester.pumpWidget(_app(repository));
      await tester.pumpAndSettle();
      await _openUpcomingGames(tester);

      expect(find.text('Max prize'), findsOneWidget);
      expect(find.text('3 ETB'), findsWidgets);
      expect(find.textContaining('Available seats:'), findsNothing);
    },
  );

  testWidgets('upcoming prize estimate uses full session ticket capacity', (
    tester,
  ) async {
    final repository = _LobbyRepository(
      sessions: [
        _session(
          901,
          'OPEN',
          1,
          sessionName: 'Full capacity prize',
          ticketCount: 0,
          ticketPrice: '50',
          prizePercentage: '20',
          sessionCapacity: 1000,
        ),
      ],
    );
    await tester.pumpWidget(_app(repository));
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);

    expect(find.text('Max prize'), findsOneWidget);
    expect(find.text('10,000 ETB'), findsOneWidget);
  });

  testWidgets(
    'upcoming prize uses configured prize pool when percentage is zero',
    (tester) async {
      final repository = _LobbyRepository(
        sessions: [
          _session(
            902,
            'OPEN',
            1,
            sessionName: 'Configured prize pool',
            ticketPrice: '50',
            prizePercentage: '0',
            sessionCapacity: 20,
            configuredPrizes: const [
              BingoPrizeConfig(
                prizeType: 'BIG_Z',
                amount: '800',
                settlementPath: 'PLAYER_WALLET',
              ),
            ],
          ),
        ],
      );
      await tester.pumpWidget(_app(repository));
      await tester.pumpAndSettle();
      await _openUpcomingGames(tester);

      expect(find.text('Max prize'), findsOneWidget);
      expect(find.text('800 ETB'), findsOneWidget);
    },
  );

  testWidgets('manually started games show the prize from sold tickets', (
    tester,
  ) async {
    final repository = _LobbyRepository(
      sessions: [
        _session(
          12,
          'STARTED',
          1,
          sessionName: 'Manually started',
          ticketCount: 2,
          ticketPrice: '3',
          prizePercentage: '50',
          startedAt: DateTime.now(),
        ),
      ],
    );
    await tester.pumpWidget(_app(repository));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Live games'));
    await tester.pumpAndSettle();

    expect(find.text('Prize is 3 ETB'), findsOneWidget);
    expect(find.textContaining('Available seats:'), findsNothing);
  });

  testWidgets('upcoming game purchase labels reflect owned tickets', (
    tester,
  ) async {
    final transport = _FakeLobbySessionUpdatesTransport();
    final repository = _LobbyRepository(
      sessions: [
        _session(12, 'OPEN', 1, sessionName: 'QA Scheduled Session'),
        _session(13, 'OPEN', 2, sessionName: 'No tickets yet'),
      ],
    );
    await tester.pumpWidget(
      _app(
        repository,
        authenticated: true,
        enableTicketPurchases: true,
        history: _PlayerContentApi([
          [_historyEntry(12)],
        ]),
        sessionUpdatesTransport: transport,
      ),
    );
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);

    expect(
      find.descendant(
        of: find.byKey(const ValueKey('buy-tickets-12')),
        matching: find.text('Buy more tickets'),
      ),
      findsOneWidget,
    );
    expect(
      find.descendant(
        of: find.byKey(const ValueKey('buy-tickets-13')),
        matching: find.text('Buy tickets'),
      ),
      findsOneWidget,
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('ticket purchase input shows and enforces the remaining limit', (
    tester,
  ) async {
    final repository = _LobbyRepository(
      sessions: [_session(12, 'OPEN', 1, maxTicketsPerPlayer: 3)],
    );
    await tester.pumpWidget(
      _app(
        repository,
        enableTicketPurchases: true,
        gameRepository: _FakeGameRepository(ownedTicketCount: 1),
      ),
    );
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);

    await tester.tap(find.byKey(const ValueKey('buy-tickets-12')));
    await tester.pumpAndSettle();

    expect(find.byType(DropdownButton<int>), findsNothing);
    expect(find.text('Maximum tickets you can buy: 2'), findsOneWidget);
    expect(find.text('Total: 1.00 ETB'), findsOneWidget);

    final quantityInput = find.byKey(const ValueKey('ticket-quantity-input'));
    final editable = tester.widget<EditableText>(
      find.descendant(of: quantityInput, matching: find.byType(EditableText)),
    );
    expect(
      editable.keyboardType,
      const TextInputType.numberWithOptions(signed: false, decimal: false),
    );
    expect(editable.focusNode.hasFocus, isTrue);
    expect(tester.testTextInput.isVisible, isTrue);
    await tester.enterText(quantityInput, '3');
    await tester.pumpAndSettle();

    expect(find.text('Enter a whole number from 1 to 2.'), findsOneWidget);
    expect(
      tester
          .widget<FilledButton>(
            find.byKey(const ValueKey('confirm-ticket-purchase')),
          )
          .onPressed,
      isNull,
    );

    await tester.enterText(quantityInput, '2');
    await tester.pumpAndSettle();

    expect(find.text('Enter a whole number from 1 to 2.'), findsNothing);
    expect(find.text('Total: 2.00 ETB'), findsOneWidget);
    expect(
      tester
          .widget<FilledButton>(
            find.byKey(const ValueKey('confirm-ticket-purchase')),
          )
          .onPressed,
      isNotNull,
    );
  });

  testWidgets('ticket purchase input allows configured limits above ten', (
    tester,
  ) async {
    final repository = _LobbyRepository(
      sessions: [_session(12, 'OPEN', 1, maxTicketsPerPlayer: 15)],
    );
    await tester.pumpWidget(
      _app(
        repository,
        enableTicketPurchases: true,
        gameRepository: _FakeGameRepository(ownedTicketCount: 1),
      ),
    );
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);

    await tester.tap(find.byKey(const ValueKey('buy-tickets-12')));
    await tester.pumpAndSettle();

    expect(find.text('Maximum tickets you can buy: 14'), findsOneWidget);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets(
    'oversized lobby purchase offers remaining tickets and No exits',
    (tester) async {
      await tester.pumpWidget(
        _app(
          _LobbyRepository(sessions: [_session(12, 'OPEN', 1)]),
          enableTicketPurchases: true,
          gameRepository: _FakeGameRepository(
            ownedTicketCount: 0,
            purchaseSession: GameSession.fromJson({
              'id': 12,
              'state': 'OPEN',
              'sessionCapacity': 10,
              'ticketCount': 8,
            }),
          ),
        ),
      );
      await tester.pumpAndSettle();
      await _openUpcomingGames(tester);
      await tester.tap(find.byKey(const ValueKey('buy-tickets-12')));
      await tester.pumpAndSettle();
      await tester.enterText(
        find.byKey(const ValueKey('ticket-quantity-input')),
        '3',
      );
      await tester.pump();
      await tester.tap(find.byKey(const ValueKey('confirm-ticket-purchase')));
      await tester.pumpAndSettle();
      expect(
        find.text('Only 2 tickets are available. Do you want to buy 2?'),
        findsOneWidget,
      );
      await tester.tap(find.byKey(const ValueKey('decline-available-tickets')));
      await tester.pumpAndSettle();
      expect(find.byType(AlertDialog), findsNothing);
      expect(find.byKey(const ValueKey('buy-tickets-12')), findsOneWidget);
    },
  );

  testWidgets('insufficient balance offers a direct Telebirr deposit action', (
    tester,
  ) async {
    final walletRepository = _InsufficientBalanceWalletRepository();
    await tester.pumpWidget(
      _app(
        _LobbyRepository(sessions: [_session(12, 'OPEN', 1)]),
        enableTicketPurchases: true,
        walletRepository: walletRepository,
      ),
    );
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);

    await tester.tap(find.byKey(const ValueKey('buy-tickets-12')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('confirm-ticket-purchase')));
    await tester.pumpAndSettle();

    expect(find.text('Insufficient balance'), findsOneWidget);
    expect(
      find.text('You need 1.00 ETB available to buy these tickets.'),
      findsOneWidget,
    );
    expect(find.text('Deposit with Telebirr'), findsOneWidget);
    expect(
      find.text(
        'Add funds with Telebirr. Submit your payment reference, then return once your deposit is approved.',
      ),
      findsOneWidget,
    );

    await tester.tap(find.text('Deposit with Telebirr'));
    await tester.pumpAndSettle();
    expect(
      find.byKey(const ValueKey('wallet-deposit-submission-screen')),
      findsOneWidget,
    );
  });

  testWidgets('drawing sessions provide a live-game entry action', (
    tester,
  ) async {
    final repository = _LobbyRepository(sessionState: 'DRAWING');
    await tester.pumpWidget(_app(repository));
    await tester.pumpAndSettle();
    await _openLiveGames(tester);

    expect(find.text('QA Scheduled Session'), findsOneWidget);
    expect(find.byKey(const ValueKey('live-game-12')), findsOneWidget);
    expect(find.byKey(const ValueKey('buy-tickets-12')), findsNothing);
  });

  testWidgets(
    'live sessions are visible without tickets and offer no purchase',
    (tester) async {
      final repository = _LobbyRepository(
        sessions: [_session(44, 'STARTED', 1), _session(45, 'DRAWING', 2)],
      );
      final history = _PlayerContentApi([
        [_historyEntry(45)],
      ]);
      await tester.pumpWidget(
        _app(repository, history: history, enableTicketPurchases: true),
      );
      await tester.pumpAndSettle();

      expect(find.text('Game 45'), findsOneWidget);
      await _openLiveGames(tester);
      expect(find.text('Game 44'), findsOneWidget);
      expect(find.text('Game 45'), findsOneWidget);
      expect(find.byKey(const ValueKey('live-game-44')), findsOneWidget);
      expect(find.byKey(const ValueKey('buy-tickets-44')), findsNothing);
    },
  );

  testWidgets('private-room visibility follows the player-visible API result', (
    tester,
  ) async {
    // /sessions is the existing player-visible endpoint; the server omits
    // private-room sessions for non-members before the lobby receives them.
    final repository = _LobbyRepository(sessions: []);
    await tester.pumpWidget(_app(repository));
    await tester.pumpAndSettle();
    await _openLiveGames(tester);
    expect(find.text('Game 51'), findsNothing);

    repository.sessions = [_session(51, 'DRAWING', 1)];
    await tester.tap(find.byKey(const ValueKey('lobby-refresh-button')));
    await tester.pumpAndSettle();
    expect(find.text('Game 51'), findsOneWidget);
  });

  testWidgets('newly started sessions appear after a WebSocket update', (
    tester,
  ) async {
    final repository = _LobbyRepository(sessionState: 'OPEN');
    final transport = _FakeLobbySessionUpdatesTransport();
    await tester.pumpWidget(
      _app(
        repository,
        authenticated: true,
        enableTicketPurchases: true,
        sessionUpdatesTransport: transport,
      ),
    );
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);

    expect(find.text('QA Scheduled Session'), findsOneWidget);
    expect(find.text('Upcoming games'), findsOneWidget);
    expect(find.byKey(const ValueKey('buy-tickets-12')), findsOneWidget);
    final localizations = AppLocalizations.of(
      tester.element(find.text('QA Scheduled Session')),
    )!;
    expect(
      find.text(
        EthiopianDateTime.deviceDateTime(
          DateTime.utc(2030),
          languageCode: 'en',
        ),
      ),
      findsOneWidget,
    );
    expect(find.text(localizations.ticketSalesClose), findsNothing);
    expect(
      find.text('${localizations.sessionStatusLabel}: OPEN'),
      findsNothing,
    );
    expect(transport.isConnected, isTrue);

    repository.sessionState = 'STARTED';
    transport.emitSessionChanged();
    await tester.pumpAndSettle();

    expect(find.text('QA Scheduled Session'), findsNothing);
    await _openLiveGames(tester);
    expect(find.byKey(const ValueKey('live-game-12')), findsOneWidget);
    expect(find.byKey(const ValueKey('buy-tickets-12')), findsNothing);

    repository.sessionState = 'CLOSED';
    transport.emitSessionChanged();
    await tester.pumpAndSettle();
    expect(find.text('QA Scheduled Session'), findsNothing);
    expect(find.text('No games are live right now.'), findsOneWidget);
    expect(repository.sessionRequests, greaterThan(1));
  });

  testWidgets('cancelled sessions are shown as not playable', (tester) async {
    final repository = _LobbyRepository(sessionState: 'CANCELLED');
    await tester.pumpWidget(
      _app(repository, home: const RoomDetailsScreen(roomId: 6)),
    );
    await tester.pumpAndSettle();

    expect(find.text('Not playable: CANCELLED'), findsOneWidget);
    expect(find.byKey(const ValueKey('buy-ticket-button')), findsNothing);
  });

  testWidgets('game rules returns to the upcoming games tab', (tester) async {
    final repository = _LobbyRepository(sessionState: 'OPEN');
    final navigatorObserver = _RecordingNavigatorObserver();
    await tester.pumpWidget(
      _app(repository, navigatorObserver: navigatorObserver),
    );
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);
    await tester.tap(find.byKey(const ValueKey('session-details-12')));
    await tester.pumpAndSettle();

    expect(navigatorObserver.pushes, hasLength(2));
    expect(navigatorObserver.pushes.last.isCurrent, isTrue);
    expect(find.byType(GameRulesScreen, skipOffstage: false), findsOneWidget);
    expect(find.text('Game Rules'), findsOneWidget);
    expect(find.text('Maximum prize pool'), findsOneWidget);
    expect(find.text('100.00 ETB'), findsOneWidget);
    expect(find.text('Maximum tickets per player'), findsOneWidget);
    expect(find.text('5'), findsOneWidget);
    expect(find.text('Game starts in'), findsOneWidget);
    expect(find.byKey(const ValueKey('game-starts-countdown')), findsOneWidget);
    expect(find.text('Single Line'), findsOneWidget);
    expect(
      find.byKey(const ValueKey('game-rule-sample-LINE-2-2')),
      findsOneWidget,
    );
    expect(
      find.byKey(const ValueKey('game-rule-sample-LINE-example-2-0-2')),
      findsOneWidget,
    );
    expect(find.text('How to play'), findsNothing);

    await tester.pageBack();
    await tester.pumpAndSettle();

    expect(find.text('Upcoming games'), findsOneWidget);
    expect(find.text('QA Scheduled Session'), findsOneWidget);
  });

  testWidgets('game rules avoid repeating the session pattern title', (
    tester,
  ) async {
    final session = _session(
      13,
      'OPEN',
      1,
      sessionName: 'X Shape',
      configuredPatterns: const ['X_SHAPE'],
      configuredPrizes: const [
        BingoPrizeConfig(
          prizeType: 'X_SHAPE',
          amount: '40',
          settlementPath: 'WALLET',
        ),
      ],
    );
    await tester.pumpWidget(
      _app(_LobbyRepository(), home: GameRulesScreen(session: session)),
    );
    await tester.pumpAndSettle();

    expect(find.text('X Shape'), findsOneWidget);
    expect(find.text('Winning pattern'), findsNothing);
    expect(find.text('Prize up to 40.00 ETB'), findsNothing);
    expect(find.text('Complete the highlighted cells to win.'), findsNothing);
    expect(
      find.byKey(const ValueKey('game-rule-sample-X_SHAPE')),
      findsOneWidget,
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'ticket information shows server snapshot without seat availability',
    (tester) async {
      final repository = _LobbyRepository();
      await tester.pumpWidget(
        _app(
          repository,
          home: const TicketPreviewScreen(sessionId: 12, roomId: 6),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.textContaining('3.25 ETB'), findsOneWidget);
      expect(find.textContaining('30 / 30'), findsNothing);
      expect(find.textContaining('seats available'), findsNothing);
      expect(find.text('Single Line'), findsOneWidget);
      expect(find.text('Prize up to 100.00 ETB'), findsOneWidget);
      expect(
        find.byKey(const ValueKey('game-rule-sample-LINE-2-0')),
        findsOneWidget,
      );
      expect(find.text('How to play'), findsNothing);
      expect(find.text('Prize sharing when there is a tie'), findsNothing);
      await tester.scrollUntilVisible(
        find.text('1–15'),
        240,
        scrollable: find.descendant(
          of: find.byKey(const ValueKey('game-rules-scroll')),
          matching: find.byType(Scrollable),
        ),
      );
      expect(
        find.textContaining('This is the card format, not an assigned ticket.'),
        findsOneWidget,
      );
      expect(find.text('1–15'), findsOneWidget);
      expect(find.text('16–30'), findsOneWidget);
      expect(find.text('31–45'), findsOneWidget);
      expect(find.text('46–60'), findsOneWidget);
      expect(find.text('61–75'), findsOneWidget);
      await tester.scrollUntilVisible(
        find.byKey(const ValueKey('ticket-preview-purchase-disabled')),
        240,
        scrollable: find.descendant(
          of: find.byKey(const ValueKey('game-rules-scroll')),
          matching: find.byType(Scrollable),
        ),
      );
      final purchase = tester.widget<FilledButton>(
        find.byKey(const ValueKey('ticket-preview-purchase-disabled')),
      );
      expect(purchase.onPressed, isNull);
      expect(repository.previewRequests, 1);

      await tester.tap(find.byKey(const ValueKey('ticket-preview-refresh')));
      await tester.pumpAndSettle();
      expect(repository.previewRequests, 2);
    },
  );

  testWidgets(
    'ticket information retry recovers and reflects session eligibility',
    (tester) async {
      final repository = _LobbyRepository(
        failPreview: true,
        sessionState: 'DRAFT',
      );
      await tester.pumpWidget(
        _app(
          repository,
          home: const TicketPreviewScreen(sessionId: 12, roomId: 6),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('Something went wrong.'), findsOneWidget);

      repository.failPreview = false;
      await tester.tap(find.text('Try again'));
      await tester.pumpAndSettle();
      await tester.scrollUntilVisible(
        find.text('This session is not open for ticket sales (DRAFT).'),
        240,
        scrollable: find.descendant(
          of: find.byKey(const ValueKey('game-rules-scroll')),
          matching: find.byType(Scrollable),
        ),
      );
      expect(
        find.text('This session is not open for ticket sales (DRAFT).'),
        findsOneWidget,
      );
      final purchase = tester.widget<FilledButton>(
        find.byKey(const ValueKey('ticket-preview-purchase-disabled')),
      );
      expect(purchase.onPressed, isNull);
    },
  );

  testWidgets('closed and settled sessions are shown as not playable', (
    tester,
  ) async {
    for (final state in ['CLOSED', 'SETTLED']) {
      final repository = _LobbyRepository(sessionState: state);
      await tester.pumpWidget(
        _app(repository, home: const RoomDetailsScreen(roomId: 6)),
      );
      await tester.pumpAndSettle();

      expect(find.text('Not playable: $state'), findsOneWidget);
      expect(find.byKey(const ValueKey('buy-ticket-button')), findsNothing);
      await tester.pumpWidget(const SizedBox.shrink());
    }
  });

  testWidgets(
    'a closed session remains accessible while its claim window is open',
    (tester) async {
      final repository = _LobbyRepository(
        sessionState: 'CLOSED',
        endedAt: DateTime.now().toUtc(),
        claimWindowSeconds: 3600,
      );
      await tester.pumpWidget(
        _app(repository, home: const RoomDetailsScreen(roomId: 6)),
      );
      await tester.pumpAndSettle();

      expect(find.byKey(const ValueKey('live-game-12')), findsOneWidget);
    },
  );

  testWidgets('empty active sessions display an appropriate message', (
    tester,
  ) async {
    final repository = _LobbyRepository(emptySessions: true);
    await tester.pumpWidget(_app(repository));
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);

    expect(find.text('No upcoming games are scheduled.'), findsOneWidget);
  });

  testWidgets('active session load error offers retry', (tester) async {
    final repository = _LobbyRepository(failSessions: true);
    await tester.pumpWidget(_app(repository));
    await tester.pumpAndSettle();
    expect(find.text('Something went wrong.'), findsOneWidget);
    expect(find.text('Try again'), findsOneWidget);

    repository.failSessions = false;
    await tester.tap(find.text('Try again'));
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);
    expect(find.text('QA Scheduled Session'), findsOneWidget);
  });

  testWidgets('pending retry cannot be submitted again', (tester) async {
    final repository = _LobbyRepository(failSessions: true);
    await tester.pumpWidget(_app(repository));
    await tester.pumpAndSettle();
    expect(find.text('Try again'), findsOneWidget);

    repository.failSessions = false;
    repository.pendingSessions = Completer<List<GameSession>>();
    await tester.tap(find.text('Try again'));
    await tester.pump();

    expect(repository.sessionRequests, 2);
    expect(find.text('Try again'), findsNothing);
    expect(find.text('Loading...'), findsOneWidget);

    repository.pendingSessions!.complete(
      await repository.getRoomSessions(_room.id),
    );
    await tester.pumpAndSettle();
    await _openUpcomingGames(tester);
    expect(repository.sessionRequests, 2);
    expect(find.text('QA Scheduled Session'), findsOneWidget);
    expect(find.text('Try again'), findsNothing);
  });
}

Widget _app(
  _LobbyRepository repository, {
  NavigatorObserver? navigatorObserver,
  Widget home = const LobbyScreen(),
  bool authenticated = false,
  bool enableTicketPurchases = false,
  LobbySessionUpdatesTransport? sessionUpdatesTransport,
  GameRepository? gameRepository,
  WalletRepository? walletRepository,
  _PlayerContentApi? history,
  Set<int> unclaimedWinSessionIds = const {},
}) => ProviderScope(
  overrides: [
    lobbyRepositoryProvider.overrideWithValue(repository),
    myUnclaimedWinSessionIdsProvider.overrideWith(
      (ref) async => unclaimedWinSessionIds,
    ),
    gameRepositoryProvider.overrideWithValue(
      gameRepository ?? _FakeGameRepository(ownedTicketCount: 0),
    ),
    if (walletRepository != null)
      walletRepositoryProvider.overrideWithValue(walletRepository),
    playerContentApiProvider.overrideWithValue(
      history ??
          _PlayerContentApi([
            [_historyEntry(12)],
          ]),
    ),
    appConfigProvider.overrideWithValue(
      AppConfig(
        apiBaseUrl: 'http://localhost:8080',
        apiBaseUrlLabel: 'test',
        playerTicketPurchasesEnabled: enableTicketPurchases,
      ),
    ),
    if (authenticated)
      authSessionControllerProvider.overrideWith(
        (ref) => _AuthenticatedAuthSessionController(),
      ),
    if (sessionUpdatesTransport != null)
      lobbySessionUpdatesTransportProvider.overrideWithValue(
        sessionUpdatesTransport,
      ),
  ],
  child: MaterialApp(
    navigatorObservers: [if (navigatorObserver != null) navigatorObserver],
    localizationsDelegates: const [
      AppLocalizations.delegate,
      GlobalMaterialLocalizations.delegate,
      GlobalWidgetsLocalizations.delegate,
      GlobalCupertinoLocalizations.delegate,
    ],
    supportedLocales: AppLocalizations.supportedLocales,
    home: home,
  ),
);

Future<void> _openUpcomingGames(WidgetTester tester) async {
  await tester.ensureVisible(find.text('Upcoming games'));
  await tester.tap(find.text('Upcoming games'));
  await tester.pumpAndSettle();
}

Future<void> _openLiveGames(WidgetTester tester) async {
  await tester.ensureVisible(find.text('Live games'));
  await tester.tap(find.text('Live games'));
  await tester.pumpAndSettle();
}

class _LobbyRepository extends LobbyRepository {
  _LobbyRepository({
    this.failPreview = false,
    this.failSessions = false,
    this.emptySessions = false,
    this.sessionState = 'OPEN',
    this.endedAt,
    this.claimWindowSeconds,
    this.sessions,
  }) : super(_UnusedLobbyApi());

  bool failPreview;
  bool failSessions;
  final bool emptySessions;
  String sessionState;
  final DateTime? endedAt;
  final int? claimWindowSeconds;
  List<GameSession>? sessions;
  Completer<List<GameSession>>? pendingSessions;
  int sessionRequests = 0;
  int previewRequests = 0;

  @override
  Future<List<GameSession>> getSessions() async {
    sessionRequests++;
    if (pendingSessions != null) return pendingSessions!.future;
    if (failSessions) throw Exception('offline');
    return emptySessions ? [] : sessions ?? await getRoomSessions(_room.id);
  }

  @override
  Future<List<GameSession>> getActiveSessions() async {
    if (pendingSessions != null) return pendingSessions!.future;
    if (failSessions) throw Exception('offline');
    final sessions = emptySessions
        ? <GameSession>[]
        : this.sessions ?? await getRoomSessions(_room.id);
    return sessions
        .where(
          (session) =>
              session.state.toUpperCase() == 'OPEN' &&
              session.availableSeats > 0,
        )
        .toList();
  }

  @override
  Future<BingoRoom> getRoom(int roomId) async => _room;

  @override
  Future<GameSession> getSession(int sessionId) async {
    previewRequests++;
    if (failPreview) throw Exception('offline');
    return (await getRoomSessions(_room.id)).single;
  }

  @override
  Future<List<GameSession>> getRoomSessions(int roomId) async => [
    GameSession(
      id: 12,
      roomId: roomId,
      roomName: _room.name,
      sessionName: 'QA Scheduled Session',
      state: sessionState,
      scheduledStartAt: DateTime.utc(2030),
      ticketSalesCutoffAt: DateTime.utc(2029, 12, 31),
      endedAt: endedAt,
      claimWindowSeconds: claimWindowSeconds,
      ticketPrice: '3.25',
      prizePercentage: '80',
      currency: 'ETB',
      sessionCapacity: 30,
      ticketCount: 0,
      drawCount: 0,
      createdAt: DateTime.utc(2029),
      updatedAt: DateTime.utc(2029),
      maxTicketsPerPlayer: 5,
      configuredPatterns: const ['LINE'],
      configuredPrizes: const [
        BingoPrizeConfig(
          prizeType: 'LINE',
          amount: '100',
          settlementPath: 'WALLET',
        ),
      ],
    ),
  ];
}

GameSession _session(
  int id,
  String state,
  int day, {
  int? maxTicketsPerPlayer,
  String? sessionName,
  int ticketCount = 1,
  String ticketPrice = '1',
  String prizePercentage = '0',
  int sessionCapacity = 30,
  DateTime? scheduledStartAt,
  DateTime? startedAt,
  List<String> configuredPatterns = const [],
  List<BingoPrizeConfig> configuredPrizes = const [],
}) => GameSession(
  id: id,
  roomId: 6,
  roomName: 'Room',
  sessionName: sessionName ?? 'Game $id',
  state: state,
  scheduledStartAt: scheduledStartAt ?? DateTime.utc(2030, 1, day + 1),
  ticketSalesCutoffAt: DateTime.utc(2030, 1, day),
  ticketPrice: ticketPrice,
  prizePercentage: prizePercentage,
  currency: 'ETB',
  maxTicketsPerPlayer: maxTicketsPerPlayer,
  sessionCapacity: sessionCapacity,
  ticketCount: ticketCount,
  startedAt: startedAt,
  drawCount: 0,
  createdAt: DateTime.utc(2029),
  updatedAt: DateTime.utc(2029),
  configuredPatterns: configuredPatterns,
  configuredPrizes: configuredPrizes,
);

class _FakeGameRepository extends GameRepository {
  _FakeGameRepository({
    required this.ownedTicketCount,
    this.claims = const [],
    this.failClaims = false,
    this.purchaseSession,
  }) : super(GameApi(Dio()));

  final GameSession? purchaseSession;
  @override
  Future<GameSession> getSession(int sessionId) async =>
      purchaseSession ?? _session(sessionId, 'OPEN', 1);

  final int ownedTicketCount;
  final List<WinClaimRecord> claims;
  final bool failClaims;

  @override
  Future<PageResult<WinClaimRecord>> getMyWinClaims({
    required int page,
    required int size,
  }) async {
    if (failClaims) throw Exception('offline');
    return PageResult(
      content: page == 0 ? claims : const [],
      page: page,
      size: size,
      totalElements: claims.length,
      totalPages: claims.isEmpty ? 0 : 1,
      first: page == 0,
      last: true,
    );
  }

  @override
  Future<PageResult<TicketResponse>> getMyTickets(
    int sessionId, {
    required int page,
    required int size,
  }) async => PageResult(
    content: const [],
    page: page,
    size: size,
    totalElements: ownedTicketCount,
    totalPages: 1,
    first: page == 0,
    last: true,
  );
}

class _InsufficientBalanceWalletRepository extends WalletRepository {
  _InsufficientBalanceWalletRepository() : super(WalletApi(Dio()));

  @override
  Future<WalletBalance> getBalance() async => WalletBalance(
    walletId: 1,
    currency: 'ETB',
    availableBalance: '0',
    promotionalBalance: '0',
    totalBalance: '0',
    updatedAt: DateTime.utc(2026),
  );

  @override
  Future<PaymentInstructions> getDepositPaymentInstructions() async =>
      const PaymentInstructions(
        providerName: 'Telebirr',
        businessAccount: 'Bingo account',
        paymentInstructions: 'Pay by Telebirr.',
        currency: 'ETB',
      );
}

WinClaimRecord _winClaim({
  required int id,
  required int ticketId,
  required String ticketCode,
  required String pattern,
  required String status,
  required bool serverValidationPassed,
  int sessionId = 1,
  String? prizeAmount,
  String? prizeStatus,
}) => WinClaimRecord(
  id: id,
  ticketId: ticketId,
  sessionId: sessionId,
  claimantId: 7,
  claimedPattern: pattern,
  status: status,
  serverValidationPassed: serverValidationPassed,
  drawSequenceSnapshot: 5,
  calledNumbersSnapshot: const [],
  operationId: 'operation-$id',
  createdAt: DateTime.utc(2026),
  updatedAt: DateTime.utc(2026),
  publicTicketCode: ticketCode,
  prizeAmount: prizeAmount,
  prizeCurrency: 'ETB',
  prizeStatus: prizeStatus,
);

PlayerGameHistoryItem _historyEntry(
  int sessionId, {
  int? ticketId,
  String sessionState = 'OPEN',
  DateTime? endedAt,
}) => PlayerGameHistoryItem(
  ticketId: ticketId ?? sessionId,
  sessionId: sessionId,
  roomName: 'Room',
  sessionName: 'Game $sessionId',
  sessionState: sessionState,
  ticketCode: 'ticket',
  purchasedAt: DateTime.now().subtract(const Duration(days: 30)),
  endedAt:
      endedAt ??
      (const {'CLOSED', 'SETTLED'}.contains(sessionState)
          ? DateTime.now().subtract(const Duration(hours: 1))
          : null),
);

class _PlayerContentApi extends PlayerContentApi {
  _PlayerContentApi(this.pages) : super(Dio());

  final List<List<PlayerGameHistoryItem>> pages;
  final List<int> pagesRequested = [];
  bool fail = false;
  int? failOnPage;
  bool repeatPages = false;

  @override
  Future<PageResult<PlayerGameHistoryItem>> getGameHistory({
    required int page,
    required int size,
  }) async {
    pagesRequested.add(page);
    if (fail || failOnPage == page) throw Exception('offline');
    final content = page < pages.length
        ? pages[repeatPages && page > 0 ? 0 : page]
        : <PlayerGameHistoryItem>[];
    return PageResult(
      content: content,
      page: page,
      size: size,
      totalElements: pages.fold(0, (sum, entries) => sum + entries.length),
      totalPages: pages.length,
      first: page == 0,
      last: page >= pages.length - 1,
    );
  }
}

final _room = BingoRoom(
  id: 6,
  name: 'QA Main Room',
  description: 'Test room',
  ticketPrice: '3.25',
  currency: 'ETB',
  timezone: 'Africa/Addis_Ababa',
  scheduleRule: 'daily',
  sessionCapacity: 30,
  maxTicketsPerPlayer: 2,
  ticketSalesCloseOnSessionStart: true,
  allowMultipleWinnersPerPrize: true,
  active: true,
  configuredPatterns: ['LINE'],
  configuredPrizes: [],
  createdAt: DateTime.utc(2029),
  updatedAt: DateTime.utc(2029),
);

class _UnusedLobbyApi extends LobbyApi {
  _UnusedLobbyApi() : super(Dio());
}

class _FakeLobbySessionUpdatesTransport
    implements LobbySessionUpdatesTransport {
  @override
  bool isConnected = false;
  void Function()? _onSessionChanged;

  @override
  Future<void> connectToSessionUpdates({
    required Uri uri,
    required String accessToken,
    required void Function() onSessionChanged,
    required void Function(Object error) onError,
    required void Function() onDisconnected,
  }) async {
    _onSessionChanged = onSessionChanged;
    isConnected = true;
  }

  @override
  Future<void> disconnect() async {
    isConnected = false;
    _onSessionChanged = null;
  }

  void emitSessionChanged() => _onSessionChanged?.call();
}

class _AuthenticatedAuthSessionController extends AuthSessionController {
  _AuthenticatedAuthSessionController()
    : super(const SessionStorage(), restoreOnInit: false) {
    state = AuthSessionState(
      isLoading: false,
      session: AuthSession(
        accessToken: 'test-token',
        expiresAt: DateTime.now().toUtc().add(const Duration(hours: 1)),
        user: UserProfile(
          id: 1,
          displayName: 'Player',
          phoneNumber: '+251900000000',
          roles: const ['PLAYER'],
          status: 'ACTIVE',
          createdAt: DateTime.utc(2029),
          updatedAt: DateTime.utc(2029),
        ),
      ),
    );
  }
}

class _RecordingNavigatorObserver extends NavigatorObserver {
  final List<Route<dynamic>> pushes = <Route<dynamic>>[];

  @override
  void didPush(Route<dynamic> route, Route<dynamic>? previousRoute) {
    pushes.add(route);
    super.didPush(route, previousRoute);
  }
}
