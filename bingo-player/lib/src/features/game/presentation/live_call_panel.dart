import 'dart:async';
import 'dart:math' as math;

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/features/game/presentation/bingo_number_board.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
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
    this.soundEnabled = false,
    this.notificationsEnabled = false,
    this.notificationMode = 'my_card',
    this.ticketNumbers = const {},
    this.missedCallCount = 0,
    this.eligibleWinCount = 0,
    this.onMarkMissedCalls,
  });

  final List<LiveDrawEvent> draws;
  final bool isLive;
  final bool connected;
  final bool finished;
  final bool soundEnabled;
  final bool notificationsEnabled;
  final String notificationMode;
  final Set<int> ticketNumbers;
  final int missedCallCount;
  final int eligibleWinCount;
  final VoidCallback? onMarkMissedCalls;

  @override
  State<LiveCallPanel> createState() => _LiveCallPanelState();
}

class _LiveCallPanelState extends State<LiveCallPanel> {
  @override
  void didUpdateWidget(covariant LiveCallPanel oldWidget) {
    super.didUpdateWidget(oldWidget);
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
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    final colors = Theme.of(context).colorScheme;
    final latest = widget.draws.isEmpty ? null : widget.draws.last;
    final recentCalls = widget.draws.reversed.take(5).toList(growable: false);
    final scale = math.max(
      1.0,
      MediaQuery.textScalerOf(context).scale(14) / 14,
    );
    final timing = widget.finished
        ? l.liveConnectionFinished
        : !widget.connected
        ? l.liveConnectionReconnecting
        : !widget.isLive
        ? l.liveConnectionPaused
        : latest == null
        ? l.waitingForFirstCall
        : l.waitingForNextCall;

    return Column(
      key: const ValueKey('live-call-panel'),
      children: [
        SizedBox(
          key: const ValueKey('current-call-area'),
          height: 96 + (scale - 1) * 150,
          child: SectionCard(
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
            child: Row(
              children: [
                Semantics(
                  liveRegion: true,
                  label: latest == null
                      ? l.waitingForFirstCall
                      : '${l.currentNumber}: ${bingoLetter(latest.numberDrawn)} ${latest.numberDrawn}',
                  child: ExcludeSemantics(
                    child: AnimatedSwitcher(
                      duration: MediaQuery.disableAnimationsOf(context)
                          ? Duration.zero
                          : const Duration(milliseconds: 320),
                      transitionBuilder: (child, animation) {
                        final scale = Tween<double>(begin: .72, end: 1).animate(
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
                          radius: 40,
                          backgroundColor: BingoGamePalette.orange,
                          foregroundColor: BingoGamePalette.ink,
                          child: FittedBox(
                            child: latest == null
                                ? const Text(
                                    '—',
                                    style: TextStyle(fontSize: 28),
                                  )
                                : Column(
                                    mainAxisSize: MainAxisSize.min,
                                    children: [
                                      Text(
                                        bingoLetter(latest.numberDrawn),
                                        style: Theme.of(context)
                                            .textTheme
                                            .labelMedium
                                            ?.copyWith(
                                              color: BingoGamePalette.ink,
                                              fontWeight: FontWeight.w800,
                                            ),
                                      ),
                                      Text(
                                        '${latest.numberDrawn}',
                                        key: const ValueKey(
                                          'current-call-number',
                                        ),
                                        style: Theme.of(context)
                                            .textTheme
                                            .headlineLarge
                                            ?.copyWith(
                                              color: BingoGamePalette.ink,
                                              fontSize: 34,
                                              fontWeight: FontWeight.w900,
                                            ),
                                      ),
                                    ],
                                  ),
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
                const SizedBox(width: 16),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      Text(
                        l.currentNumber,
                        style: Theme.of(context).textTheme.labelSmall?.copyWith(
                          color: colors.onSurfaceVariant,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      const SizedBox(height: 1),
                      Text(
                        timing,
                        key: const ValueKey('call-timing'),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: Theme.of(context).textTheme.labelSmall,
                      ),
                      if (recentCalls.isNotEmpty) ...[
                        const SizedBox(height: 3),
                        Tooltip(
                          message: l.calledNumbersLabel,
                          child: Row(
                            children: [
                              for (final draw in recentCalls)
                                Padding(
                                  padding: const EdgeInsetsDirectional.only(
                                    end: 3,
                                  ),
                                  child: _RecentCallBall(
                                    key: ValueKey(
                                      'recent-call-${draw.sequenceNo}',
                                    ),
                                    number: draw.numberDrawn,
                                    isLatest:
                                        draw.sequenceNo == latest?.sequenceNo,
                                  ),
                                ),
                            ],
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
              ],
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

class _RecentCallBall extends StatelessWidget {
  const _RecentCallBall({
    super.key,
    required this.number,
    required this.isLatest,
  });

  final int number;
  final bool isLatest;

  @override
  Widget build(BuildContext context) {
    final color = isLatest
        ? BingoGamePalette.orange
        : BingoNumberBoard.columnColors[(number - 1) ~/ 15];
    final foreground = color.computeLuminance() > 0.179
        ? Colors.black
        : Colors.white;

    return Semantics(
      label: '${bingoLetter(number)} $number',
      child: ExcludeSemantics(
        child: Container(
          width: 23,
          height: 20,
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: color,
            borderRadius: BorderRadius.circular(7),
            border: isLatest
                ? Border.all(color: BingoGamePalette.ink, width: 1.5)
                : null,
          ),
          child: Text(
            '$number',
            style: Theme.of(context).textTheme.labelSmall?.copyWith(
              color: foreground,
              fontSize: 10,
              fontWeight: FontWeight.w800,
            ),
          ),
        ),
      ),
    );
  }
}

String bingoLetter(int number) =>
    const ['B', 'I', 'N', 'G', 'O'][((number - 1) ~/ 15).clamp(0, 4)];
