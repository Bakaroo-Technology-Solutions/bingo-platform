import 'dart:async';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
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
  });

  final List<LiveDrawEvent> draws;
  final bool isLive;
  final bool connected;
  final bool finished;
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
    final timing = widget.finished
        ? l.liveConnectionFinished
        : !widget.connected
        ? l.liveConnectionReconnecting
        : !widget.isLive
        ? l.liveConnectionPaused
        : latest == null
        ? l.waitingForFirstCall
        : l.waitingForNextCall;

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
          height: 96,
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
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.center,
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      Flexible(
                        child: Text(
                          l.currentNumber,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: Theme.of(context).textTheme.labelSmall
                              ?.copyWith(
                                color: colors.onSurfaceVariant,
                                fontWeight: FontWeight.w700,
                              ),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Flexible(
                        child: Text(
                          timing,
                          key: const ValueKey('call-timing'),
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          textAlign: TextAlign.end,
                          style: Theme.of(context).textTheme.labelSmall,
                        ),
                      ),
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
        if (widget.isLive && widget.drawIntervalSeconds != null)
          Padding(
            padding: const EdgeInsets.only(top: 6),
            child: Text(
              widget.periodicPauseEnabled &&
                      widget.callsBetweenPauses != null &&
                      widget.periodicPauseIntervalSeconds != null
                  ? l.liveGameTimingPeriodic(
                      widget.drawIntervalSeconds!,
                      widget.callsBetweenPauses!,
                      widget.periodicPauseIntervalSeconds!,
                    )
                  : l.liveGameTimingStandard(widget.drawIntervalSeconds!),
              style: Theme.of(context).textTheme.bodySmall?.copyWith(
                    color: colors.onSurfaceVariant,
                  ),
            ),
          ),
      ],
    );
  }
}

String bingoLetter(int number) =>
    const ['B', 'I', 'N', 'G', 'O'][((number - 1) ~/ 15).clamp(0, 4)];
