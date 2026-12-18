import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/core/navigation/active_game_navigation_scope.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/features/home/presentation/home_screen.dart';
import 'package:bingo_player/src/features/lobby/presentation/lobby_screen.dart';
import 'package:bingo_player/src/features/profile/presentation/profile_screen.dart';
import 'package:bingo_player/src/features/player_content/presentation/messages_screen.dart';
import 'package:bingo_player/src/features/player_content/presentation/game_history_screen.dart';
import 'package:bingo_player/src/features/support/presentation/support_screen.dart';
import 'package:bingo_player/src/features/wallet/presentation/wallet_screen.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

class HomeShell extends StatefulWidget {
  const HomeShell({super.key});

  @override
  State<HomeShell> createState() => _HomeShellState();
}

class _HomeShellState extends State<HomeShell> {
  int _index = 0;
  bool _activeGame = false;

  final _visited = <int>{0};
  final _navigatorKeys = List.generate(4, (_) => GlobalKey<NavigatorState>());
  final _heroControllers = List.generate(4, (_) => HeroController());
  late final _observers = List.generate(
    4,
    (_) => _TabObserver(() {
      if (mounted) setState(() {});
    }),
  );

  void _select(int index) {
    if (index == _index) {
      _navigatorKeys[index].currentState?.popUntil((route) => route.isFirst);
      return;
    }
    FocusManager.instance.primaryFocus?.unfocus();
    setState(() {
      _visited.add(index);
      _index = index;
    });
  }

  void _setActiveGame(bool active) {
    if (!mounted || _activeGame == active) return;
    setState(() => _activeGame = active);
  }

  Widget _rootPage(int index) => switch (index) {
    0 => HomeScreen(
      onGames: () => _select(1),
      onOpenMenu: _showNavigationMenu,
      onSupport: _support,
    ),
    1 => const LobbyScreen(),
    2 => const WalletScreen(),
    _ => ProfileScreen(onOpenMenu: _showNavigationMenu),
  };

  Widget _pages() => PopScope<Object?>(
    canPop:
        _index == 0 &&
        !(_navigatorKeys[_index].currentState?.canPop() ?? false),
    onPopInvokedWithResult: (didPop, result) {
      if (didPop) return;
      final navigator = _navigatorKeys[_index].currentState;
      if (navigator?.canPop() ?? false) {
        navigator!.pop(result);
      } else if (_index != 0) {
        _select(0);
      }
    },
    child: IndexedStack(
      index: _index,
      children: [
        for (var index = 0; index < 4; index++)
          if (_visited.contains(index))
            TickerMode(
              enabled: _index == index,
              child: HeroControllerScope(
                controller: _heroControllers[index],
                child: Navigator(
                  key: _navigatorKeys[index],
                  observers: [_observers[index]],
                  onGenerateRoute: (_) =>
                      MaterialPageRoute<void>(builder: (_) => _rootPage(index)),
                ),
              ),
            )
          else
            const SizedBox.shrink(),
      ],
    ),
  );

  void _support() => _navigatorKeys[_index].currentState!.push<void>(
    MaterialPageRoute(builder: (_) => const SupportScreen()),
  );

  void _messages() => _navigatorKeys[_index].currentState!.push<void>(
    MaterialPageRoute(builder: (_) => const MessagesScreen()),
  );

  void _gameHistory() => _navigatorKeys[_index].currentState!.push<void>(
    MaterialPageRoute(builder: (_) => const GameHistoryScreen()),
  );

  void _openWalletTab(int tab) =>
      _navigatorKeys[_index].currentState!.push<void>(
        MaterialPageRoute(builder: (_) => WalletScreen(initialTab: tab)),
      );

