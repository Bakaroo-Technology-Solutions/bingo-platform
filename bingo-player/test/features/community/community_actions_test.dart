import 'dart:async';
import 'dart:convert';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_client.dart';
import 'package:bingo_player/src/features/community/presentation/daily_challenges_screen.dart';
import 'package:bingo_player/src/features/community/presentation/leaderboard_screen.dart';
import 'package:bingo_player/src/features/community/presentation/private_games_screen.dart';
import 'package:bingo_player/src/features/game/presentation/session_detail_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

class CommunityServer implements HttpClientAdapter {
  final requests = <RequestOptions>[];
  bool host = true, active = true, claimed = false, visible = false;
  bool failList = false, failClaim = false, failPolicy = false;
  bool tiedRanks = false;
  String state = 'OPEN', alias = 'BingoStar';
  Completer<void>? holdPage, holdJoin;
  Map<String, dynamic> get game => {
    'roomId': 7,
    'sessionId': 9,
    'name': 'Friends',
    'state': state,
    'host': host,
    'active': active,
    'memberCount': 2,
    'capacity': 10,
    'scheduledStartAt': '2026-11-01T12:00:00Z',
  };
  Map<String, dynamic> get session => {
    'id': 9,
    'roomId': 7,
    'roomName': 'Friends',
    'sessionName': 'Friends',
    'state': state,
    'ticketPrice': 10,
    'currency': 'ETB',
    'sessionCapacity': 10,
    'ticketCount': 0,
    'maxTicketsPerPlayer': 5,
    'scheduledStartAt': '2026-11-01T12:00:00Z',
    'configuredPatterns': ['LINE'],
  };
  Map<String, dynamic> get room => {
    'id': 7,
    'name': 'Approved room',
    'ticketPrice': 10,
    'currency': 'ETB',
    'active': true,
    'sessionCapacity': 10,
    'maxTicketsPerPlayer': 5,
    'configuredPatterns': ['FULL_HOUSE'],
    'configuredPrizes': [
      {'prizeType': 'FULL_HOUSE', 'amount': 1000, 'settlementPath': 'BALANCE'},
    ],
  };
  Iterable<RequestOptions> calls(String method, String path) =>
      requests.where((r) => r.method == method && r.path == path);

