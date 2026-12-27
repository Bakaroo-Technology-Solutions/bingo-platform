import 'package:bingo_player/src/features/game/presentation/ticket_availability_purchase.dart';
import 'package:bingo_player/src/features/game/presentation/ticket_quantity_dialog.dart';
import 'package:bingo_player/src/features/game/presentation/watch_game_screen.dart';
import 'package:bingo_player/src/features/game/presentation/win_claim_status.dart';
import 'package:bingo_player/src/features/game/domain/ticket_models.dart';
import 'dart:async';

import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/features/support/presentation/support_shortcut.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/widgets/app_status_view.dart';
import 'package:bingo_player/src/core/widgets/purchase_progress_dialog.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/features/lobby/data/lobby_repository.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:bingo_player/src/features/game/presentation/session_detail_screen.dart';
import 'package:bingo_player/src/features/player_content/presentation/game_history_screen.dart';
import 'package:bingo_player/src/features/lobby/presentation/ticket_preview_screen.dart';
import 'package:bingo_player/src/features/lobby/presentation/game_rules_screen.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_transport.dart';
import 'package:bingo_player/src/features/game/data/game_repository.dart';
import 'package:bingo_player/src/features/game/data/game_api_provider.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_repository.dart';
import 'package:bingo_player/src/features/wallet/presentation/wallet_screen.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

final lobbyRoomsProvider = FutureProvider.autoDispose<List<BingoRoom>>((ref) {
  return ref.read(lobbyRepositoryProvider).getRooms();
});

final activeSessionsProvider = FutureProvider.autoDispose<List<GameSession>>((
  ref,
) {
  return ref.read(lobbyRepositoryProvider).getSessions();
});

final upcomingSessionsProvider = FutureProvider.autoDispose<List<GameSession>>((
  ref,
) async {
  final sessions = await ref.watch(activeSessionsProvider.future);
  final now = DateTime.now();
  return sessions
      .where(
        (session) =>
            session.state.toUpperCase() == 'OPEN' &&
            session.scheduledStartAt.isAfter(now),
      )
      .toList();
});

final liveSessionsProvider = FutureProvider.autoDispose<List<GameSession>>((
  ref,
) async {
  final sessions = await ref.watch(activeSessionsProvider.future);
  return sessions
      .where(
        (session) =>
            const {'STARTED', 'DRAWING'}.contains(session.state.toUpperCase()),
      )
      .toList();
});

const _maxLobbyHistoryPages = 100;

Future<List<T>> _loadUniquePages<T>({
  required Future<PageResult<T>> Function(int page, int size) fetch,
  required Object Function(T) keyOf,
}) async {
  final values = <Object, T>{};
  final fingerprints = <String>{};
  var completed = false;
  for (var page = 0; page < _maxLobbyHistoryPages; page++) {
    final result = await fetch(page, 100);
    if (result.totalPages > _maxLobbyHistoryPages) {
      throw StateError('The player history exceeds the supported page limit.');
    }
    if (result.content.isEmpty) {
      completed = true;
      break;
    }
    final fingerprint = result.content.map(keyOf).toSet().toList()..sort();
    if (!fingerprints.add(fingerprint.join(','))) {
      completed = true;
      break;
    }
    for (final value in result.content) {
      values.putIfAbsent(keyOf(value), () => value);
    }
    if (result.last) {
      completed = true;
      break;
    }
  }
  if (!completed) {
    throw StateError('The player history exceeds the supported page limit.');
  }
  return values.values.toList(growable: false);
}

final myUnclaimedWinSessionIdsProvider = FutureProvider.autoDispose<Set<int>>((
  ref,
) {
  return ref.read(gameApiProvider).getMyUnclaimedWinSessionIds();
});

final myWinClaimsProvider = FutureProvider.autoDispose<List<WinClaimRecord>>((
  ref,
) async {
  final repository = ref.read(gameRepositoryProvider);
  final claims = await _loadUniquePages(
    fetch: (page, size) => repository.getMyWinClaims(page: page, size: size),
    keyOf: (claim) => claim.id,
  );
  return claims;
});

final myGameSessionTicketCountsProvider =
    FutureProvider.autoDispose<
      ({
        Map<int, int> ticketCounts,
        Set<int> unclaimedWinSessionIds,
        Map<int, List<PlayerGameHistoryItem>> historyEntriesBySession,
      })
    >((ref) async {
      ref.watch(authSessionControllerProvider);
      final sessionsFuture = ref.watch(activeSessionsProvider.future);
      final api = ref.read(playerContentApiProvider);
      final gameApi = ref.read(gameApiProvider);
      final unclaimedWinSessionIdsFuture = ref
          .watch(myUnclaimedWinSessionIdsProvider.future)
          .then<Set<int>?>((ids) => ids, onError: (Object _) => null);
      final entries = await _loadUniquePages(
        fetch: (page, size) => api.getGameHistory(page: page, size: size),
        keyOf: (entry) => entry.ticketId,
      );
      final ticketCounts = <int, int>{};
      final historyEntriesBySession = <int, List<PlayerGameHistoryItem>>{};
      for (final entry in entries) {
        ticketCounts.update(
          entry.sessionId,
          (count) => count + 1,
          ifAbsent: () => 1,
        );
        historyEntriesBySession
            .putIfAbsent(entry.sessionId, () => <PlayerGameHistoryItem>[])
            .add(entry);
      }
      Set<int> unclaimedWinSessionIds;
      final unclaimedIds = await unclaimedWinSessionIdsFuture;
      if (unclaimedIds != null) {
        unclaimedWinSessionIds = unclaimedIds;
      } else {
        // Older backend deployments may not expose the player-wide endpoint
        // yet. Reconstruct the same result through the existing ticket APIs.
        final sessions = await sessionsFuture;
        final claims = await _loadUniquePages(
          fetch: (page, size) => gameApi.getMyWinClaims(page: page, size: size),
          keyOf: (claim) => claim.id,
        );

        unclaimedWinSessionIds = <int>{};
        final now = DateTime.now();
        for (final session in sessions.where((session) {
          final endedAt = session.endedAt;
          final claimWindowSeconds = session.claimWindowSeconds;
          return session.state.toUpperCase() == 'CLOSED' &&
              ticketCounts.containsKey(session.id) &&
              endedAt != null &&
              claimWindowSeconds != null &&
              now.isBefore(endedAt.add(Duration(seconds: claimWindowSeconds)));
        })) {
          final tickets = await _loadUniquePages(
            fetch: (page, size) =>
                gameApi.getMyTickets(session.id, page: page, size: size),
            keyOf: (ticket) => ticket.id,
          );
          final hasUnclaimedWin = tickets.any(
            (ticket) => ticket.eligibleClaimPatterns.any(
              (pattern) => !claims.any(
                (claim) =>
                    claim.serverValidationPassed &&
                    claim.ticketId == ticket.id &&
                    claim.claimedPattern == pattern,
              ),
            ),
          );
          if (hasUnclaimedWin) {
            unclaimedWinSessionIds.add(session.id);
          }
        }
      }
      return (
        ticketCounts: ticketCounts,
        unclaimedWinSessionIds: unclaimedWinSessionIds,
        historyEntriesBySession: historyEntriesBySession,
      );
    });

final lobbySessionUpdatesTransportProvider =
    Provider<LobbySessionUpdatesTransport>((ref) {
      return StompLiveGameTransport();
    });

