import 'dart:async';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/game/presentation/bingo_number_board.dart';
import 'package:bingo_player/src/core/platform/player_notifications.dart';
import 'package:flutter/material.dart';

/// Keeps the ticket's position independent of the number of calls received.
class LiveCallPanel extends StatefulWidget {
  const LiveCallPanel({
    super.key,
    required this.draws,
    required this.isLive,
    required this.connected,
    required this.finished,
    this.drawCount,
    this.winningPatterns = const [],
    this.completed = false,
    this.isWinner = false,
    this.onShowWinner,
    this.soundEnabled = false,
    this.notificationsEnabled = false,
    this.notificationMode = 'my_card',
    this.ticketNumbers = const {},
    this.missedCallCount = 0,
    this.eligibleWinCount = 0,
    this.onMarkMissedCalls,
    this.drawIntervalSeconds,
    this.periodicPauseEnabled = false,
    this.callsBetweenPauses,
    this.periodicPauseIntervalSeconds,
    this.claimDeadline,
  });

  final List<LiveDrawEvent> draws;
  final bool isLive;
  final bool connected;
  final bool finished;
  final int? drawCount;
  final List<String> winningPatterns;
  final bool completed;
  final bool isWinner;
  final VoidCallback? onShowWinner;
  final bool soundEnabled;
  final bool notificationsEnabled;
  final String notificationMode;
  final Set<int> ticketNumbers;
  final int missedCallCount;
  final int eligibleWinCount;
  final VoidCallback? onMarkMissedCalls;
  final int? drawIntervalSeconds;
  final bool periodicPauseEnabled;
  final int? callsBetweenPauses;
  final int? periodicPauseIntervalSeconds;
  final DateTime? claimDeadline;

  @override
  State<LiveCallPanel> createState() => _LiveCallPanelState();
}

class _LiveCallPanelState extends State<LiveCallPanel> {
  Timer? _claimCountdownTimer;

  @override
  void initState() {
    super.initState();
    _syncClaimCountdownTimer();
  }

