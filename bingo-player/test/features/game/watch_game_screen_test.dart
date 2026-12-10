import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_transport.dart';
import 'package:bingo_player/src/features/game/data/game_repository.dart';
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
    'spectator without tickets sees the board and final winning pattern',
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
      Map<String, dynamic> board(List<String> patterns) => {
        'grid': List.generate(
          5,
          (r) => List.generate(5, (c) => r + c * 15 + 1),
        ),
        'winningPatterns': patterns,
      };
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            liveGameControllerProvider(42).overrideWith((ref) => controller),
            spectatorBoardProvider((
              id: 42,
              state: 'DRAWING',
            )).overrideWith((ref) async => board([])),
            spectatorBoardProvider((
              id: 42,
              state: 'CLOSED',
            )).overrideWith((ref) async => board(['HORIZONTAL_LINE'])),
          ],
          child: MaterialApp(
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            home: WatchGameScreen(session: game()),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('Spectator ticket'), findsOneWidget);
      expect(find.textContaining('not eligible'), findsOneWidget);
      controller.state = controller.state.copyWith(
        session: game(status: 'CLOSED'),
      );
      await tester.pumpAndSettle();
      expect(find.text('Winning ticket'), findsOneWidget);
      expect(find.text('Winning pattern: HORIZONTAL LINE'), findsOneWidget);
      await tester.pumpWidget(const SizedBox());
    },
  );
}
