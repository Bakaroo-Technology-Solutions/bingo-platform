import 'package:bingo_player/src/features/game/data/game_repository.dart';
import 'ticket_availability_purchase.dart';
import 'dart:async';

import 'bingo_number_board.dart';
import 'live_call_panel.dart';
import 'winner_celebration_dialog.dart';

import 'package:bingo_player/src/core/widgets/responsive_content.dart';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/device/screen_awake.dart';
import 'package:bingo_player/src/core/storage/player_preferences.dart';
import 'package:bingo_player/src/core/widgets/app_status_view.dart';
import 'package:bingo_player/src/core/widgets/purchase_progress_dialog.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/game/data/game_api_provider.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/game/domain/ticket_models.dart';
import 'package:bingo_player/src/features/game/domain/ticket_ranking.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_repository.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

class SessionDetailScreen extends ConsumerStatefulWidget {
  const SessionDetailScreen({super.key, required this.session});

  final GameSession session;

  @override
  ConsumerState<SessionDetailScreen> createState() =>
      _SessionDetailScreenState();
}

class _SessionDetailScreenState extends ConsumerState<SessionDetailScreen>
    with WidgetsBindingObserver {
  final Set<String> _celebratedWins = {};
  bool _celebrationQueued = false;
  late final ScreenAwakeController _screenAwakeController;

  Set<String> _winKeys(List<TicketResponse> tickets) => {
    for (final ticket in tickets)
      for (final pattern in ticket.confirmedPrizes.keys)
        '${ticket.id}:$pattern',
  };

  void _maybeCelebrate(LiveGameState state) {
    if (_celebrationQueued ||
        state.isLoading ||
        state.session?.state == 'CANCELLED' ||
        _winKeys(state.winningTickets).difference(_celebratedWins).isEmpty) {
      return;
    }
    _celebrationQueued = true;
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      if (!mounted) return;
      final latest = ref.read(liveGameControllerProvider(widget.session.id));
      final tickets = latest.winningTickets;
      if (tickets.isNotEmpty && latest.session?.state != 'CANCELLED') {
        _celebratedWins.addAll(_winKeys(tickets));
        await showDialog<void>(
          context: context,
          barrierDismissible: false,
          builder: (context) => WinnerCelebrationDialog(
            tickets: tickets,
            totalTickets: latest.ticketPage?.totalElements ?? tickets.length,
          ),
        );
      }
      _celebrationQueued = false;
      if (mounted) {
        _maybeCelebrate(
          ref.read(liveGameControllerProvider(widget.session.id)),
        );
      }
    });
  }

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _screenAwakeController = ScreenAwakeController(
      ref.read(screenAwakeProvider),
    );
  }

  @override
  void dispose() {
    unawaited(_syncScreenAwake(false));
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    final controller = ref.read(
      liveGameControllerProvider(widget.session.id).notifier,
    );
    if (state == AppLifecycleState.resumed) {
      unawaited(controller.resume());
      final session =
          ref.read(liveGameControllerProvider(widget.session.id)).session ??
          widget.session;
      unawaited(_syncScreenAwake(_isLiveGame(session)));
    } else if (state == AppLifecycleState.paused ||
        state == AppLifecycleState.inactive) {
      unawaited(controller.pause());
      unawaited(_syncScreenAwake(false));
    }
  }

  bool _isLiveGame(GameSession session) =>
      session.state == 'STARTED' || session.state == 'DRAWING';

  Future<void> _syncScreenAwake(bool active) async {
    try {
      await _screenAwakeController.setActiveGame(active);
    } catch (error, stackTrace) {
      debugPrint(
        'Unable to ${active ? 'enable' : 'disable'} screen wake lock: $error',
      );
      debugPrintStack(stackTrace: stackTrace);
    }
  }

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final state = ref.watch(liveGameControllerProvider(widget.session.id));
    _maybeCelebrate(state);
    final controller = ref.read(
      liveGameControllerProvider(widget.session.id).notifier,
    );
    final purchasesEnabled = ref
        .watch(appConfigProvider)
        .playerTicketPurchasesEnabled;
    final session = state.session ?? widget.session;
    final isPreGame = session.state == 'DRAFT' || session.state == 'OPEN';
    final connectionLabel = state.isTerminalSession
        ? localizations.liveConnectionFinished
        : state.connectionState == LiveGameConnectionState.connected
        ? localizations.gameInProgress
        : _connectionLabel(state.connectionState, localizations);
    final connectionColor = state.isTerminalSession
        ? Theme.of(context).colorScheme.onSurfaceVariant
        : state.connectionState == LiveGameConnectionState.connected
        ? const Color(0xFF36C86A)
        : Theme.of(context).colorScheme.tertiary;
    unawaited(_syncScreenAwake(_isLiveGame(session)));

    void showSettings() {
      showModalBottomSheet<void>(
        context: context,
        isScrollControlled: true,
        useSafeArea: true,
        showDragHandle: true,
        builder: (context) => _GameSettingsSheet(
          sessionId: widget.session.id,
          selectedTicketId: state.selectedTicket?.id,
        ),
      );
    }

    void showDetails() {
      showModalBottomSheet<void>(
        context: context,
        isScrollControlled: true,
        useSafeArea: true,
        showDragHandle: true,
        builder: (context) => FractionallySizedBox(
          heightFactor: .8,
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(16),
            child: Column(
              children: [
                _SessionSummaryCard(
                  session: session,
                  state: state,
                  controller: controller,
                  localizations: localizations,
                  purchasesEnabled: purchasesEnabled,
                ),
                const SizedBox(height: 16),
                _GameRulesCard(session: session),
                _ClaimHistoryCard(state: state, localizations: localizations),
                Padding(
                  padding: const EdgeInsets.all(16),
                  child: Text(localizations.claimSettlementUnavailableBody),
                ),
              ],
            ),
          ),
        ),
      );
    }

    return Scaffold(
      appBar: AppBar(
        title: isPreGame
            ? Text(localizations.liveGameTitle)
            : SizedBox(
                width: 120,
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Text(localizations.liveGameTitle),
                    ),
                    const SizedBox(height: 2),
                    FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Icon(Icons.circle, size: 8, color: connectionColor),
                          const SizedBox(width: 5),
                          Text(
                            connectionLabel,
                            style: Theme.of(context).textTheme.labelSmall
                                ?.copyWith(
                                  color: Colors.white70,
                                  fontWeight: FontWeight.w600,
                                ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
        actions: [
          if (!isPreGame)
            PopupMenuButton<String>(
              key: const ValueKey('live-game-details'),
              icon: const Icon(Icons.info_outline),
              tooltip: localizations.liveGameDetails,
              onSelected: (action) {
                if (action == 'details') {
                  showDetails();
                } else if (action == 'settings') {
                  showSettings();
                } else if (action == 'refresh') {
                  unawaited(controller.refresh());
                }
              },
              itemBuilder: (context) => [
                PopupMenuItem(
                  value: 'details',
                  child: Row(
                    children: [
                      const Icon(Icons.info_outline),
                      const SizedBox(width: 12),
                      Text(localizations.liveGameDetails),
                    ],
                  ),
                ),
                PopupMenuItem(
                  value: 'settings',
                  child: Row(
                    children: [
                      const Icon(Icons.tune),
                      const SizedBox(width: 12),
                      Text(localizations.gameSettingsTitle),
                    ],
                  ),
                ),
                PopupMenuItem(
                  value: 'refresh',
                  child: Row(
                    children: [
                      const Icon(Icons.refresh),
                      const SizedBox(width: 12),
                      Text(localizations.refresh),
                    ],
                  ),
                ),
              ],
            ),
          if (isPreGame)
            IconButton(
              key: const ValueKey('pregame-game-settings'),
              tooltip: localizations.gameSettingsTitle,
              onPressed: showSettings,
              icon: const Icon(Icons.tune),
            ),
          if (isPreGame)
            IconButton(
              tooltip: localizations.refresh,
              onPressed: controller.refresh,
              icon: const Icon(Icons.refresh),
            ),
        ],
      ),
      body: ResponsiveContent(
        child: !isPreGame && !state.isLoading
            ? _LivePlayView(
                state: state,
                controller: controller,
                localizations: localizations,
              )
            : RefreshIndicator(
                onRefresh: controller.refresh,
                child: ListView(
                  key: PageStorageKey('live-game-${widget.session.id}'),
                  physics: const AlwaysScrollableScrollPhysics(),
                  padding: const EdgeInsets.all(16),
                  children: [
                    if (state.isLoading) ...[
                      const SizedBox(height: 72),
                      Center(child: Text(localizations.loading)),
                    ] else ...[
                      if (state.errorMessage != null ||
                          state.apiError != null) ...[
                        SectionCard(
                          child: Text(
                            state.apiError?.userMessage(localizations) ??
                                state.errorMessage!,
                            style: TextStyle(
                              color: Theme.of(context).colorScheme.error,
                            ),
                          ),
                        ),
                        const SizedBox(height: 16),
                      ],
                      if (isPreGame)
                        _SessionSummaryCard(
                          compact: true,
                          session: session,
                          state: state,
                          controller: controller,
                          localizations: localizations,
                          purchasesEnabled: purchasesEnabled,
                        ),
                      if (!isPreGame)
                        LiveCallPanel(
                          draws: state.draws,
                          soundEnabled: ref
                              .watch(playerPreferencesProvider)
                              .soundEnabled,
                          isLive:
                              session.state == 'STARTED' ||
                              session.state == 'DRAWING',
                          connected:
                              state.connectionState ==
                              LiveGameConnectionState.connected,
                          finished: state.isTerminalSession,
                        ),
                      const SizedBox(height: 8),
                      _TicketsCard(
                        state: state,
                        controller: controller,
                        localizations: localizations,
                        showAllTickets: isPreGame,
                      ),
                      const SizedBox(height: 16),
                      if (!isPreGame && state.selectedTicket != null)
                        _ClaimCard(
                          state: state,
                          controller: controller,
                          localizations: localizations,
                        ),
                      const SizedBox(height: 16),
                      if (!isPreGame)
                        _SessionSummaryCard(
                          session: session,
                          state: state,
                          controller: controller,
                          localizations: localizations,
                          purchasesEnabled: purchasesEnabled,
                        ),
                      const SizedBox(height: 16),
                      _ClaimHistoryCard(
                        state: state,
                        localizations: localizations,
                      ),
                      const SizedBox(height: 16),
                      SectionCard(
                        child: Text(
                          localizations.claimSettlementUnavailableBody,
                        ),
                      ),
                    ],
                  ],
                ),
              ),
      ),
    );
  }
}

