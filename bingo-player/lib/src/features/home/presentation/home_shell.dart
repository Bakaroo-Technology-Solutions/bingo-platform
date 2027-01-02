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
import 'package:bingo_player/src/features/community/presentation/private_games_screen.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'dart:async';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_transport.dart';
import 'package:bingo_player/src/features/player_content/presentation/notification_providers.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/player_content/data/firebase_player_push_service.dart';
import 'package:firebase_messaging/firebase_messaging.dart';

class HomeShell extends ConsumerStatefulWidget {
  const HomeShell({super.key});

  @override
  ConsumerState<HomeShell> createState() => _HomeShellState();
}

class _HomeShellState extends ConsumerState<HomeShell>
    with WidgetsBindingObserver {
  int _index = 0;
  bool _activeGame = false;
  late final PlayerNotificationTransport _notificationTransport =
      StompLiveGameTransport();
  late final FirebasePlayerPushService _pushService;
  ProviderSubscription<AuthSessionState>? _authSubscription;
  Timer? _notificationReconnect;
  int _notificationReconnectAttempt = 0;
  int _notificationSequence = 0;
  int? _notificationUserId;
  bool _appActive = true, _notificationConnecting = false;
  final NotificationEventDeduper _notificationEventDeduper =
      NotificationEventDeduper();

  final _visited = <int>{0};
  final _navigatorKeys = List.generate(4, (_) => GlobalKey<NavigatorState>());
  final _heroControllers = List.generate(4, (_) => HeroController());

  @override
  void initState() {
    super.initState();
    _pushService = FirebasePlayerPushService(
      api: ref.read(playerContentApiProvider),
      onForeground: _receiveFirebaseNotification,
      onTap: _handleFirebaseNotificationTap,
    );
    WidgetsBinding.instance.addObserver(this);
    _authSubscription = ref.listenManual(authSessionControllerProvider, (
      previous,
      next,
    ) {
      final oldId = previous?.session?.user.id;
      final newId = next.session?.user.id;
      final tokenChanged =
          previous?.session?.accessToken != next.session?.accessToken;
      if (oldId != null && oldId != newId) {
        ScaffoldMessenger.maybeOf(context)?.clearSnackBars();
      }
      unawaited(_pushService.updateSession(next.session));
      if (oldId != newId || tokenChanged) {
        _notificationUserId = newId;
        _notificationEventDeduper.clear();
        unawaited(
          _disconnectNotificationSocket().then((_) {
            if (next.isAuthenticated) _connectNotificationSocket();
          }),
        );
        return;
      }
      if (next.isAuthenticated) _connectNotificationSocket();
    });
    WidgetsBinding.instance.addPostFrameCallback(
      (_) => _connectNotificationSocket(),
    );
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _appActive = state == AppLifecycleState.resumed;
    if (_appActive) {
      unawaited(_reconcileNotifications());
      unawaited(_pushService.refreshPermission());
      _connectNotificationSocket();
    } else {
      unawaited(_disconnectNotificationSocket());
    }
  }

  void _connectNotificationSocket() {
    if (!mounted ||
        !_appActive ||
        _notificationConnecting ||
        _notificationTransport.isConnected) {
      return;
    }
    final session = ref.read(authSessionControllerProvider).session;
    if (session == null || session.isExpired || !session.user.isPlayer) return;
    _notificationUserId = session.user.id;
    final uri = ref.read(appConfigProvider).liveGameWebSocketUri;
    if (uri == null) return;
    _notificationReconnect?.cancel();
    _notificationReconnect = null;
    _notificationConnecting = true;
    unawaited(
      _notificationTransport
          .connectToNotifications(
            uri: uri,
            accessToken: session.accessToken,
            onNotification: _receiveNotification,
            onError: _scheduleNotificationReconnect,
            onDisconnected: _scheduleNotificationReconnect,
          )
          .then((_) {
            if (!mounted) return;
            _notificationReconnectAttempt = 0;
            unawaited(_reconcileNotifications());
          })
          .catchError((Object error) {
            _scheduleNotificationReconnect(error);
            unawaited(_reconcileNotifications());
          })
          .whenComplete(() {
            _notificationConnecting = false;
          }),
    );
  }

  void _receiveNotification(Map<String, dynamic> payload) {
    final userId = _notificationUserId;
    if (userId == null) return;
    final type = payload['type']?.toString();
    if (!const {
      'NOTIFICATION_CREATED',
      'NOTIFICATION_READ',
      'ALL_NOTIFICATIONS_READ',
    }.contains(type)) {
      return;
    }
    final id = (payload['notificationId'] as num?)?.toInt();
    final unread = (payload['unreadCount'] as num?)?.toInt();
    if (unread == null || unread < 0) return;
    if (type == 'NOTIFICATION_CREATED' && id != null) {
      if (!_notificationEventDeduper.accept(type!, id)) {
        ref.invalidate(notificationUnreadCountProvider(userId));
        return;
      }
    }
    ref
        .read(notificationRealtimeEventProvider.notifier)
        .state = NotificationRealtimeEvent(
      userId: userId,
      type: type!,
      notificationId: id,
      unreadCount: unread,
      sequence: ++_notificationSequence,
    );
    ref.invalidate(notificationUnreadCountProvider(userId));
    if (type == 'NOTIFICATION_CREATED' &&
        _index == 0 &&
        !_activeGame &&
        _appActive) {
      final language = Localizations.localeOf(context).languageCode;
      final message = switch (language) {
        'am' => 'አዲስ ማሳወቂያ አለዎት',
        'ti' => 'ሓድሽ ምልክታ ኣለካ',
        _ => 'You have a new notification',
      };
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Row(
            children: [
              Expanded(child: Text(message)),
              IconButton(
                tooltip: MaterialLocalizations.of(context).closeButtonTooltip,
                onPressed: ScaffoldMessenger.of(context).hideCurrentSnackBar,
                icon: const Icon(Icons.close),
                color: Theme.of(context).colorScheme.onInverseSurface,
              ),
            ],
          ),
          duration: const Duration(seconds: 3),
          action: SnackBarAction(
            label: AppLocalizations.of(context)!.notificationsTitle,
            onPressed: _messages,
          ),
        ),
      );
    }
  }

  Future<bool> _receiveFirebaseNotification(RemoteMessage message) async {
    final session = ref.read(authSessionControllerProvider).session;
    if (!mounted ||
        session == null ||
        !session.user.isPlayer ||
        session.isExpired) {
      return false;
    }
    final id = int.tryParse(message.data['notificationId']?.toString() ?? '');
    if (id != null &&
        !_notificationEventDeduper.accept('NOTIFICATION_CREATED', id)) {
      ref.invalidate(notificationUnreadCountProvider(session.user.id));
      return false;
    }
    unawaited(_reconcileNotifications());
    return !_activeGame;
  }

  Future<void> _handleFirebaseNotificationTap(Map<String, dynamic> data) async {
    final session = ref.read(authSessionControllerProvider).session;
    if (!mounted ||
        session == null ||
        !session.user.isPlayer ||
        session.isExpired) {
      return;
    }
    final link = data['deepLink']?.toString() ?? '/messages';
    final uri = Uri.tryParse(link);
    final path = uri?.path ?? '/messages';
    final segments = uri?.pathSegments ?? const <String>[];
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted ||
          ref.read(authSessionControllerProvider).session?.user.id !=
              session.user.id) {
        return;
      }
      if (path == '/messages') {
        _messages();
      } else if (path == '/wallet' || path.startsWith('/wallet/')) {
        final tab = path.startsWith('/wallet/deposit')
            ? 1
            : path.startsWith('/wallet/withdrawal')
            ? 3
            : 0;
        _openWalletDestination(tab);
      } else if (path == '/support' || path.startsWith('/support/')) {
        _support();
      } else if (path.startsWith('/games/sessions/') ||
          path.startsWith('/games/history/') ||
          path.startsWith('/claims/') ||
          path.startsWith('/tickets/')) {
        _select(1);
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted) _gameHistory(initialDeepLink: path);
        });
      } else if (path == '/private-games' ||
          path.startsWith('/private-games/') ||
          path == '/private-game' ||
          path.startsWith('/private-game/')) {
        _select(0);
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (!mounted) return;
          _navigatorKeys[0].currentState?.push<void>(
            MaterialPageRoute<void>(
              builder: (_) => PrivateGamesScreen(
                initialRoomId: segments.length > 1
                    ? int.tryParse(segments.last)
                    : null,
              ),
            ),
          );
        });
      } else {
        _messages();
      }
    });
  }

  Future<void> _reconcileNotifications() async {
    final userId = ref.read(authSessionControllerProvider).session?.user.id;
    if (userId == null) return;
    try {
      final api = ref.read(playerContentApiProvider);
      final unreadCount = await api.getUnreadNotificationCount();
      if (!mounted ||
          ref.read(authSessionControllerProvider).session?.user.id != userId) {
        return;
      }
      ref
          .read(notificationRealtimeEventProvider.notifier)
          .state = NotificationRealtimeEvent(
        userId: userId,
        type: 'REST_RECONCILE',
        notificationId: null,
        unreadCount: unreadCount,
        sequence: ++_notificationSequence,
      );
    } catch (_) {
      // REST remains the recovery path; the Home badge keeps its normal retry state.
    } finally {
      ref.invalidate(notificationUnreadCountProvider(userId));
    }
  }

  void _scheduleNotificationReconnect([Object? error]) {
    if (!mounted || !_appActive || _notificationReconnect != null) return;
    final seconds = (1 << _notificationReconnectAttempt.clamp(0, 5)).clamp(
      1,
      30,
    );
    _notificationReconnectAttempt++;
    _notificationReconnect = Timer(Duration(seconds: seconds), () {
      _notificationReconnect = null;
      _connectNotificationSocket();
    });
  }

  Future<void> _disconnectNotificationSocket() async {
    _notificationReconnect?.cancel();
    _notificationReconnect = null;
    _notificationConnecting = false;
    await _notificationTransport.disconnect();
  }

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
      onNotifications: _messages,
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

  void _gameHistory({String? initialDeepLink}) =>
      _navigatorKeys[_index].currentState!.push<void>(
        MaterialPageRoute(
          builder: (_) => GameHistoryScreen(initialDeepLink: initialDeepLink),
        ),
      );

  void _openWalletDestination(int tab) {
    _select(2);
    if (tab == 0) return;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || _index != 2) return;
      _navigatorKeys[2].currentState?.push<void>(
        MaterialPageRoute(builder: (_) => WalletScreen(initialTab: tab)),
      );
    });
  }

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
        l.walletWithdrawalsTab,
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
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _authSubscription?.close();
    unawaited(_disconnectNotificationSocket());
    unawaited(_pushService.dispose());
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return LayoutBuilder(
      builder: (context, constraints) {
        final wide =
            constraints.maxWidth >= 840 && constraints.maxHeight >= 480;
        final isDark = Theme.of(context).brightness == Brightness.dark;
        final page = _pages();
        return AnnotatedRegion<SystemUiOverlayStyle>(
          value:
              (isDark ? SystemUiOverlayStyle.light : SystemUiOverlayStyle.dark)
                  .copyWith(statusBarColor: Colors.transparent),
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
