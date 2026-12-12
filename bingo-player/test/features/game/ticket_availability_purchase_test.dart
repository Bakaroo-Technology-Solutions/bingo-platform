import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/game/presentation/ticket_availability_purchase.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

GameSession inventory(int available) => GameSession.fromJson({
  'id': 42,
  'state': 'OPEN',
  'sessionCapacity': 10,
  'ticketCount': 10 - available,
  'ticketPrice': 5,
  'currency': 'ETB',
});

Future<void> mount(
  WidgetTester tester, {
  required Future<GameSession> Function() loadSession,
  required Future<PurchaseFlowResult?> Function(int) purchase,
  required void Function(PurchaseFlowResult?) onDone,
}) async {
  await tester.pumpWidget(
    MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Builder(
        builder: (context) => Scaffold(
          body: TextButton(
            onPressed: () async => onDone(
              await purchaseAvailableTickets(
                context: context,
                requestedCount: 3,
                loadSession: loadSession,
                purchase: purchase,
              ),
            ),
            child: const Text('Buy'),
          ),
        ),
      ),
    ),
  );
  await tester.tap(find.text('Buy'));
  await tester.pumpAndSettle();
}

void main() {
  for (final accept in [true, false]) {
    testWidgets(
      '3 requested, 2 available: ${accept ? 'Yes buys 2' : 'No exits without buying'}',
      (tester) async {
        final purchases = <int>[];
        PurchaseFlowResult? outcome;
        var done = false;
        await mount(
          tester,
          loadSession: () async => inventory(2),
          purchase: (count) async {
            purchases.add(count);
            return PurchaseFlowResult(purchasedCount: count);
          },
          onDone: (result) {
            outcome = result;
            done = true;
          },
        );
        expect(purchases, isEmpty);
        expect(
          find.text('Only 2 tickets are available. Do you want to buy 2?'),
          findsOneWidget,
        );
        await tester.tap(
          find.byKey(
            ValueKey(
              accept ? 'accept-available-tickets' : 'decline-available-tickets',
            ),
          ),
        );
        await tester.pumpAndSettle();
        expect(done, isTrue);
        expect(purchases, accept ? [2] : isEmpty);
        expect(outcome?.purchasedCount, accept ? 2 : null);
        expect(find.byType(AlertDialog), findsNothing);
      },
    );
  }

  testWidgets('capacity race refreshes inventory and asks before retrying', (
    tester,
  ) async {
    var reads = 0;
    final purchases = <int>[];
    await mount(
      tester,
      loadSession: () async => inventory(reads++ == 0 ? 3 : 2),
      purchase: (count) async {
        purchases.add(count);
        return purchases.length == 1
            ? PurchaseFlowResult(
                purchasedCount: 0,
                error: ApiError(code: 'SESSION_CAPACITY_REACHED'),
              )
            : PurchaseFlowResult(purchasedCount: count);
      },
      onDone: (_) {},
    );
    expect(purchases, [3]);
    expect(find.text('Yes, buy 2'), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('accept-available-tickets')));
    await tester.pumpAndSettle();
    expect(purchases, [3, 2]);
  });

  testWidgets('zero availability does not offer a smaller purchase', (
    tester,
  ) async {
    var attempts = 0;
    PurchaseFlowResult? result;
    await mount(
      tester,
      loadSession: () async => inventory(0),
      purchase: (_) async {
        attempts++;
        return null;
      },
      onDone: (value) => result = value,
    );
    expect(attempts, 0);
    expect(result?.error?.code, 'SESSION_CAPACITY_REACHED');
    expect(find.byType(AlertDialog), findsNothing);
  });

  for (final partial in [false, true]) {
    testWidgets(
      '${partial ? 'partial' : 'uncertain'} purchase never retries with a different quantity',
      (tester) async {
        var attempts = 0;
        await mount(
          tester,
          loadSession: () async => inventory(3),
          purchase: (_) async {
            attempts++;
            return PurchaseFlowResult(
              purchasedCount: partial ? 1 : 0,
              error: ApiError(
                code: 'SESSION_CAPACITY_REACHED',
                outcomeUnknown: !partial,
              ),
            );
          },
          onDone: (_) {},
        );
        expect(attempts, 1);
        expect(find.byType(AlertDialog), findsNothing);
      },
    );
  }
}