class _LivePlayView extends ConsumerStatefulWidget {
  const _LivePlayView({
    required this.state,
    required this.controller,
    required this.localizations,
  });
  final LiveGameState state;
  final LiveGameController controller;
  final AppLocalizations localizations;

  @override
  ConsumerState<_LivePlayView> createState() => _LivePlayViewState();
}

class _LivePlayViewState extends ConsumerState<_LivePlayView>
    with WidgetsBindingObserver {
  String? _registrationSyncingScope;
  final Set<String> _registrationSyncedScopes = {};
  final Map<String, String> _registrationSignatures = {};

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      unawaited(_retryPendingRegistration());
    }
  }

  Future<void> _retryPendingRegistration() async {
    if (!mounted) return;
    final gameState = widget.state;
    final tickets = gameState.allTickets.isNotEmpty
        ? gameState.allTickets
        : gameState.ticketPage?.content ?? const <TicketResponse>[];
    final sessionId = gameState.session?.id ?? 0;
    if (sessionId <= 0 || tickets.isEmpty) return;
    final ownerId = gameState.selectedTicket?.ownerId ?? tickets.first.ownerId;
    final scope = 'account-$ownerId-session-${gameState.session?.id ?? 0}';
    if (!ref.read(authSessionControllerProvider).isAuthenticated) return;
    final preferences = ref.read(playerPreferencesProvider);
    if (!preferences.loaded || !preferences.multipleCardSelection) return;
    if (!_registrationSyncedScopes.contains(scope)) {
      await _syncTicketRegistration(
        preferences: preferences,
        sessionId: sessionId,
        scope: scope,
        availableTicketIds: tickets.map((ticket) => ticket.id).toList(),
      );
      return;
    }
    if (await preferences.pendingTicketRegistration(scope) != null) {
      await _syncTicketRegistration(
        preferences: preferences,
        sessionId: sessionId,
        scope: scope,
        availableTicketIds: tickets.map((ticket) => ticket.id).toList(),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final state = widget.state;
    final controller = widget.controller;
    final localizations = widget.localizations;
    final isAuthenticated = ref
        .read(authSessionControllerProvider)
        .isAuthenticated;
    final preferences = ref.watch(playerPreferencesProvider);
    final ticketList = state.allTickets.isNotEmpty
        ? state.allTickets
        : state.ticketPage?.content ?? const <TicketResponse>[];
    final sessionId = state.session?.id ?? 0;
    final sessionStatus = state.session?.state.toUpperCase();
    final isCompletedGame =
        sessionStatus == 'CLOSED' || sessionStatus == 'SETTLED';
    final spectatorBoard =
        isCompletedGame && state.winningTickets.isEmpty && sessionId > 0
        ? ref.watch(spectatorBoardProvider(sessionId))
        : null;
    final accountId =
        state.selectedTicket?.ownerId ??
        (ticketList.isEmpty ? 0 : ticketList.first.ownerId);
    final preferenceScope =
        'account-$accountId-session-${state.session?.id ?? 0}';
    if (preferences.loaded &&
        preferences.multipleCardSelection &&
        isAuthenticated &&
        ticketList.isNotEmpty) {
      final availableTicketIds = ticketList.map((ticket) => ticket.id).toList();
      if (_registrationSyncedScopes.contains(preferenceScope)) {
        final signature = _ticketRegistrationSignature(
          preferences.selectedTicketIds,
        );
        if (_registrationSignatures[preferenceScope] != signature) {
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (context.mounted) {
              unawaited(_saveTicketRegistration(preferences, preferenceScope));
            }
          });
        }
      }
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!context.mounted) return;
        unawaited(
          _syncTicketRegistration(
            preferences: preferences,
            sessionId: state.session?.id ?? 0,
            scope: preferenceScope,
            availableTicketIds: availableTicketIds,
          ),
        );
      });
    } else {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (context.mounted) unawaited(preferences.setScope(preferenceScope));
      });
    }
    final onBoard = _visibleTickets(ticketList, preferences, state);
    final missedCalls = preferences.autoMarkEnabled
        ? 0
        : _countMissedCalls(onBoard, state.calledNumbers, preferences);
    return SafeArea(
      child: RefreshIndicator(
        onRefresh: controller.refresh,
        child: SingleChildScrollView(
          key: const ValueKey('live-play-screen'),
          physics: const AlwaysScrollableScrollPhysics(),
          child: Padding(
            padding: const EdgeInsets.fromLTRB(8, 4, 8, 4),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                LiveCallPanel(
                  draws: state.draws,
                  eligibleWinCount: state.allTickets
                      .where(
                        (ticket) => ticket.eligibleClaimPatterns.isNotEmpty,
                      )
                      .length,
                  soundEnabled: ref
                      .watch(playerPreferencesProvider)
                      .soundEnabled,
                  notificationsEnabled: preferences.notificationsEnabled,
                  notificationMode: preferences.notificationMode,
                  ticketNumbers: onBoard
                      .expand((ticket) => ticket.grid.expand((row) => row))
                      .where((number) => number != 0)
                      .toSet(),
                  missedCallCount: missedCalls,
                  onMarkMissedCalls: missedCalls == 0
                      ? null
                      : () async {
                          for (final ticket in onBoard) {
                            final calledOnTicket = ticket.grid
                                .expand((row) => row)
                                .where(
                                  (number) =>
                                      number != 0 &&
                                      state.calledNumbers.contains(number),
                                );
                            await ref
                                .read(playerPreferencesProvider)
                                .markNumbers(ticket.id, calledOnTicket);
                          }
                        },
                  isLive: !state.isTerminalSession,
                  connected:
                      state.connectionState ==
                      LiveGameConnectionState.connected,
                  finished: state.isTerminalSession,
                ),
                if (state.selectedTicket != null)
                  _ClaimCard(
                    state: state,
                    controller: controller,
                    localizations: localizations,
                    compact: true,
                  ),
                const SizedBox(height: 8),
                _TicketsCard(
                  state: state,
                  controller: controller,
                  localizations: localizations,
                  showAllTickets: true,
                ),
                if (spectatorBoard != null) ...[
                  const SizedBox(height: 8),
                  _CompletedWinningTicketCard(
                    board: spectatorBoard,
                    calledNumbers: state.calledNumbers.toSet(),
                    localizations: localizations,
                    onRetry: () =>
                        ref.invalidate(spectatorBoardProvider(sessionId)),
                  ),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }

  Future<void> _syncTicketRegistration({
    required PlayerPreferences preferences,
    required int sessionId,
    required String scope,
    required List<int> availableTicketIds,
  }) async {
    if (_registrationSyncingScope == scope || sessionId <= 0) {
      return;
    }
    if (_registrationSyncedScopes.contains(scope) &&
        await preferences.pendingTicketRegistration(scope) == null) {
      return;
    }
    _registrationSyncingScope = scope;
    try {
      await preferences.setScope(scope);
      if (!mounted) return;
      final api = ref.read(gameApiProvider);
      final pending = await preferences.pendingTicketRegistration(scope);
      if (pending != null) {
        final pendingIds = pending.where(availableTicketIds.contains).toList();
        await preferences.replaceSelectedTicketIds(
          pendingIds,
          expectedScope: scope,
        );
        await preferences.queueTicketRegistration(
          pendingIds,
          expectedScope: scope,
        );
        await api.saveMyTicketRegistration(sessionId, pendingIds);
        await preferences.clearPendingTicketRegistration(
          pendingIds,
          expectedScope: scope,
        );
      } else {
        final registration = await api.getMyTicketRegistration(sessionId);
        if (!mounted) return;
        if (registration.initialized) {
          await preferences.replaceSelectedTicketIds(
            registration.ticketIds.where(availableTicketIds.contains),
            expectedScope: scope,
          );
        } else {
          await preferences.ensureBoardSelection(
            availableTicketIds,
            expectedScope: scope,
          );
          final selectedIds = preferences.selectedTicketIds.toList();
          await preferences.queueTicketRegistration(
            selectedIds,
            expectedScope: scope,
          );
          await api.saveMyTicketRegistration(sessionId, selectedIds);
          await preferences.clearPendingTicketRegistration(
            selectedIds,
            expectedScope: scope,
          );
        }
      }
      _registrationSignatures[scope] = _ticketRegistrationSignature(
        preferences.selectedTicketIds,
      );
      _registrationSyncedScopes.add(scope);
    } catch (_) {
      // Local persisted selections remain usable when the registration service
      // is temporarily unavailable; later rebuilds retry the account sync.
    } finally {
      if (_registrationSyncingScope == scope) {
        _registrationSyncingScope = null;
      }
    }
  }

  Future<void> _saveTicketRegistration(
    PlayerPreferences preferences,
    String scope,
  ) async {
    final sessionId = widget.state.session?.id;
    if (sessionId == null ||
        sessionId <= 0 ||
        !ref.read(authSessionControllerProvider).isAuthenticated) {
      return;
    }
    try {
      final selectedIds = preferences.selectedTicketIds.toList();
      final signature = _ticketRegistrationSignature(selectedIds);
      await preferences.queueTicketRegistration(
        selectedIds,
        expectedScope: scope,
      );
      await ref
          .read(gameApiProvider)
          .saveMyTicketRegistration(sessionId, selectedIds);
      await preferences.clearPendingTicketRegistration(
        selectedIds,
        expectedScope: scope,
      );
      _registrationSignatures[scope] = signature;
    } catch (_) {
      // The queued snapshot stays on disk and is retried on reconnect/resume.
    }
  }

  String _ticketRegistrationSignature(Iterable<int> ids) =>
      (ids.toList()..sort()).join(',');
}

class _GameSettingsSheet extends ConsumerWidget {
  const _GameSettingsSheet({
    required this.sessionId,
    required this.selectedTicketId,
  });
  final int sessionId;
  final int? selectedTicketId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = AppLocalizations.of(context)!;
    final preferences = ref.watch(playerPreferencesProvider);
    final settings = ref.read(playerPreferencesProvider);
    return FractionallySizedBox(
      heightFactor: .9,
      child: ListView(
        padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
        children: [
          Row(
            children: [
              const Icon(Icons.tune),
              const SizedBox(width: 12),
              Text(
                strings.gameSettingsTitle,
                style: Theme.of(context).textTheme.titleLarge,
              ),
            ],
          ),
          const SizedBox(height: 16),
          const Text('Board'),
          SegmentedButton<int>(
            segments: const [
              ButtonSegment(value: 1, label: Text('1')),
              ButtonSegment(value: 2, label: Text('2')),
              ButtonSegment(value: 3, label: Text('3')),
              ButtonSegment(value: 4, label: Text('4')),
            ],
            selected: {preferences.cardsOnBoard},
            onSelectionChanged: (values) => settings.setBoardSize(values.first),
          ),
          const SizedBox(height: 12),
          Text(strings.ticketGridColumns),
          SegmentedButton<int>(
            key: const ValueKey('ticket-grid-columns-setting'),
            segments: const [
              ButtonSegment(value: 2, label: Text('2')),
              ButtonSegment(value: 3, label: Text('3')),
              ButtonSegment(value: 4, label: Text('4')),
            ],
            selected: {preferences.ticketGridColumns},
            onSelectionChanged: (values) =>
                settings.setTicketGridColumns(values.first),
          ),
          SwitchListTile(
            contentPadding: EdgeInsets.zero,
            title: Text(strings.selectMultipleCards),
            value: preferences.multipleCardSelection,
            onChanged: (enabled) => settings.setMultipleCardSelection(
              enabled,
              initialTicketId: selectedTicketId,
            ),
          ),
          SwitchListTile(
            contentPadding: EdgeInsets.zero,
            title: Text(strings.hideUnregisteredCards),
            subtitle: Text(strings.hideUnregisteredCardsDescription),
            value: preferences.hideUnregisteredCards,
            onChanged: settings.setHideUnregistered,
          ),
          SwitchListTile(
            contentPadding: EdgeInsets.zero,
            title: Text(strings.autoMarkNumbers),
            subtitle: Text(strings.autoMarkNumbersDescription),
            value: preferences.autoMarkEnabled,
            onChanged: settings.setAutoMark,
          ),
          ExpansionTile(
            tilePadding: EdgeInsets.zero,
            title: Text(strings.sortCards),
            subtitle: Text(strings.sortCardsChooseThree),
            children: [
              if (preferences.sortPriorities.isNotEmpty)
                Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Wrap(
                      spacing: 6,
                      children: [
                        for (
                          var i = 0;
                          i < preferences.sortPriorities.length;
                          i++
                        )
                          Chip(
                            avatar: CircleAvatar(child: Text('${i + 1}')),
                            label: Text(
                              _patternLabel(
                                strings,
                                preferences.sortPriorities[i],
                              ),
                            ),
                            onDeleted: () => settings.toggleSortPriority(
                              preferences.sortPriorities[i],
                            ),
                          ),
                      ],
                    ),
                    Align(
                      alignment: AlignmentDirectional.centerEnd,
                      child: TextButton(
                        onPressed: settings.clearSortPriorities,
                        child: const Text('Clear'),
                      ),
                    ),
                  ],
                ),
              for (final group in _sortPatternGroups.entries)
                ExpansionTile(
                  tilePadding: EdgeInsets.zero,
                  title: Text(group.key),
                  children: [
                    for (final option in group.value)
                      CheckboxListTile(
                        dense: true,
                        contentPadding: EdgeInsets.zero,
                        title: Text(_patternLabel(strings, option)),
                        value: preferences.sortPriorities.contains(option),
                        onChanged:
                            preferences.sortPriorities.length >= 3 &&
                                !preferences.sortPriorities.contains(option)
                            ? null
                            : (_) => settings.toggleSortPriority(option),
                      ),
                  ],
                ),
            ],
          ),
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                strings.selectionColor,
                style: Theme.of(context).textTheme.titleMedium,
              ),
              const SizedBox(height: 8),
              Wrap(
                spacing: 4,
                children: [
                  for (
                    var i = 0;
                    i < PlayerPreferences.selectionColors.length;
                    i++
                  )
                    IconButton(
                      tooltip: strings.selectionColorOption(i + 1),
                      onPressed: () => settings.setSelectionColor(i),
                      icon: Icon(
                        preferences.selectionColorIndex == i
                            ? Icons.radio_button_checked
                            : Icons.circle,
                        color: PlayerPreferences.selectionColors[i],
                      ),
                    ),
                ],
              ),
            ],
          ),
          OutlinedButton.icon(
            onPressed: () async {
              final confirmed = await showDialog<bool>(
                context: context,
                builder: (context) => AlertDialog(
                  title: Text(strings.resetMarkedNumbers),
                  content: Text(strings.clearManualMarksConfirm),
                  actions: [
                    TextButton(
                      onPressed: () => Navigator.pop(context, false),
                      child: Text(strings.cancel),
                    ),
                    FilledButton(
                      onPressed: () => Navigator.pop(context, true),
                      child: Text(strings.resetMarkedNumbers),
                    ),
                  ],
                ),
              );
              if (confirmed == true) {
                final calledNumbers = ref
                    .read(liveGameControllerProvider(sessionId))
                    .calledNumbers;
                await settings.clearMarkedNumbers(calledNumbers);
              }
            },
            icon: const Icon(Icons.restart_alt),
            label: Text(strings.resetMarkedNumbers),
          ),
          const SizedBox(height: 12),
          FilledButton(
            onPressed: () => Navigator.of(context).pop(),
            child: Text(strings.claimDialogDismiss),
          ),
        ],
      ),
    );
  }
}