  @override
  void didUpdateWidget(covariant LiveCallPanel oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.claimDeadline != widget.claimDeadline) {
      _syncClaimCountdownTimer();
    }
    final oldSequence = oldWidget.draws.isEmpty
        ? 0
        : oldWidget.draws.last.sequenceNo;
    final newSequence = widget.draws.isEmpty ? 0 : widget.draws.last.sequenceNo;
    final isNewLiveCall =
        newSequence > oldSequence &&
        oldWidget.isLive &&
        oldWidget.connected &&
        widget.isLive &&
        widget.connected;
    final isNewEligibleWin =
        widget.eligibleWinCount > oldWidget.eligibleWinCount &&
        oldWidget.isLive &&
        oldWidget.connected &&
        widget.isLive &&
        widget.connected;
    if (widget.soundEnabled && (isNewLiveCall || isNewEligibleWin)) {
      unawaited(PlayerNotifications.playSound(win: isNewEligibleWin));
    }
    final notifyForCall = switch (widget.notificationMode) {
      'every_call' => isNewLiveCall,
      'my_card' =>
        isNewLiveCall &&
            widget.ticketNumbers.contains(widget.draws.last.numberDrawn),
      'win' => isNewEligibleWin && widget.draws.isNotEmpty,
      _ => false,
    };
    if (widget.notificationsEnabled &&
        widget.isLive &&
        widget.connected &&
        notifyForCall) {
      unawaited(
        PlayerNotifications.show(
          title: AppLocalizations.of(context)!.liveGameTitle,
          body: widget.notificationMode == 'win'
              ? AppLocalizations.of(context)!.winningNotificationAlert
              : AppLocalizations.of(
                  context,
                )!.newCalledNumberAlert(widget.draws.last.numberDrawn),
          id: widget.notificationMode == 'win'
              ? 7002
              : widget.draws.isEmpty
              ? 7003
              : widget.draws.last.sequenceNo,
        ),
      );
    }
  }

  @override
  void dispose() {
    _claimCountdownTimer?.cancel();
    super.dispose();
  }

  void _syncClaimCountdownTimer() {
    _claimCountdownTimer?.cancel();
    final deadline = widget.claimDeadline;
    if (deadline == null || !deadline.isAfter(DateTime.now())) return;
    _claimCountdownTimer = Timer.periodic(const Duration(seconds: 1), (_) {
      if (!mounted) return;
      setState(() {});
      if (!deadline.isAfter(DateTime.now())) {
        _claimCountdownTimer?.cancel();
        _claimCountdownTimer = null;
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    final colors = Theme.of(context).colorScheme;
    final latest = widget.draws.isEmpty ? null : widget.draws.last;
    final drawCount = widget.drawCount ?? widget.draws.length;
    final deadline = widget.claimDeadline;
    final remainingMilliseconds =
        deadline?.difference(DateTime.now()).inMilliseconds ?? 0;
    final claimSecondsRemaining = remainingMilliseconds <= 0
        ? 0
        : (remainingMilliseconds + 999) ~/ 1000;
    final winningPatternText = widget.winningPatterns
        .map((pattern) => _livePatternLabel(l, pattern))
        .where((pattern) => pattern.isNotEmpty)
        .join(' · ');
    final currentBallColor = latest == null
        ? BingoGamePalette.green
        : BingoNumberBoard.columnColors[(latest.numberDrawn - 1) ~/ 15];
    final currentBallTextColor = latest == null
        ? Colors.white
        : currentBallColor.computeLuminance() > 0.179
        ? Colors.black
        : Colors.white;
    final currentCallAreaHeight =
        84 * MediaQuery.textScalerOf(context).scale(1).clamp(1.0, 2.0);
    if (claimSecondsRemaining > 0) {
      return Column(
        key: const ValueKey('live-call-panel'),
        children: [
          ConstrainedBox(
            key: const ValueKey('current-call-area'),
            constraints: BoxConstraints(minHeight: currentCallAreaHeight),
            child: SectionCard(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
              child: Semantics(
                liveRegion: true,
                label: l.bingoClaimWindowTimeLeft,
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Text(
                      l.bingoClaimWindowTimeLeft,
                      style: Theme.of(context).textTheme.labelMedium?.copyWith(
                        color: colors.onSurfaceVariant,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    Text(
                      _formatClaimCountdown(claimSecondsRemaining),
                      key: const ValueKey('bingo-claim-countdown'),
                      style: Theme.of(context).textTheme.titleLarge?.copyWith(
                        color: colors.primary,
                        fontWeight: FontWeight.w900,
                        height: 1.1,
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ],
      );
    }

    if (widget.completed) {
      return Column(
        key: const ValueKey('live-call-panel'),
        children: [
          ConstrainedBox(
            key: const ValueKey('current-call-area'),
            constraints: const BoxConstraints(minHeight: 64),
            child: SectionCard(
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 4),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Expanded(
                    child: Text(
                      l.liveConnectionFinished,
                      key: const ValueKey('call-timing'),
                      style: Theme.of(context).textTheme.labelLarge?.copyWith(
                        color: colors.onSurfaceVariant,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ),
                  if (widget.isWinner)
                    Icon(
                      Icons.emoji_events_rounded,
                      key: const ValueKey('completed-winner-trophy'),
                      color: Theme.of(context).brightness == Brightness.light
                          ? BingoGamePalette.orangeDark
                          : BingoGamePalette.latest,
                      semanticLabel: l.winnerLabel,
                    ),
                  const SizedBox(width: 8),
                  TextButton(
                    key: const ValueKey('completed-winner-link'),
                    onPressed: widget.onShowWinner,
                    child: Text(l.winnerLabel),
                  ),
                ],
              ),
            ),
          ),
        ],
      );
    }

    return Column(
      key: const ValueKey('live-call-panel'),
      children: [
        SizedBox(
          key: const ValueKey('current-call-area'),
          height: currentCallAreaHeight,
          child: SectionCard(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
            child: Center(
              child: Semantics(
                liveRegion: true,
                label: latest == null
                    ? l.waitingForFirstCall
                    : '${l.currentNumber}: ${bingoLetter(latest.numberDrawn)} ${latest.numberDrawn}, ${l.drawCountLabel} $drawCount/75',
                child: ExcludeSemantics(
                  child: Row(
                    children: [
                      AnimatedSwitcher(
                        duration: MediaQuery.disableAnimationsOf(context)
                            ? Duration.zero
                            : const Duration(milliseconds: 320),
                        transitionBuilder: (child, animation) {
                          final scale = Tween<double>(begin: .72, end: 1)
                              .animate(
                                CurvedAnimation(
                                  parent: animation,
                                  curve: Curves.elasticOut,
                                ),
                              );
                          return FadeTransition(
                            opacity: animation,
                            child: ScaleTransition(scale: scale, child: child),
                          );
                        },
                        child: KeyedSubtree(
                          key: ValueKey(latest?.sequenceNo),
                          child: CircleAvatar(
                            key: const ValueKey('current-call-number-ball'),
                            radius: 30,
                            backgroundColor: currentBallColor,
                            foregroundColor: currentBallTextColor,
                            child: FittedBox(
                              child: latest == null
                                  ? Text(
                                      '—',
                                      style: TextStyle(
                                        color: currentBallTextColor,
                                        fontSize: 26,
                                        fontWeight: FontWeight.w800,
                                      ),
                                    )
                                  : Column(
                                      mainAxisSize: MainAxisSize.min,
                                      children: [
                                        Text(
                                          bingoLetter(latest.numberDrawn),
                                          style: TextStyle(
                                            color: currentBallTextColor,
                                            fontSize: 20,
                                            height: 1,
                                            fontWeight: FontWeight.w900,
                                          ),
                                        ),
                                        Text(
                                          '${latest.numberDrawn}',
                                          key: const ValueKey(
                                            'current-call-number',
                                          ),
                                          style: TextStyle(
                                            color: currentBallTextColor,
                                            fontSize: 30,
                                            height: 1,
                                            fontWeight: FontWeight.w900,
                                          ),
                                        ),
                                      ],
                                    ),
                            ),
                          ),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: Row(
                          children: [
                            if (winningPatternText.isNotEmpty)
                              Expanded(
                                flex: 2,
                                child: Padding(
                                  padding: const EdgeInsets.symmetric(
                                    horizontal: 4,
                                  ),
                                  child: Text(
                                    winningPatternText,
                                    key: const ValueKey(
                                      'current-call-winning-pattern',
                                    ),
                                    maxLines: 2,
                                    overflow: TextOverflow.ellipsis,
                                    textAlign: TextAlign.center,
                                    style: Theme.of(context)
                                        .textTheme
                                        .labelLarge
                                        ?.copyWith(
                                          color:
                                              Theme.of(context).brightness ==
                                                  Brightness.dark
                                              ? BingoGamePalette.greenLight
                                              : BingoGamePalette.green,
                                          fontWeight: FontWeight.w800,
                                        ),
                                  ),
                                ),
                              )
                            else
                              const Spacer(),
                            Flexible(
                              child: Align(
                                alignment: Alignment.centerRight,
                                child: FittedBox(
                                  fit: BoxFit.scaleDown,
                                  child: Semantics(
                                    label: '${l.drawCountLabel}: $drawCount/75',
                                    child: Text(
                                      '$drawCount/75',
                                      key: const ValueKey(
                                        'current-call-draw-count',
                                      ),
                                      maxLines: 1,
                                      style: Theme.of(context)
                                          .textTheme
                                          .titleLarge
                                          ?.copyWith(
                                            color:
                                                Theme.of(context).brightness ==
                                                    Brightness.dark
                                                ? BingoGamePalette.blueLight
                                                : BingoGamePalette.blue,
                                            fontSize: 24,
                                            fontWeight: FontWeight.w800,
                                          ),
                                    ),
                                  ),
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
            ),
          ),
        ),
        if (widget.missedCallCount > 0)
          Padding(
            padding: const EdgeInsets.only(top: 6),
            child: Row(
              children: [
                const Icon(Icons.notification_important_outlined, size: 18),
                const SizedBox(width: 6),
                Expanded(
                  child: Text(l.missedCallCount(widget.missedCallCount)),
                ),
                TextButton(
                  onPressed: widget.onMarkMissedCalls,
                  child: Text(l.markCalledNumbers),
                ),
              ],
            ),
          ),
      ],
    );
  }
}

String _formatClaimCountdown(int seconds) {
  final safeSeconds = seconds.clamp(0, 86400);
  final hours = safeSeconds ~/ 3600;
  final minutes = (safeSeconds % 3600) ~/ 60;
  final remainder = safeSeconds % 60;
  String twoDigits(int value) => value.toString().padLeft(2, '0');
  return hours > 0
      ? '${twoDigits(hours)}:${twoDigits(minutes)}:${twoDigits(remainder)}'
      : '${twoDigits(minutes)}:${twoDigits(remainder)}';
}

String _livePatternLabel(AppLocalizations l, String pattern) =>
    switch (pattern) {
      'LINE' || 'LINE_ANYWHERE' => l.patternLine,
      'TWO_LINES' => l.patternTwoLines,
      'FOUR_CORNERS' => l.patternFourCorners,
      'FULL_HOUSE' => l.patternFullHouse,
      'X_SHAPE' => l.patternXShape,
      'T_SHAPE' => l.patternTShape,
      'L_SHAPE' => l.patternLShape,
      'OUTER_FRAME' => l.patternOuterFrame,
      'POSTAGE_STAMP' => l.patternPostageStamp,
      'HORIZONTAL_LINE' => l.patternHorizontalLine,
      'VERTICAL_LINE' => l.patternVerticalLine,
      'DIAGONAL_LINES' => l.patternDiagonalLines,
      'BIG_H' => l.patternBigH,
      'BIG_U' => l.patternBigU,
      'BIG_Z' => l.patternBigZ,
      'SMALL_X' => l.patternSmallX,
      'SMALL_T' => l.patternSmallT,
      'SMALL_CROSS' => l.patternSmallCross,
      'SQUARE' => l.patternSquare,
      'RECTANGLE' => l.patternRectangle,
      'HALF_HOUSE' => l.patternHalfHouse,
      'NON_CROSSING_LINES' => l.patternNonCrossingLines,
      'LINE_TOUCHING_FREE' => l.patternLineTouchingFree,
      'LINE_NOT_TOUCHING_FREE' => l.patternLineNotTouchingFree,
      'CORNER_BALLS' => l.patternCornerBalls,
      _ => pattern.replaceAll('_', ' '),
    };

String bingoLetter(int number) =>
    const ['B', 'I', 'N', 'G', 'O'][((number - 1) ~/ 15).clamp(0, 4)];
