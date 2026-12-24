import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/game/data/game_repository.dart';
import 'package:bingo_player/src/features/game/presentation/bingo_number_board.dart';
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
              winningPatterns: current.configuredPatterns,
              drawIntervalSeconds: current.startedAt == null
                  ? null
                  : current.drawIntervalSeconds,
              periodicPauseEnabled: current.periodicPauseEnabled,
              callsBetweenPauses: current.callsBetweenPauses,
              periodicPauseIntervalSeconds: current.periodicPauseIntervalSeconds,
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
                    localizations.fullGameBoardTitle,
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
                  colors: BingoNumberBoard.columnColors,
                  label: localizations.calledNumbersLabel,
                ),
                _BoardLegend(
                  colors: [BingoNumberBoard.latestColor],
                  label: localizations.currentNumber,
                  outlined: true,
                ),
              ],
            ),
            const SizedBox(height: 12),
            BingoNumberBoard(calledNumbers: called, latestNumber: latest),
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
                  '${prize.prizeType.replaceAll('_', ' ')} · ${formatCurrencyAmount(prize.amount, current.currency, localizations.localeName)}',
                  style: theme.textTheme.bodySmall,
                ),
            ],
          ],
        ),
      ),
    );
  }
}

class _BoardLegend extends StatelessWidget {
  const _BoardLegend({
    required this.colors,
    required this.label,
    this.outlined = false,
  });

  final List<Color> colors;
  final String label;
  final bool outlined;

  @override
  Widget build(BuildContext context) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      Row(
        children: [
          for (final color in colors)
            Container(
              width: colors.length == 1 ? 10 : 6,
              height: 10,
              decoration: BoxDecoration(
                color: outlined ? null : color,
                border: outlined ? Border.all(color: color, width: 2) : null,
                borderRadius: BorderRadius.circular(3),
              ),
            ),
        ],
      ),
      const SizedBox(width: 6),
      Text(label, style: Theme.of(context).textTheme.labelSmall),
    ],
  );
}