class _GameRulesCard extends StatelessWidget {
  const _GameRulesCard({required this.session});

  final GameSession session;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final prizes = session.configuredPrizes.isEmpty
        ? '—'
        : session.configuredPrizes
              .map(
                (prize) =>
                    '${prize.prizeType.replaceAll('_', ' ')}: ${prize.amount} ${session.currency}',
              )
              .join(' · ');
    return SectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text('Game details & rules', style: theme.textTheme.titleLarge),
          const SizedBox(height: 12),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              _RuleMetric(
                label: 'Ticket',
                value: '${session.ticketPrice} ${session.currency}',
              ),
              _RuleMetric(
                label: 'Max',
                value: session.maxTicketsPerPlayer?.toString() ?? '—',
              ),
            ],
          ),
          const SizedBox(height: 12),
          Text('Prizes: $prizes', style: theme.textTheme.bodyMedium),
          const SizedBox(height: 16),
          Text('How to play', style: theme.textTheme.titleMedium),
          const SizedBox(height: 6),
          const Text(
            'Buy tickets before sales close. Matching called numbers are marked automatically. '
            'Complete an eligible pattern to win; the system verifies every winning ticket.',
          ),
          const SizedBox(height: 16),
          Text('Winning patterns', style: theme.textTheme.titleMedium),
          const SizedBox(height: 6),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final pattern in session.configuredPatterns)
                Chip(label: Text(pattern.replaceAll('_', ' '))),
            ],
          ),
          const SizedBox(height: 16),
          Text('Important rules', style: theme.textTheme.titleMedium),
          const SizedBox(height: 6),
          Text(
            'The center square is free. Tickets cannot be changed after the game starts. '
            'If multiple tickets win on the same called number, the prize is split equally per winning ticket. '
            'Tickets and called numbers remain recorded if you disconnect.',
            style: theme.textTheme.bodyMedium?.copyWith(
              color: colors.onSurfaceVariant,
            ),
          ),
        ],
      ),
    );
  }
}