  void _showNavigationMenu() {
    final l = AppLocalizations.of(context)!;
    final destinations = <(IconData, String, String, VoidCallback)>[
      (
        Icons.south_west_rounded,
        l.walletDepositsTab,
        'navigation-menu-deposits',
        () => _openWalletTab(1),
      ),
      (
        Icons.north_east_rounded,
        'Withdraw',
        'navigation-menu-withdraw',
        () => _openWalletTab(3),
      ),
      (
        Icons.receipt_long_outlined,
        l.walletTransactionsTab,
        'navigation-menu-transactions',
        () => _openWalletTab(0),
      ),
      (
        Icons.sports_esports_outlined,
        l.gameHistoryTitle,
        'navigation-menu-game-history',
        _gameHistory,
      ),
      (
        Icons.mail_outline_rounded,
        l.messagesTitle,
        'navigation-menu-messages',
        _messages,
      ),
      (Icons.help_outline_rounded, l.homeSupport, 'support-tab', _support),
      (
        Icons.person_outline_rounded,
        l.homeProfile,
        'navigation-menu-profile',
        () => _select(3),
      ),
    ];
    showModalBottomSheet<void>(
      context: context,
      useSafeArea: true,
      showDragHandle: true,
      builder: (sheetContext) => SafeArea(
        child: ListView(
          shrinkWrap: true,
          padding: const EdgeInsets.only(bottom: 12),
          children: [
            for (final destination in destinations)
              ListTile(
                key: ValueKey(destination.$3),
                leading: Icon(
                  destination.$1,
                  color: Theme.of(context).colorScheme.primary,
                ),
                title: Text(destination.$2),
                trailing: const Icon(Icons.chevron_right_rounded),
                onTap: () {
                  Navigator.pop(sheetContext);
                  WidgetsBinding.instance.addPostFrameCallback((_) {
                    if (mounted) destination.$4();
                  });
                },
              ),
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return LayoutBuilder(
      builder: (context, constraints) {
        final wide =
            constraints.maxWidth >= 840 && constraints.maxHeight >= 480;
        final isDark = Theme.of(context).brightness == Brightness.dark;
        final isHomeRoot =
            _index == 0 && !(_navigatorKeys[0].currentState?.canPop() ?? false);
        final page = _pages();
        return AnnotatedRegion<SystemUiOverlayStyle>(
          value:
              (isDark || isHomeRoot
                      ? SystemUiOverlayStyle.light
                      : SystemUiOverlayStyle.dark)
                  .copyWith(
                    statusBarColor: isHomeRoot ? bingoNavy : Colors.transparent,
                  ),
          child: Scaffold(
            body: ActiveGameNavigationScope(
              onActiveGameChanged: _setActiveGame,
              child: Stack(
                children: [
                  if (wide && !_activeGame)
                    Row(
                      children: [
                        SafeArea(
                          child: NavigationRail(
                            selectedIndex: _index,
                            onDestinationSelected: _select,
                            labelType: NavigationRailLabelType.all,
                            backgroundColor: Theme.of(
                              context,
                            ).colorScheme.surface,
                            indicatorColor: Theme.of(
                              context,
                            ).colorScheme.primary.withValues(alpha: .10),
                            destinations: [
                              NavigationRailDestination(
                                icon: const Icon(Icons.home_outlined),
                                selectedIcon: const Icon(Icons.home_rounded),
                                label: Text(l.homeTitle),
                              ),
                              NavigationRailDestination(
                                icon: const Icon(Icons.grid_view_rounded),
                                selectedIcon: const Icon(
                                  Icons.grid_view_rounded,
                                ),
                                label: Text(l.homeGames),
                              ),
                              NavigationRailDestination(
                                icon: const Icon(
                                  Icons.account_balance_wallet_outlined,
                                ),
                                selectedIcon: const Icon(
                                  Icons.account_balance_wallet_rounded,
                                ),
                                label: Text(l.homeWallet),
                              ),
                              NavigationRailDestination(
                                icon: const Icon(Icons.person_outline_rounded),
                                selectedIcon: const Icon(Icons.person_rounded),
                                label: Text(l.homeProfile),
                              ),
                            ],
                          ),
                        ),
                        VerticalDivider(
                          width: 1,
                          color: Theme.of(context).colorScheme.outlineVariant,
                        ),
                        Expanded(child: ResponsiveContent(child: page)),
                      ],
                    )
                  else if (wide)
                    ResponsiveContent(child: page)
                  else
                    page,
                  if (isHomeRoot && MediaQuery.viewPaddingOf(context).top > 0)
                    Positioned(
                      top: 0,
                      left: 0,
                      right: 0,
                      height: MediaQuery.viewPaddingOf(context).top,
                      child: const IgnorePointer(
                        child: ColoredBox(
                          key: ValueKey('home-status-bar-backdrop'),
                          color: bingoNavy,
                        ),
                      ),
                    ),
                ],
              ),
            ),
            bottomNavigationBar: wide || _activeGame
                ? null
                : DecoratedBox(
                    decoration: BoxDecoration(
                      color: Theme.of(context).colorScheme.surface,
                      border: Border(
                        top: BorderSide(
                          color: Theme.of(context).colorScheme.outlineVariant,
                        ),
                      ),
                    ),
                    child: NavigationBarTheme(
                      data: NavigationBarThemeData(
                        backgroundColor: Theme.of(context).colorScheme.surface,
                        surfaceTintColor: Colors.transparent,
                        indicatorColor: Theme.of(
                          context,
                        ).colorScheme.primary.withValues(alpha: .10),
                        labelTextStyle: WidgetStateProperty.resolveWith(
                          (states) => TextStyle(
                            fontSize: 12,
                            fontWeight: states.contains(WidgetState.selected)
                                ? FontWeight.w800
                                : FontWeight.w600,
                            color: states.contains(WidgetState.selected)
                                ? Theme.of(context).colorScheme.primary
                                : Theme.of(
                                    context,
                                  ).colorScheme.onSurfaceVariant,
                          ),
                        ),
                        iconTheme: WidgetStateProperty.resolveWith(
                          (states) => IconThemeData(
                            size: 27,
                            color: states.contains(WidgetState.selected)
                                ? Theme.of(context).colorScheme.primary
                                : Theme.of(
                                    context,
                                  ).colorScheme.onSurfaceVariant,
                          ),
                        ),
                      ),
                      child: NavigationBar(
                        height: MediaQuery.textScalerOf(context).scale(12) > 18
                            ? 88
                            : 76,
                        animationDuration:
                            MediaQuery.disableAnimationsOf(context)
                            ? Duration.zero
                            : const Duration(milliseconds: 200),
                        selectedIndex: _index,
                        onDestinationSelected: _select,
                        destinations: [
                          NavigationDestination(
                            icon: const Icon(Icons.home_outlined),
                            selectedIcon: const Icon(Icons.home_rounded),
                            label: l.homeTitle,
                          ),
                          NavigationDestination(
                            icon: const Icon(Icons.grid_view_rounded),
                            selectedIcon: const Icon(Icons.grid_view_rounded),
                            label: l.homeGames,
                          ),
                          NavigationDestination(
                            icon: const Icon(
                              Icons.account_balance_wallet_outlined,
                            ),
                            selectedIcon: const Icon(
                              Icons.account_balance_wallet_rounded,
                            ),
                            label: l.homeWallet,
                          ),
                          NavigationDestination(
                            icon: const Icon(Icons.person_outline_rounded),
                            selectedIcon: const Icon(Icons.person_rounded),
                            label: l.homeProfile,
                          ),
                        ],
                      ),
                    ),
                  ),
          ),
        );
      },
    );
  }
}

/// Rebuild the shell after route changes so Android back follows the active tab.
class _TabObserver extends NavigatorObserver {
  _TabObserver(this.onChanged);
  final VoidCallback onChanged;

  void _notify() =>
      WidgetsBinding.instance.addPostFrameCallback((_) => onChanged());

  @override
  void didPush(Route<dynamic> route, Route<dynamic>? previousRoute) =>
      _notify();

  @override
  void didPop(Route<dynamic> route, Route<dynamic>? previousRoute) => _notify();

  @override
  void didRemove(Route<dynamic> route, Route<dynamic>? previousRoute) =>
      _notify();
}