final roomDetailsProvider = FutureProvider.autoDispose.family<BingoRoom, int>((
  ref,
  roomId,
) {
  return ref.read(lobbyRepositoryProvider).getRoom(roomId);
});

final roomSessionsProvider = FutureProvider.autoDispose
    .family<List<GameSession>, int>((ref, roomId) {
      return ref.read(lobbyRepositoryProvider).getRoomSessions(roomId);
    });

class LobbyScreen extends ConsumerStatefulWidget {
  const LobbyScreen({super.key});

  @override
  ConsumerState<LobbyScreen> createState() => _LobbyScreenState();
}

class _LobbyScreenState extends ConsumerState<LobbyScreen>
    with WidgetsBindingObserver {
  late final LobbySessionUpdatesTransport _sessionUpdatesTransport;
  ProviderSubscription<AuthSessionState>? _authSessionSubscription;
  Timer? _reconnectTimer;
  Timer? _clockTimer;
  bool _isLobbyVisible = false;
  bool _isAppActive = true;
  bool _connecting = false;
  int _reconnectAttempts = 0;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _clockTimer = Timer.periodic(const Duration(seconds: 15), (_) {
      if (mounted && _isAppActive && _isLobbyVisible) setState(() {});
    });
    _sessionUpdatesTransport = ref.read(lobbySessionUpdatesTransportProvider);
    _authSessionSubscription = ref.listenManual(authSessionControllerProvider, (
      _,
      next,
    ) {
      if (next.isAuthenticated) {
        _connectSessionUpdates();
      } else {
        unawaited(_disconnectSessionUpdates());
      }
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final isVisible = TickerMode.valuesOf(context).enabled;
    if (_isLobbyVisible == isVisible) return;
    _isLobbyVisible = isVisible;
    if (_isLobbyVisible && _isAppActive) {
      unawaited(_refreshSessions());
      _connectSessionUpdates();
    } else {
      unawaited(_disconnectSessionUpdates());
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _isAppActive = state == AppLifecycleState.resumed;
    if (_isAppActive && _isLobbyVisible) {
      unawaited(_refreshSessions());
      _connectSessionUpdates();
    } else {
      unawaited(_disconnectSessionUpdates());
    }
  }

  Future<void> _refreshSessions() async {
    if (!mounted || !_isAppActive || !_isLobbyVisible) return;
    ref.invalidate(myGameSessionTicketCountsProvider);
    ref.invalidate(myWinClaimsProvider);
    try {
      await Future.wait([
        ref.refresh(activeSessionsProvider.future),
        ref.refresh(upcomingSessionsProvider.future),
        ref.refresh(liveSessionsProvider.future),
      ]);
    } on Object {
      // Each tab renders its own provider error state.
    }
  }

  void _connectSessionUpdates() {
    if (!mounted ||
        !_isAppActive ||
        !_isLobbyVisible ||
        _connecting ||
        _sessionUpdatesTransport.isConnected) {
      return;
    }
    final authSession = ref.read(authSessionControllerProvider).session;
    if (authSession == null || authSession.isExpired) return;
    final uri = ref.read(appConfigProvider).liveGameWebSocketUri;
    if (uri == null) {
      FlutterError.reportError(
        FlutterErrorDetails(
          exception: StateError('The live-game WebSocket URL is unavailable.'),
          library: 'bingo_player',
          context: ErrorDescription('connecting to lobby session updates'),
        ),
      );
      return;
    }

    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _connecting = true;
    unawaited(
      _sessionUpdatesTransport
          .connectToSessionUpdates(
            uri: uri,
            accessToken: authSession.accessToken,
            onSessionChanged: () => unawaited(_refreshSessions()),
            onError: _scheduleReconnect,
            onDisconnected: _scheduleReconnect,
          )
          .then((_) {
            if (!mounted) return;
            _reconnectAttempts = 0;
            unawaited(_refreshSessions());
          })
          .catchError((Object error, StackTrace stackTrace) {
            _scheduleReconnect(error);
          })
          .whenComplete(() {
            _connecting = false;
          }),
    );
  }

  void _scheduleReconnect([Object? error]) {
    if (!mounted ||
        !_isAppActive ||
        !_isLobbyVisible ||
        _reconnectTimer != null) {
      return;
    }
    if (error != null) {
      FlutterError.reportError(
        FlutterErrorDetails(
          exception: error,
          library: 'bingo_player',
          context: ErrorDescription('connecting to lobby session updates'),
        ),
      );
    }
    final delaySeconds = 1 << _reconnectAttempts.clamp(0, 4).toInt();
    _reconnectAttempts++;
    _reconnectTimer = Timer(Duration(seconds: delaySeconds), () {
      _reconnectTimer = null;
      _connectSessionUpdates();
    });
  }

  Future<void> _disconnectSessionUpdates() async {
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    try {
      await _sessionUpdatesTransport.disconnect();
    } catch (error, stackTrace) {
      FlutterError.reportError(
        FlutterErrorDetails(
          exception: error,
          stack: stackTrace,
          library: 'bingo_player',
          context: ErrorDescription('disconnecting lobby session updates'),
        ),
      );
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _clockTimer?.cancel();
    _authSessionSubscription?.close();
    unawaited(_disconnectSessionUpdates());
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final sessionsAsync = ref.watch(activeSessionsProvider);
    final purchasesEnabled = ref
        .watch(appConfigProvider)
        .playerTicketPurchasesEnabled;

    return DefaultTabController(
      length: 3,
      child: Scaffold(
        appBar: AppBar(
          centerTitle: false,
          titleSpacing: 24,
          toolbarHeight: 80,
          title: Text(
            localizations.homeGames,
            style: Theme.of(context).textTheme.headlineMedium?.copyWith(
              color: Colors.white,
              fontSize: 32,
              fontWeight: FontWeight.w800,
            ),
          ),
          bottom: TabBar(
            isScrollable: MediaQuery.textScalerOf(context).scale(1) > 1.15,
            tabAlignment: MediaQuery.textScalerOf(context).scale(1) > 1.15
                ? TabAlignment.start
                : TabAlignment.fill,
            tabs: [
              Tab(text: localizations.myGamesTab),
              Tab(text: localizations.upcomingGamesTab),
              Tab(text: localizations.liveGamesTab),
            ],
          ),
          actions: [
            const SupportShortcut(),
            IconButton(
              tooltip: localizations.gameHistoryTitle,
              onPressed: () => Navigator.of(context).push<void>(
                MaterialPageRoute<void>(
                  builder: (_) => const GameHistoryScreen(),
                ),
              ),
              icon: const Icon(Icons.sports_esports_outlined),
            ),
            IconButton(
              key: const ValueKey('lobby-refresh-button'),
              tooltip: localizations.refresh,
              onPressed: () => unawaited(_refreshSessions()),
              icon: const Icon(Icons.refresh),
            ),
          ],
        ),
        body: ResponsiveContent(
          child: sessionsAsync.when(
            skipLoadingOnRefresh: sessionsAsync.hasValue,
            loading: () => Center(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const CircularProgressIndicator(),
                  const SizedBox(height: 16),
                  Text(localizations.loading),
                ],
              ),
            ),
            error: (error, stack) => AppStatusView(
              title: localizations.errorGeneric,
              message:
                  userFacingApiError(error, localizations) ??
                  localizations.lobbyLoadError,
              onAction: () => unawaited(_refreshSessions()),
            ),
            data: (sessions) => TabBarView(
              children: [
                _MyGamesTab(
                  sessions: sessions,
                  onRefresh: _refreshSessions,
                  purchasesEnabled: purchasesEnabled,
                ),
                Consumer(
                  builder: (context, ref, child) {
                    final ticketCountsAsync =
                        ref.watch(authSessionControllerProvider).isAuthenticated
                        ? ref.watch(myGameSessionTicketCountsProvider)
                        : null;
                    return ref
                        .watch(upcomingSessionsProvider)
                        .when(
                          skipLoadingOnRefresh: true,
                          loading: () =>
                              const Center(child: CircularProgressIndicator()),
                          error: (error, stack) => AppStatusView(
                            title: localizations.errorGeneric,
                            message:
                                userFacingApiError(error, localizations) ??
                                localizations.lobbyLoadError,
                            onAction: () => unawaited(_refreshSessions()),
                          ),
                          data: (upcomingSessions) {
                            upcomingSessions.sort(
                              (a, b) => a.scheduledStartAt.compareTo(
                                b.scheduledStartAt,
                              ),
                            );
                            final sessions = ticketCountsAsync == null
                                ? _SessionList(
                                    sessions: upcomingSessions,
                                    emptyTitle: localizations.noUpcomingGames,
                                    emptyBody: localizations.lobbyEmptyBody,
                                    onRefresh: _refreshSessions,
                                    onBuy: (session) => buySessionTickets(
                                      context,
                                      ref,
                                      session,
                                    ),
                                    purchasesEnabled: purchasesEnabled,
                                  )
                                : ticketCountsAsync.when(
                                    skipLoadingOnRefresh: true,
                                    skipLoadingOnReload: true,
                                    loading: () => const Center(
                                      child: CircularProgressIndicator(),
                                    ),
                                    error: (error, stack) => AppStatusView(
                                      title: localizations.errorGeneric,
                                      message:
                                          userFacingApiError(
                                            error,
                                            localizations,
                                          ) ??
                                          localizations.gameHistoryLoadError,
                                      onAction: () => ref.invalidate(
                                        myGameSessionTicketCountsProvider,
                                      ),
                                    ),
                                    data: (myGames) => _SessionList(
                                      sessions: upcomingSessions,
                                      ownedTicketCounts: myGames.ticketCounts,
                                      emptyTitle: localizations.noUpcomingGames,
                                      emptyBody: localizations.lobbyEmptyBody,
                                      onRefresh: _refreshSessions,
                                      onBuy: (session) => buySessionTickets(
                                        context,
                                        ref,
                                        session,
                                      ),
                                      purchasesEnabled: purchasesEnabled,
                                    ),
                                  );
                            return sessions;
                          },
                        );
                  },
                ),
                Consumer(
                  builder: (context, ref, child) => ref
                      .watch(liveSessionsProvider)
                      .when(
                        skipLoadingOnRefresh: true,
                        loading: () =>
                            const Center(child: CircularProgressIndicator()),
                        error: (error, stack) => AppStatusView(
                          title: localizations.errorGeneric,
                          message:
                              userFacingApiError(error, localizations) ??
                              localizations.lobbyLoadError,
                          onAction: () => unawaited(_refreshSessions()),
                        ),
                        data: (liveSessions) => _SessionList(
                          watchOnly: true,
                          sessions: liveSessions
                            ..sort(
                              (a, b) => a.scheduledStartAt.compareTo(
                                b.scheduledStartAt,
                              ),
                            ),
                          emptyTitle: localizations.noLiveGames,
                          emptyBody: localizations.lobbyEmptyBody,
                          onRefresh: _refreshSessions,
                          onBuy: null,
                          purchasesEnabled: purchasesEnabled,
                        ),
                      ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _MyGamesTab extends ConsumerStatefulWidget {
  const _MyGamesTab({
    required this.sessions,
    required this.onRefresh,
    required this.purchasesEnabled,
  });

  final List<GameSession> sessions;
  final Future<void> Function() onRefresh;
  final bool purchasesEnabled;

  @override
  ConsumerState<_MyGamesTab> createState() => _MyGamesTabState();
}

class _MyGamesTabState extends ConsumerState<_MyGamesTab> {
  Future<void> _openCompletedGame(int sessionId) async {
    final localizations = AppLocalizations.of(context)!;
    final GameSession session;
    try {
      session = await ref.read(lobbyRepositoryProvider).getSession(sessionId);
    } on Object {
      if (!mounted) return;
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(localizations.errorGeneric)));
      return;
    }
    if (!mounted) return;
    await Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (_) => SessionDetailScreen(session: session),
      ),
    );
    if (mounted) await widget.onRefresh();
  }

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    return ref
        .watch(myGameSessionTicketCountsProvider)
        .when(
          skipLoadingOnRefresh: true,
          skipLoadingOnReload: true,
          loading: () => const Center(child: CircularProgressIndicator()),
          error: (error, stack) => AppStatusView(
            title: localizations.errorGeneric,
            message:
                userFacingApiError(error, localizations) ??
                localizations.gameHistoryLoadError,
            onAction: () => ref.invalidate(myGameSessionTicketCountsProvider),
          ),
          data: (myGames) {
            final activeSessions =
                widget.sessions
                    .where(
                      (session) =>
                          myGames.ticketCounts.containsKey(session.id) &&
                          const {
                            'OPEN',
                            'STARTED',
                            'DRAWING',
                          }.contains(session.state.toUpperCase()),
                    )
                    .toList()
                  ..sort(
                    (a, b) => a.scheduledStartAt.compareTo(b.scheduledStartAt),
                  );
            return _MyGamesList(
              activeSessions: activeSessions,
              historyEntriesBySession: myGames.historyEntriesBySession,
              ticketCounts: myGames.ticketCounts,
              sessions: widget.sessions,
              unclaimedWinSessionIds: myGames.unclaimedWinSessionIds,
              onRefresh: widget.onRefresh,
              onOpenGame: _openCompletedGame,
              onBuyMore: (session) => buySessionTickets(context, ref, session),
              purchasesEnabled: widget.purchasesEnabled,
            );
          },
        );
  }
}

class _MyGamesList extends ConsumerWidget {
  const _MyGamesList({
    required this.activeSessions,
    required this.onBuyMore,
    required this.purchasesEnabled,
    required this.historyEntriesBySession,
    required this.ticketCounts,
    required this.sessions,
    required this.unclaimedWinSessionIds,
    required this.onRefresh,
    required this.onOpenGame,
  });

  final List<GameSession> activeSessions;
  final ValueChanged<GameSession> onBuyMore;
  final bool purchasesEnabled;
  final Map<int, List<PlayerGameHistoryItem>> historyEntriesBySession;
  final Map<int, int> ticketCounts;
  final List<GameSession> sessions;
  final Set<int> unclaimedWinSessionIds;
  final Future<void> Function() onRefresh;
  final ValueChanged<int> onOpenGame;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final localizations = AppLocalizations.of(context)!;
    final now = DateTime.now();
    final cutoff = now.subtract(const Duration(days: 7));
    final completedGames =
        historyEntriesBySession.entries.where((entry) {
          final endedAt = entry.value.first.endedAt;
          return const {
                'CLOSED',
                'SETTLED',
              }.contains(entry.value.first.sessionState.toUpperCase()) &&
              endedAt != null &&
              !endedAt.isBefore(cutoff) &&
              !endedAt.isAfter(now);
        }).toList()..sort(
          (a, b) => b.value.first.endedAt!.compareTo(a.value.first.endedAt!),
        );
    final claimsAsync = ref.watch(myWinClaimsProvider);
    final claims = claimsAsync.valueOrNull ?? const <WinClaimRecord>[];
    final claimsBySession = <int, List<WinClaimRecord>>{};
    for (final claim in claims) {
      claimsBySession.putIfAbsent(claim.sessionId, () => []).add(claim);
    }

    return RefreshIndicator(
      onRefresh: onRefresh,
      child: ListView(
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 16),
        children: [
          Text(
            localizations.activeGamesFilter,
            style: Theme.of(context).textTheme.titleSmall,
          ),
          const SizedBox(height: 8),
          if (activeSessions.isEmpty)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Text(
                localizations.noMyGames,
                style: Theme.of(context).textTheme.bodySmall,
              ),
            )
          else
            _SessionList(
              sessions: activeSessions,
              ownedTicketCounts: ticketCounts,
              onBuyMore: onBuyMore,
              emptyTitle: localizations.noMyGames,
              emptyBody: localizations.myGamesEmptyBody,
              onRefresh: onRefresh,
              onBuy: null,
              purchasesEnabled: purchasesEnabled,
              embedded: true,
            ),
          const SizedBox(height: 8),
          Text(
            localizations.recentCompletedGames,
            style: Theme.of(context).textTheme.titleSmall,
          ),
          const SizedBox(height: 8),

          SizedBox(
            height: 4,
            child: claimsAsync.isLoading
                ? const LinearProgressIndicator()
                : null,
          ),
          if (claimsAsync.hasError)
            Padding(
              padding: const EdgeInsets.only(bottom: 12),
              child: TextButton.icon(
                onPressed: () => ref.invalidate(myWinClaimsProvider),
                icon: const Icon(Icons.refresh),
                label: Text(localizations.winClaimsLoadError),
              ),
            ),
          if (completedGames.isEmpty)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Text(
                localizations.noCompletedGames,
                style: Theme.of(context).textTheme.bodySmall,
              ),
            )
          else
            for (final game in completedGames)
              _CompletedGameCard(
                sessionId: game.key,
                entries: game.value,
                ticketCount: ticketCounts[game.key] ?? game.value.length,
                session: sessions
                    .where((session) => session.id == game.key)
                    .firstOrNull,
                unclaimedWin: unclaimedWinSessionIds.contains(game.key),
                claims: claimsBySession[game.key] ?? const [],
                onOpenGame: onOpenGame,
              ),
        ],
      ),
    );
  }
}

class _CompletedGameCard extends StatelessWidget {
  const _CompletedGameCard({
    required this.sessionId,
    required this.entries,
    required this.ticketCount,
    required this.session,
    required this.unclaimedWin,
    required this.claims,
    required this.onOpenGame,
  });

  final int sessionId;
  final List<PlayerGameHistoryItem> entries;
  final int ticketCount;
  final GameSession? session;
  final bool unclaimedWin;
  final List<WinClaimRecord> claims;
  final ValueChanged<int> onOpenGame;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final latestClaimByTicketPattern = <String, WinClaimRecord>{};
    for (final claim in claims) {
      final key = '${claim.ticketId}:${claim.claimedPattern}';
      final current = latestClaimByTicketPattern[key];
      if (current == null ||
          claim.updatedAt.isAfter(current.updatedAt) ||
          (claim.updatedAt.isAtSameMomentAs(current.updatedAt) &&
              claim.id > current.id)) {
        latestClaimByTicketPattern[key] = claim;
      }
    }
    final claimSummaries = latestClaimByTicketPattern.values
        .map(
          (claim) => (
            label: localizations.claimTicketStatus(
              formatTicketDisplayCode(
                claim.publicTicketCode ?? '',
                fallbackId: claim.ticketId,
              ),
              claim.claimedPattern.replaceAll('_', ' '),
              localizedWinClaimStatus(localizations, claim),
            ),
            tone: _claimStatusTone(claim),
          ),
        )
        .toSet()
        .toList();
    final theme = Theme.of(context);
    final fallbackStatus = unclaimedWin
        ? localizations.automaticClaimProcessing
        : localizations.completedGamesFilter;
    final action = localizations.viewGame;
    return Card(
      key: ValueKey('completed-game-$sessionId'),
      margin: const EdgeInsets.only(bottom: 8),
      elevation: 0,
      clipBehavior: Clip.antiAlias,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(12),
        side: BorderSide(color: theme.colorScheme.outlineVariant),
      ),
      child: InkWell(
        key: ValueKey('completed-game-action-$sessionId'),
        onTap: () => onOpenGame(sessionId),
        child: Semantics(
          button: true,
          label: action,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
            child: Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(
                        entries.first.sessionName.isEmpty
                            ? entries.first.roomName
                            : entries.first.sessionName,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.titleSmall,
                      ),
                      const SizedBox(height: 4),
                      Wrap(
                        spacing: 12,
                        runSpacing: 2,
                        children: [
                          if (entries.first.roomName !=
                              entries.first.sessionName)
                            Text(
                              entries.first.roomName,
                              style: theme.textTheme.bodySmall,
                            ),
                          Text(
                            '${localizations.ticketCountLabel}: $ticketCount',
                            style: theme.textTheme.bodySmall,
                          ),
                        ],
                      ),
                      const SizedBox(height: 4),
                      Wrap(
                        spacing: 6,
                        runSpacing: 4,
                        children: claimSummaries.isNotEmpty
                            ? [
                                for (var i = 0; i < claimSummaries.length; i++)
                                  _GameStatusBadge(
                                    key: ValueKey(
                                      'game-status-$sessionId-${claimSummaries[i].tone.name}-$i',
                                    ),
                                    label: claimSummaries[i].label,
                                    tone: claimSummaries[i].tone,
                                  ),
                              ]
                            : [
                                _GameStatusBadge(
                                  key: ValueKey(
                                    'game-status-$sessionId-${unclaimedWin ? 'available' : 'completed'}',
                                  ),
                                  label: fallbackStatus,
                                  tone: unclaimedWin
                                      ? _GameStatusTone.available
                                      : _GameStatusTone.completed,
                                ),
                              ],
                      ),
                    ],
                  ),
                ),
                const SizedBox(width: 8),
                Tooltip(
                  message: action,
                  child: Icon(
                    unclaimedWin
                        ? Icons.emoji_events_outlined
                        : Icons.chevron_right,
                    size: 22,
                    color: theme.colorScheme.primary,
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

enum _GameStatusTone {
  pending,
  paid,
  completed,
  approved,
  rejected,
  expired,
  available,
}

_GameStatusTone _claimStatusTone(WinClaimRecord claim) {
  switch (claim.prizeStatus?.toUpperCase()) {
    case 'SETTLED':
      return _GameStatusTone.paid;
    case 'EXPIRED':
    case 'VOID':
      return _GameStatusTone.expired;
  }
  return switch (claim.status.toUpperCase()) {
    'REJECTED' ||
    'FAILED_SERVER_VALIDATION' ||
    'DISQUALIFIED' => _GameStatusTone.rejected,
    'EXPIRED' || 'VOID' => _GameStatusTone.expired,
    'APPROVED' =>
      claim.prizeStatus?.toUpperCase() == 'PENDING'
          ? _GameStatusTone.pending
          : _GameStatusTone.approved,
    _ => _GameStatusTone.pending,
  };
}

class _GameStatusBadge extends StatelessWidget {
  const _GameStatusBadge({super.key, required this.label, required this.tone});
  final String label;
  final _GameStatusTone tone;

  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    final (background, foreground, icon) = switch (tone) {
      _GameStatusTone.pending || _GameStatusTone.available => (
        dark ? const Color(0xFF493814) : const Color(0xFFFFF3CD),
        dark ? const Color(0xFFFFE199) : const Color(0xFF7A4700),
        tone == _GameStatusTone.available
            ? Icons.emoji_events_outlined
            : Icons.schedule,
      ),
      _GameStatusTone.paid || _GameStatusTone.approved => (
        dark ? const Color(0xFF153C2A) : const Color(0xFFE6F4EA),
        dark ? const Color(0xFF90DFA9) : const Color(0xFF146C43),
        Icons.check_circle_outline,
      ),
      _GameStatusTone.completed => (
        dark ? const Color(0xFF142F50) : const Color(0xFFE8F0FE),
        dark ? const Color(0xFFABCAFF) : const Color(0xFF1A4C8B),
        Icons.task_alt,
      ),
      _GameStatusTone.rejected => (
        dark ? const Color(0xFF4E2020) : const Color(0xFFFEE2E2),
        dark ? const Color(0xFFFFB4AB) : const Color(0xFF991B1B),
        Icons.cancel_outlined,
      ),
      _GameStatusTone.expired => (
        dark ? const Color(0xFF2D3440) : const Color(0xFFE8EBEF),
        dark ? const Color(0xFFC3C9D3) : const Color(0xFF465362),
        Icons.event_busy_outlined,
      ),
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(6),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(icon, size: 14, color: foreground),
          const SizedBox(width: 4),
          Flexible(
            child: Text(
              label,
              style: Theme.of(context).textTheme.labelSmall?.copyWith(
                color: foreground,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _SessionList extends StatelessWidget {
  const _SessionList({
    required this.sessions,
    required this.emptyTitle,
    required this.emptyBody,
    required this.onRefresh,
    required this.onBuy,
    required this.purchasesEnabled,
    this.watchOnly = false,
    this.embedded = false,
    this.ownedTicketCounts,
    this.onBuyMore,
  });
  final List<GameSession> sessions;
  final String emptyTitle;
  final String emptyBody;
  final Future<void> Function() onRefresh;
  final ValueChanged<GameSession>? onBuy;
  final bool purchasesEnabled;
  final bool watchOnly;
  final bool embedded;
  final Map<int, int>? ownedTicketCounts;
  final ValueChanged<GameSession>? onBuyMore;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final list = sessions.isEmpty
        ? ListView(
            shrinkWrap: embedded,
            physics: embedded
                ? const NeverScrollableScrollPhysics()
                : const AlwaysScrollableScrollPhysics(),
            children: [
              const SizedBox(height: 120),
              AppStatusView(title: emptyTitle, message: emptyBody),
            ],
          )
        : ListView.builder(
            key: ValueKey(
              'player-sessions-${onBuy == null ? 'history' : 'upcoming'}',
            ),
            shrinkWrap: embedded,
            physics: embedded
                ? const NeverScrollableScrollPhysics()
                : const AlwaysScrollableScrollPhysics(),
            padding: embedded ? EdgeInsets.zero : const EdgeInsets.all(16),
            itemCount: sessions.length,
            itemBuilder: (context, index) {
              final session = sessions[index];
              final isLive = const {
                'STARTED',
                'DRAWING',
              }.contains(session.state.toUpperCase());
              final now = DateTime.now();
              final prizeIsFinal =
                  session.startedAt != null ||
                  !now.isBefore(
                    session.scheduledStartAt.subtract(
                      const Duration(minutes: 1),
                    ),
                  ) ||
                  const {
                    'STARTED',
                    'DRAWING',
                    'CLOSED',
                    'SETTLED',
                  }.contains(session.state.toUpperCase());
              final prizeTicketCount = prizeIsFinal
                  ? session.ticketCount
                  : session.sessionCapacity;
              final configuredPrizePool = session.configuredPrizes.fold<BigInt>(
                BigInt.zero,
                (total, prize) =>
                    total + (parseAmountMinorUnits(prize.amount) ?? BigInt.zero),
              );
              final ticketPriceMinor = parseAmountMinorUnits(session.ticketPrice);
              final prizePercentageMinor =
                  parseAmountMinorUnits(session.prizePercentage);
              final prizeAmountMinor = ticketPriceMinor == null
                  ? null
                  : prizePercentageMinor != null &&
                        prizePercentageMinor > BigInt.zero
                  ? percentageOfMinorUnits(
                      ticketPriceMinor * BigInt.from(prizeTicketCount),
                      session.prizePercentage,
                    )
                  : session.sessionCapacity > 0 &&
                        configuredPrizePool > BigInt.zero
                  ? prorateMinorUnits(
                      configuredPrizePool,
                      prizeTicketCount,
                      session.sessionCapacity,
                    )
                  : BigInt.zero;
              final prizeAmount = prizeAmountMinor == null
                  ? null
                  : minorUnitsToAmount(prizeAmountMinor);
              final ownedTicketCount = ownedTicketCounts?[session.id];
              final salesCutoff =
                  session.ticketSalesCutoffAt ??
                  (session.ticketSalesCloseOnSessionStart == true
                      ? session.scheduledStartAt
                      : null);
              final canBuyMore =
                  ownedTicketCount != null &&
                  onBuyMore != null &&
                  purchasesEnabled &&
                  session.state.toUpperCase() == 'OPEN' &&
                  session.availableSeats > 0 &&
                  (session.maxTicketsPerPlayer == null ||
                      ownedTicketCount < session.maxTicketsPerPlayer!) &&
                  (salesCutoff == null || now.isBefore(salesCutoff));
              if (!embedded && onBuy != null) {
                return Padding(
                  padding: const EdgeInsets.only(bottom: 8),
                  child: _UpcomingSessionCard(
                    session: session,
                    prizeAmount: prizeAmount,
                    ownedTicketCount: ownedTicketCount,
                    onBuy: () {
                      if (session.availableSeats > 0 && purchasesEnabled) {
                        onBuy!(session);
                        return;
                      }
                      final message = session.availableSeats <= 0
                          ? localizations.ticketsSoldOutTitle
                          : localizations.ticketPurchaseDisabledBody;
                      ScaffoldMessenger.of(
                        context,
                      ).showSnackBar(SnackBar(content: Text(message)));
                    },
                    onRules: () => Navigator.of(context).push(
                      MaterialPageRoute<void>(
                        builder: (_) => GameRulesScreen(session: session),
                      ),
                    ),
                  ),
                );
              }
              if (embedded) {
                return Card(
                  margin: const EdgeInsets.only(bottom: 8),
                  elevation: 0,
                  clipBehavior: Clip.antiAlias,
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(12),
                    side: BorderSide(
                      color: Theme.of(context).colorScheme.outlineVariant,
                    ),
                  ),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      ListTile(
                        key: ValueKey('live-game-${session.id}'),
                        contentPadding: const EdgeInsets.symmetric(
                          horizontal: 12,
                          vertical: 2,
                        ),
                        title: Text(
                          session.sessionName,
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                          style: Theme.of(context).textTheme.titleSmall,
                        ),
                        subtitle: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Text(
                              '${localizations.ticketCountLabel}: $ownedTicketCount',
                              style: Theme.of(context).textTheme.bodySmall,
                            ),
                            Text(
                              isLive
                                  ? localizations.liveGameTitle
                                  : '${localizations.gameStarts}: ${EthiopianDateTime.deviceDateTime(session.scheduledStartAt, languageCode: Localizations.localeOf(context).languageCode)}',
                              style: Theme.of(context).textTheme.bodySmall,
                            ),
                          ],
                        ),
                        trailing: Tooltip(
                          message: isLive
                              ? localizations.liveGameTitle
                              : localizations.myTicketsTitle,
                          child: const Icon(Icons.chevron_right, size: 22),
                        ),
                        onTap: () => Navigator.of(context).push(
                          MaterialPageRoute<void>(
                            builder: (_) =>
                                SessionDetailScreen(session: session),
                          ),
                        ),
                      ),
                      if (canBuyMore)
                        Align(
                          alignment: AlignmentDirectional.centerEnd,
                          child: TextButton.icon(
                            key: ValueKey('buy-more-tickets-${session.id}'),
                            onPressed: () => onBuyMore!(session),
                            icon: const Icon(
                              Icons.add_shopping_cart_outlined,
                              size: 18,
                            ),
                            label: Text(localizations.buyMoreTicketsButton),
                          ),
                        ),
                    ],
                  ),
                );
              }
              return Padding(
                padding: const EdgeInsets.only(bottom: 12),
                child: SectionCard(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        session.sessionName,
                        style: Theme.of(context).textTheme.titleLarge,
                      ),
                      Text(
                        '${localizations.gameStarts}: ${EthiopianDateTime.deviceDateTime(session.scheduledStartAt, languageCode: Localizations.localeOf(context).languageCode)}',
                      ),
                      if (ownedTicketCount != null)
                        Text(
                          '${localizations.ticketCountLabel}: $ownedTicketCount',
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                      const SizedBox(height: 8),
                      Wrap(
                        spacing: 12,
                        runSpacing: 4,
                        children: [
                          Text(
                            '${localizations.roomPriceLabel}: ${formatCurrencyAmount(session.ticketPrice, session.currency, localizations.localeName)}',
                            style: Theme.of(context).textTheme.bodySmall,
                          ),
                          if (onBuy != null)
                            Text(
                              '${localizations.gamePatterns}: ${session.configuredPatterns.isEmpty ? localizations.ticketPatternsUnavailable : session.configuredPatterns.map((pattern) => pattern.replaceAll('_', ' ')).join(', ')}',
                              style: Theme.of(context).textTheme.bodySmall,
                            ),
                          if (prizeAmount != null &&
                              (parseAmountMinorUnits(prizeAmount) ??
                                      BigInt.zero) >
                                  BigInt.zero)
                            Text(
                              '${prizeIsFinal ? localizations.prizeIsLabel : '${localizations.prizeLabel}: ${localizations.prizeUpToLabel}'} ${formatCurrencyAmount(prizeAmount, session.currency, localizations.localeName)}',
                              style: Theme.of(context).textTheme.bodySmall,
                            ),
                        ],
                      ),
                      const SizedBox(height: 10),
                      Row(
                        children: [
                          Expanded(
                            child: OutlinedButton(
                              key: ValueKey('session-details-${session.id}'),
                              onPressed: () => Navigator.of(context).push(
                                MaterialPageRoute<void>(
                                  builder: (_) =>
                                      GameRulesScreen(session: session),
                                ),
                              ),
                              child: Text(localizations.gameRules),
                            ),
                          ),
                          if (onBuy != null) ...[
                            const SizedBox(width: 8),
                            Expanded(
                              child: FilledButton(
                                key: ValueKey('buy-tickets-${session.id}'),
                                onPressed:
                                    session.availableSeats > 0 &&
                                        purchasesEnabled
                                    ? () => onBuy!(session)
                                    : () {
                                        final message =
                                            session.availableSeats <= 0
                                            ? localizations.ticketsSoldOutTitle
                                            : localizations
                                                  .ticketPurchaseDisabledBody;
                                        ScaffoldMessenger.of(
                                          context,
                                        ).showSnackBar(
                                          SnackBar(content: Text(message)),
                                        );
                                      },
                                child: Text(
                                  ownedTicketCount != null &&
                                          ownedTicketCount > 0
                                      ? localizations.buyMoreTicketsButton
                                      : localizations.buyTicketsButton,
                                ),
                              ),
                            ),
                          ] else ...[
                            const SizedBox(width: 8),
                            Expanded(
                              child: FilledButton.icon(
                                key: ValueKey('live-game-${session.id}'),
                                onPressed: () => Navigator.of(context).push(
                                  MaterialPageRoute<void>(
                                    builder: (_) => watchOnly
                                        ? WatchGameScreen(session: session)
                                        : SessionDetailScreen(session: session),
                                  ),
                                ),
                                icon: const Icon(Icons.sports_esports_outlined),
                                label: Text(
                                  watchOnly
                                      ? 'Watch game'
                                      : isLive
                                      ? localizations.liveGameTitle
                                      : localizations.myTicketsTitle,
                                ),
                              ),
                            ),
                          ],
                        ],
                      ),
                      if (canBuyMore)
                        Align(
                          alignment: AlignmentDirectional.centerEnd,
                          child: TextButton.icon(
                            key: ValueKey('buy-more-tickets-${session.id}'),
                            onPressed: () => onBuyMore!(session),
                            icon: const Icon(Icons.add_shopping_cart_outlined),
                            label: Text(localizations.buyMoreTicketsButton),
                          ),
                        ),
                    ],
                  ),
                ),
              );
            },
          );
    return embedded
        ? list
        : RefreshIndicator(onRefresh: onRefresh, child: list);
  }
}

class _UpcomingSessionCard extends StatelessWidget {
  const _UpcomingSessionCard({
    required this.session,
    required this.prizeAmount,
    required this.ownedTicketCount,
    required this.onBuy,
    required this.onRules,
  });

  final GameSession session;
  final String? prizeAmount;
  final int? ownedTicketCount;
  final VoidCallback onBuy;
  final VoidCallback onRules;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final colors = Theme.of(context).colorScheme;
    final startsAt = EthiopianDateTime.deviceDateTime(
      session.scheduledStartAt,
      languageCode: Localizations.localeOf(context).languageCode,
    );
    return Card(
      clipBehavior: Clip.antiAlias,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(PlayerRadii.card),
        side: BorderSide(color: colors.outlineVariant),
      ),
      child: Padding(
        padding: const EdgeInsets.all(10),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.center,
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        session.sessionName,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: Theme.of(context).textTheme.titleLarge?.copyWith(
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      const SizedBox(height: 2),
                      Row(
                        children: [
                          Icon(
                            Icons.event_outlined,
                            size: 18,
                            color: colors.onSurfaceVariant,
                          ),
                          const SizedBox(width: 4),
                          Expanded(
                            child: Text(
                              startsAt,
                              maxLines: 2,
                              overflow: TextOverflow.ellipsis,
                              style: Theme.of(context).textTheme.bodyMedium
                                  ?.copyWith(color: colors.onSurfaceVariant),
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
              ],
            ),
            const SizedBox(height: 6),
            Divider(height: 1, color: colors.outlineVariant),
            const SizedBox(height: 6),
            Row(
              children: [
                Expanded(
                  child: _UpcomingSessionMetric(
                    label: localizations.roomPriceLabel,
                    value: formatCurrencyAmount(
                      session.ticketPrice,
                      session.currency,
                      localizations.localeName,
                    ),
                  ),
                ),
                Container(
                  width: 1,
                  height: 30,
                  color: colors.outlineVariant,
                  margin: const EdgeInsets.symmetric(horizontal: 12),
                ),
                Expanded(
                  child: _UpcomingSessionMetric(
                    label: localizations.maxPrizeLabel,
                    value: formatCurrencyAmount(
                      prizeAmount,
                      session.currency,
                      localizations.localeName,
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 6),
            Row(
              children: [
                Expanded(
                  child: OutlinedButton(
                    key: ValueKey('session-details-${session.id}'),
                    onPressed: onRules,
                    style: _compactUpcomingActionStyle,
                    child: Text(localizations.gameRules),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: FilledButton(
                    key: ValueKey('buy-tickets-${session.id}'),
                    onPressed: session.availableSeats <= 0 ? null : onBuy,
                    style: _compactUpcomingActionStyle,
                    child: Text(
                      session.availableSeats <= 0
                          ? localizations.ticketsSoldOutTitle
                          : ownedTicketCount != null && ownedTicketCount! > 0
                          ? localizations.buyMoreTicketsButton
                          : localizations.buyTicketsButton,
                    ),
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

const _compactUpcomingActionStyle = ButtonStyle(
  minimumSize: WidgetStatePropertyAll(Size(0, 38)),
  padding: WidgetStatePropertyAll(EdgeInsets.symmetric(horizontal: 8)),
  tapTargetSize: MaterialTapTargetSize.shrinkWrap,
  visualDensity: VisualDensity.compact,
);

class _UpcomingSessionMetric extends StatelessWidget {
  const _UpcomingSessionMetric({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: Theme.of(
            context,
          ).textTheme.bodySmall?.copyWith(color: colors.onSurfaceVariant),
        ),
        const SizedBox(height: 2),
        SizedBox(
          width: double.infinity,
          child: FittedBox(
            fit: BoxFit.scaleDown,
            alignment: AlignmentDirectional.centerStart,
            child: Text(
              value,
              style: Theme.of(context).textTheme.titleLarge?.copyWith(
                fontSize: 20,
                fontWeight: FontWeight.w700,
              ),
            ),
          ),
        ),
      ],
    );
  }
}

Future<void> buySessionTickets(
  BuildContext context,
  WidgetRef ref,
  GameSession session, {
  bool openGameAfterPurchase = true,
}) async {
  final localizations = AppLocalizations.of(context)!;
  final int owned;
  try {
    owned =
        (await ref
                .read(gameRepositoryProvider)
                .getMyTickets(session.id, page: 0, size: 1))
            .totalElements;
  } catch (_) {
    if (context.mounted) {
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(localizations.errorGeneric)));
    }
    return;
  }
  final remainingCapacity = session.availableSeats;
  final remainingPlayerLimit = session.maxTicketsPerPlayer == null
      ? remainingCapacity
      : session.maxTicketsPerPlayer! - owned;
  final maxQuantity = remainingPlayerLimit.clamp(0, remainingCapacity).toInt();
  if (maxQuantity == 0) {
    if (context.mounted) {
      final message = session.availableSeats == 0
          ? localizations.ticketsSoldOutTitle
          : localizations.ticketLimitReachedTitle;
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(message)));
    }
    return;
  }
  if (!context.mounted) return;
  final selected = await showTicketQuantityDialog(
    context: context,
    session: session,
    maxQuantity: maxQuantity,
    submitLabel: localizations.buyTicketsButton,
  );
  if (selected == null || !context.mounted) return;
  var confirmedQuantity = selected;
  var confirmedSession = session;
  var insufficientBalance = false;
  try {
    final result = await purchaseAvailableTickets(
      context: context,
      initialSession: session,
      requestedCount: selected,
      loadSession: () =>
          ref.read(gameRepositoryProvider).getSession(session.id),
      purchase: (count, quote) async {
        confirmedQuantity = count;
        confirmedSession = quote;
        return runWithProgressDialog<PurchaseFlowResult?>(
          context: context,
          message: localizations.loading,
          operation: () async {
            final wallet = await ref
                .read(walletRepositoryProvider)
                .getBalance();
            final priceMinor = parseAmountMinorUnits(quote.ticketPrice);
            final balanceMinor = parseAmountMinorUnits(wallet.totalBalance);
            if (priceMinor == null || balanceMinor == null) {
              throw StateError('The wallet or game quote returned an invalid amount.');
            }
            final totalMinor = priceMinor * BigInt.from(count);
            if (balanceMinor < totalMinor) {
              insufficientBalance = true;
              return null;
            }
            final controllerSubscription = ref.listenManual(
              liveGameControllerProvider(session.id),
              (_, _) {},
            );
            try {
              return await ref
                  .read(liveGameControllerProvider(session.id).notifier)
                  .purchaseTickets(
                    count,
                    expectedTicketPrice: quote.ticketPrice,
                    expectedCurrency: quote.currency,
                  );
            } finally {
              controllerSubscription.close();
            }
          },
        );
      },
    );
    if (!context.mounted) return;
    if (result == null) {
      if (!insufficientBalance) return;
      final totalMinor = parseAmountMinorUnits(confirmedSession.ticketPrice);
      if (totalMinor == null) {
        throw StateError('The game quote returned an invalid ticket price.');
      }
      final total = minorUnitsToAmount(
        totalMinor * BigInt.from(confirmedQuantity),
      );
      await showDialog<void>(
        context: context,
        builder: (dialogContext) {
          final colors = Theme.of(dialogContext).colorScheme;
          return AlertDialog(
            icon: Container(
              width: 56,
              height: 56,
              decoration: BoxDecoration(
                color: colors.errorContainer,
                shape: BoxShape.circle,
              ),
              child: Icon(
                Icons.account_balance_wallet_outlined,
                color: colors.onErrorContainer,
              ),
            ),
            title: Text(
              localizations.balanceTitle,
              textAlign: TextAlign.center,
            ),
            content: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 360),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    localizations.insufficientTicketBalance(
                      formatCurrencyAmount(
                        total,
                        null,
                        localizations.localeName,
                        minimumFractionDigits: 2,
                      ),
                      confirmedSession.currency,
                    ),
                  ),
                  const SizedBox(height: 16),
                  Container(
                    width: double.infinity,
                    padding: const EdgeInsets.all(14),
                    decoration: BoxDecoration(
                      color: colors.primaryContainer,
                      borderRadius: BorderRadius.circular(14),
                    ),
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Icon(
                          Icons.phone_android_rounded,
                          color: colors.onPrimaryContainer,
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Text(
                            localizations.insufficientBalanceDepositPrompt,
                            style: TextStyle(color: colors.onPrimaryContainer),
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(dialogContext),
                child: Text(localizations.cancel),
              ),
              FilledButton.icon(
                icon: const Icon(Icons.add_card_rounded),
                onPressed: () {
                  Navigator.pop(dialogContext);
                  if (!context.mounted) return;
                  Navigator.of(context).push<void>(
                    MaterialPageRoute<void>(
                      builder: (_) => const DepositSubmissionScreen(),
                    ),
                  );
                },
                label: Text(localizations.depositWithTelebirrButton),
              ),
            ],
          );
        },
      );
      return;
    }
    ref.invalidate(walletBalanceProvider);
    ref.invalidate(activeSessionsProvider);
    ref.invalidate(upcomingSessionsProvider);
    ref.invalidate(myGameSessionTicketCountsProvider);
    final purchased = result.purchasedCount > 0;
    final resultMessage = result.error == null
        ? localizations.ticketsPurchasedCount(result.purchasedCount)
        : '${purchased ? '${localizations.ticketsPurchasedCount(result.purchasedCount)}. ' : ''}${result.error!.userMessage(localizations)}';
    await showDialog<void>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        icon: Icon(
          purchased ? Icons.check_circle_outline : Icons.error_outline,
          color: purchased
              ? Theme.of(dialogContext).colorScheme.primary
              : Theme.of(dialogContext).colorScheme.error,
        ),
        title: Text(
          purchased
              ? localizations.purchaseSuccess
              : localizations.errorGeneric,
        ),
        content: Text(resultMessage),
        actions: [
          FilledButton(
            onPressed: () => Navigator.pop(dialogContext),
            child: Text(localizations.confirm),
          ),
        ],
      ),
    );
    if (result.purchasedCount > 0 && context.mounted && openGameAfterPurchase) {
      await Navigator.of(context).push<void>(
        MaterialPageRoute<void>(
          builder: (_) => SessionDetailScreen(session: session),
        ),
      );
    }
  } catch (_) {
    if (context.mounted) {
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(localizations.errorGeneric)));
    }
  }
}

class RoomDetailsScreen extends ConsumerWidget {
  const RoomDetailsScreen({super.key, required this.roomId});

  final int roomId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final localizations = AppLocalizations.of(context)!;
    final roomAsync = ref.watch(roomDetailsProvider(roomId));
    final sessionsAsync = ref.watch(roomSessionsProvider(roomId));

    return Scaffold(
      appBar: AppBar(title: Text(localizations.roomDetails)),
      body: ResponsiveContent(
        child: roomAsync.when(
          loading: () => Center(child: Text(localizations.loading)),
          error: (error, stack) => AppStatusView(
            title: localizations.errorGeneric,
            message:
                userFacingApiError(error, localizations) ??
                localizations.roomDetailsLoadError,
            onAction: () {
              ref.invalidate(roomDetailsProvider(roomId));
              ref.invalidate(roomSessionsProvider(roomId));
            },
          ),
          data: (room) => RefreshIndicator(
            onRefresh: () async {
              ref.invalidate(roomDetailsProvider(roomId));
              ref.invalidate(roomSessionsProvider(roomId));
            },
            child: ListView(
              physics: const AlwaysScrollableScrollPhysics(),
              padding: const EdgeInsets.all(16),
              children: [
                SectionCard(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        room.name,
                        key: const ValueKey('room-detail-name'),
                        style: Theme.of(context).textTheme.headlineSmall,
                      ),
                      if (room.description?.isNotEmpty == true) ...[
                        const SizedBox(height: 8),
                        Text(room.description!),
                      ],
                      const SizedBox(height: 12),
                      _DetailLine(
                        localizations.roomPriceLabel,
                        formatCurrencyAmount(
                          room.ticketPrice,
                          room.currency,
                          localizations.localeName,
                        ),
                      ),
                      _DetailLine(
                        localizations.roomScheduleLabel,
                        '${room.scheduleRule} (${room.timezone})',
                      ),
                      _DetailLine(
                        localizations.roomCapacityLabel,
                        room.sessionCapacity.toString(),
                      ),
                      _DetailLine(
                        localizations.sessionStatusLabel,
                        localizations.roomStatusActive,
                      ),
                      if (room.configuredPatterns.isNotEmpty)
                        _DetailLine(
                          localizations.gamePatterns,
                          room.configuredPatterns.join(', '),
                        ),
                    ],
                  ),
                ),
                const SizedBox(height: 16),
                Text(
                  localizations.roomSessions,
                  style: Theme.of(context).textTheme.titleLarge,
                ),
                const SizedBox(height: 8),
                sessionsAsync.when(
                  loading: () => Padding(
                    padding: const EdgeInsets.all(24),
                    child: Center(child: Text(localizations.loading)),
                  ),
                  error: (error, stack) => AppStatusView(
                    title: localizations.errorGeneric,
                    message:
                        userFacingApiError(error, localizations) ??
                        localizations.sessionsLoadError,
                    onAction: () =>
                        ref.invalidate(roomSessionsProvider(roomId)),
                  ),
                  data: (sessions) => sessions.isEmpty
                      ? SectionCard(
                          key: ValueKey('room-sessions-loaded-$roomId'),
                          child: Text(localizations.sessionsEmpty),
                        )
                      : Column(
                          key: ValueKey('room-sessions-loaded-$roomId'),
                          children: sessions
                              .map(
                                (session) => Padding(
                                  padding: const EdgeInsets.only(bottom: 10),
                                  child: _SessionCard(session: session),
                                ),
                              )
                              .toList(),
                        ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _SessionCard extends StatelessWidget {
  const _SessionCard({required this.session});

  final GameSession session;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final isTerminal = const {
      'CANCELLED',
      'CLOSED',
      'SETTLED',
    }.contains(session.state.toUpperCase());
    final hasOpenClaimWindow =
        session.state.toUpperCase() == 'CLOSED' &&
        session.endedAt != null &&
        session.claimWindowSeconds != null &&
        DateTime.now().isBefore(
          session.endedAt!.add(Duration(seconds: session.claimWindowSeconds!)),
        );
    final canOpenLiveGame =
        hasOpenClaimWindow ||
        const {
          'OPEN',
          'STARTED',
          'DRAWING',
        }.contains(session.state.toUpperCase());
    return SectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            session.sessionName,
            style: Theme.of(context).textTheme.titleMedium,
          ),
          const SizedBox(height: 6),
          Chip(
            label: Text(
              isTerminal
                  ? localizations.sessionUnavailable(session.state)
                  : localizations.sessionStatus(session.state),
            ),
          ),
          _DetailLine(
            localizations.sessionSchedule,
            EthiopianDateTime.deviceDateTime(
              session.scheduledStartAt,
              languageCode: Localizations.localeOf(context).languageCode,
            ),
          ),
          _DetailLine(
            localizations.roomPriceLabel,
            formatCurrencyAmount(
              session.ticketPrice,
              session.currency,
              localizations.localeName,
            ),
          ),
          _DetailLine(
            localizations.roomCapacityLabel,
            session.sessionCapacity.toString(),
          ),
          if (session.configuredPatterns.isNotEmpty)
            _DetailLine(
              localizations.gamePatterns,
              session.configuredPatterns.join(', '),
            ),
          const SizedBox(height: 8),
          Align(
            alignment: Alignment.centerRight,
            child: OutlinedButton.icon(
              key: ValueKey('ticket-preview-${session.id}'),
              onPressed: () => Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => TicketPreviewScreen(
                    sessionId: session.id,
                    roomId: session.roomId,
                  ),
                ),
              ),
              icon: const Icon(Icons.confirmation_number_outlined),
              label: Text(localizations.ticketPreviewButton),
            ),
          ),
          if (canOpenLiveGame) ...[
            const SizedBox(height: 8),
            Align(
              alignment: Alignment.centerRight,
              child: FilledButton.icon(
                key: ValueKey('live-game-${session.id}'),
                onPressed: () => Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => SessionDetailScreen(session: session),
                  ),
                ),
                icon: const Icon(Icons.sports_esports_outlined),
                label: Text(localizations.liveGameTitle),
              ),
            ),
          ],
        ],
      ),
    );
  }
}

class _DetailLine extends StatelessWidget {
  const _DetailLine(this.label, this.value);

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(top: 8),
    child: Text('$label: $value'),
  );
}