class _RuleMetric extends StatelessWidget {
  const _RuleMetric({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
      decoration: BoxDecoration(
        color: theme.colorScheme.secondaryContainer,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(label, style: theme.textTheme.labelSmall),
          Text(value, style: theme.textTheme.titleSmall),
        ],
      ),
    );
  }
}

class _SessionSummaryCard extends ConsumerWidget {
  const _SessionSummaryCard({
    this.compact = false,
    required this.session,
    required this.state,
    required this.controller,
    required this.localizations,
    required this.purchasesEnabled,
  });

  final bool compact;
  final GameSession session;
  final LiveGameState state;
  final LiveGameController controller;
  final AppLocalizations localizations;
  final bool purchasesEnabled;

  Future<void> _confirmPurchase(BuildContext context, WidgetRef ref) async {
    final owned = state.ticketPage?.totalElements ?? 0;
    final playerRemaining = session.maxTicketsPerPlayer == null
        ? 10
        : (session.maxTicketsPerPlayer! - owned).clamp(0, 10);
    final maxQuantity = [10, playerRemaining].reduce((a, b) => a < b ? a : b);
    if (maxQuantity < 1) {
      final message = session.availableSeats < 1
          ? localizations.ticketsSoldOutTitle
          : localizations.ticketLimitReachedTitle;
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(message)));
      return;
    }
    var quantity = 1;
    final selectedQuantity = await showDialog<int>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: Text(localizations.purchaseTicketTitle),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              DropdownButton<int>(
                key: const ValueKey('purchase-quantity'),
                value: quantity,
                items: [
                  for (var i = 1; i <= maxQuantity; i++)
                    DropdownMenuItem(
                      value: i,
                      child: Text(localizations.purchaseQuantityLabel(i)),
                    ),
                ],
                onChanged: (value) {
                  if (value != null) setDialogState(() => quantity = value);
                },
              ),
              Text(
                localizations.purchaseTotalLabel(
                  (session.ticketPrice * quantity).toStringAsFixed(2),
                  session.currency,
                ),
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(dialogContext).pop(),
              child: Text(localizations.cancel),
            ),
            FilledButton(
              key: const ValueKey('confirm-ticket-purchase'),
              onPressed: () => Navigator.of(dialogContext).pop(quantity),
              child: Text(localizations.purchaseTicket),
            ),
          ],
        ),
      ),
    );
    if (selectedQuantity != null && context.mounted) {
      var confirmedQuantity = selectedQuantity;
      final result = await purchaseAvailableTickets(
        context: context,
        initialSession: session,
        requestedCount: selectedQuantity,
        loadSession: () =>
            ref.read(gameRepositoryProvider).getSession(session.id),
        purchase: (count, quote) async {
          confirmedQuantity = count;
          return runWithProgressDialog(
            context: context,
            message: localizations.loading,
            operation: () async {
              final result = await controller.purchaseTickets(
                count,
                expectedTicketPrice: quote.ticketPrice,
                expectedCurrency: quote.currency,
              );
              final purchased = result.purchasedCount;
              if (purchased > 0 || result.error?.outcomeUnknown == true) {
                try {
                  await ref.read(walletRepositoryProvider).getBalance();
                } catch (_) {
                  // Wallet screens fetch a fresh balance when opened.
                }
              }
              return result;
            },
          );
        },
      );
      if (result == null) return;
      final purchased = result.purchasedCount;
      final purchaseError = result.error;
      if (!context.mounted) {
        return;
      }
      final (title, body) = switch (purchaseError?.code) {
        'PLAYER_TICKET_LIMIT_REACHED' => (
          localizations.ticketLimitReachedTitle,
          session.maxTicketsPerPlayer == null
              ? localizations.errorPlayerTicketLimitReached
              : localizations.ticketLimitReachedBody(
                  session.maxTicketsPerPlayer!,
                ),
        ),
        'SESSION_CAPACITY_REACHED' => (
          localizations.ticketsSoldOutTitle,
          localizations.ticketsSoldOutBody,
        ),
        _ => (null, null),
      };
      if (purchaseError == null) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              localizations.purchaseOutcomeSummary(
                purchased,
                confirmedQuantity,
                result.ticketIds.join(', '),
                result.remainingCount,
                (result.chargedAmountMinor / 100).toStringAsFixed(2),
                result.currency,
              ),
            ),
          ),
        );
        return;
      }
      await showDialog<void>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          title: Text(title ?? localizations.errorGeneric),
          content: Text(
            '${localizations.purchaseOutcomeSummary(purchased, confirmedQuantity, result.ticketIds.join(', '), result.remainingCount, (result.chargedAmountMinor / 100).toStringAsFixed(2), result.currency)}\n\n'
            '${purchaseError.outcomeUnknown ? localizations.purchaseUnknownOutcome : ''}'
            '${purchaseError.outcomeUnknown ? '\n\n' : ''}'
            '${body ?? purchaseError.userMessage(localizations)}',
          ),
          actions: [
            FilledButton(
              onPressed: () => Navigator.of(dialogContext).pop(),
              child: Text(localizations.claimDialogDismiss),
            ),
          ],
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final preferences = ref.watch(playerPreferencesProvider);
    final ownedTicketCount = state.ticketPage?.totalElements ?? 0;
    final purchaseAction = session.state == 'OPEN'
        ? FilledButton.icon(
            key: const ValueKey('buy-ticket-button'),
            onPressed: state.isPurchasingTicket
                ? null
                : () {
                    if (!purchasesEnabled) {
                      ScaffoldMessenger.of(context).showSnackBar(
                        SnackBar(
                          content: Text(
                            localizations.ticketPurchaseDisabledBody,
                          ),
                        ),
                      );
                      return;
                    }
                    if (state.purchaseOutcomeUncertain) {
                      ScaffoldMessenger.of(context).showSnackBar(
                        SnackBar(
                          content: Text(localizations.purchaseUnknownOutcome),
                        ),
                      );
                      return;
                    }
                    _confirmPurchase(context, ref);
                  },
            icon: state.isPurchasingTicket
                ? const SizedBox(
                    width: 16,
                    height: 16,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.confirmation_number_outlined),
            label: Text(localizations.purchaseTicket),
          )
        : const SizedBox.shrink();
    void openRules() {
      showModalBottomSheet<void>(
        context: context,
        isScrollControlled: true,
        useSafeArea: true,
        showDragHandle: true,
        builder: (sheetContext) => FractionallySizedBox(
          heightFactor: .8,
          child: SingleChildScrollView(
            key: const ValueKey('session-rules-sheet-scroll'),
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(
                  session.roomName,
                  style: Theme.of(context).textTheme.titleSmall,
                ),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 12,
                  runSpacing: 6,
                  children: [
                    Text(
                      '${localizations.ticketCountLabel}: ${session.ticketCount}',
                    ),
                    Text(
                      '${localizations.drawCountLabel}: ${state.draws.length}',
                    ),
                    Text(
                      '${localizations.roomCapacityLabel}: ${session.sessionCapacity}',
                    ),
                    Text(
                      localizations.playingCardsCount(
                        preferences.cardsOnBoard < ownedTicketCount
                            ? preferences.cardsOnBoard
                            : ownedTicketCount,
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                _GameRulesCard(session: session),
              ],
            ),
          ),
        ),
      );
    }

    final rulesAction = compact
        ? IconButton(
            key: const ValueKey('session-rules-button'),
            tooltip: localizations.liveGameDetails,
            onPressed: openRules,
            icon: const Icon(Icons.info_outline, size: 20),
          )
        : ListTile(
            key: const ValueKey('session-rules-button'),
            contentPadding: EdgeInsets.zero,
            leading: const Icon(Icons.menu_book_outlined),
            title: const Text('Game details & rules'),
            subtitle: const Text(
              'How to play, winning patterns, and prize rules',
            ),
            trailing: const Icon(Icons.chevron_right),
            onTap: openRules,
          );
    if (compact && !state.purchaseOutcomeUncertain) {
      final theme = Theme.of(context);
      return SectionCard(
        key: const ValueKey('compact-session-summary'),
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisSize: MainAxisSize.min,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    session.sessionName,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.titleSmall,
                  ),
                ),
                const SizedBox(width: 8),
                Text(session.state, style: theme.textTheme.labelSmall),
              ],
            ),
            const SizedBox(height: 4),
            Wrap(
              spacing: 12,
              runSpacing: 2,
              children: [
                Text(
                  '${localizations.myTicketsTitle}: $ownedTicketCount',
                  style: theme.textTheme.bodySmall,
                ),
                Text(
                  '${localizations.availableSeatsLabel}: ${session.availableSeats}',
                  style: theme.textTheme.bodySmall,
                ),
              ],
            ),
            const SizedBox(height: 4),
            Wrap(
              spacing: 8,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [purchaseAction, rulesAction],
            ),
          ],
        ),
      );
    }
    return SectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      session.sessionName,
                      style: Theme.of(context).textTheme.titleLarge,
                    ),
                    const SizedBox(height: 6),
                    Text(session.roomName),
                  ],
                ),
              ),
              _ConnectionChip(state: state, localizations: localizations),
            ],
          ),
          const SizedBox(height: 12),
          Wrap(
            spacing: 12,
            runSpacing: 8,
            children: [
              _InfoChip(
                label: localizations.sessionStatusLabel,
                value: session.state,
              ),
              _InfoChip(
                label: localizations.ticketCountLabel,
                value: session.ticketCount.toString(),
              ),
              if (state.ticketPage != null)
                _InfoChip(
                  label: localizations.myTicketsTitle,
                  value: ownedTicketCount.toString(),
                ),
              _InfoChip(
                label: localizations.drawCountLabel,
                value: state.draws.length.toString(),
              ),
              _InfoChip(
                label: localizations.roomCapacityLabel,
                value: session.sessionCapacity.toString(),
              ),
              _InfoChip(
                label: localizations.availableSeatsLabel,
                value: session.availableSeats.toString(),
              ),
            ],
          ),
          if (ownedTicketCount > 0) ...[
            const SizedBox(height: 4),
            Text(
              localizations.playingCardsCount(
                preferences.cardsOnBoard < ownedTicketCount
                    ? preferences.cardsOnBoard
                    : ownedTicketCount,
              ),
              style: Theme.of(context).textTheme.bodySmall,
            ),
          ],
          const SizedBox(height: 12),
          purchaseAction,
          const SizedBox(height: 8),
          rulesAction,
          if (state.purchaseOutcomeUncertain) ...[
            const SizedBox(height: 8),
            Text(
              state.apiError?.userMessage(localizations) ??
                  localizations.errorTransactionUnknown,
            ),
            Text(localizations.purchaseUnknownOutcome),
            OutlinedButton(
              key: const ValueKey('resolve-purchase-button'),
              onPressed:
                  state.isPurchasingTicket || state.purchaseRecoveryBlocked
                  ? null
                  : () async {
                      try {
                        await ref.read(walletRepositoryProvider).getBalance();
                      } catch (_) {
                        if (context.mounted) {
                          ScaffoldMessenger.of(context).showSnackBar(
                            SnackBar(
                              content: Text(
                                localizations.errorTransactionUnknown,
                              ),
                            ),
                          );
                        }
                        return;
                      }
                      final result = await controller.resolvePendingPurchase();
                      if ((result.purchasedCount > 0 || result.error == null) &&
                          context.mounted) {
                        try {
                          await ref.read(walletRepositoryProvider).getBalance();
                        } catch (_) {}
                        if (context.mounted) {
                          final summary = localizations.purchaseOutcomeSummary(
                            result.purchasedCount,
                            1,
                            result.ticketIds.join(', '),
                            result.remainingCount,
                            (result.chargedAmountMinor / 100).toStringAsFixed(
                              2,
                            ),
                            result.currency,
                          );
                          if (result.error == null) {
                            ScaffoldMessenger.of(
                              context,
                            ).showSnackBar(SnackBar(content: Text(summary)));
                          } else {
                            await showDialog<void>(
                              context: context,
                              builder: (dialogContext) => AlertDialog(
                                title: Text(localizations.errorGeneric),
                                content: Text(
                                  '$summary\n\n${result.error!.userMessage(localizations)}',
                                ),
                                actions: [
                                  FilledButton(
                                    onPressed: () =>
                                        Navigator.of(dialogContext).pop(),
                                    child: Text(
                                      localizations.claimDialogDismiss,
                                    ),
                                  ),
                                ],
                              ),
                            );
                          }
                        }
                      } else if (result.error?.outcomeUnknown != true &&
                          context.mounted) {
                        ScaffoldMessenger.of(context).showSnackBar(
                          SnackBar(
                            content: Text(
                              result.error!.userMessage(localizations),
                            ),
                          ),
                        );
                      }
                    },
              child: Text(localizations.resolvePurchase),
            ),
          ],
          if (state.infoMessage == 'TICKET_PURCHASED') ...[
            const SizedBox(height: 8),
            Text(
              localizations.purchaseSuccess,
              style: TextStyle(color: Theme.of(context).colorScheme.primary),
            ),
          ],
          if (session.state == 'OPEN' && !purchasesEnabled) ...[
            const SizedBox(height: 8),
            Text(localizations.ticketPurchaseDisabledBody),
          ],
          if (state.isTerminalSession) ...[
            const SizedBox(height: 12),
            Text(
              localizations.liveConnectionFinished,
              style: TextStyle(color: Theme.of(context).colorScheme.primary),
            ),
          ],
        ],
      ),
    );
  }
}