  @override
  Future<ResponseBody> fetch(
    RequestOptions r,
    Stream<Uint8List>? stream,
    Future<void>? cancelFuture,
  ) async {
    requests.add(r);
    Object data;
    var status = 200;
    switch ('${r.method} ${r.path}') {
      case 'GET /api/v1/private-games/policy':
        data = {'winnerPayoutPercentage': 80, 'minimumPlatformFee': 5};
        if (failPolicy) {
          status = 503;
          data = {'message': 'Policy unavailable'};
        }
      case 'GET /api/v1/private-games':
        data = [game];
        if (failList) {
          status = 503;
          data = {'message': 'Try again', 'code': 'UNAVAILABLE'};
        }
      case 'GET /api/v1/rooms':
        data = [room];
      case 'GET /api/v1/rooms/7':
        data = room;
      case 'GET /api/v1/rooms/7/sessions':
        data = [session];
      case 'POST /api/v1/private-games':
        data = {'game': game};
        status = 201;
      case 'POST /api/v1/private-games/join':
        if (holdJoin != null) {
          await holdJoin!.future;
        }
        data = game;
      case 'GET /api/v1/private-games/7':
        data = {'game': game, 'session': session, 'room': room};
      case 'POST /api/v1/private-games/7/invite':
        data = {'code': 'ABCDEFGH234567', 'expiresAt': '2026-11-02T12:00:00Z'};
      case 'POST /api/v1/private-games/7/start':
        state = 'STARTED';
        data = game;
      case 'POST /api/v1/private-games/7/cancel':
        state = 'CANCELLED';
        data = game;
      case 'GET /api/v1/challenges/daily':
        data = {
          'businessDate': '2026-11-01',
          'timezone': 'Africa/Addis_Ababa',
          'resetsAt': '2026-11-01T21:00:00Z',
          'totalPoints': claimed ? 70 : 50,
          'challenges': [
            {
              'code': 'FINISH_GAME',
              'target': 1,
              'progress': 1,
              'points': 20,
              'completed': true,
              'claimed': claimed,
            },
            {
              'code': 'EXPLORE_ROOMS',
              'target': 2,
              'progress': 1,
              'points': 30,
              'completed': false,
              'claimed': false,
            },
            {
              'code': 'VERIFIED_BINGO',
              'target': 1,
              'progress': 1,
              'points': 50,
              'completed': true,
              'claimed': true,
            },
          ],
        };
      case 'POST /api/v1/challenges/FINISH_GAME/claim':
        if (failClaim) {
          status = 503;
          data = {'code': 'UNAVAILABLE', 'message': 'Try again'};
        } else {
          claimed = true;
          data = {'points': 20};
        }
      case 'GET /api/v1/leaderboard':
        if (r.queryParameters['page'] == 1 && holdPage != null) {
          await holdPage!.future;
        }
        data = {
          'entries': tiedRanks
              ? [
                  {'rank': 1, 'alias': alias, 'points': 20, 'me': true},
                  {'rank': 1, 'alias': 'TiedStar', 'points': 20, 'me': false},
                ]
              : [
                  {'rank': 1, 'alias': alias, 'points': 20, 'me': true},
                ],
          'totalPlayers': 26,
          'page': r.queryParameters['page'],
          'size': 25,
          'myPoints': 20,
          'myRank': visible ? 1 : null,
          'profile': {'alias': alias, 'visible': visible},
          'timezone': 'Africa/Addis_Ababa',
        };
      case 'PUT /api/v1/leaderboard/profile':
        alias = (r.data as Map)['alias'] as String? ?? 'GeneratedAlias';
        visible = (r.data as Map)['visible'] == true;
        data = {'alias': alias, 'visible': visible};
      default:
        throw StateError('Unexpected request: ${r.method} ${r.path}');
    }
    return ResponseBody.fromString(
      jsonEncode(data),
      status,
      headers: {
        Headers.contentTypeHeader: [Headers.jsonContentType],
      },
    );
  }

  @override
  void close({bool force = false}) {}
}

Future<void> mount(
  WidgetTester tester,
  CommunityServer server,
  Widget screen, {
  Size size = const Size(1000, 1600),
  double scale = 1,
}) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  final dio = Dio(BaseOptions(baseUrl: 'https://example.invalid'))
    ..httpClientAdapter = server;
  await tester.pumpWidget(
    ProviderScope(
      overrides: [dioProvider.overrideWithValue(dio)],
      child: MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(
            context,
          ).copyWith(textScaler: TextScaler.linear(scale)),
          child: child!,
        ),
        home: screen,
      ),
    ),
  );
  await tester.pumpAndSettle();
}

Future<void> tap(WidgetTester tester, String text) async {
  final f = find.text(text).last;
  await tester.ensureVisible(f);
  await tester.tap(f);
  await tester.pumpAndSettle();
}

ButtonStyleButton action(WidgetTester tester, String text) =>
    tester.widget<ButtonStyleButton>(
      find
          .ancestor(
            of: find.text(text).last,
            matching: find.byWidgetPredicate((w) => w is ButtonStyleButton),
          )
          .first,
    );

