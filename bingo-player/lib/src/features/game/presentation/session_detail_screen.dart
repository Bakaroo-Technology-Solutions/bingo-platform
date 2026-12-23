import 'package:bingo_player/src/features/game/data/game_repository.dart';
import 'ticket_availability_purchase.dart';
import 'dart:async';

import 'bingo_number_board.dart';
import 'live_call_panel.dart';
import 'ticket_quantity_dialog.dart';
import 'winner_celebration_dialog.dart';

import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/device/screen_awake.dart';
import 'package:bingo_player/src/core/navigation/active_game_navigation_scope.dart';
import 'package:bingo_player/src/core/storage/player_preferences.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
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
import 'package:bingo_player/src/features/player_content/presentation/notification_providers.dart';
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
  bool _pregameSummaryExpanded = true;
  final Set<String> _celebratedWins = {};
  ValueChanged<bool>? _activeGameVisibilityChanged;
  bool? _lastActiveGameVisibility;
  bool _celebrationQueued = false;
  bool _hasObservedLiveGame = false;
  bool _completedResultsQueued = false;
  bool _completedResultsShown = false;
  late final ScreenAwakeController _screenAwakeController;

  Set<String> _winKeys(List<TicketResponse> tickets) => {
    for (final ticket in tickets)
      for (final pattern in ticket.confirmedPrizes.keys)
        '${ticket.id}:$pattern',
  };

  bool _isCompletedGame(GameSession session) {
    final status = session.state.toUpperCase();
    return status == 'CLOSED' || status == 'SETTLED';
  }

  bool get _isRouteAndTabVisible =>
      (ModalRoute.of(context)?.isCurrent ?? true) &&
      TickerMode.valuesOf(context).enabled;

  List<TicketResponse> _confirmedPlayerWinningTickets(
    LiveGameState state,
    int playerId,
  ) {
    final claims = state.claimRecords
        .where(
          (claim) =>
              claim.claimantId == playerId &&
              claim.playerInitiated &&
              claim.serverValidationPassed &&
              (claim.status == 'PENDING_REVIEW' || claim.status == 'APPROVED'),
        )
        .toList(growable: false);
    if (claims.isEmpty) return const <TicketResponse>[];
    final firstClaim = claims.first;
    final ticketIds = claims
        .where(
          (claim) =>
              claim.claimedPattern == firstClaim.claimedPattern &&
              claim.winningDrawSequence == firstClaim.winningDrawSequence,
        )
        .map((claim) => claim.ticketId)
        .toSet();
    return state.allTickets
        .where(
          (ticket) =>
              ticket.ownerId == playerId && ticketIds.contains(ticket.id),
        )
        .toList(growable: false);
  }

  Future<void> _submitTicketBingo(int ticketId) async {
    final controller = ref.read(
      liveGameControllerProvider(widget.session.id).notifier,
    );
    final state = ref.read(liveGameControllerProvider(widget.session.id));
    final session = state.session ?? widget.session;
    final sessionStatus = session.state.toUpperCase();
    if (sessionStatus != 'STARTED' && sessionStatus != 'DRAWING') return;
    final matchingTickets = state.allTickets.where(
      (item) => item.id == ticketId,
    );
    if (matchingTickets.isEmpty || matchingTickets.first.disqualified) return;
    final patterns = session.configuredPatterns;
    if (patterns.isEmpty || !await controller.selectTicketById(ticketId)) {
      return;
    }

    String? pattern;
    if (patterns.length == 1) {
      pattern = patterns.first;
    } else {
      if (!mounted) return;
      pattern = await showDialog<String>(
        context: context,
        builder: (dialogContext) => SimpleDialog(
          title: Text(AppLocalizations.of(dialogContext)!.claimPrize),
          children: [
            for (final option in patterns)
              SimpleDialogOption(
                onPressed: () => Navigator.of(dialogContext).pop(option),
                child: Text(
                  _patternLabel(AppLocalizations.of(dialogContext)!, option),
                ),
              ),
          ],
        ),
      );
    }
    if (pattern == null || !mounted) return;
    controller.selectClaimPattern(pattern);
    final claim = await controller.submitSelectedWinClaim();
    if (!mounted) return;
    if (claim == null) {
      final current = ref.read(liveGameControllerProvider(widget.session.id));
      final message =
          current.apiError?.userMessage(AppLocalizations.of(context)!) ??
          current.errorMessage;
      if (message != null && message.isNotEmpty) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text(message)));
      }
      return;
    }
    if (claim.serverValidationPassed) return;
    final localizations = AppLocalizations.of(context)!;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(_claimValidationMessage(claim, localizations)),
      ),
    );
  }

  String _claimValidationMessage(
    WinClaimRecord claim,
    AppLocalizations localizations,
  ) => switch (claim.serverValidationCode) {
    'CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS' =>
      localizations.errorClaimPatternIncomplete,
    'NOT_EARLIEST_WINNER' => localizations.errorClaimNotEligible,
    'TICKET_DISQUALIFIED' => localizations.errorTicketDisqualified,
    'WIN_ALREADY_CLAIMED' => localizations.errorPrizeAlreadyClaimed,
    _ => localizations.errorTicketDisqualified,
  };

  void _maybeCelebrate(
    LiveGameState state, {
    required int? playerId,
    SpectatorBoardResponse? completedBoard,
  }) {
    final localizations = AppLocalizations.of(context)!;
    final session = state.session ?? widget.session;
    final sessionStatus = session.state.toUpperCase();
    final playerWinningTickets = playerId == null
        ? const <TicketResponse>[]
        : _confirmedPlayerWinningTickets(state, playerId);
    if (_celebrationQueued ||
        state.isLoading ||
        playerId == null ||
        sessionStatus == 'CANCELLED' ||
        (_isCompletedGame(session) &&
            (completedBoard == null ||
                (completedBoard.winningTickets.isEmpty &&
                    completedBoard.winningPatterns.isEmpty))) ||
        (_isCompletedGame(session) && !_hasObservedLiveGame) ||
        _winKeys(playerWinningTickets).difference(_celebratedWins).isEmpty) {
      return;
    }
    _celebrationQueued = true;
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      if (!mounted) return;
      final latest = ref.read(liveGameControllerProvider(widget.session.id));
      final tickets = _confirmedPlayerWinningTickets(latest, playerId);
      final latestSession = latest.session ?? widget.session;
      if (tickets.isNotEmpty &&
          latestSession.state.toUpperCase() != 'CANCELLED' &&
          (!_isCompletedGame(latestSession) || _hasObservedLiveGame)) {
        _celebratedWins.addAll(_winKeys(tickets));
        final controller = ref.read(
          liveGameControllerProvider(widget.session.id).notifier,
        );
        var submittingClaim = false;
        final claimSubmittedInitially = (latest.claimPage?.content ?? const [])
            .any(
              (claim) =>
                  claim.serverValidationPassed &&
                  claim.playerInitiated &&
                  tickets.any(
                    (ticket) =>
                        ticket.id == claim.ticketId &&
                        ticket.eligibleClaimPatterns.contains(
                          claim.claimedPattern,
                        ),
                  ),
            );
        var claimSubmitted = claimSubmittedInitially;
        var confettiTrigger = claimSubmitted ? 1 : 0;
        List<TicketResponse>? claimedWinners = claimSubmitted ? tickets : null;
        String? claimError;
        await showDialog<void>(
          context: context,
          barrierDismissible: false,
          builder: (context) => Consumer(
            builder: (context, dialogRef, _) {
              final live = dialogRef.watch(
                liveGameControllerProvider(widget.session.id),
              );
              final dialogSession = live.session ?? latestSession;
              final eligibleTickets = _confirmedPlayerWinningTickets(
                live,
                playerId,
              );
              final allowsMultipleWinners =
                  dialogSession.allowMultipleWinnersPerPrize ?? false;
              final liveWinners =
                  claimedWinners ??
                  (allowsMultipleWinners
                      ? eligibleTickets
                      : eligibleTickets.take(1).toList(growable: false));
              if (!claimSubmitted &&
                  (_isCompletedGame(dialogSession) || liveWinners.isEmpty)) {
                WidgetsBinding.instance.addPostFrameCallback((_) {
                  if (context.mounted && Navigator.of(context).canPop()) {
                    Navigator.of(context).pop();
                  }
                });
                return const SizedBox.shrink();
              }
              return StatefulBuilder(
                builder: (context, setDialogState) => WinnerCelebrationDialog(
                  tickets: liveWinners,
                  totalTickets:
                      live.ticketPage?.totalElements ?? liveWinners.length,
                  showConfetti: claimSubmitted,
                  confettiTrigger: confettiTrigger,
                  claimSubmitted: claimSubmitted,
                  claimError: claimError,
                  claimAction: claimSubmitted
                      ? null
                      : FilledButton.icon(
                          key: const ValueKey('claim-bingo-button'),
                          style: FilledButton.styleFrom(
                            minimumSize: const Size.fromHeight(56),
                          ),
                          onPressed:
                              claimSubmitted ||
                                  submittingClaim ||
                                  liveWinners.isEmpty
                              ? null
                              : () async {
                                  if (_isCompletedGame(dialogSession)) {
                                    if (context.mounted) {
                                      Navigator.of(context).pop();
                                    }
                                    return;
                                  }
                                  setDialogState(() {
                                    submittingClaim = true;
                                    claimError = null;
                                  });
                                  final submittedTickets = <TicketResponse>[];
                                  var lastClaimError =
                                      localizations.claimWaitingForWin;
                                  for (final ticket in liveWinners) {
                                    for (final pattern
                                        in ticket.eligibleClaimPatterns) {
                                      final alreadySubmitted =
                                          (dialogRef
                                                      .read(
                                                        liveGameControllerProvider(
                                                          widget.session.id,
                                                        ),
                                                      )
                                                      .claimPage
                                                      ?.content ??
                                                  const <WinClaimRecord>[])
                                              .any(
                                                (claim) =>
                                                    claim.playerInitiated &&
                                                    claim
                                                        .serverValidationPassed &&
                                                    claim.ticketId ==
                                                        ticket.id &&
                                                    claim.claimedPattern ==
                                                        pattern,
                                              );
                                      if (alreadySubmitted) {
                                        submittedTickets.add(ticket);
                                        continue;
                                      }
                                      final selected = await controller
                                          .selectTicketById(ticket.id);
                                      if (!selected) {
                                        final current = dialogRef.read(
                                          liveGameControllerProvider(
                                            widget.session.id,
                                          ),
                                        );
                                        lastClaimError =
                                            current.apiError?.userMessage(
                                              localizations,
                                            ) ??
                                            current.errorMessage ??
                                            lastClaimError;
                                        continue;
                                      }
                                      controller.selectClaimPattern(pattern);
                                      final claim = await controller
                                          .submitSelectedWinClaim();
                                      if (claim?.serverValidationPassed ==
                                          true) {
                                        submittedTickets.add(ticket);
                                      } else if (claim != null) {
                                        lastClaimError =
                                            _claimValidationMessage(
                                              claim,
                                              localizations,
                                            );
                                      } else {
                                        final current = dialogRef.read(
                                          liveGameControllerProvider(
                                            widget.session.id,
                                          ),
                                        );
                                        lastClaimError =
                                            current.apiError?.userMessage(
                                              localizations,
                                            ) ??
                                            current.errorMessage ??
                                            lastClaimError;
                                      }
                                      if (!allowsMultipleWinners &&
                                          submittedTickets.isNotEmpty) {
                                        break;
                                      }
                                    }
                                    if (!allowsMultipleWinners &&
                                        submittedTickets.isNotEmpty) {
                                      break;
                                    }
                                  }
                                  final accepted = submittedTickets.isNotEmpty;
                                  if (!context.mounted) return;
                                  setDialogState(() {
                                    submittingClaim = false;
                                    claimSubmitted = accepted;
                                    claimError = claimSubmitted
                                        ? null
                                        : lastClaimError;
                                  });
                                  if (accepted) {
                                    setDialogState(() {
                                      claimedWinners =
                                          List<TicketResponse>.unmodifiable([
                                            ...submittedTickets,
                                          ]);
                                      confettiTrigger++;
                                    });
                                    _celebratedWins.addAll(
                                      _winKeys(liveWinners),
                                    );
                                  }
                                },
                          icon: submittingClaim
                              ? const SizedBox(
                                  width: 18,
                                  height: 18,
                                  child: CircularProgressIndicator(
                                    strokeWidth: 2,
                                  ),
                                )
                              : const Icon(Icons.emoji_events_rounded),
                          label: Text(
                            submittingClaim
                                ? localizations.claimPrize
                                : localizations.celebrationBingo,
                          ),
                        ),
                ),
              );
            },
          ),
        );
      }
      _celebrationQueued = false;
      if (mounted) {
        final latestState = ref.read(
          liveGameControllerProvider(widget.session.id),
        );
        _maybeCelebrate(
          latestState,
          playerId: ref.read(authSessionControllerProvider).session?.user.id,
          completedBoard:
              _isCompletedGame(latestState.session ?? widget.session)
              ? ref
                    .read(
                      spectatorBoardProvider(
                        (latestState.session ?? widget.session).id,
                      ),
                    )
                    .valueOrNull
              : null,
        );
        _maybeShowCompletedResults(
          latestState,
          completedBoard:
              _isCompletedGame(latestState.session ?? widget.session)
              ? ref
                    .read(
                      spectatorBoardProvider(
                        (latestState.session ?? widget.session).id,
                      ),
                    )
                    .valueOrNull
              : null,
        );
      }
    });
  }

  void _maybeShowCompletedResults(
    LiveGameState state, {
    SpectatorBoardResponse? completedBoard,
  }) {
    final session = state.session ?? widget.session;
    final noWinner =
        completedBoard != null &&
        completedBoard.winningTickets.isEmpty &&
        completedBoard.winningPatterns.isEmpty;
    if (_completedResultsQueued ||
        _completedResultsShown ||
        !_isRouteAndTabVisible ||
        !_isCompletedGame(session) ||
        completedBoard == null ||
        (!noWinner && !_hasObservedLiveGame) ||
        _celebrationQueued ||
        (!noWinner &&
            _winKeys(
              state.winningTickets,
            ).difference(_celebratedWins).isNotEmpty)) {
      return;
    }
    _completedResultsQueued = true;
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      _completedResultsQueued = false;
      if (!mounted ||
          _completedResultsShown ||
          _celebrationQueued ||
          !_isRouteAndTabVisible) {
        return;
      }
      final latestState = ref.read(
        liveGameControllerProvider(widget.session.id),
      );
      final latestSession = latestState.session ?? widget.session;
      if (!_isCompletedGame(latestSession)) {
        return;
      }
      SpectatorBoardResponse latestBoard;
      try {
        latestBoard = await ref.read(
          spectatorBoardProvider(latestSession.id).future,
        );
        if (!mounted) return;
      } catch (_) {
        // A later live-state refresh can retry the result lookup.
        return;
      }
      final latestNoWinner =
          latestBoard.winningTickets.isEmpty &&
          latestBoard.winningPatterns.isEmpty;
      if ((!latestNoWinner && !_hasObservedLiveGame) ||
          (!latestNoWinner &&
              _winKeys(
                latestState.winningTickets,
              ).difference(_celebratedWins).isNotEmpty)) {
        return;
      }
      _completedResultsShown = true;
      _showCompletedGameSummary(latestState);
    });
  }

  void _showCompletedGameSummary(LiveGameState state) {
    final session = state.session ?? widget.session;
    showDialog<void>(
      context: context,
      barrierDismissible: true,
      builder: (_) => _CompletedGameSummaryDialog(sessionId: session.id),
    );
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
  void didChangeDependencies() {
    super.didChangeDependencies();
    final visibilityChanged = ActiveGameNavigationScope.maybeOf(
      context,
    )?.onActiveGameChanged;
    if (visibilityChanged != _activeGameVisibilityChanged) {
      _activeGameVisibilityChanged = visibilityChanged;
      _lastActiveGameVisibility = null;
    }
  }

  @override
  void dispose() {
    final visibilityChanged = _activeGameVisibilityChanged;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      visibilityChanged?.call(false);
    });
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
    final playerId = ref.watch(authSessionControllerProvider).session?.user.id;
    final state = ref.watch(liveGameControllerProvider(widget.session.id));
    final hasPlayerClaim = state.claimRecords.any(
      (claim) => claim.playerInitiated && claim.serverValidationPassed,
    );
    final session = state.session ?? widget.session;
    final loadedSession = state.session;
    final isCompletedGame = _isCompletedGame(session);
    final completedSpectatorBoard = isCompletedGame
        ? ref.watch(spectatorBoardProvider(session.id)).valueOrNull
        : null;
    if (!state.isLoading &&
        loadedSession != null &&
        _isLiveGame(loadedSession)) {
      _hasObservedLiveGame = true;
    }
    _maybeCelebrate(
      state,
      playerId: playerId,
      completedBoard: completedSpectatorBoard,
    );
    _maybeShowCompletedResults(state, completedBoard: completedSpectatorBoard);
    final controller = ref.read(
      liveGameControllerProvider(widget.session.id).notifier,
    );
    ref.listen(notificationRealtimeEventProvider, (previous, next) {
      if (next == null ||
          next.sequence == previous?.sequence ||
          playerId == null ||
          next.userId != playerId ||
          (next.type != 'NOTIFICATION_CREATED' &&
              next.type != 'REST_RECONCILE')) {
        return;
      }
      unawaited(controller.refreshClaims());
    });
    final purchasesEnabled = ref
        .watch(appConfigProvider)
        .playerTicketPurchasesEnabled;
    final isPreGame = session.state == 'DRAFT' || session.state == 'OPEN';
    final normalizedSessionState = session.state.toUpperCase();
    final isActiveGame =
        normalizedSessionState == 'STARTED' ||
        normalizedSessionState == 'DRAWING';
    if (_lastActiveGameVisibility != isActiveGame) {
      _lastActiveGameVisibility = isActiveGame;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _activeGameVisibilityChanged?.call(isActiveGame);
      });
    }
    final isPaused =
        normalizedSessionState == 'PAUSED' ||
        state.connectionState == LiveGameConnectionState.paused;
    final connectionLabel = state.isTerminalSession
        ? localizations.liveConnectionFinished
        : isPaused
        ? localizations.liveConnectionPaused
        : isActiveGame &&
              state.connectionState == LiveGameConnectionState.connected
        ? localizations.gameInProgress
        : _connectionLabel(state.connectionState, localizations);
    final connectionColor = state.isTerminalSession
        ? Theme.of(context).colorScheme.onSurfaceVariant
        : isActiveGame &&
              state.connectionState == LiveGameConnectionState.connected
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
            : Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    session.sessionName,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: Theme.of(
                      context,
                    ).textTheme.titleMedium?.copyWith(color: Colors.white),
                  ),
                  const SizedBox(height: 2),
                  Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(Icons.circle, size: 8, color: connectionColor),
                      const SizedBox(width: 5),
                      Flexible(
                        child: Text(
                          connectionLabel,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: Theme.of(context).textTheme.labelSmall
                              ?.copyWith(
                                color: Colors.white70,
                                fontWeight: FontWeight.w600,
                              ),
                        ),
                      ),
                    ],
                  ),
                ],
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
                completed: isCompletedGame,
                onSubmitTicketBingo: _submitTicketBingo,
                onShowWinner: isCompletedGame
                    ? () => _showCompletedGameSummary(state)
                    : null,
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
                          compactExpanded: _pregameSummaryExpanded,
                          onToggleCompact: () => setState(() {
                            _pregameSummaryExpanded =
                                !_pregameSummaryExpanded;
                          }),
                        ),
                      if (!isPreGame)
                        LiveCallPanel(
                          draws: state.draws,
                          drawCount: state.draws.length,
                          drawIntervalSeconds: session.startedAt == null
                              ? null
                              : session.drawIntervalSeconds,
                          periodicPauseEnabled: session.periodicPauseEnabled,
                          callsBetweenPauses: session.callsBetweenPauses,
                          periodicPauseIntervalSeconds:
                              session.periodicPauseIntervalSeconds,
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
                          completed: isCompletedGame,
                          isWinner: isCompletedGame
                              ? (completedSpectatorBoard
                                        ?.winningTickets
                                        .isNotEmpty ??
                                    false)
                              : hasPlayerClaim,
                          onShowWinner: isCompletedGame
                              ? () => _showCompletedGameSummary(state)
                              : null,
                        ),
                      const SizedBox(height: 8),
                      _TicketsCard(
                        state: state,
                        controller: controller,
                        localizations: localizations,
                        showAllTickets: isPreGame,
                        showLiveTicketGrid: isActiveGame,
                        showBingoButtons: true,
                        onSubmitTicketBingo: _submitTicketBingo,
                      ),
                      const SizedBox(height: 16),
                      const SizedBox(height: 16),
                      if (!isPreGame)
                        _SessionSummaryCard(
                          session: session,
                          state: state,
                          controller: controller,
                          localizations: localizations,
                          purchasesEnabled: purchasesEnabled,
                        ),
                    ],
                  ],
                ),
              ),
      ),
    );
  }
}