class _TicketsCard extends ConsumerWidget {
  const _TicketsCard({
    required this.state,
    required this.controller,
    required this.localizations,
    this.showAllTickets = false,
  });

  final bool showAllTickets;
  final LiveGameState state;
  final LiveGameController controller;
  final AppLocalizations localizations;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final preferences = ref.watch(playerPreferencesProvider);
    final ticketPage = state.ticketPage;
    final tickets = ticketPage?.content ?? const [];
    final allTickets = state.allTickets.isNotEmpty ? state.allTickets : tickets;
    final orderedOwnedTickets = List<TicketResponse>.of(allTickets)
      ..sort((left, right) => left.id.compareTo(right.id));
    final ticketOrdinalOffset = state.allTickets.isEmpty
        ? state.ticketPageIndex * (ticketPage?.size ?? allTickets.length)
        : 0;
    final totalOwnedTicketCount =
        ticketPage == null ||
            ticketPage.totalElements < orderedOwnedTickets.length
        ? orderedOwnedTickets.length
        : ticketPage.totalElements;
    final ticketOrdinals = {
      for (var index = 0; index < orderedOwnedTickets.length; index++)
        orderedOwnedTickets[index].id: ticketOrdinalOffset + index + 1,
    };
    final boardTickets = showAllTickets
        ? _displayTickets(allTickets, state)
        : _visibleTickets(allTickets, preferences, state);
    final selectedTicket = state.selectedTicket;
    int ordinalFor(TicketResponse ticket) {
      final ordinal = ticketOrdinals[ticket.id];
      if (ordinal != null) return ordinal;
      throw StateError('Ticket ${ticket.id} is missing from the owned list');
    }

    final content = Column(
      key: const ValueKey('live-tickets'),
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if ((showAllTickets ? allTickets : tickets).isEmpty)
          AppStatusView(
            title: localizations.noTicketsPurchasedTitle,
            message: localizations.noTicketsPurchasedBody,
          )
        else ...[
          if (boardTickets.isEmpty)
            AppStatusView(
              title: localizations.selectMultipleCards,
              message: localizations.selectMultipleCardsDescription,
            )
          else if (selectedTicket != null || showAllTickets) ...[
            if (showAllTickets)
              LayoutBuilder(
                builder: (context, constraints) {
                  final preferredColumns = boardTickets.length == 1
                      ? 1
                      : preferences.ticketGridColumns;
                  final textScale = MediaQuery.textScalerOf(
                    context,
                  ).scale(1).clamp(1.0, 2.0);
                  final minimumCardWidth = 160 * textScale;
                  const spacing = 8.0;
                  final fittingColumns = constraints.maxWidth.isFinite
                      ? ((constraints.maxWidth + spacing) /
                                (minimumCardWidth + spacing))
                            .floor()
                            .clamp(1, boardTickets.length)
                            .toInt()
                      : boardTickets.length;
                  final columns = preferredColumns < fittingColumns
                      ? preferredColumns
                      : fittingColumns;
                  return GridView.builder(
                    key: const ValueKey('multi-ticket-board'),
                    shrinkWrap: true,
                    physics: const NeverScrollableScrollPhysics(),
                    itemCount: boardTickets.length,
                    gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                      crossAxisCount: columns,
                      crossAxisSpacing: spacing,
                      mainAxisSpacing: spacing,
                      childAspectRatio: 1.15,
                    ),
                    itemBuilder: (context, index) {
                      final ticket = boardTickets[index];
                      return _TicketGridCard(
                        ticket: ticket,
                        ticketOrdinal: ordinalFor(ticket),
                        totalOwnedTickets: totalOwnedTicketCount,
                        calledNumbers: state.calledNumbers,
                        state: state,
                        localizations: localizations,
                        onTap: () => controller.selectTicketById(ticket.id),
                      );
                    },
                  );
                },
              )
            else
              _TicketGridCard(
                ticket: selectedTicket!,
                ticketOrdinal: ordinalFor(selectedTicket),
                totalOwnedTickets: totalOwnedTicketCount,
                calledNumbers: state.calledNumbers,
                state: state,
                localizations: localizations,
              ),
          ],
          if (!showAllTickets &&
              (state.canPageBackTickets || state.canPageForwardTickets))
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                TextButton(
                  onPressed: state.canPageBackTickets
                      ? () => controller.selectTicketPage(
                          state.ticketPageIndex - 1,
                        )
                      : null,
                  child: Text(localizations.previous),
                ),
                TextButton(
                  onPressed: state.canPageForwardTickets
                      ? () => controller.selectTicketPage(
                          state.ticketPageIndex + 1,
                        )
                      : null,
                  child: Text(localizations.next),
                ),
              ],
            ),
        ],
      ],
    );
    return showAllTickets ? content : SectionCard(child: content);
  }
}

int _countMissedCalls(
  List<TicketResponse> tickets,
  List<int> calledNumbers,
  PlayerPreferences preferences,
) {
  var count = 0;
  for (final ticket in tickets) {
    final manual = preferences.manualMarksForTicket(ticket.id);
    for (final number in ticket.grid.expand((row) => row)) {
      if (number != 0 &&
          calledNumbers.contains(number) &&
          !manual.contains(number)) {
        count++;
      }
    }
  }
  return count;
}

