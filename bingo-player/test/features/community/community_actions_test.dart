import 'dart:async';
import 'dart:convert';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_client.dart';
import 'package:bingo_player/src/features/community/presentation/daily_challenges_screen.dart';
import 'package:bingo_player/src/features/community/presentation/leaderboard_screen.dart';
import 'package:bingo_player/src/features/community/presentation/private_game_invitation_screens.dart';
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
  bool invitationPending = false;
  bool failList = false, failClaim = false, failPolicy = false;
  String? joinFailureCode;
  int joinFailureStatus = 404;
  bool tiedRanks = false;
  int ticketedPlayerCount = 0;
  String state = 'OPEN', alias = 'BingoStar';
  String startMode = 'MANUAL';
  final savedInviteGroups = <Map<String, dynamic>>[];
  Completer<void>? holdPage, holdJoin, holdDetails;
  Map<String, dynamic> get game => {
    'roomId': 7,
    'sessionId': 9,
    'name': 'Friends',
    'state': state,
    'host': host,
    'active': active,
    'memberCount': 2,
    'capacity': 10,
    'startMode': startMode,
    'accessMode': 'SELECTED_PLAYERS',
    'invitationPending': invitationPending,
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
    'startedAt': state == 'OPEN' ? null : '2026-11-01T12:00:00Z',
    'configuredPatterns': ['LINE'],
    'configuredPrizes': [
      {'prizeType': 'FULL_HOUSE', 'amount': 0.1, 'settlementPath': 'BALANCE'},
    ],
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
        data = {
          'winnerPayoutPercentage': 80,
          'minimumPlatformFee': 5,
          'minimumTicketPrice': 7.25,
        };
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
        data = {
          'game': {...game, 'accessMode': (r.data as Map)['accessMode']},
        };
        status = 201;
      case 'GET /api/v1/private-games/7/invitees':
        data = _inviteesResponse;
      case 'POST /api/v1/private-games/7/invitees':
        final ids = (r.data as Map)['playerIds'] as List;
        data = {
          'players': [
            for (final id in ids)
              {
                'playerId': id,
                'displayName': 'Aster Player',
                'normalizedPhone': '251911111111',
                'status': 'INVITED',
              },
          ],
          'acceptedCount': 0,
          'pendingCount': ids.length,
          'declinedCount': 0,
        };
      case 'GET /api/v1/private-games/7/invitation':
        data = {
          'game': {...game, 'invitationPending': true},
          'hostDisplayName': 'Game Host',
          'ticketPrice': 10,
          'currency': 'ETB',
          'maxTicketsPerPlayer': 5,
          'winningPatterns': ['FULL_HOUSE'],
        };
      case 'POST /api/v1/private-games/7/accept':
        invitationPending = false;
        data = {...game, 'invitationPending': false};
      case 'POST /api/v1/private-games/7/decline':
        invitationPending = false;
        data = '';
        status = 204;
      case 'POST /api/v1/private-games/invitees/search':
        final phones = (r.data as Map)['phoneNumbers'] as List;
        final foundPhones = phones
            .where((phone) => phone == '0911111111' || phone == '251911111111')
            .toList();
        final cannotInvite = phones
            .where((phone) => phone == '0900000000')
            .toList();
        data = {
          'found': foundPhones.isEmpty
              ? []
              : [
                  {
                    'playerId': 11,
                    'displayName': 'Aster Player',
                    'normalizedPhone': '251911111111',
                  },
                ],
          'notFound': phones
              .where(
                (phone) =>
                    !foundPhones.contains(phone) &&
                    !cannotInvite.contains(phone),
              )
              .toList(),
          'cannotInvite': cannotInvite,
        };
      case 'GET /api/v1/private-games/invite-groups':
        data = savedInviteGroups;
      case 'POST /api/v1/private-games/invite-groups':
        final request = Map<String, dynamic>.from(r.data as Map);
        final group = {
          'id': 100 + savedInviteGroups.length,
          'name': request['name'],
          'members': [
            for (final playerId in request['playerIds'] as List)
              if (playerId == 11)
                {
                  'playerId': 11,
                  'displayName': 'Aster Player',
                  'normalizedPhone': '251911111111',
                },
          ],
        };
        savedInviteGroups.insert(0, group);
        data = group;
      case 'POST /api/v1/private-games/join':
        if (holdJoin != null) {
          await holdJoin!.future;
        }
        if (joinFailureCode != null) {
          status = joinFailureStatus;
          data = {
            'code': joinFailureCode,
            'message': 'Private game invitation not found',
            if (joinFailureCode == 'VALIDATION_ERROR')
              'details': [
                {'field': 'code', 'message': 'Invalid invitation code'},
              ],
          };
        } else {
          data = game;
        }
      case 'GET /api/v1/private-games/7':
        if (holdDetails != null) {
          await holdDetails!.future;
        }
        data = {
          'game': game,
          'session': session,
          'room': room,
          'invitees': const [],
          'ticketedPlayerCount': ticketedPlayerCount,
          'myTicketCount': 0,
        };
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

  Map<String, dynamic> get _inviteesResponse => {
    'players': [
      for (final group in savedInviteGroups)
        for (final member in group['members'] as List)
          {...Map<String, dynamic>.from(member as Map), 'status': 'INVITED'},
    ],
    'acceptedCount': 0,
    'pendingCount': savedInviteGroups.length,
    'declinedCount': 0,
  };
}