class _LiveSummaryLabel extends StatelessWidget {
  const _LiveSummaryLabel({
    super.key,
    required this.label,
    required this.value,
    required this.color,
  });

  final String label;
  final String value;
  final Color color;

  @override
  Widget build(BuildContext context) => Expanded(
    child: Semantics(
      label: '$label: $value',
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 8),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(
              label,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: Theme.of(context).textTheme.labelSmall?.copyWith(
                color: Theme.of(context).colorScheme.onSurfaceVariant,
                fontWeight: FontWeight.w600,
              ),
            ),
            const SizedBox(height: 3),
            FittedBox(
              fit: BoxFit.scaleDown,
              child: Text(
                value,
                maxLines: 1,
                softWrap: false,
                style: Theme.of(context).textTheme.titleSmall?.copyWith(
                  color: color,
                  fontWeight: FontWeight.w800,
                ),
              ),
            ),
          ],
        ),
      ),
    ),
  );
}

class _LivePlayView extends ConsumerStatefulWidget {
  const _LivePlayView({
    required this.state,
    required this.controller,
    required this.localizations,
    required this.completed,
    required this.onSubmitTicketBingo,
    required this.onShowWinner,
  });
  final LiveGameState state;
  final LiveGameController controller;
  final AppLocalizations localizations;
  final bool completed;
  final ValueChanged<int> onSubmitTicketBingo;
  final VoidCallback? onShowWinner;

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
    final totalOwnedTicketCount =
        state.ticketPage?.totalElements ?? ticketList.length;
    final registeredCardCount = ticketList.length
        .clamp(0, totalOwnedTicketCount)
        .toInt();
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
    final session = state.session;
    final completedBoard = widget.completed && session != null
        ? ref.watch(spectatorBoardProvider(session.id)).valueOrNull
        : null;
    final completedDraws = widget.completed && session != null
        ? ref.watch(completedDrawHistoryProvider(session.id)).valueOrNull
        : null;
    final authoritativeDrawCount =
        (widget.completed && completedDraws != null
                ? completedDraws.length
                : session?.drawCount ?? state.draws.length)
            .clamp(0, 75)
            .toInt();
    final displayedDraws = (completedDraws ?? state.draws)
        .where((draw) => draw.sequenceNo <= authoritativeDrawCount)
        .toList(growable: false);
    final noClaimedWinner =
        widget.completed &&
        displayedDraws.length >= 75 &&
        completedBoard != null &&
        completedBoard.winningTickets.isEmpty &&
        completedBoard.winningPatterns.isEmpty;
    final calledNumbers = displayedDraws
        .map((draw) => draw.numberDrawn)
        .toList(growable: false);
    final missedCalls = preferences.autoMarkEnabled
        ? 0
        : _countMissedCalls(onBoard, calledNumbers, preferences, state);
    final isActiveGame =
        session?.state.toUpperCase() == 'STARTED' ||
        session?.state.toUpperCase() == 'DRAWING';
    final prizeSummary = session == null || session.configuredPrizes.isEmpty
        ? '—'
        : session.configuredPrizes
              .map(
                (prize) => formatCurrencyAmount(
                  session.sessionCapacity > 0
                      ? prize.amount *
                            session.ticketCount.clamp(
                              0,
                              session.sessionCapacity,
                            ) /
                            session.sessionCapacity
                      : prize.amount,
                  session.currency,
                  localizations.localeName,
                ),
              )
              .join(' · ');
    final ticketPriceSummary = session == null
        ? '—'
        : formatCurrencyAmount(
            session.ticketPrice,
            session.currency,
            localizations.localeName,
          );
    final overview = KeyedSubtree(
      key: ValueKey('live-game-overview-${state.isTerminalSession}'),
      child: ExpansionTile(
        key: const ValueKey('live-game-overview'),
        initiallyExpanded: false,
        maintainState: true,
        tilePadding: const EdgeInsets.symmetric(horizontal: 8),
        childrenPadding: const EdgeInsets.fromLTRB(8, 0, 8, 12),
        title: Row(
          key: const ValueKey('live-game-overview-title'),
          children: [
            _LiveSummaryLabel(
              key: const ValueKey('live-game-ticket-count'),
              label: localizations.ticketCountLabel,
              value: '$registeredCardCount/$totalOwnedTicketCount',
              color: Theme.of(context).brightness == Brightness.dark
                  ? BingoGamePalette.lime
                  : BingoGamePalette.green,
            ),
            _LiveSummaryLabel(
              key: const ValueKey('live-game-ticket-price'),
              label: localizations.privateTicketPrice,
              value: ticketPriceSummary,
              color: BingoGamePalette.blue,
            ),
            _LiveSummaryLabel(
              key: const ValueKey('live-game-prize'),
              label: localizations.prizeLabel,
              value: prizeSummary,
              color: Theme.of(context).brightness == Brightness.dark
                  ? BingoGamePalette.orangeLight
                  : BingoGamePalette.orangeDark,
            ),
          ],
        ),
        children: [
          BingoNumberBoard(
            key: const ValueKey('live-game-number-board'),
            calledNumbers: calledNumbers.toSet(),
            latestNumber: displayedDraws.isEmpty
                ? null
                : displayedDraws.last.numberDrawn,
            compactRows: true,
            forceCompactRows: true,
          ),
        ],
      ),
    );
    final header = Padding(
      padding: const EdgeInsets.fromLTRB(8, 4, 8, 0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          LiveCallPanel(
            draws: displayedDraws,
            drawCount: displayedDraws.length,
            drawIntervalSeconds: session?.startedAt == null
                ? null
                : session?.drawIntervalSeconds,
            periodicPauseEnabled: session?.periodicPauseEnabled ?? false,
            callsBetweenPauses: session?.callsBetweenPauses,
            periodicPauseIntervalSeconds: session?.periodicPauseIntervalSeconds,
            eligibleWinCount: state.claimRecords
                .where(
                  (claim) =>
                      claim.playerInitiated && claim.serverValidationPassed,
                )
                .map((claim) => claim.ticketId)
                .toSet()
                .length,
            soundEnabled: ref.watch(playerPreferencesProvider).soundEnabled,
            notificationsEnabled: preferences.notificationsEnabled,
            notificationMode: preferences.notificationMode,
            ticketNumbers: onBoard
                .expand((ticket) => ticket.grid.expand((row) => row))
                .where((number) => number != 0)
                .toSet(),
            missedCallCount: missedCalls,
            completed: widget.completed,
            isWinner: widget.completed
                ? (completedBoard?.winningTickets.isNotEmpty ?? false)
                : state.claimRecords.any(
                    (claim) =>
                        claim.playerInitiated && claim.serverValidationPassed,
                  ),
            onShowWinner: widget.onShowWinner,
            onMarkMissedCalls: missedCalls == 0
                ? null
                : () async {
                    for (final ticket in onBoard) {
                      final calledOnTicket = ticket.grid
                          .expand((row) => row)
                          .where(
                            (number) =>
                                number != 0 && calledNumbers.contains(number),
                          );
                      await ref
                          .read(playerPreferencesProvider)
                          .markNumbers(ticket.id, calledOnTicket);
                    }
                  },
            isLive: isActiveGame,
            connected:
                state.connectionState == LiveGameConnectionState.connected,
            finished: state.isTerminalSession,
          ),
          const SizedBox(height: 8),
          overview,
        ],
      ),
    );
    final ticketSection = <Widget>[
      _TicketsCard(
        state: state,
        controller: controller,
        localizations: localizations,
        showAllTickets: true,
        showBingoButtons: !widget.completed,
        onSubmitTicketBingo: widget.onSubmitTicketBingo,
      ),
    ];
    final completedResultSection = <Widget>[
      if (noClaimedWinner) ...[
        const SizedBox(height: 8),
        SectionCard(
          key: const ValueKey('no-bingo-claim-result'),
          child: SizedBox(
            width: double.infinity,
            child: Center(
              child: Text(
                localizations.noBingoClaimResult,
                textAlign: TextAlign.center,
                style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                  color: Theme.of(context).colorScheme.error,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
          ),
        ),
      ],
    ];
    return SafeArea(
      child: LayoutBuilder(
        builder: (context, constraints) {
          final textScale = MediaQuery.textScalerOf(context).scale(14) / 14;
          final boardWidth = constraints.maxWidth - 32;
          final boardTextScale = MediaQuery.textScalerOf(context).scale(1);
          if (textScale > 1.2 ||
              constraints.maxHeight < 600 ||
              boardWidth < 260 * boardTextScale) {
            return RefreshIndicator(
              onRefresh: controller.refresh,
              child: SingleChildScrollView(
                key: const ValueKey('live-play-screen'),
                physics: const AlwaysScrollableScrollPhysics(),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    header,
                    if (widget.completed)
                      Padding(
                        padding: const EdgeInsets.fromLTRB(8, 8, 8, 0),
                        child: Column(children: completedResultSection),
                      ),
                    Padding(
                      padding: const EdgeInsets.fromLTRB(8, 8, 8, 4),
                      child: Column(children: ticketSection),
                    ),
                  ],
                ),
              ),
            );
          }
          return Column(
            key: const ValueKey('live-play-screen'),
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              header,
              Expanded(
                child: RefreshIndicator(
                  onRefresh: controller.refresh,
                  child: ListView(
                    key: const ValueKey('live-ticket-list-scroll'),
                    physics: const AlwaysScrollableScrollPhysics(),
                    padding: const EdgeInsets.fromLTRB(8, 8, 8, 4),
                    children: [
                      if (widget.completed) ...completedResultSection,
                      ...ticketSection,
                    ],
                  ),
                ),
              ),
            ],
          );
        },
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
    final prizes = session.configuredPrizes.isEmpty
        ? '—'
        : session.configuredPrizes
              .map(
                (prize) =>
                    '${prize.prizeType.replaceAll('_', ' ')}: ${formatCurrencyAmount(prize.amount, session.currency, Localizations.localeOf(context).toLanguageTag())}',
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
                value: formatCurrencyAmount(
                  session.ticketPrice,
                  session.currency,
                  Localizations.localeOf(context).toLanguageTag(),
                ),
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
    this.compactExpanded = true,
    this.onToggleCompact,
    required this.session,
    required this.state,
    required this.controller,
    required this.localizations,
    required this.purchasesEnabled,
  });

  final bool compact;
  final bool compactExpanded;
  final VoidCallback? onToggleCompact;
  final GameSession session;
  final LiveGameState state;
  final LiveGameController controller;
  final AppLocalizations localizations;
  final bool purchasesEnabled;

  Future<void> _confirmPurchase(BuildContext context, WidgetRef ref) async {
    final owned = state.ticketPage?.totalElements ?? 0;
    final remainingCapacity = session.availableSeats;
    final playerRemaining = session.maxTicketsPerPlayer == null
        ? remainingCapacity
        : session.maxTicketsPerPlayer! - owned;
    final maxQuantity = playerRemaining.clamp(0, remainingCapacity).toInt();
    if (maxQuantity < 1) {
      final message = session.availableSeats < 1
          ? localizations.ticketsSoldOutTitle
          : localizations.ticketLimitReachedTitle;
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(message)));
      return;
    }
    final selectedQuantity = await showTicketQuantityDialog(
      context: context,
      session: session,
      maxQuantity: maxQuantity,
      submitLabel: localizations.purchaseTicket,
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
                formatCurrencyAmount(
                  result.chargedAmountMinor / 100,
                  null,
                  localizations.localeName,
                  minimumFractionDigits: 2,
                ),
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
            '${localizations.purchaseOutcomeSummary(purchased, confirmedQuantity, result.ticketIds.join(', '), result.remainingCount, formatCurrencyAmount(result.chargedAmountMinor / 100, null, localizations.localeName, minimumFractionDigits: 2), result.currency)}\n\n'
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
    final purchaseAction = session.state.toUpperCase() == 'OPEN'
        ? session.availableSeats == 0
              ? Container(
                  key: const ValueKey('tickets-sold-out-message'),
                  width: double.infinity,
                  height: 54,
                  alignment: Alignment.center,
                  decoration: BoxDecoration(
                    color: Theme.of(
                      context,
                    ).colorScheme.surfaceContainerHighest,
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: Text(
                    localizations.ticketsSoldOutTitle,
                    style: Theme.of(context).textTheme.titleMedium?.copyWith(
                      color: Theme.of(context).colorScheme.onSurfaceVariant,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                )
              : FilledButton.icon(
                  key: const ValueKey('buy-ticket-button'),
                  style: FilledButton.styleFrom(
                    minimumSize: const Size.fromHeight(54),
                    textStyle: Theme.of(context).textTheme.titleMedium
                        ?.copyWith(fontWeight: FontWeight.w600),
                  ),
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
                                content: Text(
                                  localizations.purchaseUnknownOutcome,
                                ),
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
                  label: Text(
                    ownedTicketCount > 0
                        ? localizations.buyMoreTicketsButton
                        : localizations.purchaseTicket,
                  ),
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
        ? TextButton.icon(
            key: const ValueKey('session-rules-button'),
            onPressed: openRules,
            icon: const Icon(Icons.info_outline, size: 18),
            label: Text(localizations.rulesButton),
          )
        : ListTile(
            key: const ValueKey('session-rules-button'),
            contentPadding: EdgeInsets.zero,
            leading: const Icon(Icons.menu_book_outlined),
            title: const Text('Game details & rules'),
            subtitle: const Text('Ticket limits, winning patterns, and prizes'),
            trailing: const Icon(Icons.chevron_right),
            onTap: openRules,
          );
    if (compact && !state.purchaseOutcomeUncertain) {
      final theme = Theme.of(context);
      final maxPrize = session.configuredPrizes.fold<num>(
        0,
        (total, prize) => total + prize.amount,
      );
      final maxPrizeAmount = session.configuredPrizes.isEmpty
          ? '—'
          : formatCurrencyAmount(
              maxPrize,
              null,
              localizations.localeName,
              minimumFractionDigits: 2,
            );
      final patternText = session.configuredPatterns.isEmpty
          ? '—'
          : session.configuredPatterns
                .map((pattern) => _patternLabel(localizations, pattern))
                .join(' · ');
      return SectionCard(
        key: const ValueKey('compact-session-summary'),
        padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisSize: MainAxisSize.min,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    '${localizations.myTicketsTitle}: $ownedTicketCount',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.titleMedium,
                  ),
                ),
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 12,
                    vertical: 5,
                  ),
                  decoration: BoxDecoration(
                    color: const Color(0xFFE2F4E7),
                    borderRadius: BorderRadius.circular(20),
                  ),
                  child: Text(
                    session.state.toUpperCase(),
                    style: theme.textTheme.labelLarge?.copyWith(
                      color: const Color(0xFF16843B),
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
                IconButton(
                  key: const ValueKey('toggle-pregame-summary'),
                  tooltip: compactExpanded
                      ? localizations.hidePregameSummary
                      : localizations.showPregameSummary,
                  onPressed: compact ? onToggleCompact : null,
                  icon: Icon(
                    compactExpanded ? Icons.expand_less : Icons.expand_more,
                  ),
                ),
              ],
            ),
            if (compactExpanded) ...[
            const SizedBox(height: 18),
            Row(
              crossAxisAlignment: CrossAxisAlignment.center,
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        localizations.maxPrizeLabel,
                        style: theme.textTheme.titleSmall?.copyWith(
                          color: theme.colorScheme.onSurfaceVariant,
                        ),
                      ),
                      const SizedBox(height: 4),
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.baseline,
                        textBaseline: TextBaseline.alphabetic,
                        children: [
                          Flexible(
                            child: FittedBox(
                              fit: BoxFit.scaleDown,
                              alignment: Alignment.centerLeft,
                              child: Text(
                                maxPrizeAmount,
                                style: theme.textTheme.headlineMedium?.copyWith(
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                            ),
                          ),
                          const SizedBox(width: 5),
                          Text(
                            session.currency,
                            style: theme.textTheme.bodyMedium?.copyWith(
                              fontWeight: FontWeight.w500,
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
                Container(
                  width: 1,
                  height: 76,
                  margin: const EdgeInsets.symmetric(horizontal: 16),
                  color: theme.colorScheme.outlineVariant,
                ),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        localizations.winningPatternLabel,
                        style: theme.textTheme.titleSmall?.copyWith(
                          color: theme.colorScheme.onSurfaceVariant,
                        ),
                      ),
                      const SizedBox(height: 8),
                      Text(
                        patternText,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.titleMedium?.copyWith(
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
            const SizedBox(height: 20),
            SizedBox(width: double.infinity, child: purchaseAction),
            ],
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
                            formatCurrencyAmount(
                              result.chargedAmountMinor / 100,
                              null,
                              localizations.localeName,
                              minimumFractionDigits: 2,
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
    required this.onSubmitTicketBingo,
    required this.showBingoButtons,
    this.showAllTickets = false,
    this.showLiveTicketGrid = false,
  });

  final bool showAllTickets;
  final bool showLiveTicketGrid;
  final LiveGameState state;
  final LiveGameController controller;
  final AppLocalizations localizations;
  final ValueChanged<int> onSubmitTicketBingo;
  final bool showBingoButtons;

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
    final showTicketGrid = showAllTickets || showLiveTicketGrid;
    final boardTickets = showAllTickets
        ? _displayTickets(allTickets, state, preferences)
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
          else if (selectedTicket != null || showTicketGrid) ...[
            if (showTicketGrid)
              LayoutBuilder(
                builder: (context, constraints) {
                  final preferredColumns = boardTickets.length == 1
                      ? 1
                      : preferences.ticketGridColumns;
                  final textScale = MediaQuery.textScalerOf(
                    context,
                  ).scale(1).clamp(1.0, 2.0);
                  final minimumCardWidth = 136 * textScale;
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
                      childAspectRatio: .82,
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
                        showBingoButton: showBingoButtons,
                        onTap: () => controller.selectTicketById(ticket.id),
                        onBingo: () => onSubmitTicketBingo(ticket.id),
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
                showBingoButton: showBingoButtons,
                onBingo: () => onSubmitTicketBingo(selectedTicket.id),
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

String _displayTicketCode(TicketResponse ticket) {
  return formatTicketDisplayCode(
    ticket.publicTicketCode,
    fallbackId: ticket.id,
  );
}

int _countMissedCalls(
  List<TicketResponse> tickets,
  List<int> calledNumbers,
  PlayerPreferences preferences,
  LiveGameState state,
) {
  var count = 0;
  for (final ticket in tickets) {
    if (_ticketIsDisqualified(ticket, state)) continue;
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

bool _ticketIsDisqualified(TicketResponse ticket, LiveGameState state) =>
    ticket.disqualified ||
    state.claimRecords.any(
      (claim) =>
          claim.ticketId == ticket.id &&
          claim.playerInitiated &&
          !claim.serverValidationPassed,
    );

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
  // Rank the full visible ticket set before applying the board-size limit so
  // the strongest four tickets rise to the top instead of being hidden by the
  // player's older manual selection order.
  final candidates = List<TicketResponse>.of(boardCandidates)
    ..sort((a, b) => a.id.compareTo(b.id));
  if (candidates.isEmpty) return const <TicketResponse>[];
  final activeCandidates = candidates
      .where((ticket) => !_ticketIsDisqualified(ticket, state))
      .toList(growable: false);
  final disqualifiedCandidates = candidates
      .where((ticket) => _ticketIsDisqualified(ticket, state))
      .toList(growable: false);
  if (activeCandidates.isEmpty) {
    return disqualifiedCandidates.take(preferences.cardsOnBoard).toList();
  }
  final ranked = TicketRanking.rank(
    tickets: activeCandidates,
    called: state.calledNumbers.toSet(),
    configuredPatterns: state.session?.configuredPatterns ?? const [],
    configuredPrizePatterns: _activePrizePatterns(state),
    priorities: preferences.sortPriorities,
    claimStatuses: _ticketClaimStatuses(state),
    claimWindowOpen: state.isClaimWindowOpen,
  );
  final orderedActive = ranked.isEmpty
      ? List<TicketResponse>.of(activeCandidates)
      : ranked.map((rank) => rank.ticket).toList();
  if (ranked.isEmpty) orderedActive.sort((a, b) => a.id.compareTo(b.id));
  return [
    ...orderedActive,
    ...disqualifiedCandidates,
  ].take(preferences.cardsOnBoard).toList();
}

List<TicketResponse> _displayTickets(
  List<TicketResponse> tickets,
  LiveGameState state,
  PlayerPreferences preferences,
) {
  final activeTickets = tickets
      .where((ticket) => !_ticketIsDisqualified(ticket, state))
      .toList(growable: false);
  final disqualifiedTickets =
      tickets
          .where((ticket) => _ticketIsDisqualified(ticket, state))
          .toList(growable: false)
        ..sort((a, b) => a.id.compareTo(b.id));
  final ranked = TicketRanking.rank(
    tickets: activeTickets,
    called: state.calledNumbers.toSet(),
    configuredPatterns: state.session?.configuredPatterns ?? const [],
    configuredPrizePatterns: _activePrizePatterns(state),
    priorities: preferences.sortPriorities,
    claimStatuses: _ticketClaimStatuses(state),
    claimWindowOpen: state.isClaimWindowOpen,
  );
  if (ranked.isEmpty) {
    final orderedActive = List<TicketResponse>.of(activeTickets)
      ..sort((a, b) => a.id.compareTo(b.id));
    return [...orderedActive, ...disqualifiedTickets];
  }
  return [...ranked.map((rank) => rank.ticket), ...disqualifiedTickets];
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
      state.claimRecords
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
    required this.showBingoButton,
    this.onTap,
    this.onBingo,
  });

  final TicketResponse ticket;
  final int ticketOrdinal;
  final int totalOwnedTickets;
  final List<int> calledNumbers;
  final LiveGameState state;
  final AppLocalizations localizations;
  final bool showBingoButton;
  final VoidCallback? onTap;
  final VoidCallback? onBingo;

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
    if (_isDisqualified ||
        session == null ||
        (session.state != 'STARTED' && session.state != 'DRAWING')) {
      return const {};
    }

    final called = widget.calledNumbers.toSet();
    return {
      for (final pattern in session.configuredPatterns)
        ...TicketRanking.oneAwayNumbers(widget.ticket.grid, called, pattern),
    };
  }

  bool get _isDisqualified =>
      _ticketIsDisqualified(widget.ticket, widget.state);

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
    final sessionStatus = state.session?.state.toUpperCase();
    final isCompletedGame =
        sessionStatus == 'CLOSED' || sessionStatus == 'SETTLED';
    final canSubmitBingo =
        sessionStatus == 'STARTED' || sessionStatus == 'DRAWING';
    final isDisqualified = _isDisqualified;
    final hasValidatedClaim = state.claimRecords.any(
      (claim) =>
          claim.ticketId == ticket.id &&
          claim.playerInitiated &&
          claim.serverValidationPassed &&
          (claim.status == 'PENDING_REVIEW' || claim.status == 'APPROVED'),
    );
    final showWinningTrophy =
        !isDisqualified &&
        (ticket.eligibleClaimPatterns.isNotEmpty || hasValidatedClaim);
    final winningPatternCells = isCompletedGame && !isDisqualified
        ? {
            for (final pattern in ticket.confirmedPrizes.keys)
              ...TicketRanking.completedPatternCells(
                ticket.grid,
                calledSet,
                pattern,
              ),
          }
        : const <(int, int)>{};
    final winningPatternColor = Theme.of(context).brightness == Brightness.dark
        ? BingoGamePalette.winningPatternDark
        : BingoGamePalette.winningPatternLight;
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
            final isDrawn = !isDisqualified && calledSet.contains(value);
            final isCalled =
                !isDisqualified &&
                (isFree ||
                    (preferences.autoMarkEnabled
                        ? isDrawn && !preferences.isAutoMarkCleared(value)
                        : preferences
                              .manualMarksForTicket(ticket.id)
                              .contains(value)));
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
              highlightColor: winningPatternCells.contains((ticketRow, column))
                  ? winningPatternColor
                  : null,
              oneAwayPulse: oneAwayPulse,
              onTap:
                  !isDisqualified &&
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
      onTap: isDisqualified ? null : widget.onTap,
      child: AspectRatio(
        key: ValueKey('live-ticket-grid-${ticket.id}'),
        aspectRatio: .82,
        child: Stack(
          children: [
            Opacity(
              opacity: isDisqualified ? .32 : 1,
              child: Container(
                key: ValueKey('live-ticket-card-${ticket.id}'),
                clipBehavior: Clip.antiAlias,
                decoration: BoxDecoration(
                  color: colors.surface,
                  borderRadius: BorderRadius.circular(14),
                  border: Border.all(
                    color: colors.outline.withValues(alpha: .5),
                    width: 1,
                  ),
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
                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 7),
                child: Column(
                  children: [
                    SizedBox(
                      height: 30,
                      child: Column(
                        children: [
                          Expanded(
                            child: Row(
                              children: [
                                Expanded(
                                  child: FittedBox(
                                    alignment: Alignment.center,
                                    fit: BoxFit.scaleDown,
                                    child: Text(
                                      _displayTicketCode(ticket),
                                      key: ValueKey(
                                        'ticket-identity-${ticket.id}',
                                      ),
                                      style: Theme.of(context)
                                          .textTheme
                                          .labelSmall
                                          ?.copyWith(
                                            fontWeight: FontWeight.w700,
                                          ),
                                    ),
                                  ),
                                ),
                                const SizedBox(width: 4),
                                if (showWinningTrophy)
                                  Icon(
                                    Icons.emoji_events,
                                    size: 16,
                                    color: colors.primary,
                                  )
                                else if (!isDisqualified && isSelected)
                                  const Icon(
                                    Icons.check_circle,
                                    size: 18,
                                    color: Color(0xFF36C86A),
                                  ),
                                const SizedBox(width: 4),
                                Text(
                                  '${widget.ticketOrdinal}/${widget.totalOwnedTickets}',
                                  key: ValueKey('ticket-position-${ticket.id}'),
                                  style: Theme.of(context).textTheme.labelSmall
                                      ?.copyWith(fontWeight: FontWeight.w700),
                                ),
                              ],
                            ),
                          ),
                        ],
                      ),
                    ),
                    const SizedBox(height: 1),
                    if (widget.showBingoButton) ...[
                      FractionallySizedBox(
                        widthFactor: .92,
                        child: SizedBox(
                          height: 40,
                          child: FilledButton(
                            key: ValueKey('ticket-bingo-button-${ticket.id}'),
                            style: FilledButton.styleFrom(
                              backgroundColor: const Color(0xFFFFC400),
                              foregroundColor: const Color(0xFF172033),
                              disabledBackgroundColor: const Color(0xFFFFC400),
                              disabledForegroundColor: const Color(0xFF172033),
                              padding: EdgeInsets.zero,
                              minimumSize: Size.zero,
                              tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                              visualDensity: VisualDensity.compact,
                              shape: RoundedRectangleBorder(
                                borderRadius: BorderRadius.circular(9),
                                side: const BorderSide(
                                  color: Color(0xFFE5A800),
                                  width: 1,
                                ),
                              ),
                            ),
                            onPressed:
                                !canSubmitBingo ||
                                    isDisqualified ||
                                    hasValidatedClaim
                                ? null
                                : widget.onBingo,
                            child: Text(
                              localizations.celebrationBingo,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: Theme.of(context).textTheme.labelLarge
                                  ?.copyWith(fontWeight: FontWeight.w800),
                            ),
                          ),
                        ),
                      ),
                      const SizedBox(height: 3),
                    ],
                    Expanded(child: grid),
                  ],
                ),
              ),
            ),
            if (isDisqualified)
              Positioned.fill(
                child: IgnorePointer(
                  child: Center(
                    child: Transform.rotate(
                      angle: -.12,
                      child: Container(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 16,
                          vertical: 8,
                        ),
                        decoration: BoxDecoration(
                          color: colors.surface.withValues(alpha: .96),
                          border: Border.all(color: colors.error, width: 2),
                          borderRadius: BorderRadius.circular(8),
                        ),
                        child: Text(
                          'DISQUALIFIED',
                          textAlign: TextAlign.center,
                          style: Theme.of(context).textTheme.titleMedium
                              ?.copyWith(
                                color: colors.error,
                                fontWeight: FontWeight.w900,
                                letterSpacing: 1.1,
                              ),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
          ],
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
    return SectionCard(
      key: const ValueKey('completed-winning-ticket'),
      child: board.when(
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
          final winningTickets =
              response.winningTickets.isEmpty &&
                  response.winningPatterns.isNotEmpty
              ? [
                  SpectatorWinningTicket(
                    grid: response.grid,
                    winningPatterns: response.winningPatterns,
                  ),
                ]
              : response.winningTickets;
          if (winningTickets.isEmpty && response.winningPatterns.isEmpty) {
            return SectionCard(
              key: const ValueKey('completed-game-no-bingo-claim'),
              child: Column(
                children: [
                  _ResultsSectionHeading(
                    headingKey: const ValueKey('completed-no-winner-title'),
                    icon: Icons.info_outline_rounded,
                    title: localizations.noBingoWinnerTitle,
                  ),
                  const SizedBox(height: 12),
                  Text(
                    localizations.noBingoClaimResult,
                    textAlign: TextAlign.center,
                  ),
                ],
              ),
            );
          }
          if (winningTickets.isEmpty ||
              winningTickets.any(
                (ticket) =>
                    ticket.winningPatterns.isEmpty ||
                    ticket.grid.length != 5 ||
                    ticket.grid.any((row) => row.length != 5),
              )) {
            return AppStatusView(
              title: localizations.winningTicketTitle,
              message: localizations.winningTicketNotAvailable,
            );
          }
          return Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              _ResultsSectionHeading(
                headingKey: const ValueKey('completed-winning-ticket-title'),
                icon: Icons.emoji_events_rounded,
                title: localizations.winningTicketsTitle,
              ),
              const SizedBox(height: 12),
              for (var index = 0; index < winningTickets.length; index++) ...[
                if (index > 0) const SizedBox(height: 12),
                if (winningTickets[index].ticketCode.isNotEmpty) ...[
                  Text(
                    formatTicketDisplayCode(winningTickets[index].ticketCode),
                    key: ValueKey('completed-winning-ticket-code-$index'),
                    textAlign: TextAlign.center,
                    style: Theme.of(context).textTheme.titleSmall?.copyWith(
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  const SizedBox(height: 6),
                ],
                _CompletedWinningTicketGrid(
                  ticketIndex: index,
                  grid: winningTickets[index].grid,
                  calledNumbers: calledNumbers,
                  winningPatterns: winningTickets[index].winningPatterns,
                  localizations: localizations,
                ),
              ],
            ],
          );
        },
      ),
    );
  }
}

class _CompletedGameSummaryDialog extends ConsumerWidget {
  const _CompletedGameSummaryDialog({required this.sessionId});

  final int sessionId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final localizations = AppLocalizations.of(context)!;
    final board = ref.watch(spectatorBoardProvider(sessionId));
    final drawHistory = ref.watch(completedDrawHistoryProvider(sessionId));
    return Dialog.fullscreen(
      key: const ValueKey('completed-game-summary'),
      child: Scaffold(
        appBar: AppBar(
          title: Text(localizations.gameResultsTitle),
          leading: IconButton(
            key: const ValueKey('completed-game-summary-close'),
            tooltip: MaterialLocalizations.of(context).closeButtonTooltip,
            onPressed: () => Navigator.of(context).pop(),
            icon: const Icon(Icons.close),
          ),
        ),
        body: drawHistory.when(
          loading: () => const Center(child: CircularProgressIndicator()),
          error: (error, stackTrace) => Center(
            child: FilledButton.tonal(
              onPressed: () =>
                  ref.invalidate(completedDrawHistoryProvider(sessionId)),
              child: Text(localizations.retry),
            ),
          ),
          data: (draws) {
            final orderedDraws = [...draws]
              ..sort(
                (left, right) => left.sequenceNo.compareTo(right.sequenceNo),
              );
            final calledNumbers = orderedDraws
                .map((draw) => draw.numberDrawn)
                .toSet();
            final latestNumber = orderedDraws.isEmpty
                ? null
                : orderedDraws.last.numberDrawn;
            return SingleChildScrollView(
              padding: const EdgeInsets.all(12),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  SectionCard(
                    key: const ValueKey('completed-game-number-board'),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        _ResultsSectionHeading(
                          headingKey: const ValueKey(
                            'completed-number-board-title',
                          ),
                          icon: Icons.grid_view_rounded,
                          title: localizations.fullGameBoardTitle,
                        ),
                        const SizedBox(height: 8),
                        BingoNumberBoard(
                          calledNumbers: calledNumbers,
                          latestNumber: latestNumber,
                          compactRows: true,
                          forceCompactRows: true,
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 12),
                  _CompletedWinningTicketCard(
                    board: board,
                    calledNumbers: calledNumbers,
                    localizations: localizations,
                    onRetry: () =>
                        ref.invalidate(spectatorBoardProvider(sessionId)),
                  ),
                ],
              ),
            );
          },
        ),
      ),
    );
  }
}

class _ResultsSectionHeading extends StatelessWidget {
  const _ResultsSectionHeading({
    required this.headingKey,
    required this.icon,
    required this.title,
  });

  final Key headingKey;
  final IconData icon;
  final String title;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Row(
      children: [
        Container(
          width: 34,
          height: 34,
          alignment: Alignment.centerLeft,
          decoration: BoxDecoration(
            color: colors.primaryContainer,
            borderRadius: BorderRadius.circular(10),
          ),
          child: Icon(icon, size: 19, color: colors.onPrimaryContainer),
        ),
        const SizedBox(width: 10),
        Expanded(
          child: Text(
            title,
            key: headingKey,
            style: Theme.of(context).textTheme.titleMedium?.copyWith(
              color: colors.onSurface,
              fontWeight: FontWeight.w800,
            ),
          ),
        ),
      ],
    );
  }
}

class _CompletedWinningTicketGrid extends StatelessWidget {
  const _CompletedWinningTicketGrid({
    required this.ticketIndex,
    required this.grid,
    required this.calledNumbers,
    required this.winningPatterns,
    required this.localizations,
  });

  final int ticketIndex;
  final List<List<int>> grid;
  final Set<int> calledNumbers;
  final List<String> winningPatterns;
  final AppLocalizations localizations;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final winningPatternCells = {
      for (final pattern in winningPatterns)
        ...TicketRanking.completedPatternCells(grid, calledNumbers, pattern),
    };
    final winningPatternColor = Theme.of(context).brightness == Brightness.dark
        ? BingoGamePalette.winningPatternDark
        : BingoGamePalette.winningPatternLight;
    return AspectRatio(
      key: ValueKey(
        ticketIndex == 0
            ? 'completed-winning-ticket-grid'
            : 'completed-winning-ticket-grid-${ticketIndex + 1}',
      ),
      aspectRatio: 1.15,
      child: Container(
        padding: const EdgeInsets.all(6),
        decoration: BoxDecoration(
          color: colors.surface,
          borderRadius: BorderRadius.circular(14),
          border: Border.all(
            color: colors.outline.withValues(alpha: .5),
            width: 1,
          ),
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
                  'completed-winning-ticket-cell-$ticketRow-$column'
                  '${ticketIndex == 0 ? '' : '-${ticketIndex + 1}'}',
                ),
                value: value,
                columnLetter: const ['B', 'I', 'N', 'G', 'O'][column],
                isFree: isFree,
                isCalled: isDrawn,
                isDrawn: isDrawn,
                isLatest: false,
                localizations: localizations,
                markColor: BingoNumberBoard.columnColors[column],
                highlightColor:
                    winningPatternCells.contains((ticketRow, column))
                    ? winningPatternColor
                    : null,
              );
            },
          ),
        ),
      ),
    );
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
    this.highlightColor,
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
  final Color? highlightColor;
  final double? oneAwayPulse;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final pulse = oneAwayPulse;
    final isMarked = isCalled || isDrawn;
    final background =
        highlightColor ??
        (isFree
            ? colors.primary
            : isMarked
            ? markColor
            : Theme.of(context).scaffoldBackgroundColor);
    final numberColor = highlightColor != null
        ? Colors.white
        : isFree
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
                    color: Color.lerp(
                      BingoGamePalette.purple,
                      BingoGamePalette.orange,
                      pulse,
                    )!,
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
                        Icons.star_outline_rounded,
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
                                decoration: TextDecoration.none,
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