List<TicketResponse> _visibleTickets(
  List<TicketResponse> tickets,
  PlayerPreferences preferences,
  LiveGameState state,
) {
  final boardCandidates =
      preferences.hideUnregisteredCards && preferences.multipleCardSelection
      ? tickets
            .where(
              (ticket) => preferences.selectedTicketIds.contains(ticket.id),
            )
            .toList()
      : tickets;
  final selected = boardCandidates
      .where((ticket) => preferences.selectedTicketIds.contains(ticket.id))
      .toList();
  final candidates = selected.isEmpty
      ? (List<TicketResponse>.of(boardCandidates)
          ..sort((a, b) => a.id.compareTo(b.id)))
      : selected;
  if (candidates.isEmpty) return const <TicketResponse>[];
  final ranked = TicketRanking.rank(
    tickets: candidates,
    called: state.calledNumbers.toSet(),
    configuredPatterns: state.session?.configuredPatterns ?? const [],
    configuredPrizePatterns: _activePrizePatterns(state),
    priorities: preferences.sortPriorities,
    claimStatuses: _ticketClaimStatuses(state),
    claimWindowOpen: state.isClaimWindowOpen,
  );
  final ordered = ranked.isEmpty
      ? List<TicketResponse>.of(candidates)
      : ranked.map((rank) => rank.ticket).toList();
  if (ranked.isEmpty) ordered.sort((a, b) => a.id.compareTo(b.id));
  return ordered.take(preferences.cardsOnBoard).toList();
}

List<TicketResponse> _displayTickets(
  List<TicketResponse> tickets,
  LiveGameState state,
) {
  final ordered = List<TicketResponse>.of(tickets);
  if (state.session?.state != 'DRAWING') {
    ordered.sort((a, b) => a.id.compareTo(b.id));
    return ordered;
  }

  final called = state.calledNumbers.toSet();
  int markedCount(TicketResponse ticket) => ticket.grid
      .expand((row) => row)
      .where((number) => number != 0 && called.contains(number))
      .length;
  ordered.sort((a, b) {
    final markedOrder = markedCount(b).compareTo(markedCount(a));
    return markedOrder != 0 ? markedOrder : a.id.compareTo(b.id);
  });
  return ordered;
}

List<String> _activePrizePatterns(LiveGameState state) =>
    (state.session?.configuredPrizes ?? const [])
        .where(
          (prize) =>
              prize.prizeType.isNotEmpty &&
              prize.amount.isFinite &&
              prize.amount > 0 &&
              prize.settlementPath.isNotEmpty,
        )
        .map((prize) => prize.prizeType.toUpperCase())
        .toSet()
        .toList();

Map<String, String> _ticketClaimStatuses(LiveGameState state) {
  final statuses = <String, String>{};
  final claims =
      (state.claimPage?.content ?? const <WinClaimRecord>[])
          .where((claim) => claim.sessionId == state.session?.id)
          .toList()
        ..sort((a, b) {
          final sequenceOrder = a.drawSequenceSnapshot.compareTo(
            b.drawSequenceSnapshot,
          );
          return sequenceOrder != 0
              ? sequenceOrder
              : a.updatedAt.compareTo(b.updatedAt);
        });
  for (final claim in claims) {
    statuses['${claim.ticketId}:${claim.claimedPattern}'] = claim.status;
  }
  return statuses;
}

String _patternLabel(AppLocalizations l, String pattern) => switch (pattern) {
  'SQUARE' => 'Squares',
  'RECTANGLE' => 'Rectangles',
  'HORIZONTAL_LINE' => 'Horizontal lines',
  'VERTICAL_LINE' => 'Vertical lines',
  'LINE' => 'Lines (anywhere)',
  'LINE_ANYWHERE' => 'Lines (anywhere)',
  'LINE_TOUCHING_FREE' => 'Lines touching free',
  'LINE_NOT_TOUCHING_FREE' => 'Lines not touching free',
  'NON_CROSSING_LINES' => 'Non-crossing lines',
  'DIAGONAL_LINES' => 'Diagonal lines',
  'MOST_CALLED' => 'Most called',
  'BIG_T' => 'Big T',
  'BIG_Z' => 'Big Z',
  'BIG_H' => 'Big H',
  'BIG_L' => 'Big L',
  'BIG_U' => 'Big U',
  'SMALL_X' => 'Small X',
  'SMALL_T' => 'Small T',
  'SMALL_CROSS' => 'Small cross (+)',
  'CORNER_BALLS' => 'Corner balls',
  'HALF_HOUSE' => 'Half house',
  'BIG_O' => 'Big O (border)',
  'TWO_LINES' => l.patternTwoLines,
  'FULL_HOUSE' => l.patternFullHouse,
  'FOUR_CORNERS' => l.patternFourCorners,
  'POSTAGE_STAMP' => l.patternPostageStamp,
  'X_SHAPE' => l.patternXShape,
  'T_SHAPE' => l.patternTShape,
  'L_SHAPE' => l.patternLShape,
  'OUTER_FRAME' => l.patternOuterFrame,
  _ => pattern,
};

const _sortPatternGroups = <String, List<String>>{
  'Lines': [
    'LINE',
    'LINE_TOUCHING_FREE',
    'LINE_NOT_TOUCHING_FREE',
    'NON_CROSSING_LINES',
  ],
  'Squares': ['SQUARE'],
  'Rectangles': ['RECTANGLE'],
  'Horizontal lines': ['HORIZONTAL_LINE'],
  'Vertical lines': ['VERTICAL_LINE'],
  'Big T': ['BIG_T'],
  'Big Z': ['BIG_Z'],
  'Big H': ['BIG_H'],
  'Big L': ['BIG_L'],
  'Big U': ['BIG_U'],
  'Other patterns': [
    'DIAGONAL_LINES',
    'MOST_CALLED',
    'SMALL_X',
    'SMALL_T',
    'SMALL_CROSS',
    'CORNER_BALLS',
    'HALF_HOUSE',
    'BIG_O',
    'TWO_LINES',
    'FULL_HOUSE',
    'FOUR_CORNERS',
    'POSTAGE_STAMP',
    'X_SHAPE',
    'T_SHAPE',
    'L_SHAPE',
    'OUTER_FRAME',
  ],
};

class _TicketGridCard extends ConsumerStatefulWidget {
  const _TicketGridCard({
    required this.ticket,
    required this.ticketOrdinal,
    required this.totalOwnedTickets,
    required this.calledNumbers,
    required this.state,
    required this.localizations,
    this.onTap,
  });

  final TicketResponse ticket;
  final int ticketOrdinal;
  final int totalOwnedTickets;
  final List<int> calledNumbers;
  final LiveGameState state;
  final AppLocalizations localizations;
  final VoidCallback? onTap;

  @override
  ConsumerState<_TicketGridCard> createState() => _TicketGridCardState();
}

