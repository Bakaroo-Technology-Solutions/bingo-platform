import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/game/presentation/ticket_availability_purchase.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

GameSession inventory(
  int available, {
  String state = 'OPEN',
  num price = 5,
  String currency = 'ETB',
  DateTime? cutoff,
}) => GameSession.fromJson({
  'id': 42,
  'state': state,
  'sessionCapacity': 10,
  'ticketCount': 10 - available,
  'ticketPrice': price,
  'currency': currency,
  if (cutoff != null) 'ticketSalesCutoffAt': cutoff.toIso8601String(),
});

Future<void> mount(
  WidgetTester tester, {
  required Future<GameSession> Function() loadSession,
  required Future<PurchaseFlowResult?> Function(int, GameSession) purchase,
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
                initialSession: inventory(3),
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
          purchase: (count, _) async {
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
      purchase: (count, _) async {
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
      purchase: (_, _) async {
        attempts++;
        return null;
      },
      onDone: (value) => result = value,
    );
    expect(attempts, 0);
    expect(result?.error?.code, 'SESSION_CAPACITY_REACHED');
    expect(result?.remainingCount, 3);
    expect(result?.currency, 'ETB');
    expect(find.byType(AlertDialog), findsNothing);
  });

  testWidgets('refresh failure preserves attempted quantity and currency', (
    tester,
  ) async {
    PurchaseFlowResult? result;
    await mount(
      tester,
      loadSession: () => Future.error(ApiError(code: 'UNAVAILABLE')),
      purchase: (_, _) async => null,
      onDone: (value) => result = value,
    );

    expect(result?.remainingCount, 3);
    expect(result?.currency, 'ETB');
    expect(result?.error?.code, 'UNAVAILABLE');
  });

  testWidgets(
    'closed session blocks the purchase before availability prompts',
    (tester) async {
      var attempts = 0;
      PurchaseFlowResult? result;
      await mount(
        tester,
        loadSession: () async => inventory(1, state: 'CLOSED'),
        purchase: (_, _) async {
          attempts++;
          return null;
        },
        onDone: (value) => result = value,
      );

      expect(attempts, 0);
      expect(result?.error?.code, 'SESSION_CLOSED');
      expect(result?.remainingCount, 3);
      expect(find.byType(AlertDialog), findsNothing);
    },
  );

  testWidgets('sales cutoff blocks purchase before availability prompts', (
    tester,
  ) async {
    var attempts = 0;
    PurchaseFlowResult? result;
    await mount(
      tester,
      loadSession: () async => inventory(
        1,
        cutoff: DateTime.now().toUtc().subtract(const Duration(seconds: 1)),
      ),
      purchase: (_, _) async {
        attempts++;
        return null;
      },
      onDone: (value) => result = value,
    );

    expect(attempts, 0);
    expect(result?.error?.code, 'SESSION_SALES_CUTOFF_REACHED');
    expect(result?.remainingCount, 3);
    expect(find.byType(AlertDialog), findsNothing);
  });

  testWidgets('changed price is shown and reconfirmed before purchase', (
    tester,
  ) async {
    GameSession? purchaseQuote;
    await mount(
      tester,
      loadSession: () async => inventory(3, price: 7),
      purchase: (count, quote) async {
        expect(count, 3);
        purchaseQuote = quote;
        return PurchaseFlowResult(purchasedCount: count);
      },
      onDone: (_) {},
    );

    expect(
      find.text(
        'The ticket price or currency changed. Review the updated total before confirming.',
      ),
      findsOneWidget,
    );
    expect(find.text('Total: 21.00 ETB'), findsOneWidget);
    expect(purchaseQuote, isNull);
    await tester.tap(find.byKey(const ValueKey('accept-available-tickets')));
    await tester.pumpAndSettle();
    expect(purchaseQuote?.ticketPrice, 7);
    expect(purchaseQuote?.currency, 'ETB');
  });

  testWidgets('changed currency is shown and reconfirmed before purchase', (
    tester,
  ) async {
    GameSession? purchaseQuote;
    await mount(
      tester,
      loadSession: () async => inventory(3, currency: 'USD'),
      purchase: (_, quote) async {
        purchaseQuote = quote;
        return const PurchaseFlowResult(purchasedCount: 3);
      },
      onDone: (_) {},
    );

    expect(find.text('Total: 15.00 USD'), findsOneWidget);
    expect(purchaseQuote, isNull);
    await tester.tap(find.byKey(const ValueKey('accept-available-tickets')));
    await tester.pumpAndSettle();
    expect(purchaseQuote?.currency, 'USD');
  });

  for (final partial in [false, true]) {
    testWidgets(
      '${partial ? 'partial' : 'uncertain'} purchase never retries with a different quantity',
      (tester) async {
        var attempts = 0;
        await mount(
          tester,
          loadSession: () async => inventory(3),
          purchase: (_, _) async {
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