Future<void> mount(
  WidgetTester tester,
  CommunityServer server,
  Widget screen, {
  Size size = const Size(1000, 1600),
  double scale = 1,
  bool settle = true,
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
  if (settle) {
    await tester.pumpAndSettle();
  } else {
    await tester.pump();
  }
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

  testWidgets('invitation screens fit narrow phones with enlarged text', (
    t,
  ) async {
    for (final screen in <Widget>[
      const PrivateGameInvitationsScreen(roomId: 7, gameName: 'Friends'),
      const PrivateGameInvitationScreen(roomId: 7),
    ]) {
      await mount(
        t,
        CommunityServer(),
        screen,
        size: const Size(320, 800),
        scale: 1.5,
      );
      expect(t.takeException(), isNull);
    }
  });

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

  testWidgets('invalid invite code shows a field-specific retry message', (
    t,
  ) async {
    final s = CommunityServer()
      ..joinFailureCode = 'VALIDATION_ERROR'
      ..joinFailureStatus = 400;
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Join with code');
    final codeField = find.byType(TextField);
    await t.enterText(codeField, '424235325');
    await t.pump();
    await tap(t, 'Join with code');
    await t.pumpAndSettle();

    expect(find.text('Invalid code, please try again.'), findsOneWidget);
    expect(t.widget<TextField>(codeField).controller!.text, '424235325');
    expect(find.byType(AlertDialog), findsOneWidget);
  });

  testWidgets('unknown invite code uses the same retry message', (t) async {
    final s = CommunityServer()
      ..joinFailureCode = 'PRIVATE_GAME_INVITE_INVALID';
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Join with code');
    await t.enterText(find.byType(TextField), '123456');
    await t.pump();
    await tap(t, 'Join with code');
    await t.pumpAndSettle();

    expect(find.text('Invalid code, please try again.'), findsOneWidget);
    expect(find.byType(AlertDialog), findsOneWidget);
  });

  testWidgets(
    'valid code for a game that cannot be joined is not called invalid',
    (t) async {
      final s = CommunityServer()
        ..joinFailureCode = 'PRIVATE_GAME_UNAVAILABLE'
        ..joinFailureStatus = 409;
      await mount(t, s, const PrivateGamesScreen());
      await tap(t, 'Join with code');
      await t.enterText(find.byType(TextField), '424235');
      await t.pump();
      await tap(t, 'Join with code');
      await t.pumpAndSettle();

      expect(find.text('This game has started or closed.'), findsOneWidget);
      expect(find.text('Invalid code, please try again.'), findsNothing);
    },
  );

  testWidgets('invite-only and expired-code messages give a next step', (
    t,
  ) async {
    final failures = [
      (
        'PRIVATE_GAME_INVITATION_REQUIRED',
        'This game is invite-only. Ask the host to invite you.',
      ),
      (
        'PRIVATE_GAME_INVITE_EXPIRED',
        'This code has expired. Ask the host for a new one.',
      ),
    ];
    for (final failure in failures) {
      final s = CommunityServer()
        ..joinFailureCode = failure.$1
        ..joinFailureStatus = 409;
      await mount(t, s, const PrivateGamesScreen());
      await tap(t, 'Join with code');
      await t.enterText(find.byType(TextField), '320595');
      await t.pump();
      await tap(t, 'Join with code');
      await t.pumpAndSettle();

      expect(find.text(failure.$2), findsOneWidget);
      expect(find.text('Invalid code, please try again.'), findsNothing);
    }
  });

  testWidgets('pending invite opens details and acceptance opens the room', (
    t,
  ) async {
    final s = CommunityServer()
      ..host = false
      ..invitationPending = true;
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Friends');
    expect(find.byType(PrivateGameInvitationScreen), findsOneWidget);
    expect(find.text('Invited by Game Host'), findsOneWidget);
    await tap(t, 'Accept invitation');
    expect(s.calls('POST', '/api/v1/private-games/7/accept'), hasLength(1));
    expect(find.byType(PrivateGameScreen), findsOneWidget);
  });

  testWidgets('pending invite can be declined without opening the room', (
    t,
  ) async {
    final s = CommunityServer()
      ..host = false
      ..invitationPending = true;
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Friends');
    await tap(t, 'Decline');
    expect(s.calls('POST', '/api/v1/private-games/7/decline'), hasLength(1));
    expect(find.byType(PrivateGameScreen), findsNothing);
  });

  testWidgets('invite-code rotation requires confirmation', (t) async {
    final s = CommunityServer();
    await mount(
      t,
      s,
      const PrivateGameInvitationsScreen(
        roomId: 7,
        gameName: 'Friends',
        initialCode: '123456',
      ),
    );
    await tap(t, 'Generate a new code');
    await tap(t, 'Back');
    expect(s.calls('POST', '/api/v1/private-games/7/invite'), isEmpty);
    await tap(t, 'Generate a new code');
    await tap(t, 'Continue');
    expect(s.calls('POST', '/api/v1/private-games/7/invite'), hasLength(1));
  });

  testWidgets(
    'create opens invitation management and copies the generated code',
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
      expect(r.data['ticketPrice'], '10.00');
      expect(r.data['sessionCapacity'], 20);
      expect(r.data['maxTicketsPerPlayer'], 5);
      expect(r.data['winningPattern'], 'FULL_HOUSE');
      expect(r.data['startMode'], 'MANUAL');
      expect(r.data['scheduledStartAt'], isNull);
      expect(r.data['accessMode'], 'INVITE_CODE');
      expect(r.data['invitedPlayerPhoneNumbers'], isEmpty);
      expect(r.headers['Idempotency-Key'], isNotEmpty);
      expect(s.calls('POST', '/api/v1/private-games/7/invite'), hasLength(1));
      expect(find.byType(PrivateGameInvitationsScreen), findsOneWidget);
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
      expect(find.text('ABCDEFGH234567'), findsOneWidget);
      await t.tap(find.byIcon(Icons.copy));
      await t.pumpAndSettle();
      expect(copied, 'ABCDEFGH234567');
      await t.pageBack();
      await t.pumpAndSettle();
      expect(find.byType(PrivateGameScreen), findsOneWidget);
    },
  );

  testWidgets(
    'create form opens player search and lets players create reusable groups',
    (t) async {
      final s = CommunityServer();
      await mount(t, s, const PrivateGamesScreen());
      await tap(t, 'Create game');
      await tap(t, 'Invited players only');
      await tap(t, 'Invite players');

      expect(find.byType(PrivateGameInviteePickerScreen), findsOneWidget);
      expect(find.byType(CreatePrivateGameScreen), findsOneWidget);
      expect(find.byType(BottomSheet), findsOneWidget);
      final phoneField = find.byKey(
        const ValueKey('private-invite-picker-phones'),
      );
      await t.enterText(phoneField, '0911111111');
      await t.pump();
      expect(t.widget<TextField>(phoneField).controller!.text, '0911111111');
      expect(
        t
            .widget<FilledButton>(
              find.byKey(const ValueKey('private-picker-search')),
            )
            .onPressed,
        isNotNull,
      );
      await tap(t, 'Search registered players');
      expect(
        s.calls('POST', '/api/v1/private-games/invitees/search'),
        hasLength(1),
      );
      await t.tap(find.byKey(const ValueKey('private-picker-player-11')));
      await t.pumpAndSettle();
      await tap(t, 'Save selected players as a group');
      await t.enterText(
        find.byKey(const ValueKey('private-invite-group-name')),
        'Bingo Guru',
      );
      await tap(t, 'Save group');
      expect(
        s.calls('POST', '/api/v1/private-games/invite-groups').single.data,
        {
          'name': 'Bingo Guru',
          'playerIds': [11],
        },
      );

      await tap(t, 'Saved groups');
      await t.tap(find.byKey(const ValueKey('private-picker-group-100')));
      await t.pumpAndSettle();
      await tap(t, 'Use selected players');
      expect(find.textContaining('Aster Player'), findsNothing);

      await t.enterText(find.byType(TextField).first, 'Friends');
      await tap(t, 'Create game');
      expect(
        s
            .calls('POST', '/api/v1/private-games')
            .single
            .data['invitedPlayerPhoneNumbers'],
        ['251911111111'],
      );
    },
  );

  testWidgets('private game access choice keeps code sharing consistent', (
    t,
  ) async {
    final s = CommunityServer();
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Create game');
    expect(find.byKey(const ValueKey('private-access-code')), findsOneWidget);
    await tap(t, 'Invited players only');
    expect(
      find.byKey(const ValueKey('private-choose-invitees')),
      findsOneWidget,
    );
    await t.tap(find.byKey(const ValueKey('private-access-code')));
    await t.pumpAndSettle();
    expect(find.byKey(const ValueKey('private-access-code')), findsOneWidget);
    expect(find.byKey(const ValueKey('private-choose-invitees')), findsNothing);
  });

  testWidgets('invite-only games require at least one selected player', (
    t,
  ) async {
    final s = CommunityServer();
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Create game');
    await tap(t, 'Invited players only');
    await t.enterText(find.byType(TextField).first, 'Small group');
    await tap(t, 'Create game');

    expect(find.text('Add at least one invited player.'), findsOneWidget);
    expect(s.calls('POST', '/api/v1/private-games'), isEmpty);
  });

  testWidgets('searching your own phone explains why it cannot be invited', (
    t,
  ) async {
    final s = CommunityServer();
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Create game');
    await tap(t, 'Invited players only');
    await tap(t, 'Invite players');

    await t.enterText(
      find.byKey(const ValueKey('private-invite-picker-phones')),
      '0900000000',
    );
    await t.pump();
    await tap(t, 'Search registered players');

    expect(
      find.text("You can't invite your own phone number:"),
      findsOneWidget,
    );
    expect(find.text('These phone numbers were not found:'), findsNothing);
  });

  testWidgets(
    'invitation manager searches phones, saves a group and invites players',
    (t) async {
      final s = CommunityServer();
      await mount(t, s, const PrivateGamesScreen());
      await tap(t, 'Create game');
      await t.pumpAndSettle();
      await t.enterText(find.byType(TextField).first, 'Friends');
      await tap(t, 'Create game');
      await t.pumpAndSettle();

      final phoneField = find.byKey(const ValueKey('private-invite-phones'));
      await t.enterText(phoneField, '0911111111');
      await t.pump();
      expect(action(t, 'Search registered players').onPressed, isNotNull);
      await tap(t, 'Search registered players');
      await t.pumpAndSettle();
      expect(
        s.calls('POST', '/api/v1/private-games/invitees/search'),
        hasLength(1),
      );
      expect(find.textContaining('Aster Player'), findsNothing);

      await t.enterText(phoneField, '0911111111, 0912345678');
      await t.pump();
      await tap(t, 'Search registered players');
      await t.pumpAndSettle();
      expect(find.text('0912345678'), findsOneWidget);
      expect(
        s.calls('POST', '/api/v1/private-games/invitees/search'),
        hasLength(2),
      );

      await t.tap(find.byKey(const ValueKey('private-invite-player-11')));
      await t.pumpAndSettle();
      await tap(t, 'Save selected players as a group');
      await t.pumpAndSettle();
      await t.enterText(
        find.byKey(const ValueKey('private-invite-group-name')),
        'Family',
      );
      await tap(t, 'Save group');
      await t.pumpAndSettle();
      expect(
        s.calls('POST', '/api/v1/private-games/invite-groups'),
        hasLength(1),
      );
      expect(
        s.calls('POST', '/api/v1/private-games/invite-groups').single.data,
        {
          'name': 'Family',
          'playerIds': [11],
        },
      );

      await tap(t, 'Send invitations');
      expect(s.calls('POST', '/api/v1/private-games/7/invitees').single.data, {
        'playerIds': [11],
      });
      expect(find.text('Invited'), findsOneWidget);
    },
  );

  testWidgets('private game invitation manager opens as a dismissible sheet', (
    t,
  ) async {
    await mount(t, CommunityServer(), const PrivateGameScreen(roomId: 7));
    await t.ensureVisible(
      find.byKey(const ValueKey('private-manage-invitations')),
    );
    await t.tap(find.byKey(const ValueKey('private-manage-invitations')));
    await t.pumpAndSettle();

    expect(find.byType(PrivateGameScreen), findsOneWidget);
    expect(find.byType(PrivateGameInvitationsScreen), findsOneWidget);
    expect(find.byType(BottomSheet), findsOneWidget);

    await t.tap(find.byKey(const ValueKey('private-invite-dismiss')));
    await t.pumpAndSettle();
    expect(find.byType(PrivateGameScreen), findsOneWidget);
    expect(find.byType(PrivateGameInvitationsScreen), findsNothing);
  });

  testWidgets('invitation manager can invite multiple reusable groups', (
    t,
  ) async {
    final s = CommunityServer()
      ..savedInviteGroups.addAll([
        {
          'id': 42,
          'name': 'Bingo Guru',
          'members': [
            {
              'playerId': 11,
              'displayName': 'Aster Player',
              'normalizedPhone': '251911111111',
            },
          ],
        },
        {
          'id': 43,
          'name': 'Friends Circle',
          'members': [
            {
              'playerId': 12,
              'displayName': 'Dawit Player',
              'normalizedPhone': '251922222222',
            },
          ],
        },
      ]);
    await mount(t, s, const PrivateGamesScreen());
    await tap(t, 'Create game');
    await t.pumpAndSettle();
    await t.enterText(find.byType(TextField).first, 'Friends');
    await tap(t, 'Create game');
    await t.pumpAndSettle();
    await tap(t, 'Saved groups');
    await t.pumpAndSettle();
    await t.tap(find.byKey(const ValueKey('private-invite-group-42')));
    await t.tap(find.byKey(const ValueKey('private-invite-group-43')));
    await t.pumpAndSettle();
    expect(find.textContaining('Aster Player'), findsWidgets);

    await tap(t, 'Send invitations');
    expect(s.calls('POST', '/api/v1/private-games/7/invitees').single.data, {
      'playerIds': [11, 12],
    });
  });

  testWidgets(
    'private game setup lets creator configure settings independently',
    (t) async {
      await mount(t, CommunityServer(), const PrivateGamesScreen());
      await tap(t, 'Create game');
      await t.pumpAndSettle();
      expect(find.text('Access method'), findsOneWidget);
      expect(find.text('Invitation code'), findsWidgets);
      expect(find.text('Inherited from selected room'), findsNothing);
      expect(find.text('Invite players'), findsNothing);
      expect(find.text('Ticket price'), findsOneWidget);
      expect(find.text('Capacity'), findsOneWidget);
      expect(find.text('Tickets per player'), findsOneWidget);
      await t.scrollUntilVisible(
        find.text('Winning patterns'),
        200,
        scrollable: find.byType(Scrollable).first,
      );
      expect(find.text('Winning patterns'), findsOneWidget);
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
      final s = CommunityServer()..ticketedPlayerCount = 2;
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
  testWidgets('start stays disabled until two players have tickets', (t) async {
    await mount(t, CommunityServer(), const PrivateGameScreen(roomId: 7));
    expect(action(t, 'Start game').onPressed, isNull);
    expect(
      find.text('Two players need tickets before the game can start.'),
      findsOneWidget,
    );
  });
  testWidgets(
    'manual-start games hide the placeholder date and unstarted prize',
    (t) async {
      await mount(t, CommunityServer(), const PrivateGameScreen(roomId: 7));
      expect(find.textContaining('Scheduled start'), findsNothing);
      expect(find.textContaining('Prize:'), findsNothing);
    },
  );
  testWidgets('scheduled games show their scheduled start', (t) async {
    final s = CommunityServer()..startMode = 'SCHEDULED';
    await mount(t, s, const PrivateGameScreen(roomId: 7));
    expect(find.textContaining('Scheduled start'), findsOneWidget);
    expect(find.textContaining('Prize:'), findsNothing);
  });
  testWidgets('completed private games provide a results action', (t) async {
    final s = CommunityServer()
      ..state = 'CLOSED'
      ..host = false;
    await mount(t, s, const PrivateGameScreen(roomId: 7));
    expect(
      find.byKey(const ValueKey('private-game-results-9')),
      findsOneWidget,
    );
    await tap(t, 'Game results');
    expect(find.byType(SessionDetailScreen), findsOneWidget);
  });
  testWidgets('detail refreshes do not replace an in-flight request', (
    t,
  ) async {
    final s = CommunityServer()..holdDetails = Completer<void>();
    await mount(t, s, const PrivateGameScreen(roomId: 7), settle: false);

    await t.pump(const Duration(seconds: 5));

    expect(s.calls('GET', '/api/v1/private-games/7'), hasLength(1));
    s.holdDetails!.complete();
    await t.pump();
    await t.pumpAndSettle();
    expect(find.byKey(const ValueKey('private-game-name')), findsOneWidget);
  });
  testWidgets(
    'a started game waits until the private-game route is uncovered',
    (t) async {
      final s = CommunityServer()..host = false;
      await mount(t, s, const PrivateGameScreen(roomId: 7));
      unawaited(
        Navigator.of(t.element(find.byType(PrivateGameScreen))).push<void>(
          MaterialPageRoute<void>(
            builder: (_) => const Scaffold(body: Text('Deposit form')),
          ),
        ),
      );
      await t.pumpAndSettle();

      s.state = 'STARTED';
      await t.pump(const Duration(seconds: 5));
      await t.pumpAndSettle();
      expect(find.text('Deposit form'), findsOneWidget);
      expect(find.byType(SessionDetailScreen), findsNothing);

      Navigator.of(t.element(find.text('Deposit form'))).pop();
      await t.pumpAndSettle();
      expect(find.byType(SessionDetailScreen), findsOneWidget);
    },
  );
  for (final entry in [('Cancel game', 'cancel')]) {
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
