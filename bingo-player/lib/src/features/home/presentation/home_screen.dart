import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:flutter/material.dart';
import 'package:bingo_player/src/features/community/presentation/private_games_screen.dart';
import 'package:bingo_player/src/features/community/presentation/daily_challenges_screen.dart';
import 'package:bingo_player/src/features/community/presentation/leaderboard_screen.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/player_content/presentation/notification_providers.dart';

const bingoNavy = Color(0xFF081D46);
const bingoBlue = Color(0xFF1688FF);

class HomeScreen extends ConsumerWidget {
  const HomeScreen({
    super.key,
    required this.onGames,
    required this.onOpenMenu,
    required this.onSupport,
    required this.onNotifications,
  });

  final VoidCallback onGames;
  final VoidCallback onOpenMenu;
  final VoidCallback onSupport;
  final VoidCallback onNotifications;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = AppLocalizations.of(context)!;
    final colors = Theme.of(context).colorScheme;
    final playerId = ref.watch(authSessionControllerProvider).session?.user.id;
    final unread = playerId == null ? null : ref.watch(notificationUnreadCountProvider(playerId)).valueOrNull;
    final unreadLabel = switch (Localizations.localeOf(context).languageCode) {
      'am' => 'ያልተነበቡ',
      'ti' => 'ዘይተነበቡ',
      _ => 'unread',
    };
    return LayoutBuilder(
      builder: (context, constraints) {
        final contentWidth = constraints.maxWidth >= 640
            ? 560.0
            : constraints.maxWidth - 40;
        final minimumViewportHeight =
            680 + MediaQuery.viewPaddingOf(context).top;
        final fillsViewport =
            constraints.maxHeight >= minimumViewportHeight &&
            contentWidth >= 300 &&
            MediaQuery.textScalerOf(context).scale(14) <= 18;

        final header = Container(
          key: const ValueKey('home-header-background'),
          width: double.infinity,
          color: bingoNavy,
          child: SafeArea(
            bottom: false,
            child: Padding(
              padding: const EdgeInsets.fromLTRB(12, 4, 12, 18),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  IconButton(
                    key: const ValueKey('home-menu'),
                    tooltip: l.homeMenu,
                    onPressed: onOpenMenu,
                    color: Colors.white,
                    icon: const Icon(Icons.menu_rounded, size: 28),
                  ),
                  const Spacer(),
                  Semantics(
                    label: '${l.notificationsTitle}${unread != null && unread > 0 ? ', $unread $unreadLabel' : ''}',
                    button: true,
                    child: IconButton(
                      key: const ValueKey('home-notifications'),
                      tooltip: l.notificationsTitle,
                      onPressed: onNotifications,
                      color: Colors.white,
                      icon: Badge(isLabelVisible: (unread ?? 0) > 0, label: Text((unread ?? 0) > 99 ? '99+' : '${unread ?? 0}'), child: const Icon(Icons.notifications_outlined, size: 27)),
                    ),
                  ),
                  IconButton(
                    tooltip: l.homeSupport,
                    onPressed: onSupport,
                    color: Colors.white,
                    icon: const Icon(Icons.help_outline_rounded, size: 27),
                  ),
                ],
              ),
            ),
          ),
        );
        final playButton = Semantics(
          button: true,
          child: Material(
            color: colors.primary,
            borderRadius: BorderRadius.circular(PlayerRadii.control),
            clipBehavior: Clip.antiAlias,
            child: InkWell(
              key: const ValueKey('home-play-bingo'),
              onTap: onGames,
              borderRadius: BorderRadius.circular(PlayerRadii.control),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 24,
                  vertical: 12,
                ),
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    const Icon(
                      Icons.play_arrow_rounded,
                      color: Colors.white,
                      size: 32,
                    ),
                    const SizedBox(width: 8),
                    Flexible(
                      child: Text(
                        l.homePlayBingo,
                        textAlign: TextAlign.center,
                        style: const TextStyle(
                          color: Colors.white,
                          fontSize: 20,
                          fontWeight: FontWeight.w800,
                          letterSpacing: -.5,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        );
        final featureGrid = _HomeFeatureGrid(
          fillSpace: fillsViewport,
          children: [
            _FeatureCard(
              title: l.homeLiveGames,
              subtitle: l.homeLiveGamesBody,
              icon: Icons.emoji_events_rounded,
              color: bingoBlue,
              background: const Color(0xFFEBF4FF),
              onTap: onGames,
            ),
            _FeatureCard(
              title: l.homePrivateGame,
              subtitle: l.privateHomeBody,
              icon: Icons.groups_rounded,
              color: const Color(0xFFFF8A12),
              background: const Color(0xFFFFF5E7),
              onTap: () => Navigator.of(context).push<void>(
                MaterialPageRoute(builder: (_) => const PrivateGamesScreen()),
              ),
            ),
            _FeatureCard(
              title: l.homeDailyChallenge,
              subtitle: l.challengeHomeBody,
              icon: Icons.calendar_month_rounded,
              color: const Color(0xFF12892B),
              background: const Color(0xFFEAF8EE),
              onTap: () => Navigator.of(context).push<void>(
                MaterialPageRoute(
                  builder: (_) => const DailyChallengesScreen(),
                ),
              ),
            ),
            _FeatureCard(
              title: l.homeLeaderboard,
              icon: Icons.bar_chart_rounded,
              color: const Color(0xFF8739EF),
              background: const Color(0xFFF2ECFF),
              onTap: () => Navigator.of(context).push<void>(
                MaterialPageRoute(builder: (_) => const LeaderboardScreen()),
              ),
            ),
          ],
        );
        final playAndWin = Material(
          color: Theme.of(context).brightness == Brightness.dark
              ? colors.tertiaryContainer
              : const Color(0xFFFFF0B0),
          borderRadius: BorderRadius.circular(PlayerRadii.card),
          clipBehavior: Clip.antiAlias,
          child: InkWell(
            onTap: onGames,
            child: Padding(
              padding: const EdgeInsets.symmetric(
                horizontal: PlayerSpacing.lg,
                vertical: PlayerSpacing.md,
              ),
              child: Row(
                children: [
                  const ExcludeSemantics(child: _GiftArtwork()),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          l.homePlayAndWin,
                          style: TextStyle(
                            fontSize: 20,
                            fontWeight: FontWeight.w900,
                            color:
                                Theme.of(context).brightness == Brightness.dark
                                ? colors.onTertiaryContainer
                                : bingoNavy,
                            letterSpacing: -.8,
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
        final mainContent = Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 20),
          child: Column(
            mainAxisSize: fillsViewport ? MainAxisSize.max : MainAxisSize.min,
            children: [
              playButton,
              const SizedBox(height: 20),
              if (fillsViewport) Expanded(child: featureGrid) else featureGrid,
              const SizedBox(height: 14),
              playAndWin,
            ],
          ),
        );
        final content = Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 600),
            child: Column(
              mainAxisSize: fillsViewport ? MainAxisSize.max : MainAxisSize.min,
              children: [
                header,
                if (fillsViewport)
                  Expanded(child: mainContent)
                else
                  mainContent,
              ],
            ),
          ),
        );

        return ColoredBox(
          color: colors.surface,
          child: fillsViewport
              ? content
              : SingleChildScrollView(
                  key: const ValueKey('home-scroll'),
                  child: content,
                ),
        );
      },
    );
  }
}

class _HomeFeatureGrid extends StatelessWidget {
  const _HomeFeatureGrid({required this.children, this.fillSpace = false});

  final List<Widget> children;
  final bool fillSpace;

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) {
      final largeText = MediaQuery.textScalerOf(context).scale(14) > 20;
      final columns = constraints.maxWidth < 300 || largeText ? 1 : 2;
      final width = (constraints.maxWidth - (columns - 1) * 10) / columns;
      final rows = (children.length + columns - 1) ~/ columns;
      final rowSpacing = (rows - 1) * 10;
      final availableCardHeight = (constraints.maxHeight - rowSpacing) / rows;
      final minimumGridHeight = rows * 124 + rowSpacing;
      final needsScroll =
          fillSpace &&
          constraints.hasBoundedHeight &&
          constraints.maxHeight < minimumGridHeight;
      final cardHeight = availableCardHeight < 124
          ? 124.0
          : availableCardHeight;
      final grid = Wrap(
        spacing: 10,
        runSpacing: 10,
        children: [
          for (final child in children)
            SizedBox(
              width: width,
              child: fillSpace && constraints.hasBoundedHeight && !needsScroll
                  ? SizedBox(height: cardHeight, child: child)
                  : ConstrainedBox(
                      constraints: const BoxConstraints(minHeight: 124),
                      child: child,
                    ),
            ),
        ],
      );
      return needsScroll
          ? SingleChildScrollView(
              key: const ValueKey('home-feature-scroll'),
              child: grid,
            )
          : grid;
    },
  );
}

