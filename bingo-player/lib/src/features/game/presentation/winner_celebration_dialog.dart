import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/features/game/domain/ticket_models.dart';
import 'package:flutter/material.dart';
import 'dart:math' as math;

/// Shows all of the player's eligible winning tickets in one claim dialog.
class WinnerCelebrationDialog extends StatelessWidget {
  const WinnerCelebrationDialog({
    super.key,
    required this.tickets,
    required this.totalTickets,
    this.showConfetti = false,
    this.confettiTrigger = 0,
    this.claimSubmitted = false,
    this.claimAction,
    this.claimError,
  });

  final List<TicketResponse> tickets;
  final int totalTickets;
  final bool showConfetti;
  final int confettiTrigger;
  final bool claimSubmitted;
  final Widget? claimAction;
  final String? claimError;

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    final colors = Theme.of(context).colorScheme;
    final winningTickets = [...tickets]..sort((a, b) => a.id.compareTo(b.id));
    return Dialog(
      key: const ValueKey('winner-celebration-dialog'),
      backgroundColor: colors.surfaceContainerHigh,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(24)),
      child: Stack(
        children: [
          if (showConfetti)
            Positioned.fill(
              child: IgnorePointer(
                child: TweenAnimationBuilder<double>(
                  key: ValueKey('winner-celebration-confetti-$confettiTrigger'),
                  tween: Tween(begin: 0, end: 1),
                  duration: const Duration(milliseconds: 1800),
                  builder: (context, value, _) =>
                      CustomPaint(painter: _CelebrationConfettiPainter(value)),
                ),
              ),
            ),
          ConstrainedBox(
            constraints: BoxConstraints(
              maxWidth: 560,
              maxHeight: MediaQuery.sizeOf(context).height * .85,
            ),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                const SizedBox(height: 24),
                Flexible(
                  child: SingleChildScrollView(
                    padding: const EdgeInsets.all(20),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Row(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            Icon(
                              Icons.emoji_events,
                              color: colors.primary,
                              size: 30,
                            ),
                            const SizedBox(width: 10),
                            Flexible(
                              child: Text(
                                l.celebrationBingo,
                                textAlign: TextAlign.center,
                                style: TextStyle(
                                  color: colors.primary,
                                  fontSize: 30,
                                  fontWeight: FontWeight.w800,
                                ),
                              ),
                            ),
                            const SizedBox(width: 10),
                            Icon(
                              Icons.emoji_events,
                              color: colors.primary,
                              size: 30,
                            ),
                          ],
                        ),
                        const SizedBox(height: 20),
                        Text(
                          l.celebrationWinningTickets(winningTickets.length),
                          textAlign: TextAlign.center,
                          style: TextStyle(
                            color: colors.onSurface,
                            fontSize: 22,
                            fontWeight: FontWeight.bold,
                          ),
                        ),
                        const SizedBox(height: 12),
                        Text(
                          l.celebrationCongratulations,
                          textAlign: TextAlign.center,
                          style: TextStyle(
                            color: colors.onSurfaceVariant,
                            fontSize: 16,
                          ),
                        ),
                        const SizedBox(height: 20),
                        Container(
                          decoration: BoxDecoration(
                            color: colors.surfaceContainerHighest,
                            borderRadius: BorderRadius.circular(16),
                          ),
                          padding: const EdgeInsets.symmetric(horizontal: 14),
                          child: Column(
                            children: [
                              for (
                                var index = 0;
                                index < winningTickets.length;
                                index++
                              ) ...[
                                if (index > 0)
                                  Divider(
                                    color: colors.outlineVariant,
                                    height: 1,
                                  ),
                                Padding(
                                  padding: const EdgeInsets.symmetric(
                                    vertical: 16,
                                  ),
                                  child: Row(
                                    children: [
                                      Icon(
                                        Icons.emoji_events_outlined,
                                        color: colors.primary,
                                        size: 22,
                                      ),
                                      const SizedBox(width: 10),
                                      Expanded(
                                        child: Text(
                                          winningTickets[index]
                                                  .publicTicketCode
                                                  .isEmpty
                                              ? l.celebrationPrize(index + 1)
                                              : formatTicketDisplayCode(
                                                  winningTickets[index]
                                                      .publicTicketCode,
                                                  fallbackId:
                                                      winningTickets[index].id,
                                                ),
                                          style: TextStyle(
                                            color: colors.onSurface,
                                            fontSize: 16,
                                          ),
                                        ),
                                      ),
                                    ],
                                  ),
                                ),
                              ],
                            ],
                          ),
                        ),
                        const SizedBox(height: 20),
                        if (claimError != null) ...[
                          Text(
                            claimError!,
                            key: const ValueKey('winner-claim-error'),
                            textAlign: TextAlign.center,
                            style: TextStyle(color: colors.error),
                          ),
                          const SizedBox(height: 12),
                        ],
                        Center(
                          child: Container(
                            padding: const EdgeInsets.symmetric(
                              horizontal: 12,
                              vertical: 6,
                            ),
                            decoration: BoxDecoration(
                              color: colors.tertiaryContainer,
                              borderRadius: BorderRadius.circular(24),
                            ),
                            child: Text(
                              l.celebrationTicketsWon(
                                winningTickets.length,
                                totalTickets,
                              ),
                              style: TextStyle(
                                color: colors.onTertiaryContainer,
                                fontSize: 14,
                              ),
                            ),
                          ),
                        ),
                        const SizedBox(height: 20),
                      ],
                    ),
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(20, 0, 20, 20),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      AnimatedSwitcher(
                        duration: const Duration(milliseconds: 220),
                        child: claimSubmitted
                            ? Container(
                                key: const ValueKey('winner-claim-submitted'),
                                constraints: const BoxConstraints(
                                  minHeight: 56,
                                ),
                                padding: const EdgeInsets.all(16),
                                decoration: BoxDecoration(
                                  color: colors.surfaceContainerHighest,
                                  borderRadius: BorderRadius.circular(16),
                                ),
                                child: Row(
                                  children: [
                                    Icon(
                                      Icons.emoji_events_outlined,
                                      color: colors.onSurfaceVariant,
                                    ),
                                    const SizedBox(width: 12),
                                    Expanded(
                                      child: Text(
                                        l.claimSubmitted,
                                        textAlign: TextAlign.center,
                                        style: TextStyle(
                                          color: colors.onSurfaceVariant,
                                          fontWeight: FontWeight.w600,
                                        ),
                                      ),
                                    ),
                                  ],
                                ),
                              )
                            : KeyedSubtree(
                                key: const ValueKey('winner-claim-action'),
                                child:
                                    claimAction ?? const SizedBox(height: 56),
                              ),
                      ),
                      const SizedBox(height: 12),
                      SizedBox(
                        key: const ValueKey('winner-celebration-ok'),
                        width: double.infinity,
                        child: FilledButton(
                          onPressed: () => Navigator.of(context).pop(),
                          child: Text(
                            MaterialLocalizations.of(context).okButtonLabel,
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
          Positioned(
            top: 4,
            right: 4,
            child: IconButton(
              key: const ValueKey('winner-celebration-close'),
              tooltip: MaterialLocalizations.of(context).closeButtonTooltip,
              onPressed: () => Navigator.of(context).pop(),
              icon: const Icon(Icons.close),
            ),
          ),
        ],
      ),
    );
  }
}

class _CelebrationConfettiPainter extends CustomPainter {
  const _CelebrationConfettiPainter(this.progress);

  final double progress;
  static const colors = [
    Color(0xFFFF8A00),
    Color(0xFF36C86A),
    Color(0xFF2D73D5),
    Color(0xFFE85B78),
    Color(0xFFFFD54F),
  ];

  @override
  void paint(Canvas canvas, Size size) {
    for (var index = 0; index < 36; index++) {
      final seed = index * 37.0;
      final startX = (seed * 13 % 100) / 100 * size.width;
      final y =
          (progress * (size.height + 30) + seed * 3 % size.height) %
          (size.height + 20);
      final x = startX + math.sin(progress * math.pi * 3 + seed) * 12;
      final paint = Paint()..color = colors[index % colors.length];
      canvas.save();
      canvas.translate(x, y - 10);
      canvas.rotate(progress * math.pi * 4 + seed);
      canvas.drawRect(const Rect.fromLTWH(-3, -5, 6, 10), paint);
      canvas.restore();
    }
  }

  @override
  bool shouldRepaint(covariant _CelebrationConfettiPainter oldDelegate) =>
      oldDelegate.progress != progress;
}
