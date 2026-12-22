import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/theme/app_theme.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_transport.dart';
import 'package:bingo_player/src/features/game/data/game_repository.dart';
import 'package:bingo_player/src/features/game/presentation/bingo_number_board.dart';
import 'package:bingo_player/src/features/game/presentation/watch_game_screen.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'live_game_layout_test.dart' show game, state;

class _Repository implements LiveGameRepository {
  @override
  dynamic noSuchMethod(Invocation invocation) => throw UnimplementedError();
}

class _Transport implements LiveGameTransport {
  @override
  Future<void> disconnect() async {}
  @override
  dynamic noSuchMethod(Invocation invocation) => throw UnimplementedError();
}

void main() {
  testWidgets(
    'uncalled number cells match the page background in both themes',
    (tester) async {
      for (final brightness in Brightness.values) {
        await tester.pumpWidget(
          MaterialApp(
            theme: buildAppTheme(brightness: brightness),
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            home: const Scaffold(
              body: BingoNumberBoard(
                calledNumbers: {1},
                compactRows: true,
                forceCompactRows: true,
              ),
            ),
          ),
        );

        final board = find.byKey(
          const ValueKey('ticket-transparency-number-board'),
        );
        final pageBackground = Theme.of(
          tester.element(board),
        ).scaffoldBackgroundColor;
        final uncalledCell = tester.widget<Container>(
          find.byKey(const ValueKey('spectator-number-75')),
        );
        expect(
          (uncalledCell.decoration! as BoxDecoration).color,
          pageBackground,
        );
        await tester.pumpWidget(const SizedBox.shrink());
      }
    },
  );

  test('BINGO column colors are light and readable with dark text', () {
    for (final color in BingoNumberBoard.columnColors) {
      final luminance = color.computeLuminance();
      expect(luminance, greaterThan(0.45));
      expect((luminance + 0.05) / 0.05, greaterThanOrEqualTo(4.5));
    }
  });

  testWidgets(
    'spectator sees all 75 numbers, live marks and game closure without a ticket',
    (tester) async {
      final controller = LiveGameController(
        sessionId: 42,
        repository: _Repository(),
        transport: _Transport(),
        readAuthSession: () => const AuthSessionState(isLoading: false),
        clearAuthSession: ({String? reason}) async {},
        appConfig: const AppConfig(
          apiBaseUrl: 'https://example.invalid',
          apiBaseUrlLabel: 'API',
        ),
      )..state = state(5, ownedCount: 0);
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            liveGameControllerProvider(42).overrideWith((ref) => controller),
            spectatorWinningPatternsProvider(
              42,
            ).overrideWith((ref) async => ['LINE']),
          ],
          child: MaterialApp(
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            home: WatchGameScreen(session: game()),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('75-Ball Number Board'), findsOneWidget);
      expect(find.textContaining('not eligible'), findsNothing);
      expect(find.text('Spectator ticket'), findsNothing);
      for (var number = 1; number <= 75; number++) {
        expect(
          find.byKey(ValueKey('spectator-number-$number')),
          findsOneWidget,
        );
      }
      Color? color(int number) =>
          (tester
                      .widget<Container>(
                        find.byKey(ValueKey('spectator-number-$number')),
                      )
                      .decoration
                  as BoxDecoration)
              .color;
      for (final number in controller.state.calledNumbers) {
        expect(
          color(number),
          BingoNumberBoard.columnColors[(number - 1) ~/ 15],
        );
      }
      final pageBackground = Theme.of(
        tester.element(find.byKey(const ValueKey('spectator-number-board'))),
      ).scaffoldBackgroundColor;
      final latestDecoration =
          tester
                  .widget<Container>(
                    find.byKey(
                      ValueKey(
                        'spectator-number-${controller.state.draws.last.numberDrawn}',
                      ),
                    ),
                  )
                  .decoration!
              as BoxDecoration;
      expect(latestDecoration.border!.top.color, BingoNumberBoard.latestColor);
      final uncalled = List.generate(
        75,
        (i) => i + 1,
      ).firstWhere((n) => !controller.state.calledNumbers.contains(n));
      expect(color(uncalled), pageBackground);
      controller.state = state(6, ownedCount: 0);
      await tester.pump();
      expect(
        color(controller.state.draws.last.numberDrawn),
        BingoNumberBoard.columnColors[(controller.state.draws.last.numberDrawn -
                1) ~/
            15],
      );
      expect(find.text('6 / 75'), findsOneWidget);
      controller.state = controller.state.copyWith(
        session: game(status: 'CLOSED'),
      );
      await tester.pumpAndSettle();
      expect(find.textContaining('CLOSED'), findsOneWidget);
      expect(find.text('Winning patterns'), findsOneWidget);
      expect(find.text('LINE'), findsOneWidget);
      expect(
        find.byKey(const ValueKey('spectator-number-board')),
        findsOneWidget,
      );
      await tester.pumpWidget(const SizedBox());
    },
  );
  testWidgets('closed spectator shows the server no-winner result', (
    tester,
  ) async {
    final controller =
        LiveGameController(
            sessionId: 42,
            repository: _Repository(),
            transport: _Transport(),
            readAuthSession: () => const AuthSessionState(isLoading: false),
            clearAuthSession: ({String? reason}) async {},
            appConfig: const AppConfig(
              apiBaseUrl: 'https://example.invalid',
              apiBaseUrlLabel: 'API',
            ),
          )
          ..state = state(
            5,
            ownedCount: 0,
          ).copyWith(session: game(status: 'SETTLED'));

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          liveGameControllerProvider(42).overrideWith((ref) => controller),
          spectatorWinningPatternsProvider(
            42,
          ).overrideWith((ref) async => const <String>[]),
        ],
        child: MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: WatchGameScreen(session: game()),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(
      find.text('No winning pattern was completed in this game.'),
      findsOneWidget,
    );
    expect(find.text('Spectator ticket'), findsNothing);
    await tester.pumpWidget(const SizedBox());
  });
  testWidgets('full board remains readable at narrow width and large text', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(320, 800));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final semantics = tester.ensureSemantics();

    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: MediaQuery(
          data: const MediaQueryData(textScaler: TextScaler.linear(1.6)),
          child: Scaffold(
            body: SingleChildScrollView(
              child: BingoNumberBoard(
                calledNumbers: {for (var n = 1; n <= 75; n++) n},
                latestNumber: 75,
              ),
            ),
          ),
        ),
      ),
    );
    expect(tester.takeException(), isNull);
    expect(find.byKey(const ValueKey('spectator-number-75')), findsOneWidget);
    await tester.ensureVisible(
      find.byKey(const ValueKey('spectator-number-75')),
    );
    expect(tester.takeException(), isNull);
    semantics.dispose();
  });
}
