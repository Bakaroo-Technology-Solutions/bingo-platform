import 'dart:async';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/features/game/domain/ticket_ranking.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter/material.dart';

class GameRulesScreen extends StatelessWidget {
  const GameRulesScreen({super.key, required this.session});

  final GameSession session;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(title: Text(localizations.gameRules)),
      body: ResponsiveContent(
        child: ListView(
          key: const ValueKey('game-rules-scroll'),
          physics: const AlwaysScrollableScrollPhysics(),
          padding: const EdgeInsets.all(8),
          children: [
            Text(
              session.sessionName,
              style: Theme.of(context).textTheme.headlineSmall,
            ),
            const SizedBox(height: 12),
            _GameOverviewCard(session: session),
            const SizedBox(height: 12),
            SessionGamePatterns(session: session, showPrizeCap: false),
            const SizedBox(height: 12),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
              child: Text(
                localizations.gameRulesPrizeDisclaimer,
                textAlign: TextAlign.center,
                style: Theme.of(context).textTheme.bodySmall?.copyWith(
                  color: Theme.of(context).colorScheme.onSurfaceVariant,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _GameOverviewCard extends StatelessWidget {
  const _GameOverviewCard({required this.session});

  final GameSession session;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final hasPrizes = session.configuredPrizes.isNotEmpty;
    final maxPrizePool = session.configuredPrizes.fold<BigInt>(
      BigInt.zero,
      (total, prize) =>
          total + (parseAmountMinorUnits(prize.amount) ?? BigInt.zero),
    );
    final prizePoolText = hasPrizes
        ? formatCurrencyAmount(
            minorUnitsToAmount(maxPrizePool),
            session.currency,
            localizations.localeName,
            minimumFractionDigits: 2,
          )
        : '—';

    return SectionCard(
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
      child: Column(
        children: [
          Text(
            localizations.gameRulesMaximumPrizePool,
            style: theme.textTheme.bodySmall?.copyWith(
              color: colors.onSurfaceVariant,
            ),
          ),
          const SizedBox(height: 4),
          Text(
            prizePoolText,
            key: const ValueKey('game-rules-prize-pool'),
            textAlign: TextAlign.center,
            style: theme.textTheme.headlineMedium?.copyWith(
              color: colors.primary,
            ),
          ),
          const Divider(height: 20),
          _OverviewRow(
            icon: Icons.confirmation_number_outlined,
            label: localizations.gameRulesMaximumTicketsPerPlayer,
            value: session.maxTicketsPerPlayer?.toString() ?? '—',
          ),
          const Divider(height: 20),
          _OverviewRow(
            icon: Icons.schedule_outlined,
            label: localizations.gameRulesStartsIn,
            valueWidget: _GameStartCountdown(
              key: const ValueKey('game-starts-countdown'),
              startAt: session.scheduledStartAt,
            ),
          ),
        ],
      ),
    );
  }
}

class _OverviewRow extends StatelessWidget {
  const _OverviewRow({
    required this.icon,
    required this.label,
    this.value,
    this.valueWidget,
  }) : assert(value != null || valueWidget != null);

  final IconData icon;
  final String label;
  final String? value;
  final Widget? valueWidget;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return Row(
      children: [
        Icon(icon, size: 20, color: colors.onSurfaceVariant),
        const SizedBox(width: 10),
        Expanded(child: Text(label, style: theme.textTheme.bodyMedium)),
        valueWidget ??
            Text(
              value!,
              style: theme.textTheme.bodyMedium?.copyWith(
                fontWeight: FontWeight.w600,
              ),
            ),
      ],
    );
  }
}

class _GameStartCountdown extends StatefulWidget {
  const _GameStartCountdown({super.key, required this.startAt});

  final DateTime startAt;

  @override
  State<_GameStartCountdown> createState() => _GameStartCountdownState();
}

class _GameStartCountdownState extends State<_GameStartCountdown> {
  Timer? _timer;

  @override
  void initState() {
    super.initState();
    _timer = Timer.periodic(const Duration(seconds: 1), (_) {
      if (mounted) setState(() {});
    });
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Text(
    _formatCountdown(widget.startAt.difference(DateTime.now())),
    style: Theme.of(context).textTheme.titleMedium,
  );
}

String _formatCountdown(Duration remaining) {
  final seconds = remaining.inSeconds;
  if (seconds <= 0) return '00:00';

  final days = seconds ~/ Duration.secondsPerDay;
  final hours = (seconds ~/ Duration.secondsPerHour) % Duration.hoursPerDay;
  final minutes =
      (seconds ~/ Duration.secondsPerMinute) % Duration.minutesPerHour;
  final secondsPart = seconds % Duration.secondsPerMinute;
  final hh = hours.toString().padLeft(2, '0');
  final mm = minutes.toString().padLeft(2, '0');
  final ss = secondsPart.toString().padLeft(2, '0');
  if (days > 0) return '${days}d $hh:$mm:$ss';
  if (seconds >= Duration.secondsPerHour) return '$hh:$mm:$ss';
  return '${(seconds ~/ Duration.secondsPerMinute).toString().padLeft(2, '0')}:$ss';
}

class SessionGamePatterns extends StatelessWidget {
  const SessionGamePatterns({
    super.key,
    required this.session,
    this.showPrizeCap = true,
  });

  final GameSession session;
  final bool showPrizeCap;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final patterns = session.configuredPatterns.isNotEmpty
        ? session.configuredPatterns
        : session.configuredPrizes.map((prize) => prize.prizeType).toList();
    if (patterns.isEmpty) {
      return SectionCard(child: Text(localizations.ticketPatternsUnavailable));
    }

    return Column(
      children: [
        for (final pattern in patterns) ...[
          if (pattern != patterns.first) const SizedBox(height: 12),
          _GamePatternCard(
            session: session,
            pattern: pattern,
            localizations: localizations,
            showPrizeCap: showPrizeCap,
          ),
        ],
      ],
    );
  }
}

class _GamePatternCard extends StatelessWidget {
  const _GamePatternCard({
    required this.session,
    required this.pattern,
    required this.localizations,
    required this.showPrizeCap,
  });

  final GameSession session;
  final String pattern;
  final AppLocalizations localizations;
  final bool showPrizeCap;

  @override
  Widget build(BuildContext context) {
    BingoPrizeConfig? prize;
    for (final configuredPrize in session.configuredPrizes) {
      if (configuredPrize.prizeType == pattern) {
        prize = configuredPrize;
        break;
      }
    }
    final prizeAmount = prize == null
        ? null
        : formatCurrencyAmount(
            prize.amount,
            session.currency,
            localizations.localeName,
            minimumFractionDigits: 2,
          );
    final patternName = _patternName(localizations, pattern);
    final examples = TicketRanking.samplePatternExamples(pattern);
    final titleIsRepeated =
        session.sessionName.trim().toLowerCase() == patternName.toLowerCase();
    final theme = Theme.of(context);
    return SectionCard(
      key: ValueKey('game-rule-pattern-$pattern'),
      padding: const EdgeInsets.all(12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.center,
        children: [
          if (!titleIsRepeated) ...[
            Text(
              patternName,
              textAlign: TextAlign.center,
              style: theme.textTheme.titleLarge,
            ),
            if (showPrizeCap && prizeAmount != null) ...[
              const SizedBox(height: 4),
              Text(
                localizations.gameRulePrizeUpTo(prizeAmount),
                textAlign: TextAlign.center,
                style: theme.textTheme.bodyMedium?.copyWith(
                  color: theme.colorScheme.onSurfaceVariant,
                ),
              ),
            ],
          ],
          if (!titleIsRepeated || (showPrizeCap && prizeAmount != null))
            const SizedBox(height: 12),
          LayoutBuilder(
            builder: (context, constraints) {
              const spacing = 8.0;
              final gridSize = examples.length > 1
                  ? ((constraints.maxWidth - spacing) / 2)
                        .clamp(0.0, 200.0)
                        .toDouble()
                  : constraints.maxWidth.clamp(0.0, 200.0).toDouble();
              return Wrap(
                alignment: WrapAlignment.center,
                spacing: spacing,
                runSpacing: spacing,
                children: [
                  for (var index = 0; index < examples.length; index++)
                    _PatternSampleGrid(
                      pattern: pattern,
                      patternName: patternName,
                      cells: examples[index],
                      size: gridSize,
                      exampleIndex: index,
                      sampleLabel: localizations.gameRuleSampleWinningPattern,
                    ),
                ],
              );
            },
          ),
        ],
      ),
    );
  }
}

class _PatternSampleGrid extends StatelessWidget {
  const _PatternSampleGrid({
    required this.pattern,
    required this.patternName,
    required this.cells,
    required this.size,
    required this.exampleIndex,
    required this.sampleLabel,
  });

  final String pattern;
  final String patternName;
  final Set<(int, int)> cells;
  final double size;
  final int exampleIndex;
  final String sampleLabel;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final exampleSuffix = exampleIndex == 0
        ? ''
        : '-example-${exampleIndex + 1}';
    return Semantics(
      key: ValueKey('game-rule-sample-$pattern$exampleSuffix'),
      label: '$sampleLabel ${exampleIndex + 1}: $patternName',
      child: ExcludeSemantics(
        child: SizedBox(
          width: size,
          height: size,
          child: Column(
            children: [
              for (var row = 0; row < 5; row++)
                Expanded(
                  child: Row(
                    children: [
                      for (var column = 0; column < 5; column++)
                        Expanded(
                          child: Padding(
                            padding: const EdgeInsets.all(2),
                            child: Container(
                              key: ValueKey(
                                'game-rule-sample-$pattern$exampleSuffix-$row-$column',
                              ),
                              alignment: Alignment.center,
                              decoration: BoxDecoration(
                                color: cells.contains((row, column))
                                    ? colors.primary
                                    : colors.surfaceContainerHighest,
                                borderRadius: BorderRadius.circular(4),
                              ),
                              child: row == 2 && column == 2
                                  ? Text(
                                      'FREE',
                                      style: Theme.of(context)
                                          .textTheme
                                          .labelSmall
                                          ?.copyWith(
                                            color: cells.contains((row, column))
                                                ? colors.onPrimary
                                                : colors.onSurfaceVariant,
                                            fontSize: 9,
                                          ),
                                    )
                                  : null,
                            ),
                          ),
                        ),
                    ],
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

String _patternName(AppLocalizations localizations, String pattern) =>
    switch (pattern) {
      'LINE' || 'LINE_ANYWHERE' => localizations.gameRulesSingleLine,
      'TWO_LINES' => localizations.patternTwoLines,
      'FULL_HOUSE' => localizations.patternFullHouse,
      'FOUR_CORNERS' => localizations.patternFourCorners,
      'POSTAGE_STAMP' => localizations.patternPostageStamp,
      'X_SHAPE' => localizations.patternXShape,
      'T_SHAPE' => localizations.patternTShape,
      'L_SHAPE' => localizations.patternLShape,
      'OUTER_FRAME' => localizations.patternOuterFrame,
      'HORIZONTAL_LINE' => localizations.patternHorizontalLine,
      'VERTICAL_LINE' => localizations.patternVerticalLine,
      'DIAGONAL_LINES' => localizations.patternDiagonalLines,
      'BIG_H' => localizations.patternBigH,
      'BIG_U' => localizations.patternBigU,
      'BIG_Z' => localizations.patternBigZ,
      'SMALL_X' => localizations.patternSmallX,
      'SMALL_T' => localizations.patternSmallT,
      'SMALL_CROSS' => localizations.patternSmallCross,
      'SQUARE' => localizations.patternSquare,
      'RECTANGLE' => localizations.patternRectangle,
      'HALF_HOUSE' => localizations.patternHalfHouse,
      'NON_CROSSING_LINES' => localizations.patternNonCrossingLines,
      'LINE_TOUCHING_FREE' => localizations.patternLineTouchingFree,
      'LINE_NOT_TOUCHING_FREE' => localizations.patternLineNotTouchingFree,
      'CORNER_BALLS' => localizations.patternCornerBalls,
      _ => _fallbackPatternName(pattern),
    };

String _fallbackPatternName(String pattern) => pattern
    .split('_')
    .map(
      (word) =>
          word.isEmpty ? word : '${word[0]}${word.substring(1).toLowerCase()}',
    )
    .join(' ');
