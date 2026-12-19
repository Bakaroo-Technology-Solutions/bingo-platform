import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/game/presentation/live_call_panel.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:flutter/services.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

LiveDrawEvent _draw(int sequence) => LiveDrawEvent(
  sessionId: 42,
  sequenceNo: sequence,
  numberDrawn: sequence,
  drawnAt: DateTime.utc(2026, 1, 1).add(Duration(seconds: sequence)),
  id: sequence,
  operationId: 'draw-$sequence',
);

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('bingo_player/notifications');

  testWidgets(
    'sounds the first live call and resumes after reconnect without replaying history',
    (tester) async {
      final sounds = <bool>[];
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, (
        call,
      ) async {
        if (call.method == 'playSound') {
          sounds.add((call.arguments as Map)['win'] == true);
        }
        return null;
      });
      addTearDown(
        () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          channel,
          null,
        ),
      );

      Widget panel({
        required List<LiveDrawEvent> draws,
        required bool connected,
        bool soundEnabled = true,
      }) => MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: LiveCallPanel(
            draws: draws,
            isLive: true,
            connected: connected,
            finished: false,
            soundEnabled: soundEnabled,
          ),
        ),
      );

      await tester.pumpWidget(panel(draws: const [], connected: true));
      await tester.pumpWidget(panel(draws: [_draw(1)], connected: true));
      await tester.pump();
      expect(sounds, [false]);

      await tester.pumpWidget(panel(draws: [_draw(1)], connected: false));
      await tester.pumpWidget(
        panel(draws: [_draw(1), _draw(2)], connected: false),
      );
      await tester.pumpWidget(
        panel(draws: [_draw(1), _draw(2)], connected: true),
      );
      await tester.pumpWidget(
        panel(draws: [_draw(1), _draw(2), _draw(3)], connected: true),
      );
      await tester.pump();
      expect(sounds, [false, false]);
      await tester.pumpWidget(
        panel(
          draws: [_draw(1), _draw(2), _draw(3), _draw(4)],
          connected: true,
          soundEnabled: false,
        ),
      );
      expect(sounds, [false, false]);
      await tester.pumpWidget(
        panel(
          draws: [_draw(1), _draw(2), _draw(3), _draw(4), _draw(5)],
          connected: true,
        ),
      );
      await tester.pump();
      expect(sounds, [false, false, false]);
    },
  );

  testWidgets('shows the server-configured call and pause timing', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: LiveCallPanel(
            draws: const [],
            isLive: true,
            connected: true,
            finished: false,
            drawIntervalSeconds: 10,
            periodicPauseEnabled: true,
            callsBetweenPauses: 10,
            periodicPauseIntervalSeconds: 20,
          ),
        ),
      ),
    );

    expect(
      find.text(
        'Numbers are called every 10 seconds, with a 20-second pause every 10 calls.',
      ),
      findsOneWidget,
    );
  });

  testWidgets('alerts only on new connected calls after reconnection', (
    tester,
  ) async {
    final alerts = <Map<Object?, Object?>>[];
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, (
      call,
    ) async {
      if (call.method == 'show') {
        alerts.add(Map<Object?, Object?>.from(call.arguments as Map));
      }
      return true;
    });
    addTearDown(
      () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        channel,
        null,
      ),
    );

    Widget panel({
      required List<LiveDrawEvent> draws,
      required bool connected,
    }) => MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
        body: LiveCallPanel(
          draws: draws,
          isLive: true,
          connected: connected,
          finished: false,
          notificationsEnabled: true,
          notificationMode: 'every_call',
        ),
      ),
    );

    await tester.pumpWidget(panel(draws: [_draw(1)], connected: true));
    await tester.pumpWidget(panel(draws: [_draw(1)], connected: false));
    await tester.pumpWidget(
      panel(draws: [_draw(1), _draw(2)], connected: false),
    );
    await tester.pumpWidget(
      panel(draws: [_draw(1), _draw(2)], connected: true),
    );
    expect(alerts, isEmpty);

    await tester.pumpWidget(
      panel(draws: [_draw(1), _draw(2), _draw(3)], connected: true),
    );
    await tester.pump();
    expect(alerts, hasLength(1));
    expect(alerts.single['body'], 'Bingo number 3 was called.');
  });

  testWidgets('finished status aligns with the ball without recent calls', (
    tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: Center(
            child: LiveCallPanel(
              draws: List.generate(8, (index) => _draw(index + 1)),
              isLive: false,
              connected: true,
              finished: true,
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final ballRect = tester.getRect(
      find.byKey(const ValueKey('current-call-number-ball')),
    );
    final currentNumberRect = tester.getRect(find.text('Current number'));
    final finishedRect = tester.getRect(
      find.byKey(const ValueKey('call-timing')),
    );

    expect(
      tester.widget<Text>(find.byKey(const ValueKey('call-timing'))).data,
      'Completed',
    );
    expect(currentNumberRect.center.dy, closeTo(ballRect.center.dy, 1));
    expect(finishedRect.center.dy, closeTo(ballRect.center.dy, 1));
    expect(
      find.byWidgetPredicate(
        (widget) =>
            widget.key is ValueKey<String> &&
            (widget.key! as ValueKey<String>).value.startsWith('recent-call-'),
      ),
      findsNothing,
    );
  });

  testWidgets('completed non-winners can open results without a call ball', (
    tester,
  ) async {
    var winnerTapped = false;
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: LiveCallPanel(
            draws: [_draw(1)],
            isLive: false,
            connected: true,
            finished: true,
            completed: true,
            onShowWinner: () => winnerTapped = true,
          ),
        ),
      ),
    );

    expect(find.text('Completed'), findsOneWidget);
    expect(find.text('Winner'), findsOneWidget);
    expect(find.byKey(const ValueKey('completed-winner-trophy')), findsNothing);
    expect(
      tester.getSize(find.byKey(const ValueKey('current-call-area'))).height,
      64,
    );
    expect(
      find.byKey(const ValueKey('current-call-number-ball')),
      findsNothing,
    );
    expect(find.text('Current number'), findsNothing);
    await tester.tap(find.byKey(const ValueKey('completed-winner-link')));
    expect(winnerTapped, isTrue);
    expect(tester.takeException(), isNull);
  });

  testWidgets('completed winners see a trophy and can open results', (
    tester,
  ) async {
    for (final (brightness, expectedColor) in [
      (Brightness.light, BingoGamePalette.orangeDark),
      (Brightness.dark, BingoGamePalette.latest),
    ]) {
      var winnerTapped = false;
      await tester.pumpWidget(
        MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Theme(
            data: ThemeData(brightness: brightness),
            child: Scaffold(
              body: LiveCallPanel(
                draws: [_draw(1)],
                isLive: false,
                connected: true,
                finished: true,
                completed: true,
                isWinner: true,
                onShowWinner: () => winnerTapped = true,
              ),
            ),
          ),
        ),
      );

      final trophy = find.byKey(const ValueKey('completed-winner-trophy'));
      expect(trophy, findsOneWidget);
      final winnerLink = find.byKey(const ValueKey('completed-winner-link'));
      expect(winnerLink, findsOneWidget);
      expect(find.text('Winner'), findsOneWidget);
      expect(tester.widget<Icon>(trophy).semanticLabel, 'Winner');
      expect(tester.widget<Icon>(trophy).color, expectedColor);
      await tester.tap(winnerLink);
      expect(winnerTapped, isTrue);
      expect(tester.takeException(), isNull);
    }
  });

  testWidgets('completed results action remains visible at large text sizes', (
    tester,
  ) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(320, 640);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(
            context,
          ).copyWith(textScaler: TextScaler.linear(3)),
          child: child!,
        ),
        home: Scaffold(
          body: LiveCallPanel(
            draws: [_draw(1)],
            isLive: false,
            connected: true,
            finished: true,
            completed: true,
            onShowWinner: () {},
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Completed'), findsOneWidget);
    expect(
      find.byKey(const ValueKey('completed-winner-link')).hitTestable(),
      findsOneWidget,
    );
    expect(
      tester.getSize(find.byKey(const ValueKey('current-call-area'))).height,
      greaterThan(64),
    );
    expect(tester.takeException(), isNull);
  });
}
