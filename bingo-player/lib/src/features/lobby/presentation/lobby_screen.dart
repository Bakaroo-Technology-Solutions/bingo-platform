import 'package:bingo_player/src/features/game/presentation/watch_game_screen.dart';
import 'dart:async';

import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/features/support/presentation/support_shortcut.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/widgets/app_status_view.dart';
import 'package:bingo_player/src/core/widgets/purchase_progress_dialog.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/features/lobby/data/lobby_repository.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:bingo_player/src/features/game/presentation/session_detail_screen.dart';
import 'package:bingo_player/src/features/player_content/presentation/game_history_screen.dart';
import 'package:bingo_player/src/features/lobby/presentation/ticket_preview_screen.dart';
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
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

const int _maxTicketPurchaseQuantity = 10;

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
        fetch: (page, size) => repository.getMyWinClaims(
          page: page,
          size: size,
        ),
        keyOf: (claim) => claim.id,
      );
      return claims;
    });

final unsettledWinClaimsProvider =
    FutureProvider.autoDispose<List<WinClaimRecord>>((ref) async {
      final claims = await ref.watch(myWinClaimsProvider.future);
      final claimsByWin = <(int, String), List<WinClaimRecord>>{};
      for (final claim in claims) {
        claimsByWin
            .putIfAbsent((claim.ticketId, claim.claimedPattern), () => [])
            .add(claim);
      }
      final unsettledClaims = <WinClaimRecord>[];
      for (final claimsForWin in claimsByWin.values) {
        if (claimsForWin.any((claim) => claim.prizeStatus == 'SETTLED')) {
          continue;
        }
        final candidates = claimsForWin.where(_isUnsettledWinClaim).toList();
        if (candidates.isNotEmpty) {
          unsettledClaims.add(
            candidates.firstWhere(
              (claim) => claim.status == 'APPROVED',
              orElse: () => candidates.first,
            ),
          );
        }
      }
      return unsettledClaims;
    });

bool _isUnsettledWinClaim(WinClaimRecord claim) =>
    claim.serverValidationPassed &&
    const {'PENDING_REVIEW', 'APPROVED'}.contains(claim.status) &&
    claim.prizeStatus != 'SETTLED' &&
    claim.prizeStatus != 'VOID';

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
  bool _isLobbyVisible = false;
  bool _isAppActive = true;
  bool _connecting = false;
  int _reconnectAttempts = 0;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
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
    ref.invalidate(unsettledWinClaimsProvider);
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
      length: 4,
      child: Scaffold(
        appBar: AppBar(
          title: const Text('Bingo'),
          bottom: TabBar(
            isScrollable: true,
            tabs: [
              Tab(text: localizations.myGamesTab),
              Tab(text: localizations.upcomingGamesTab),
              Tab(text: localizations.liveGamesTab),
              Tab(text: localizations.unsettledWinsTab),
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
              message: localizations.lobbyLoadError,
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
                  builder: (context, ref, child) => ref
                      .watch(upcomingSessionsProvider)
                      .when(
                        skipLoadingOnRefresh: true,
                        loading: () =>
                            const Center(child: CircularProgressIndicator()),
                        error: (error, stack) => AppStatusView(
                          title: localizations.errorGeneric,
                          message: localizations.lobbyLoadError,
                          onAction: () => unawaited(_refreshSessions()),
                        ),
                        data: (upcomingSessions) => _SessionList(
                          sessions: upcomingSessions
                            ..sort(
                              (a, b) => a.scheduledStartAt.compareTo(
                                b.scheduledStartAt,
                              ),
                            ),
                          emptyTitle: localizations.noUpcomingGames,
                          emptyBody: localizations.lobbyEmptyBody,
                          onRefresh: _refreshSessions,
                          onBuy: (session) =>
                              _buyTickets(context, ref, session),
                          purchasesEnabled: purchasesEnabled,
                        ),
                      ),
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
                          message: localizations.lobbyLoadError,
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
                const _UnsettledWinsTab(),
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
  bool _showCompletedGames = false;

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
          loading: () => const Center(child: CircularProgressIndicator()),
          error: (error, stack) => AppStatusView(
            title: localizations.errorGeneric,
            message: localizations.gameHistoryLoadError,
            onAction: () =>
                ref.invalidate(myGameSessionTicketCountsProvider),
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
                    (a, b) =>
                        a.scheduledStartAt.compareTo(b.scheduledStartAt),
                  );
            return Column(
              children: [
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 12, 16, 8),
                  child: Wrap(
                    spacing: 8,
                    children: [
                      ChoiceChip(
                        key: const ValueKey('my-games-active-filter'),
                        label: Text(localizations.activeGamesFilter),
                        selected: !_showCompletedGames,
                        onSelected: (_) =>
                            setState(() => _showCompletedGames = false),
                      ),
                      ChoiceChip(
                        key: const ValueKey('my-games-completed-filter'),
                        label: Text(localizations.completedGamesFilter),
                        selected: _showCompletedGames,
                        onSelected: (_) =>
                            setState(() => _showCompletedGames = true),
                      ),
                    ],
                  ),
                ),
                Expanded(
                  child: _showCompletedGames
                      ? _CompletedGamesList(
                          historyEntriesBySession:
                              myGames.historyEntriesBySession,
                          ticketCounts: myGames.ticketCounts,
                          sessions: widget.sessions,
                          unclaimedWinSessionIds:
                              myGames.unclaimedWinSessionIds,
                          onRefresh: widget.onRefresh,
                          onOpenGame: _openCompletedGame,
                        )
                      : _SessionList(
                          sessions: activeSessions,
                          ownedTicketCounts: myGames.ticketCounts,
                          onBuyMore: (session) =>
                              _buyTickets(context, ref, session),
                          emptyTitle: localizations.noMyGames,
                          emptyBody: localizations.myGamesEmptyBody,
                          onRefresh: widget.onRefresh,
                          onBuy: null,
                          purchasesEnabled: widget.purchasesEnabled,
                        ),
                ),
              ],
            );
          },
        );
  }
}