class _TicketGridCardState extends ConsumerState<_TicketGridCard>
    with SingleTickerProviderStateMixin {
  late final AnimationController _pulseController = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 800),
  );

  Set<int> get _oneAwayNumbers {
    final session = widget.state.session;
    if (session == null ||
        (session.state != 'STARTED' && session.state != 'DRAWING')) {
      return const {};
    }

    final called = widget.calledNumbers.toSet();
    return {
      for (final pattern in session.configuredPatterns)
        ...TicketRanking.oneAwayNumbers(widget.ticket.grid, called, pattern),
    };
  }

  void _syncPulseAnimation() {
    final shouldAnimate =
        _oneAwayNumbers.isNotEmpty && !MediaQuery.disableAnimationsOf(context);
    if (shouldAnimate && !_pulseController.isAnimating) {
      _pulseController.repeat(reverse: true);
    } else if (!shouldAnimate && _pulseController.isAnimating) {
      _pulseController
        ..stop()
        ..value = 0;
    }
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _syncPulseAnimation();
  }

  @override
  void didUpdateWidget(covariant _TicketGridCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    _syncPulseAnimation();
  }

  @override
  void dispose() {
    _pulseController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final preferences = ref.watch(playerPreferencesProvider);
    final ticket = widget.ticket;
    final calledNumbers = widget.calledNumbers;
    final state = widget.state;
    final localizations = widget.localizations;
    final latestCalled = calledNumbers.isEmpty ? null : calledNumbers.last;
    final colors = Theme.of(context).colorScheme;
    final oneAwayNumbers = _oneAwayNumbers;
    final calledSet = calledNumbers.toSet();
    final ticketNumberCount = ticket.grid
        .expand((row) => row)
        .where((number) => number != 0)
        .length;
    final calledTicketNumberCount = ticket.grid
        .expand((row) => row)
        .where((number) => number != 0 && calledSet.contains(number))
        .length;
    final ticketProgress = ticketNumberCount == 0
        ? 0.0
        : calledTicketNumberCount / ticketNumberCount;
    final grid = LayoutBuilder(
      builder: (context, constraints) => Container(
        padding: const EdgeInsets.all(2),
        child: GridView.builder(
          padding: EdgeInsets.zero,
          physics: const NeverScrollableScrollPhysics(),
          itemCount: 30,
          gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
            crossAxisCount: 5,
            crossAxisSpacing: 2,
            mainAxisSpacing: 2,
            childAspectRatio:
                (constraints.maxWidth - 14) /
                5 /
                ((constraints.maxHeight - 16) / 6),
          ),
          itemBuilder: (context, index) {
            final row = index ~/ 5;
            final column = index % 5;
            if (row == 0) {
              return _BingoHeaderCell(
                letter: const ['B', 'I', 'N', 'G', 'O'][column],
              );
            }

            final ticketRow = row - 1;
            final value = ticket.grid[ticketRow][column];
            final isFree = value == 0;
            final isDrawn = calledSet.contains(value);
            final isCalled =
                isFree ||
                (preferences.autoMarkEnabled
                    ? isDrawn && !preferences.isAutoMarkCleared(value)
                    : preferences
                          .manualMarksForTicket(ticket.id)
                          .contains(value));
            final isLatest = isDrawn && value == latestCalled;
            final isOneAway = oneAwayNumbers.contains(value);

            Widget buildCell(double? oneAwayPulse) => _TicketCell(
              key: ValueKey('ticket-cell-$ticketRow-$column'),
              value: value,
              columnLetter: const ['B', 'I', 'N', 'G', 'O'][column],
              isFree: isFree,
              isCalled: isCalled,
              isDrawn: isDrawn,
              isLatest: isLatest,
              localizations: localizations,
              markColor: BingoNumberBoard.columnColors[column],
              oneAwayPulse: oneAwayPulse,
              onTap:
                  !preferences.autoMarkEnabled &&
                      !isFree &&
                      calledNumbers.contains(value)
                  ? () => ref
                        .read(playerPreferencesProvider)
                        .toggleManualMark(ticket.id, value)
                  : null,
            );

            if (!isOneAway) return buildCell(null);
            return AnimatedBuilder(
              key: ValueKey('ticket-one-away-${ticket.id}-$value'),
              animation: _pulseController,
              builder: (context, _) => buildCell(
                MediaQuery.disableAnimationsOf(context)
                    ? 0
                    : Curves.easeInOut.transform(_pulseController.value),
              ),
            );
          },
        ),
      ),
    );
    final isSelected = state.selectedTicket?.id == ticket.id;
    return GestureDetector(
      onTap: widget.onTap,
      child: AspectRatio(
        key: ValueKey('live-ticket-grid-${ticket.id}'),
        aspectRatio: 1.15,
        child: Container(
          key: ValueKey('live-ticket-card-${ticket.id}'),
          clipBehavior: Clip.antiAlias,
          decoration: BoxDecoration(
            color: colors.surface,
            borderRadius: BorderRadius.circular(14),
            border: Border.all(color: colors.outlineVariant),
            boxShadow: [
              BoxShadow(
                color: Colors.black.withValues(
                  alpha: Theme.of(context).brightness == Brightness.dark
                      ? .14
                      : .07,
                ),
                blurRadius: 8,
                offset: const Offset(0, 3),
              ),
            ],
          ),
          padding: const EdgeInsets.all(6),
          child: Column(
            children: [
              SizedBox(
                height: 18,
                child: Column(
                  children: [
                    Expanded(
                      child: Row(
                        children: [
                          Expanded(
                            child: FittedBox(
                              alignment: AlignmentDirectional.centerStart,
                              fit: BoxFit.scaleDown,
                              child: Text(
                                ticket.publicTicketCode.isEmpty
                                    ? '#${ticket.id}'
                                    : ticket.publicTicketCode,
                                key: ValueKey('ticket-identity-${ticket.id}'),
                                style: Theme.of(context).textTheme.labelSmall
                                    ?.copyWith(fontWeight: FontWeight.w700),
                              ),
                            ),
                          ),
                          const SizedBox(width: 4),
                          Text(
                            '${widget.ticketOrdinal}/${widget.totalOwnedTickets}',
                            key: ValueKey('ticket-position-${ticket.id}'),
                            style: Theme.of(context).textTheme.labelSmall
                                ?.copyWith(fontWeight: FontWeight.w700),
                          ),
                          if (ticket.eligibleClaimPatterns.isNotEmpty)
                            Icon(
                              Icons.emoji_events,
                              size: 16,
                              color: colors.primary,
                            )
                          else if (isSelected)
                            const Icon(
                              Icons.check_circle,
                              size: 18,
                              color: Color(0xFF36C86A),
                            ),
                        ],
                      ),
                    ),
                    Semantics(
                      label:
                          '${localizations.calledNumbersLabel}: $calledTicketNumberCount/$ticketNumberCount',
                      child: ClipRRect(
                        borderRadius: BorderRadius.circular(4),
                        child: LinearProgressIndicator(
                          key: ValueKey('ticket-progress-${ticket.id}'),
                          value: ticketProgress,
                          minHeight: 2,
                          backgroundColor: colors.surfaceContainerHighest,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 2),
              Expanded(child: grid),
            ],
          ),
        ),
      ),
    );
  }
}

class _CompletedWinningTicketCard extends StatelessWidget {
  const _CompletedWinningTicketCard({
    required this.board,
    required this.calledNumbers,
    required this.localizations,
    required this.onRetry,
  });

  final AsyncValue<SpectatorBoardResponse> board;
  final Set<int> calledNumbers;
  final AppLocalizations localizations;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return SectionCard(
      key: const ValueKey('completed-winning-ticket'),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Icon(Icons.emoji_events, color: colors.primary),
              const SizedBox(width: 8),
              Text(
                localizations.winningTicketTitle,
                style: Theme.of(context).textTheme.titleMedium,
              ),
            ],
          ),
          const SizedBox(height: 12),
          board.when(
            loading: () => Center(
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  children: [
                    const CircularProgressIndicator(),
                    const SizedBox(height: 8),
                    Text(localizations.loading),
                  ],
                ),
              ),
            ),
            error: (error, stackTrace) => AppStatusView(
              title: localizations.winningTicketTitle,
              message: localizations.winningTicketLoadFailed,
              actionLabel: localizations.retry,
              onAction: onRetry,
            ),
            data: (response) {
              if (response.winningPatterns.isEmpty ||
                  response.grid.length != 5 ||
                  response.grid.any((row) => row.length != 5)) {
                return AppStatusView(
                  title: localizations.winningTicketTitle,
                  message: localizations.winningTicketNotAvailable,
                );
              }
              return _CompletedWinningTicketGrid(
                grid: response.grid,
                calledNumbers: calledNumbers,
                localizations: localizations,
              );
            },
          ),
        ],
      ),
    );
  }
}

class _CompletedWinningTicketGrid extends StatelessWidget {
  const _CompletedWinningTicketGrid({
    required this.grid,
    required this.calledNumbers,
    required this.localizations,
  });

  final List<List<int>> grid;
  final Set<int> calledNumbers;
  final AppLocalizations localizations;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return AspectRatio(
      key: const ValueKey('completed-winning-ticket-grid'),
      aspectRatio: 1.15,
      child: Container(
        padding: const EdgeInsets.all(6),
        decoration: BoxDecoration(
          color: colors.surface,
          borderRadius: BorderRadius.circular(14),
          border: Border.all(color: colors.outlineVariant),
        ),
        child: LayoutBuilder(
          builder: (context, constraints) => GridView.builder(
            padding: EdgeInsets.zero,
            physics: const NeverScrollableScrollPhysics(),
            itemCount: 30,
            gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: 5,
              crossAxisSpacing: 2,
              mainAxisSpacing: 2,
              childAspectRatio:
                  (constraints.maxWidth - 14) /
                  5 /
                  ((constraints.maxHeight - 16) / 6),
            ),
            itemBuilder: (context, index) {
              final row = index ~/ 5;
              final column = index % 5;
              if (row == 0) {
                return _BingoHeaderCell(
                  letter: const ['B', 'I', 'N', 'G', 'O'][column],
                );
              }
              final ticketRow = row - 1;
              final value = grid[ticketRow][column];
              final isFree = value == 0;
              final isDrawn = calledNumbers.contains(value);
              return _TicketCell(
                key: ValueKey(
                  'completed-winning-ticket-cell-$ticketRow-$column',
                ),
                value: value,
                columnLetter: const ['B', 'I', 'N', 'G', 'O'][column],
                isFree: isFree,
                isCalled: isDrawn,
                isDrawn: isDrawn,
                isLatest: false,
                localizations: localizations,
                markColor: BingoNumberBoard.columnColors[column],
              );
            },
          ),
        ),
      ),
    );
  }
}

class _ClaimCard extends StatelessWidget {
  const _ClaimCard({
    required this.state,
    required this.controller,
    required this.localizations,
    this.compact = false,
  });

  final bool compact;
  final LiveGameState state;
  final LiveGameController controller;
  final AppLocalizations localizations;