class _FeatureCard extends StatelessWidget {
  const _FeatureCard({
    required this.title,
    this.subtitle,
    required this.icon,
    required this.color,
    required this.background,
    required this.onTap,
  });
  final String title;
  final String? subtitle;
  final IconData icon;
  final Color color;
  final Color background;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final isDark = Theme.of(context).brightness == Brightness.dark;
    final featureColor = isDark ? colors.onSurface : color;
    final subtitleText = subtitle;
    return LayoutBuilder(
      builder: (context, constraints) {
        final compact =
            constraints.maxWidth < 180 || constraints.maxHeight < 148;
        return Material(
          color: isDark ? colors.surfaceContainerHigh : background,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(PlayerRadii.card),
            side: BorderSide(
              color: isDark
                  ? colors.outlineVariant
                  : color.withValues(alpha: .1),
            ),
          ),
          clipBehavior: Clip.antiAlias,
          child: InkWell(
            onTap: onTap,
            child: Padding(
              padding: EdgeInsets.all(compact ? 10 : 12),
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Container(
                        padding: EdgeInsets.all(compact ? 8 : 9),
                        decoration: BoxDecoration(
                          color: isDark
                              ? colors.surface
                              : Colors.white.withValues(alpha: .85),
                          borderRadius: BorderRadius.circular(
                            PlayerRadii.control,
                          ),
                        ),
                        child: Icon(
                          icon,
                          size: compact ? 24 : 27,
                          color: featureColor,
                        ),
                      ),
                      const Spacer(),
                      Icon(
                        Icons.chevron_right_rounded,
                        size: 23,
                        color: featureColor,
                      ),
                    ],
                  ),
                  SizedBox(height: compact ? 8 : 12),
                  Text(
                    title,
                    style: TextStyle(
                      fontSize: compact ? 15 : 17,
                      fontWeight: FontWeight.w800,
                      color: isDark ? colors.onSurface : bingoNavy,
                      height: 1.2,
                      letterSpacing: -.4,
                    ),
                  ),
                  if (subtitleText != null && subtitleText.isNotEmpty) ...[
                    const SizedBox(height: 5),
                    Text(
                      subtitleText,
                      style: TextStyle(
                        fontSize: compact ? 12 : 13,
                        height: 1.25,
                        color: isDark
                            ? colors.onSurfaceVariant
                            : const Color(0xFF626C7C),
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ),
        );
      },
    );
  }
}

class _GiftArtwork extends StatelessWidget {
  const _GiftArtwork();

  @override
  Widget build(BuildContext context) => SizedBox(
    width: 82,
    height: 64,
    child: Stack(
      alignment: Alignment.center,
      children: [
        Positioned(
          bottom: 0,
          right: 0,
          child: Container(
            width: 39,
            height: 39,
            decoration: BoxDecoration(
              color: const Color(0xFFFFC52D),
              shape: BoxShape.circle,
              border: Border.all(color: const Color(0xFFFFAA0A), width: 3),
            ),
            child: const Icon(
              Icons.star_rounded,
              size: 25,
              color: Color(0xFFFFF0A0),
            ),
          ),
        ),
        const Positioned(
          left: 0,
          top: 0,
          child: Icon(
            Icons.card_giftcard_rounded,
            size: 64,
            color: Color(0xFFF14935),
          ),
        ),
        const Positioned(
          left: 29,
          top: 29,
          child: Icon(Icons.star_rounded, size: 21, color: Color(0xFFFFC52D)),
        ),
      ],
    ),
  );
}
