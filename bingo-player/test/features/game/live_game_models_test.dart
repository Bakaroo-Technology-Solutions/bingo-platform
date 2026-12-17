import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('spectator board parses all winning tickets', () {
    final response = SpectatorBoardResponse.fromJson({
      'grid': [
        [1, 16, 31, 46, 61],
      ],
      'winningPatterns': ['LINE'],
      'winningTickets': [
        {
          'grid': [
            [2, 17, 32, 47, 62],
          ],
          'winningPatterns': ['LINE'],
        },
        {
          'grid': [
            [3, 18, 33, 48, 63],
          ],
          'winningPatterns': ['FULL_HOUSE'],
        },
      ],
    });

    expect(response.winningTickets, hasLength(2));
    expect(response.winningTickets.first.grid.first, [2, 17, 32, 47, 62]);
    expect(response.winningTickets.last.winningPatterns, ['FULL_HOUSE']);
  });

  test('spectator board supports the legacy single-ticket response', () {
    final response = SpectatorBoardResponse.fromJson({
      'grid': [
        [2, 17, 32, 47, 62],
      ],
      'winningPatterns': ['LINE'],
    });

    expect(response.winningTickets, hasLength(1));
    expect(response.winningTickets.single.grid.first, [2, 17, 32, 47, 62]);
    expect(response.winningTickets.single.winningPatterns, ['LINE']);
  });
}
