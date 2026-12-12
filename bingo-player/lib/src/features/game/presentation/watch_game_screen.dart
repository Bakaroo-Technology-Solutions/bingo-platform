import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/game/data/game_repository.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'live_call_panel.dart';

class WatchGameScreen extends ConsumerWidget {
  const WatchGameScreen({super.key, required this.session});

  final GameSession session;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final live = ref.watch(liveGameControllerProvider(session.id));
    final current = live.session ?? session;
    final localizations = AppLocalizations.of(context)!;
    final isTerminal =
        current.state.toUpperCase() == 'CLOSED' ||
        current.state.toUpperCase() == 'SETTLED';
    final winningPatterns = isTerminal
        ? ref.watch(spectatorWinningPatternsProvider(session.id))
        : null;
    final theme = Theme.of(context);
    final called = live.calledNumbers.toSet();
    final latest = live.draws.isEmpty ? null : live.draws.last.numberDrawn;
    return Scaffold(
      appBar: AppBar(title: Text(current.sessionName)),
      body: RefreshIndicator(
        onRefresh: () =>
            ref.read(liveGameControllerProvider(session.id).notifier).refresh(),
        child: ListView(
          physics: const AlwaysScrollableScrollPhysics(),
          padding: const EdgeInsets.all(16),
          children: [
            Row(
              children: [
                const Icon(Icons.visibility_outlined, size: 18),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    'Watching the game • ${current.state.replaceAll('_', ' ')}',
                    style: theme.textTheme.bodySmall,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            LiveCallPanel(
              draws: live.draws,
              soundEnabled: false,
              isLive: !isTerminal,
              connected:
                  live.connectionState == LiveGameConnectionState.connected,
              finished: isTerminal,
            ),
            if (live.apiError != null || live.errorMessage != null)
              const Padding(
                padding: EdgeInsets.symmetric(vertical: 8),
                child: Text('Unable to update the game. Pull down to retry.'),
              ),
            if (winningPatterns != null) ...[
              const SizedBox(height: 8),
              Text(
                localizations.spectatorWinningPatterns,
                style: theme.textTheme.titleSmall,
              ),
              const SizedBox(height: 4),
              winningPatterns.when(
                data: (patterns) => Text(
                  patterns.isEmpty
                      ? localizations.spectatorNoWinner
                      : patterns
                            .map((pattern) => pattern.replaceAll('_', ' '))
                            .join(' · '),
                  style: theme.textTheme.bodySmall,
                ),
                error: (error, stackTrace) => Text(
                  localizations.spectatorResultsUnavailable,
                  style: theme.textTheme.bodySmall,
                ),
                loading: () => const LinearProgressIndicator(),
              ),
            ],
            const SizedBox(height: 16),
            Row(
              children: [
                Expanded(
                  child: Text(
                    'Full game board',
                    style: theme.textTheme.titleMedium,
                  ),
                ),
                Text(
                  '${called.length} / 75',
                  style: theme.textTheme.labelLarge,
                ),
              ],
            ),
            const SizedBox(height: 8),
            Wrap(
              spacing: 16,
              runSpacing: 6,
              children: [
                _BoardLegend(
                  color: SpectatorNumberBoard.calledColor,
                  label: localizations.calledNumbersLabel,
                ),
                _BoardLegend(
                  color: SpectatorNumberBoard.latestColor,
                  label: localizations.currentNumber,
                ),
              ],
            ),
            const SizedBox(height: 12),
            SpectatorNumberBoard(calledNumbers: called, latestNumber: latest),
            if (current.configuredPatterns.isNotEmpty) ...[
              const SizedBox(height: 16),
              Text(
                localizations.gamePatterns,
                style: theme.textTheme.titleSmall,
              ),
              const SizedBox(height: 4),
              Text(
                current.configuredPatterns
                    .map((p) => p.replaceAll('_', ' '))
                    .join(' · '),
                style: theme.textTheme.bodySmall,
              ),
            ],
            if (current.configuredPrizes.isNotEmpty) ...[
              const SizedBox(height: 12),
              Text(localizations.prizeLabel, style: theme.textTheme.titleSmall),
              for (final prize in current.configuredPrizes)
                Text(
                  '${prize.prizeType.replaceAll('_', ' ')} · ${prize.amount} ${current.currency}',
                  style: theme.textTheme.bodySmall,
                ),
            ],
          ],
        ),
      ),
    );
  }
}

/// The shared 75-ball board, independent of any player's ticket or claim rights.
class SpectatorNumberBoard extends StatelessWidget {
  const SpectatorNumberBoard({
    super.key,
    required this.calledNumbers,
    this.latestNumber,
  });

  final Set<int> calledNumbers;
  final int? latestNumber;

  static const calledColor = Color(0xFF123B68);
  static const latestColor = Color(0xFFFFC857);
  static const uncalledColor = Color(0xFFFFFFFF);
  static const inkColor = Color(0xFF10243A);

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    return Table(
      key: const ValueKey('spectator-number-board'),
      defaultVerticalAlignment: TableCellVerticalAlignment.middle,
      children: [
        TableRow(
          children: [
            for (final letter in 'BINGO'.split(''))
              Padding(
                padding: const EdgeInsets.only(bottom: 6),
                child: Center(
                  child: Text(
                    letter,
                    style: Theme.of(context).textTheme.titleSmall,
                  ),
                ),
              ),
          ],
        ),
        for (var row = 0; row < 15; row++)
          TableRow(
            children: [
              for (var column = 0; column < 5; column++)
                _number(context, row + column * 15 + 1, localizations),
            ],
          ),
      ],
    );
  }

  Widget _number(
    BuildContext context,
    int number,
    AppLocalizations localizations,
  ) {
    final called = calledNumbers.contains(number);
    final latest = called && latestNumber == number;
    return Semantics(
      label:
          '${'BINGO'[(number - 1) ~/ 15]} $number${latest
              ? ', ${localizations.currentNumber}'
              : called
              ? ', ${localizations.calledNumbersLabel}'
              : ''}',
      selected: called,
      child: ExcludeSemantics(
        child: Container(
          key: ValueKey('spectator-number-$number'),
          constraints: const BoxConstraints(minHeight: 24),
          margin: const EdgeInsets.all(2),
          padding: const EdgeInsets.symmetric(vertical: 2),
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: latest
                ? latestColor
                : called
                ? calledColor
                : uncalledColor,
            borderRadius: BorderRadius.circular(6),
            border: Border.all(
              color: called ? calledColor : const Color(0xFFD5DEE9),
              width: latest ? 2 : 1,
            ),
          ),
          child: Text(
            '$number',
            style: Theme.of(context).textTheme.labelMedium?.copyWith(
              color: called && !latest ? Colors.white : inkColor,
              fontWeight: called ? FontWeight.w800 : FontWeight.w500,
            ),
          ),
        ),
      ),
    );
  }
}

class _BoardLegend extends StatelessWidget {
  const _BoardLegend({required this.color, required this.label});
  final Color color;
  final String label;

  @override
  Widget build(BuildContext context) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      Container(
        width: 10,
        height: 10,
        decoration: BoxDecoration(
          color: color,
          borderRadius: BorderRadius.circular(3),
        ),
      ),
      const SizedBox(width: 6),
      Text(label, style: Theme.of(context).textTheme.labelSmall),
    ],
  );
}