class _CompletedGamesList extends ConsumerWidget {
  const _CompletedGamesList({
    required this.historyEntriesBySession,
    required this.ticketCounts,
    required this.sessions,
    required this.unclaimedWinSessionIds,
    required this.onRefresh,
    required this.onOpenGame,
  });

  final Map<int, List<PlayerGameHistoryItem>> historyEntriesBySession;
  final Map<int, int> ticketCounts;
  final List<GameSession> sessions;
  final Set<int> unclaimedWinSessionIds;
  final Future<void> Function() onRefresh;
  final ValueChanged<int> onOpenGame;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final localizations = AppLocalizations.of(context)!;
    final completedGames =
        historyEntriesBySession.entries
            .where(
              (entry) =>
                  !const {'OPEN', 'STARTED', 'DRAWING'}.contains(
                    entry.value.first.sessionState.toUpperCase(),
                  ),
            )
            .toList()
          ..sort(
            (a, b) => _latestPurchase(b.value).compareTo(
              _latestPurchase(a.value),
            ),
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
        padding: const EdgeInsets.all(16),
        children: [
          if (claimsAsync.isLoading)
            const Padding(
              padding: EdgeInsets.only(bottom: 12),
              child: LinearProgressIndicator(),
            ),
          if (claimsAsync.hasError)
            Padding(
              padding: const EdgeInsets.only(bottom: 12),
              child: TextButton.icon(
                onPressed: () => ref.invalidate(myWinClaimsProvider),
                icon: const Icon(Icons.refresh),
                label: Text(localizations.gameHistoryLoadError),
              ),
            ),
          if (completedGames.isEmpty) ...[
            const SizedBox(height: 104),
            AppStatusView(
              title: localizations.noCompletedGames,
              message: localizations.completedGamesEmptyBody,
            ),
          ] else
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
    final claimDeadline = session?.endedAt != null &&
            session?.claimWindowSeconds != null
        ? session!.endedAt!.add(
            Duration(seconds: session!.claimWindowSeconds!),
          )
        : null;
    final claimSummaries = claims
        .map(
          (claim) =>
              '${claim.claimedPattern}: ${_playerWinClaimStatus(localizations, claim)}',
        )
        .toSet()
        .toList();

    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: SectionCard(
        key: ValueKey('completed-game-$sessionId'),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              entries.first.sessionName.isEmpty
                  ? entries.first.roomName
                  : entries.first.sessionName,
              style: Theme.of(context).textTheme.titleLarge,
            ),
            Text(entries.first.roomName),
            const SizedBox(height: 8),
            Text('${localizations.ticketCountLabel}: $ticketCount'),
            const SizedBox(height: 8),
            if (claimSummaries.isNotEmpty)
              for (final summary in claimSummaries) Text(summary)
            else if (unclaimedWin)
              Text(
                claimDeadline != null
                    ? '${localizations.claimAvailableUntil} · ${EthiopianDateTime.deviceDateTime(claimDeadline, languageCode: Localizations.localeOf(context).languageCode)}'
                    : localizations.claimAvailable,
              )
            else
              Text(localizations.completedGamesFilter),
            const SizedBox(height: 8),
            Align(
              alignment: AlignmentDirectional.centerEnd,
              child: FilledButton.icon(
                key: ValueKey('completed-game-action-$sessionId'),
                onPressed: () => onOpenGame(sessionId),
                icon: Icon(
                  unclaimedWin
                      ? Icons.emoji_events_outlined
                      : Icons.sports_esports_outlined,
                ),
                label: Text(
                  unclaimedWin
                      ? localizations.claimPrize
                      : localizations.viewGame,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

DateTime _latestPurchase(List<PlayerGameHistoryItem> entries) => entries
    .map((entry) => entry.purchasedAt)
    .reduce((latest, purchasedAt) => purchasedAt.isAfter(latest) ? purchasedAt : latest);

String _playerWinClaimStatus(
  AppLocalizations localizations,
  WinClaimRecord claim,
) {
  switch (claim.prizeStatus?.toUpperCase()) {
    case 'SETTLED':
      return localizations.prizePaid;
    case 'EXPIRED':
      return localizations.prizeExpired;
    case 'VOID':
      return localizations.prizeVoid;
  }
  return switch (claim.status.toUpperCase()) {
    'PENDING_REVIEW' => localizations.claimPatternPending,
    'APPROVED' =>
      claim.prizeStatus?.toUpperCase() == 'PENDING'
          ? localizations.statusPending
          : localizations.claimPatternApproved,
    'REJECTED' => localizations.claimPatternRejected,
    'FAILED_SERVER_VALIDATION' => localizations.claimPatternFailed,
    'EXPIRED' => localizations.prizeExpired,
    'VOID' => localizations.prizeVoid,
    _ => localizations.statusPending,
  };
}

class _UnsettledWinsTab extends ConsumerWidget {
  const _UnsettledWinsTab();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final localizations = AppLocalizations.of(context)!;
    return ref
        .watch(unsettledWinClaimsProvider)
        .when(
          loading: () => const Center(child: CircularProgressIndicator()),
          error: (error, stack) => AppStatusView(
            title: localizations.errorGeneric,
            message: localizations.gameHistoryLoadError,
            onAction: () => ref.invalidate(unsettledWinClaimsProvider),
          ),
          data: (claims) => RefreshIndicator(
            onRefresh: () async {
              ref.invalidate(unsettledWinClaimsProvider);
              await ref.read(unsettledWinClaimsProvider.future);
            },
            child: claims.isEmpty
                ? ListView(
                    physics: const AlwaysScrollableScrollPhysics(),
                    children: [
                      const SizedBox(height: 120),
                      AppStatusView(
                        title: localizations.unsettledWinsTab,
                        message: localizations.unsettledWinsEmpty,
                      ),
                    ],
                  )
                : ListView.builder(
                    physics: const AlwaysScrollableScrollPhysics(),
                    padding: const EdgeInsets.all(16),
                    itemCount: claims.length,
                    itemBuilder: (context, index) {
                      final claim = claims[index];
                      final status = claim.status == 'PENDING_REVIEW'
                          ? localizations.claimPatternPending
                          : localizations.claimPatternApproved;
                      final amount = claim.prizeAmount?.toStringAsFixed(2);
                      return Card(
                        key: ValueKey('unsettled-win-${claim.id}'),
                        child: ListTile(
                          leading: const Icon(Icons.emoji_events_outlined),
                          title: Text(
                            '${claim.claimedPattern} · ${amount ?? '—'} ${claim.prizeCurrency ?? ''}',
                          ),
                          subtitle: Text(
                            '${localizations.unsettledWinDetails(claim.sessionId, claim.publicTicketCode ?? claim.ticketId.toString())}\n$status'
                            '${claim.settlementEnabled ? '' : '\n${localizations.prizeSettlementPaused}'}',
                          ),
                          isThreeLine: !claim.settlementEnabled,
                        ),
                      );
                    },
                  ),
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
  final Map<int, int>? ownedTicketCounts;
  final ValueChanged<GameSession>? onBuyMore;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    return RefreshIndicator(
      onRefresh: onRefresh,
      child: sessions.isEmpty
          ? ListView(
              physics: const AlwaysScrollableScrollPhysics(),
              children: [
                const SizedBox(height: 120),
                AppStatusView(title: emptyTitle, message: emptyBody),
              ],
            )
          : ListView.builder(
              key: ValueKey(
                'player-sessions-${onBuy == null ? 'history' : 'upcoming'}',
              ),
              physics: const AlwaysScrollableScrollPhysics(),
              padding: const EdgeInsets.all(16),
              itemCount: sessions.length,
              itemBuilder: (context, index) {
                final session = sessions[index];
                final isLive = const {
                  'STARTED',
                  'DRAWING',
                }.contains(session.state.toUpperCase());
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
                    ownedTicketCount <
                        (session.maxTicketsPerPlayer ??
                            _maxTicketPurchaseQuantity) &&
                    (salesCutoff == null ||
                        DateTime.now().isBefore(salesCutoff));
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
                              '${localizations.roomPriceLabel}: ${session.ticketPrice} ${session.currency}',
                              style: Theme.of(context).textTheme.bodySmall,
                            ),
                            if (onBuy != null) ...[
                              Text(
                                '${localizations.availableSeatsLabel}: ${session.availableSeats}',
                                style: Theme.of(context).textTheme.bodySmall,
                              ),
                              Text(
                                '${localizations.gamePatterns}: ${session.configuredPatterns.isEmpty ? localizations.ticketPatternsUnavailable : session.configuredPatterns.map((pattern) => pattern.replaceAll('_', ' ')).join(', ')}',
                                style: Theme.of(context).textTheme.bodySmall,
                              ),
                              Text(
                                '${localizations.prizeLabel}: ${session.configuredPrizes.isEmpty ? '—' : session.configuredPrizes.map((prize) => '${prize.prizeType.replaceAll('_', ' ')} ${prize.amount} ${session.currency}').join(' · ')}',
                                style: Theme.of(context).textTheme.bodySmall,
                              ),
                            ],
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
                                    builder: (_) => const GameRulesScreen(),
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
                                              ? localizations
                                                    .ticketsSoldOutTitle
                                              : localizations
                                                    .ticketPurchaseDisabledBody;
                                          ScaffoldMessenger.of(
                                            context,
                                          ).showSnackBar(
                                            SnackBar(content: Text(message)),
                                          );
                                        },
                                  child: Text(localizations.buyTicketsButton),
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
                                  icon: const Icon(
                                    Icons.sports_esports_outlined,
                                  ),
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
                              icon: const Icon(
                                Icons.add_shopping_cart_outlined,
                              ),
                              label: Text(localizations.buyMoreTicketsButton),
                            ),
                          ),
                      ],
                    ),
                  ),
                );
              },
            ),
    );
  }
}

