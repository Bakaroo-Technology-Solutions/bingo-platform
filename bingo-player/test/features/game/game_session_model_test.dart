import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('GameSession parses numeric boolean fields from the API', () {
    final session = GameSession.fromJson({
      'ticketSalesCloseOnSessionStart': 1.0,
      'allowMultipleWinnersPerPrize': 0.0,
      'drawPolicyVersion': 4,
      'drawIntervalSeconds': 12,
      'periodicPauseEnabled': 1,
      'callsBetweenPauses': 8,
      'periodicPauseIntervalSeconds': 25,
    });

    expect(session.ticketSalesCloseOnSessionStart, isTrue);
    expect(session.allowMultipleWinnersPerPrize, isFalse);
    expect(session.drawPolicyVersion, 4);
    expect(session.drawIntervalSeconds, 12);
    expect(session.periodicPauseEnabled, isTrue);
    expect(session.callsBetweenPauses, 8);
    expect(session.periodicPauseIntervalSeconds, 25);
  });
}