void main() {
  for (final screen in <Widget>[
    const PrivateGamesScreen(),
    const PrivateGameScreen(roomId: 7),
    const LeaderboardScreen(),
    const DailyChallengesScreen(),
  ]) {
    testWidgets(
      '${screen.runtimeType} keeps compact content and accessible help on phones',
      (t) async {
        await mount(t, CommunityServer(), screen, size: const Size(390, 844));
        final l = AppLocalizations.of(
          t.element(find.byType(screen.runtimeType)),
        )!;
        expect(find.text(l.privateIntro), findsNothing);
        expect(find.text(l.challengeRules), findsNothing);
        expect(find.text(l.leaderboardRules), findsNothing);
        if (screen is DailyChallengesScreen) {
          expect(
            t
                .getSize(find.byKey(const ValueKey('challenge-FINISH_GAME')))
                .height,
            lessThan(160),
          );
        }
        if (screen is LeaderboardScreen) {
          expect(
            t.getSize(find.byKey(const ValueKey('ranking-BingoStar'))).height,
            lessThan(100),
          );
        }
        expect(t.takeException(), isNull);
        await t.tap(find.byIcon(Icons.info_outline).first);
        await t.pumpAndSettle();
        expect(find.byType(BottomSheet), findsOneWidget);
        expect(t.takeException(), isNull);
      },
    );
    testWidgets(
      '${screen.runtimeType} supports narrow phones with enlarged text',
      (t) async {
        await mount(
          t,
          CommunityServer(),
          screen,
          size: const Size(320, 800),
          scale: 1.5,
        );
        expect(t.takeException(), isNull);
      },
    );
  }

  testWidgets('join validates input, posts code and opens the joined room', (
    t,
  ) async {
    final s = CommunityServer();
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Join with code');
    expect(action(t, 'Join with code').onPressed, isNull);
    await t.enterText(find.byType(TextField), 'ABCDEFGH234567');
    await t.pump();
    await tap(t, 'Join with code');
    expect(s.calls('POST', '/api/v1/private-games/join').single.data, {
      'code': 'ABCDEFGH234567',
    });
    expect(s.calls('GET', '/api/v1/private-games/7'), hasLength(1));
    expect(find.byType(PrivateGameScreen), findsOneWidget);
  });

  testWidgets(
    'create submits selected rules, generates invite and copies exact code',
    (t) async {
      final s = CommunityServer();
      await mount(t, s, const PrivateGamesScreen());
      await tap(t, 'Create game');
      await t.pumpAndSettle();
      expect(find.byType(CreatePrivateGameScreen), findsOneWidget);
      expect(action(t, 'Create game').onPressed, isNotNull);
      await t.enterText(find.byType(TextField).first, 'Weekend friends');
      await tap(t, 'Create game');
      final r = s.calls('POST', '/api/v1/private-games').single;
      expect(r.data['name'], 'Weekend friends');
      expect(r.data['ticketPrice'], 10);
      expect(r.data['sessionCapacity'], 20);
      expect(r.data['maxTicketsPerPlayer'], 5);
      expect(r.data['winningPattern'], 'FULL_HOUSE');
      expect(r.data['startMode'], 'MANUAL');
      expect(r.data['scheduledStartAt'], isNull);
      expect(r.data['accessMode'], 'INVITE_CODE');
      expect(r.headers['Idempotency-Key'], isNotEmpty);
      expect(s.calls('POST', '/api/v1/private-games/7/invite'), hasLength(1));
      String? copied;
      t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        SystemChannels.platform,
        (call) async {
          if (call.method == 'Clipboard.setData') {
            copied = (call.arguments as Map)['text'] as String;
          }
          return null;
        },
      );

      addTearDown(
        () => t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          SystemChannels.platform,
          null,
        ),
      );
      await tap(t, 'Copy');
      expect(copied, 'ABCDEFGH234567');
      await tap(t, 'Back');
      expect(find.byType(PrivateGameScreen), findsOneWidget);
    },
  );

  testWidgets(
    'private game setup lets creator configure settings independently',
    (t) async {
      await mount(t, CommunityServer(), const PrivateGamesScreen());
      await tap(t, 'Create game');
      await t.pumpAndSettle();
      expect(find.text('Access method'), findsOneWidget);
      expect(find.text('Invitation code'), findsOneWidget);
      expect(find.text('Inherited from selected room'), findsNothing);
      expect(find.text('Ticket price'), findsOneWidget);
      expect(find.text('Maximum players'), findsOneWidget);
      expect(find.text('Tickets per player'), findsOneWidget);
      await t.scrollUntilVisible(
        find.text('Winning patterns'),
        200,
        scrollable: find.byType(Scrollable).first,
      );
      expect(find.text('Winning patterns'), findsOneWidget);
      expect(find.text('Invited players only'), findsOneWidget);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets('private game setup fits narrow phones with enlarged text', (
    t,
  ) async {
    await mount(
      t,
      CommunityServer(),
      const CreatePrivateGameScreen(),
      size: const Size(320, 800),
      scale: 1.5,
    );
    expect(t.takeException(), isNull);
  });

  testWidgets(
    'start invokes start only and removes host controls after reload',
    (t) async {
      final s = CommunityServer();
      await mount(t, s, const PrivateGameScreen(roomId: 7));
      expect(
        find.byKey(const ValueKey('private-buy-tickets-9')),
        findsOneWidget,
      );
      expect(find.byKey(const ValueKey('private-live-game-9')), findsNothing);
      await tap(t, 'Start game');
      expect(s.calls('POST', '/api/v1/private-games/7/start'), hasLength(1));
      expect(find.text('Start game'), findsNothing);
      expect(find.byKey(const ValueKey('private-buy-tickets-9')), findsNothing);
      expect(find.byType(SessionDetailScreen), findsOneWidget);
    },
  );
  for (final entry in [
    ('Generate invite', 'invite'),
    ('Cancel game', 'cancel'),
  ]) {
    testWidgets(
      '${entry.$1} requires confirmation and sends the matching action',
      (t) async {
        final s = CommunityServer();
        await mount(t, s, const PrivateGameScreen(roomId: 7));
        await tap(t, entry.$1);
        await tap(t, 'Back');
        expect(s.requests.where((r) => r.method == 'POST'), isEmpty);
        await tap(t, entry.$1);
        await tap(t, 'Continue');
        expect(
          s.calls('POST', '/api/v1/private-games/7/${entry.$2}'),
          hasLength(1),
        );
      },
    );
  }
  testWidgets(
    'members can buy tickets but do not see host actions before start',
    (t) async {
      final s = CommunityServer()..host = false;
      await mount(t, s, const PrivateGameScreen(roomId: 7));
      expect(
        find.byKey(const ValueKey('private-buy-tickets-9')),
        findsOneWidget,
      );
      expect(find.byKey(const ValueKey('private-live-game-9')), findsNothing);
      expect(find.text('Start game'), findsNothing);
      expect(find.text('Cancel game'), findsNothing);
      expect(find.text('Generate invite'), findsNothing);
    },
  );
  testWidgets('participants get Live game when the host starts the game', (
    t,
  ) async {
    final s = CommunityServer()..host = false;
    await mount(t, s, const PrivateGameScreen(roomId: 7));
    expect(find.byKey(const ValueKey('private-live-game-9')), findsNothing);

    s.state = 'STARTED';
    await t.pump(const Duration(seconds: 5));
    await t.pumpAndSettle();

    expect(find.byType(SessionDetailScreen), findsOneWidget);
    expect(find.byKey(const ValueKey('private-buy-tickets-9')), findsNothing);
    expect(t.takeException(), isNull);

    await t.pageBack();
    await t.pumpAndSettle();
    expect(find.byType(PrivateGameScreen), findsOneWidget);
    expect(find.byType(SessionDetailScreen), findsNothing);
    expect(find.byKey(const ValueKey('private-live-game-9')), findsOneWidget);
  });
  testWidgets(
    'private list error retry fetches again and game tile opens its room',
    (t) async {
      final s = CommunityServer()..failList = true;
      await mount(t, s, const PrivateGamesScreen());
      s.failList = false;
      await t.tap(find.widgetWithText(TextButton, 'Try again'));
      await t.pumpAndSettle();
      await tap(t, 'Friends');
      expect(s.calls('GET', '/api/v1/private-games'), hasLength(2));
      expect(s.calls('GET', '/api/v1/private-games/7'), hasLength(1));
    },
  );
  testWidgets(
    'claim uses correct challenge/date and refreshes points; unfinished is disabled',
    (t) async {
      final s = CommunityServer();
      await mount(t, s, const DailyChallengesScreen());
      expect(find.textContaining('UTC+3'), findsOneWidget);
      final buttons = find.widgetWithText(FilledButton, 'Claim points');
      expect(buttons, findsNWidgets(2));
      expect(t.widget<FilledButton>(buttons.last).onPressed, isNull);
      await t.tap(buttons.first);
      await t.pumpAndSettle();
      final r = s.calls('POST', '/api/v1/challenges/FINISH_GAME/claim').single;
      expect(r.data, {'businessDate': '2026-11-01'});
      expect(r.headers['Idempotency-Key'], isNotEmpty);
      expect(find.text('70 points'), findsOneWidget);
      expect(find.text('Claimed'), findsNWidgets(2));
    },
  );
  testWidgets(
    'claim failure keeps retry idempotency key and never awards local points',
    (t) async {
      final s = CommunityServer()..failClaim = true;
      await mount(t, s, const DailyChallengesScreen());
      await t.tap(find.widgetWithText(FilledButton, 'Claim points').first);
      await t.pumpAndSettle();
      expect(find.text('50 points'), findsOneWidget);
      s.failClaim = false;
      await t.tap(find.widgetWithText(FilledButton, 'Claim points').first);
      await t.pumpAndSettle();
      final r = s
          .calls('POST', '/api/v1/challenges/FINISH_GAME/claim')
          .toList();
      expect(r, hasLength(2));
      expect(r[0].headers['Idempotency-Key'], r[1].headers['Idempotency-Key']);
    },
  );
  testWidgets('ranking pagination and period selection send correct queries', (
    t,
  ) async {
    final s = CommunityServer();
    await mount(t, s, const LeaderboardScreen());
    expect(action(t, 'Previous').onPressed, isNull);
    await tap(t, 'Next');
    expect(s.calls('GET', '/api/v1/leaderboard').last.queryParameters, {
      'period': 'WEEKLY',
      'page': 1,
      'size': 25,
    });
    expect(action(t, 'Next').onPressed, isNull);
    await tap(t, 'Previous');
    await t.tap(find.byType(DropdownButtonFormField<String>));
    await t.pumpAndSettle();
    await tap(t, 'Today');
    expect(s.calls('GET', '/api/v1/leaderboard').last.queryParameters, {
      'period': 'DAILY',
      'page': 0,
      'size': 25,
    });
  });
  testWidgets('equal ranks render separate leaderboard entries', (t) async {
    final s = CommunityServer()..tiedRanks = true;
    await mount(t, s, const LeaderboardScreen());

    expect(find.byKey(const ValueKey('ranking-BingoStar')), findsOneWidget);
    expect(find.byKey(const ValueKey('ranking-TiedStar')), findsOneWidget);
  });
  testWidgets(
    'profile Back discards edits; Save posts alias and visibility then reloads',
    (t) async {
      final s = CommunityServer();
      await mount(t, s, const LeaderboardScreen());
      await tap(t, 'Public ranking profile');
      await t.enterText(find.byType(TextField), 'Discarded');
      await tap(t, 'Back');
      expect(s.calls('PUT', '/api/v1/leaderboard/profile'), isEmpty);
      await tap(t, 'Public ranking profile');
      await t.enterText(find.byType(TextField), 'NewAlias');
      await t.tap(find.byType(SwitchListTile));
      await t.pump();
      await tap(t, 'Save');
      expect(s.calls('PUT', '/api/v1/leaderboard/profile').single.data, {
        'alias': 'NewAlias',
        'visible': true,
      });
      expect(s.calls('GET', '/api/v1/leaderboard'), hasLength(2));
      expect(find.text('NewAlias'), findsOneWidget);
    },
  );
  testWidgets('loading next page hides stale pagination actions', (t) async {
    final s = CommunityServer()..holdPage = Completer<void>();
    await mount(t, s, const LeaderboardScreen());
    await t.tap(find.text('Next'));
    await t.pump();
    await t.pump(const Duration(milliseconds: 50));
    expect(find.text('Next'), findsNothing);
    s.holdPage!.complete();
    await t.pumpAndSettle();
    expect(action(t, 'Next').onPressed, isNull);
  });
  for (final item in <(Widget, String)>[
    (const PrivateGamesScreen(), '/api/v1/private-games'),
    (const PrivateGameScreen(roomId: 7), '/api/v1/private-games/7'),
    (const DailyChallengesScreen(), '/api/v1/challenges/daily'),
    (const LeaderboardScreen(), '/api/v1/leaderboard'),
  ]) {
    testWidgets('refresh reloads ${item.$2} without a state error', (t) async {
      final s = CommunityServer();
      await mount(t, s, item.$1);
      await t.tap(find.byIcon(Icons.refresh));
      await t.pumpAndSettle();
      expect(s.calls('GET', item.$2), hasLength(2));
      expect(t.takeException(), isNull);
    });
  }
  testWidgets('create and join Back leave without mutations', (t) async {
    final s = CommunityServer();
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Create game');
    await t.binding.handlePopRoute();
    await t.pumpAndSettle();
    await tap(t, 'Join with code');
    await tap(t, 'Back');
    expect(s.requests.where((r) => r.method == 'POST'), isEmpty);
  });
  testWidgets('disabled private game has no host actions', (t) async {
    final s = CommunityServer()..active = false;
    await mount(t, s, const PrivateGameScreen(roomId: 7));
    expect(find.text('Start game'), findsNothing);
    expect(find.text('Cancel game'), findsNothing);
    expect(find.text('Generate invite'), findsNothing);
  });
  testWidgets(
    'policy load error can retry without abandoning the creation form',
    (t) async {
      final s = CommunityServer()..failPolicy = true;
      await mount(t, s, const PrivateGamesScreen());
      await tap(t, 'Create game');
      s.failPolicy = false;
      await tap(t, 'Try again');
      await t.pumpAndSettle();
      expect(s.calls('GET', '/api/v1/private-games/policy'), hasLength(2));
      expect(find.byType(TextField), findsWidgets);
    },
  );
  testWidgets('join cannot be dismissed or submitted twice while pending', (
    t,
  ) async {
    final s = CommunityServer()..holdJoin = Completer<void>();
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Join with code');
    await t.enterText(find.byType(TextField), 'ABCDEFGH234567');
    await t.pump();
    await t.tap(find.text('Join with code').last);
    await t.pump();
    await t.pump(const Duration(milliseconds: 50));
    expect(action(t, 'Back').onPressed, isNull);
    await t.binding.handlePopRoute();
    await t.pump();
    expect(find.byType(AlertDialog), findsOneWidget);
    expect(s.calls('POST', '/api/v1/private-games/join'), hasLength(1));
    s.holdJoin!.complete();
    await t.pumpAndSettle();
    expect(find.byType(PrivateGameScreen), findsOneWidget);
  });
  testWidgets('profile can opt out and submit an empty alias as null', (
    t,
  ) async {
    final s = CommunityServer()..visible = true;
    await mount(t, s, const LeaderboardScreen());
    await tap(t, 'Public ranking profile');
    await t.enterText(find.byType(TextField), '  ');
    await t.tap(find.byType(SwitchListTile));
    await t.pump();
    await tap(t, 'Save');
    expect(s.calls('PUT', '/api/v1/leaderboard/profile').single.data, {
      'alias': null,
      'visible': false,
    });
  });
}