Future<void> _buyTickets(
  BuildContext context,
  WidgetRef ref,
  GameSession session,
) async {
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
  final remainingPlayerLimit = session.maxTicketsPerPlayer == null
      ? _maxTicketPurchaseQuantity
      : (session.maxTicketsPerPlayer! - owned).clamp(
          0,
          _maxTicketPurchaseQuantity,
        );
  final maxQuantity = [
    _maxTicketPurchaseQuantity,
    session.availableSeats,
    remainingPlayerLimit,
  ].reduce((a, b) => a < b ? a : b);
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
  var quantityInput = '1';
  final selected = await showDialog<int>(
    context: context,
    builder: (dialogContext) => StatefulBuilder(
      builder: (context, setState) {
        final quantity = int.tryParse(quantityInput);
        final isQuantityValid =
            quantity != null && quantity >= 1 && quantity <= maxQuantity;
        final colors = Theme.of(context).colorScheme;

        return AlertDialog(
          title: Text(localizations.purchaseTicketTitle),
          content: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 360),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(localizations.purchaseQuantityMaximum(maxQuantity)),
                const SizedBox(height: 16),
                TextFormField(
                  key: const ValueKey('ticket-quantity-input'),
                  initialValue: quantityInput,
                  autofocus: true,
                  keyboardType: const TextInputType.numberWithOptions(
                    signed: false,
                    decimal: false,
                  ),
                  textInputAction: TextInputAction.done,
                  inputFormatters: [FilteringTextInputFormatter.digitsOnly],
                  decoration: InputDecoration(
                    labelText: localizations.ticketCountLabel,
                    prefixIcon: const Icon(Icons.confirmation_number_outlined),
                    border: const OutlineInputBorder(),
                    errorText: isQuantityValid
                        ? null
                        : localizations.purchaseQuantityInvalid(maxQuantity),
                  ),
                  onChanged: (value) => setState(() => quantityInput = value),
                ),
                if (isQuantityValid) ...[
                  const SizedBox(height: 16),
                  Container(
                    width: double.infinity,
                    padding: const EdgeInsets.all(14),
                    decoration: BoxDecoration(
                      color: colors.surfaceContainerHighest,
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Row(
                      children: [
                        Icon(
                          Icons.account_balance_wallet_outlined,
                          color: colors.primary,
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Text(
                            localizations.purchaseTotalLabel(
                              (session.ticketPrice * quantity).toStringAsFixed(
                                2,
                              ),
                              session.currency,
                            ),
                            style: Theme.of(context).textTheme.titleSmall,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext),
              child: Text(localizations.cancel),
            ),
            FilledButton(
              key: const ValueKey('confirm-ticket-purchase'),
              onPressed: isQuantityValid
                  ? () => Navigator.pop(dialogContext, quantity)
                  : null,
              child: Text(localizations.buyTicketsButton),
            ),
          ],
        );
      },
    ),
  );
  if (selected == null || !context.mounted) return;
  try {
    final result = await runWithProgressDialog<PurchaseFlowResult?>(
      context: context,
      message: localizations.loading,
      operation: () async {
        final wallet = await ref.read(walletRepositoryProvider).getBalance();
        final total = session.ticketPrice * selected;
        if (wallet.totalBalance < total) return null;
        final controllerSubscription = ref.listenManual(
          liveGameControllerProvider(session.id),
          (_, _) {},
        );
        try {
          return await ref
              .read(liveGameControllerProvider(session.id).notifier)
              .purchaseTickets(selected);
        } finally {
          controllerSubscription.close();
        }
      },
    );
    if (!context.mounted) return;
    if (result == null) {
      final total = session.ticketPrice * selected;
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
                      total.toStringAsFixed(2),
                      session.currency,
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
    if (result.purchasedCount > 0 && context.mounted) {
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
            message: localizations.roomDetailsLoadError,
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
                        '${room.ticketPrice} ${room.currency}',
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
                    message: localizations.sessionsLoadError,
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
            '${session.ticketPrice} ${session.currency}',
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
