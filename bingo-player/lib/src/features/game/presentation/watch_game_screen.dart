import 'package:bingo_player/src/core/network/api_client.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'live_call_panel.dart';

final spectatorBoardProvider = FutureProvider.autoDispose
    .family<Map<String, dynamic>, ({int id, String state})>((ref, game) async {
      final response = await ref
          .watch(dioProvider)
          .get<Map<String, dynamic>>(
            '/api/v1/sessions/${game.id}/spectator-board',
          );
      return response.data!;
    });

class WatchGameScreen extends ConsumerWidget {
  const WatchGameScreen({super.key, required this.session});

  final GameSession session;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final live = ref.watch(liveGameControllerProvider(session.id));
    final current = live.session ?? session;
    final boardKey = (id: session.id, state: current.state);
    final board = ref.watch(spectatorBoardProvider(boardKey));
    return Scaffold(
      appBar: AppBar(title: Text(current.sessionName)),
      body: RefreshIndicator(
        onRefresh: () async {
          await ref
              .read(liveGameControllerProvider(session.id).notifier)
              .refresh();
          ref.invalidate(spectatorBoardProvider(boardKey));
        },
        child: ListView(
          physics: const AlwaysScrollableScrollPhysics(),
          padding: const EdgeInsets.all(16),
          children: [
            const Text(
              'Watching only • This ticket is not eligible for you to claim.',
            ),
            const SizedBox(height: 12),
            LiveCallPanel(
              draws: live.draws,
              soundEnabled: false,
              isLive: !live.isTerminalSession,
              connected:
                  live.connectionState == LiveGameConnectionState.connected,
              finished: live.isTerminalSession,
            ),
            if (live.apiError != null || live.errorMessage != null)
              const Text('Unable to update the game. Pull down to retry.'),
            const SizedBox(height: 16),
            board.when(
              loading: () => const Center(child: CircularProgressIndicator()),
              error: (_, _) => Column(
                children: [
                  const Text('Unable to load the spectator ticket.'),
                  TextButton(
                    onPressed: () =>
                        ref.invalidate(spectatorBoardProvider(boardKey)),
                    child: const Text('Retry'),
                  ),
                ],
              ),
              data: (data) {
                final grid = (data['grid'] as List)
                    .map((row) => (row as List).cast<int>())
                    .toList();
                final patterns = (data['winningPatterns'] as List)
                    .cast<String>();
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Text(
                      patterns.isEmpty ? 'Spectator ticket' : 'Winning ticket',
                      style: Theme.of(context).textTheme.titleLarge,
                    ),
                    if (patterns.isNotEmpty)
                      Text(
                        'Winning pattern: ${patterns.map((p) => p.replaceAll('_', ' ')).join(', ')}',
                      ),
                    if (live.isTerminalSession && patterns.isEmpty)
                      Text(
                        current.state == 'CANCELLED'
                            ? 'Game cancelled'
                            : 'Game finished • No winning pattern',
                      ),
                    if (grid.isEmpty) const Text('No tickets in this game.'),
                    if (grid.isNotEmpty) ...[
                      const SizedBox(height: 8),
                      Row(
                        children: [
                          for (final letter in 'BINGO'.split(''))
                            Expanded(child: Center(child: Text(letter))),
                        ],
                      ),
                      for (final row in grid)
                        Row(
                          children: [
                            for (final number in row)
                              Expanded(
                                child: AspectRatio(
                                  aspectRatio: 1,
                                  child: Container(
                                    margin: const EdgeInsets.all(2),
                                    alignment: Alignment.center,
                                    decoration: BoxDecoration(
                                      color:
                                          number == 0 ||
                                              live.calledNumbers.contains(
                                                number,
                                              )
                                          ? Theme.of(
                                              context,
                                            ).colorScheme.primaryContainer
                                          : Theme.of(context)
                                                .colorScheme
                                                .surfaceContainerHighest,
                                      borderRadius: BorderRadius.circular(8),
                                    ),
                                    child: Text(
                                      number == 0 ? 'FREE' : '$number',
                                    ),
                                  ),
                                ),
                              ),
                          ],
                        ),
                    ],
                  ],
                );
              },
            ),
          ],
        ),
      ),
    );
  }
}