  @override
  Widget build(BuildContext context) {
    final session = state.session;

    return SectionCard(
      padding: compact
          ? const EdgeInsets.symmetric(horizontal: 12, vertical: 4)
          : null,
      child: Column(
        crossAxisAlignment: compact
            ? CrossAxisAlignment.stretch
            : CrossAxisAlignment.start,
        children: [
          if (state.selectedTicketIsWinner)
            Padding(
              key: const ValueKey('winning-ticket-message'),
              padding: const EdgeInsets.only(bottom: 4),
              child: Column(
                children: [
                  Text(
                    localizations.winningTicketReady(
                      state.selectedClaimPattern!,
                    ),
                    textAlign: TextAlign.center,
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.primary,
                      fontWeight: FontWeight.bold,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    key: const ValueKey('claim-auto-submission-message'),
                    controller.selectedClaimAlreadySubmitted
                        ? localizations.claimSubmitted
                        : localizations.claimAutoSubmitting,
                    textAlign: TextAlign.center,
                  ),
                ],
              ),
            )
          else if (state.isClaimWindowOpen)
            Padding(
              padding: const EdgeInsets.only(bottom: 4),
              child: Text(
                state.isTerminalSession
                    ? localizations.ticketDidNotWin
                    : localizations.claimWaitingForWin,
                textAlign: TextAlign.center,
              ),
            ),

          if (!compact)
            Text(
              localizations.claimSettlementLabel,
              style: Theme.of(context).textTheme.titleMedium,
            ),
          if (!compact) ...[
            const SizedBox(height: 12),
            Text(localizations.earliestSplitRule),
            if (session?.claimWindowSeconds != null)
              Text(
                localizations.gameClaimWindow(
                  (session!.claimWindowSeconds! / 3600).toStringAsFixed(1),
                ),
              ),
          ],
          if (state.errorMessage != null || state.apiError != null) ...[
            const SizedBox(height: 12),
            Text(
              state.apiError?.userMessage(localizations) ?? state.errorMessage!,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          ],
        ],
      ),
    );
  }
}

class _ClaimHistoryCard extends StatelessWidget {
  const _ClaimHistoryCard({required this.state, required this.localizations});

  final LiveGameState state;
  final AppLocalizations localizations;

  @override
  Widget build(BuildContext context) {
    final claims = List<WinClaimRecord>.from(
      state.claimPage?.content ?? const <WinClaimRecord>[],
    )..sort((left, right) => right.createdAt.compareTo(left.createdAt));
    final sessionId = state.session?.id;
    final sessionClaims = sessionId == null
        ? claims
        : claims.where((claim) => claim.sessionId == sessionId).toList();

    return SectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            localizations.claimHistoryTitle,
            style: Theme.of(context).textTheme.titleMedium,
          ),
          const SizedBox(height: 12),
          if (sessionClaims.isEmpty)
            AppStatusView(
              title: localizations.emptyState,
              message: localizations.noClaimsForGame,
            )
          else
            Column(
              children: [
                for (final claim in sessionClaims)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: SectionCard(
                      padding: const EdgeInsets.all(12),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Row(
                            children: [
                              Expanded(
                                child: Text(
                                  '${claim.claimedPattern} • ${_claimStatusLabel(localizations, claim.status)}',
                                  style: Theme.of(context).textTheme.titleSmall,
                                ),
                              ),
                              _ClaimStatusChip(
                                status: claim.status,
                                localizations: localizations,
                              ),
                            ],
                          ),
                          const SizedBox(height: 8),
                          Text(
                            '${localizations.drawSnapshotLabel}: ${claim.drawSequenceSnapshot}',
                          ),
                          Text(
                            '${localizations.calledNumbersLabel}: ${claim.calledNumbersSnapshot.join(', ')}',
                          ),
                          Text(
                            '${localizations.serverValidationLabel}: ${claim.serverValidationPassed ? localizations.claimPatternApproved : localizations.claimPatternFailed}',
                          ),
                          if (claim.reviewNote != null)
                            Text(
                              '${localizations.reviewNoteLabel}: ${claim.reviewNote}',
                            ),
                          if (claim.prizeAmount != null)
                            Text(
                              '${claim.prizeAmount} ${claim.prizeCurrency ?? ""} · ${claim.prizeStatus == "SETTLED"
                                  ? localizations.prizePaid
                                  : claim.prizeStatus == "PENDING" && !claim.settlementEnabled
                                  ? localizations.prizeSettlementPaused
                                  : localizations.prizeAwaitingPayment}',
                            ),
                          if (claim.entitlementId != null)
                            Text(
                              '${localizations.claimSettlementLabel}: #${claim.entitlementId}',
                            ),
                        ],
                      ),
                    ),
                  ),
              ],
            ),
        ],
      ),
    );
  }
}

String _claimStatusLabel(AppLocalizations localizations, String status) {
  switch (status.toUpperCase()) {
    case 'PENDING_REVIEW':
      return localizations.claimPatternPending;
    case 'APPROVED':
      return localizations.claimPatternApproved;
    case 'REJECTED':
      return localizations.claimPatternRejected;
    case 'FAILED_SERVER_VALIDATION':
      return localizations.claimPatternFailed;
    default:
      return status;
  }
}

class _ConnectionChip extends StatelessWidget {
  const _ConnectionChip({required this.state, required this.localizations});

  final LiveGameState state;
  final AppLocalizations localizations;

  @override
  Widget build(BuildContext context) {
    return Chip(
      label: Text(_connectionLabel(state.connectionState, localizations)),
    );
  }
}

String _connectionLabel(
  LiveGameConnectionState connectionState,
  AppLocalizations localizations,
) {
  switch (connectionState) {
    case LiveGameConnectionState.idle:
      return localizations.liveConnectionDisconnected;
    case LiveGameConnectionState.connecting:
      return localizations.liveConnectionConnecting;
    case LiveGameConnectionState.connected:
      return localizations.liveConnectionConnected;
    case LiveGameConnectionState.reconnecting:
      return localizations.liveConnectionReconnecting;
    case LiveGameConnectionState.paused:
      return localizations.liveConnectionPaused;
    case LiveGameConnectionState.finished:
      return localizations.liveConnectionFinished;
    case LiveGameConnectionState.expired:
      return localizations.liveConnectionExpired;
    case LiveGameConnectionState.disconnected:
      return localizations.liveConnectionDisconnected;
  }
}

class _InfoChip extends StatelessWidget {
  const _InfoChip({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    return Chip(label: Text('$label: $value'));
  }
}

class _TicketCell extends StatelessWidget {
  const _TicketCell({
    super.key,
    required this.value,
    required this.columnLetter,
    required this.isFree,
    required this.isCalled,
    required this.isDrawn,
    required this.isLatest,
    required this.localizations,
    required this.markColor,
    this.oneAwayPulse,
    this.onTap,
  });

  final int value;
  final String columnLetter;
  final bool isFree;
  final bool isCalled;
  final bool isDrawn;
  final bool isLatest;
  final AppLocalizations localizations;
  final Color markColor;
  final double? oneAwayPulse;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final pulse = oneAwayPulse;
    final isMarked = isCalled || isDrawn;
    final background = isFree
        ? colors.primary
        : isMarked
        ? markColor
        : colors.surfaceContainerHighest;
    final numberColor = isFree
        ? colors.onPrimary
        : isMarked
        ? (markColor.computeLuminance() > 0.179 ? Colors.black : Colors.white)
        : colors.onSurface;
    final cellRadius = BorderRadius.circular(8);

    return Semantics(
      label: oneAwayPulse == null
          ? '$columnLetter ${isFree ? localizations.freeCenterLabel : value}'
          : '$columnLetter $value, ${localizations.oneAwayFromWinHint}',
      selected: isCalled && !isFree,
      child: ExcludeSemantics(
        child: AnimatedContainer(
          duration: pulse != null || MediaQuery.disableAnimationsOf(context)
              ? Duration.zero
              : const Duration(milliseconds: 180),
          decoration: BoxDecoration(
            color: background,
            borderRadius: cellRadius,
            border: isLatest
                ? Border.all(color: BingoNumberBoard.latestColor, width: 2)
                : null,
          ),
          foregroundDecoration: pulse == null
              ? null
              : BoxDecoration(
                  borderRadius: cellRadius,
                  border: Border.all(
                    color: Color.lerp(colors.tertiary, colors.primary, pulse)!,
                    width: 2,
                  ),
                ),
          child: InkWell(
            onTap: onTap,
            borderRadius: cellRadius,
            child: Stack(
              fit: StackFit.expand,
              children: [
                if (isFree)
                  Center(
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Icon(
                        Icons.star_rounded,
                        key: const ValueKey('ticket-free-star'),
                        size: 22,
                        color: numberColor,
                      ),
                    ),
                  )
                else
                  Center(
                    child: Padding(
                      padding: const EdgeInsets.all(2),
                      child: FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Text(
                          value.toString(),
                          style: Theme.of(context).textTheme.titleMedium
                              ?.copyWith(
                                color: numberColor,
                                decoration: isCalled
                                    ? TextDecoration.underline
                                    : TextDecoration.none,
                                decorationColor: numberColor,
                                decorationThickness: 2,
                                fontWeight: isCalled
                                    ? FontWeight.w800
                                    : FontWeight.w500,
                              ),
                        ),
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

class _BingoHeaderCell extends StatelessWidget {
  const _BingoHeaderCell({required this.letter});

  final String letter;

  @override
  Widget build(BuildContext context) {
    final background =
        BingoNumberBoard.columnColors[BingoNumberBoard.letters.indexOf(letter)];
    return Container(
      key: ValueKey('bingo-header-$letter'),
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(7),
      ),
      alignment: Alignment.center,
      child: FittedBox(
        fit: BoxFit.scaleDown,
        child: Text(
          letter,
          style: Theme.of(context).textTheme.titleMedium?.copyWith(
            color: background.computeLuminance() > 0.179
                ? Colors.black
                : Colors.white,
            fontWeight: FontWeight.w800,
          ),
        ),
      ),
    );
  }
}

class _ClaimStatusChip extends StatelessWidget {
  const _ClaimStatusChip({required this.status, required this.localizations});

  final String status;
  final AppLocalizations localizations;

  @override
  Widget build(BuildContext context) {
    return Chip(label: Text(_claimStatusLabel(localizations, status)));
  }
}
