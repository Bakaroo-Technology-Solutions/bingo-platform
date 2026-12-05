import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('GameSession parses numeric boolean fields from the API', () {
    final session = GameSession.fromJson({
      'ticketSalesCloseOnSessionStart': 1.0,
      'allowMultipleWinnersPerPrize': 0.0,
    });

    expect(session.ticketSalesCloseOnSessionStart, isTrue);
    expect(session.allowMultipleWinnersPerPrize, isFalse);
  });
}
