import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/features/community/data/community_repository.dart';
import 'package:bingo_player/src/features/community/domain/community_models.dart';
import 'package:bingo_player/src/features/community/presentation/private_games_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets(
    'private-game creation uses host settings and admin payout defaults',
    (tester) async {
      final repository = _RecordingCommunityRepository();

      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            communityRepositoryProvider.overrideWithValue(repository),
          ],
          child: MaterialApp(
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            home: Builder(
              builder: (context) => Scaffold(
                body: TextButton(
                  onPressed: () => Navigator.push<void>(
                    context,
                    MaterialPageRoute(
                      builder: (_) => const CreatePrivateGameScreen(),
                    ),
                  ),
                  child: const Text('Open form'),
                ),
              ),
            ),
          ),
        ),
      );
      await tester.tap(find.text('Open form'));
      await tester.pumpAndSettle();

      expect(find.text('Room rules'), findsNothing);
      final payoutSummary = find.text(
        'The prize pool is calculated automatically from ticket sales and game rules.',
      );
      await tester.scrollUntilVisible(
        payoutSummary,
        300,
        scrollable: find.byType(Scrollable).first,
      );
      expect(payoutSummary, findsOneWidget);
      expect(find.textContaining('80.00%'), findsNothing);
      await tester.drag(find.byType(ListView), const Offset(0, 2000));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField).first, 'Family game');
      await tester.tap(find.text('Create game'));
      await tester.pumpAndSettle();

      expect(repository.creation, isNotNull);
      expect(repository.creation!['name'], 'Family game');
      expect(repository.creation!['ticketPrice'], 10.0);
      expect(repository.creation!['sessionCapacity'], 20);
      expect(repository.creation!['maxTicketsPerPlayer'], 5);
      expect(repository.creation!['winningPattern'], 'FULL_HOUSE');
      expect(repository.creation!['startMode'], 'MANUAL');
      expect(repository.creation!['scheduledStartAt'], isNull);
      expect(repository.creation!['accessMode'], 'SELECTED_PLAYERS');
    },
  );

  testWidgets('creator can preview the complete Big Z winning pattern', (
    tester,
  ) async {
    final semantics = tester.ensureSemantics();
    final repository = _RecordingCommunityRepository();

    await tester.pumpWidget(
      ProviderScope(
        overrides: [communityRepositoryProvider.overrideWithValue(repository)],
        child: MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Builder(
            builder: (context) => Scaffold(
              body: TextButton(
                onPressed: () => Navigator.push<void>(
                  context,
                  MaterialPageRoute(
                    builder: (_) => const CreatePrivateGameScreen(),
                  ),
                ),
                child: const Text('Open form'),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Open form'));
    await tester.pumpAndSettle();

    final patternDropdown = find.byKey(
      const ValueKey('private-winning-pattern'),
    );
    await tester.dragUntilVisible(
      patternDropdown,
      find.byType(ListView),
      const Offset(0, -300),
    );
    await tester.pumpAndSettle();
    final patternButton = tester.widget<DropdownButton<String>>(
      find.descendant(
        of: patternDropdown,
        matching: find.byType(DropdownButton<String>),
      ),
    );
    expect(patternButton.items!.map((item) => item.value).toList(), [
      'LINE',
      'TWO_LINES',
      'FOUR_CORNERS',
      'FULL_HOUSE',
      'X_SHAPE',
      'T_SHAPE',
      'L_SHAPE',
      'OUTER_FRAME',
      'POSTAGE_STAMP',
      'HORIZONTAL_LINE',
      'VERTICAL_LINE',
      'DIAGONAL_LINES',
      'BIG_H',
      'BIG_U',
      'BIG_Z',
      'SMALL_X',
      'SMALL_T',
      'SMALL_CROSS',
      'SQUARE',
      'RECTANGLE',
      'HALF_HOUSE',
      'NON_CROSSING_LINES',
      'LINE_TOUCHING_FREE',
      'LINE_NOT_TOUCHING_FREE',
      'CORNER_BALLS',
    ]);
    expect(
      patternButton.items!.map((item) => (item.child as Text).data).toList(),
      [
        'Line',
        'Two lines',
        'Four corners',
        'Full house',
        'X shape',
        'T shape',
        'L shape',
        'Outer frame',
        'Postage stamp',
        'Horizontal line',
        'Vertical line',
        'Diagonal lines',
        'Big H',
        'Big U',
        'Big Z',
        'Small X',
        'Small T',
        'Small cross',
        'Square',
        'Rectangle',
        'Half house',
        'Non-crossing lines',
        'Line touching free space',
        'Line not touching free space',
        'Corner balls',
      ],
    );
    await tester.tap(patternDropdown);
    await tester.pumpAndSettle();
    final bigZOption = find.text('Big Z');
    await tester.dragUntilVisible(
      bigZOption,
      find.byType(Scrollable).last,
      const Offset(0, -200),
    );
    await tester.tap(bigZOption.last);
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('preview-winning-pattern')));
    await tester.pumpAndSettle();

    final previewDialog = find.byKey(
      const ValueKey('private-pattern-preview-dialog'),
    );
    expect(previewDialog, findsOneWidget);
    expect(
      find.descendant(of: previewDialog, matching: find.byType(Text)),
      findsNothing,
    );
    expect(
      tester
          .getSemantics(
            find.byKey(const ValueKey('private-pattern-preview-semantics')),
          )
          .label,
      'Winning pattern preview for Big Z. '
      'Highlighted cells show one valid arrangement; the free center counts automatically.',
    );
    expect(repository.creation, isNull);

    final grid = find.byKey(const ValueKey('private-pattern-preview-grid'));
    final gridRect = tester.getRect(grid);
    final gridSize = tester.getSize(grid);
    expect(gridSize.height, closeTo(gridSize.width, 0.01));
    final bottomRightCell = find.byKey(
      const ValueKey('private-pattern-preview-cell-24'),
    );
    expect(
      tester.getRect(bottomRightCell).bottom,
      lessThanOrEqualTo(gridRect.bottom),
    );
    final colors = Theme.of(tester.element(grid)).colorScheme;
    for (final index in [
      0,
      1,
      2,
      3,
      4,
      8,
      12,
      16,
      20,
      21,
      22,
      23,
      24,
    ]) {
      final cell = tester.widget<Container>(
        find.byKey(ValueKey('private-pattern-preview-cell-$index')),
      );
      expect((cell.decoration! as BoxDecoration).color, colors.primary);
    }
    final unmarkedCell = tester.widget<Container>(
      find.byKey(const ValueKey('private-pattern-preview-cell-5')),
    );
    expect(
      (unmarkedCell.decoration! as BoxDecoration).color,
      colors.surfaceContainerHighest,
    );
    semantics.dispose();
  });

  testWidgets('private-game load failures never display raw backend details', (
    tester,
  ) async {
    final request = RequestOptions(path: '/api/v1/private-games');
    final repository = _FailingCommunityRepository(
      DioException(
        requestOptions: request,
        response: Response(
          requestOptions: request,
          statusCode: 500,
          data: {'message': 'SELECT secret_column FROM private_users'},
        ),
      ),
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [communityRepositoryProvider.overrideWithValue(repository)],
        child: MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: const PrivateGamesScreen(),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.textContaining('secret_column'), findsNothing);
    expect(find.textContaining('private_users'), findsNothing);
    expect(find.text('Try again'), findsOneWidget);
  });
}

class _FailingCommunityRepository extends CommunityRepository {
  _FailingCommunityRepository(this.error) : super(Dio());

  final DioException error;

  @override
  Future<List<PrivateGame>> privateGames() => Future.error(error);
}

class _RecordingCommunityRepository extends CommunityRepository {
  _RecordingCommunityRepository() : super(Dio());

  Map<String, Object?>? creation;

  @override
  Future<PrivateGamePolicy> privateGamePolicy() async =>
      const PrivateGamePolicy(
        winnerPayoutPercentage: 80,
        minimumPlatformFee: 5,
        minimumTicketPrice: 7.25,
      );

  @override
  Future<Map<String, dynamic>> create({
    required String name,
    required double ticketPrice,
    required int sessionCapacity,
    required int maxTicketsPerPlayer,
    required String winningPattern,
    required String startMode,
    required DateTime? scheduledStartAt,
    required String accessMode,
    required List<String> invitedPlayerPhoneNumbers,
    required String key,
  }) async {
    creation = {
      'name': name,
      'ticketPrice': ticketPrice,
      'sessionCapacity': sessionCapacity,
      'maxTicketsPerPlayer': maxTicketsPerPlayer,
      'winningPattern': winningPattern,
      'startMode': startMode,
      'scheduledStartAt': scheduledStartAt,
      'accessMode': accessMode,
      'invitedPlayerPhoneNumbers': invitedPlayerPhoneNumbers,
    };
    return {};
  }
}
