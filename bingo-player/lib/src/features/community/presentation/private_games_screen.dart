import 'dart:async';

import 'community_info_button.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/features/community/data/community_repository.dart';
import 'package:bingo_player/src/features/community/domain/community_models.dart';
import 'package:bingo_player/src/features/community/presentation/private_game_invitation_screens.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:bingo_player/src/features/lobby/presentation/lobby_screen.dart';
import 'package:bingo_player/src/features/game/presentation/session_detail_screen.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:uuid/uuid.dart';

const _privateWinningPatternOptions = <String>[
  'LINE',
  'TWO_LINES',
  'FOUR_CORNERS',
  'FULL_HOUSE',
  'X_SHAPE',
  'T_SHAPE',
  'L_SHAPE',
  'OUTER_FRAME',
  'POSTAGE_STAMP',
  'HORIZONTAL_LINE',
  'VERTICAL_LINE',
  'DIAGONAL_LINES',
  'BIG_H',
  'BIG_U',
  'BIG_Z',
  'SMALL_X',
  'SMALL_T',
  'SMALL_CROSS',
  'SQUARE',
  'RECTANGLE',
  'HALF_HOUSE',
  'NON_CROSSING_LINES',
  'LINE_TOUCHING_FREE',
  'LINE_NOT_TOUCHING_FREE',
  'CORNER_BALLS',
];

class PrivateGamesScreen extends ConsumerStatefulWidget {
  const PrivateGamesScreen({super.key, this.initialRoomId});
  final int? initialRoomId;
  @override
  ConsumerState<PrivateGamesScreen> createState() => _PrivateGamesScreenState();
}

class _PrivateGamesScreenState extends ConsumerState<PrivateGamesScreen> {
  late Future<List<PrivateGame>> _future;
  bool _initialRoomHandled = false;
  @override
  void initState() {
    super.initState();
    _future = ref.read(communityRepositoryProvider).privateGames();
  }

  void _reload() {
    setState(() {
      _future = ref.read(communityRepositoryProvider).privateGames();
    });
  }

  Future<void> _open(PrivateGame game) async {
    if (game.invitationPending) {
      final accepted = await Navigator.push<bool>(
        context,
        MaterialPageRoute(
          builder: (_) => PrivateGameInvitationScreen(roomId: game.roomId),
        ),
      );
      if (!mounted) return;
      _reload();
      if (accepted != true) return;
    }
    await Navigator.push<void>(
      context,
      MaterialPageRoute(builder: (_) => PrivateGameScreen(roomId: game.roomId)),
    );
    if (mounted) _reload();
  }

  Future<void> _create() async {
    final result = await Navigator.push<Map<String, dynamic>>(
      context,
      MaterialPageRoute(builder: (_) => const CreatePrivateGameScreen()),
    );
    if (!mounted || result == null) return;
    final game = PrivateGame.fromJson(
      Map<String, dynamic>.from(result['game'] as Map),
    );
    if (!mounted) return;
    Map<String, dynamic>? invite;
    try {
      invite = await ref
          .read(communityRepositoryProvider)
          .manage(game.roomId, 'invite');
    } catch (error) {
      if (mounted) {
        _showSafeError(context, error, AppLocalizations.of(context)!);
      }
    }
    if (!mounted) return;
    await Navigator.push<void>(
      context,
      MaterialPageRoute(
        builder: (_) => PrivateGameInvitationsScreen(
          roomId: game.roomId,
          gameName: game.name,
          initialCode: invite?['code'] as String?,
          expiresAt: invite?['expiresAt'] as String?,
        ),
      ),
    );
    if (mounted) await _open(game);
  }

  Future<void> _join() async {
    final game = await showDialog<PrivateGame>(
      context: context,
      barrierDismissible: false,
      builder: (_) => const _JoinGameDialog(),
    );
    if (mounted && game != null) await _open(game);
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(
        title: Text(l.homePrivateGame),
        actions: [
          CommunityInfoButton(
            title: l.homePrivateGame,
            body: '${l.privateStartHelp}\n\n${l.privateRulesFixed}',
          ),
          IconButton(
            onPressed: _reload,
            tooltip: l.refresh,
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: ResponsiveContent(
        child: RefreshIndicator(
          onRefresh: () async {
            _reload();
            try {
              await _future;
            } catch (_) {
              // The inline error provides the retry action.
            }
          },
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.all(16),
            children: [
              Container(
                margin: const EdgeInsets.only(bottom: PlayerSpacing.md),
                padding: const EdgeInsets.all(PlayerSpacing.md),
                decoration: BoxDecoration(
                  color: Theme.of(context).colorScheme.primaryContainer,
                  borderRadius: BorderRadius.circular(PlayerRadii.card),
                ),
                child: Row(
                  children: [
                    Icon(
                      Icons.lock_person_outlined,
                      color: Theme.of(context).colorScheme.onPrimaryContainer,
                    ),
                    const SizedBox(width: PlayerSpacing.sm),
                    Expanded(
                      child: Text(
                        l.privateTagline,
                        style: Theme.of(context).textTheme.titleSmall?.copyWith(
                          color: Theme.of(
                            context,
                          ).colorScheme.onPrimaryContainer,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
              Wrap(
                spacing: 12,
                runSpacing: 8,
                children: [
                  FilledButton.icon(
                    onPressed: _create,
                    icon: const Icon(Icons.add),
                    label: Text(l.privateCreate),
                  ),
                  OutlinedButton.icon(
                    onPressed: _join,
                    icon: const Icon(Icons.key),
                    label: Text(l.privateJoin),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              FutureBuilder<List<PrivateGame>>(
                future: _future,
                builder: (context, snapshot) {
                  if (snapshot.hasError) {
                    return _ErrorMessage(
                      message:
                          userFacingApiError(snapshot.error, l) ??
                          l.errorGeneric,
                      onRetry: _reload,
                    );
                  }
                  if (!snapshot.hasData) {
                    return const Center(child: CircularProgressIndicator());
                  }
                  final initialRoomId = widget.initialRoomId;
                  if (!_initialRoomHandled && initialRoomId != null) {
                    _initialRoomHandled = true;
                    final game = snapshot.data!
                        .where((item) => item.roomId == initialRoomId)
                        .firstOrNull;
                    WidgetsBinding.instance.addPostFrameCallback((_) {
                      if (!mounted) return;
                      if (game != null) {
                        _open(game);
                      } else {
                        ScaffoldMessenger.of(context).showSnackBar(
                          SnackBar(content: Text(l.privateGameUnavailable)),
                        );
                      }
                    });
                  }
                  if (snapshot.data!.isEmpty) {
                    return Padding(
                      padding: const EdgeInsets.all(24),
                      child: Text(l.privateEmpty),
                    );
                  }
                  return Column(
                    children: snapshot.data!
                        .map(
                          (game) => Padding(
                            padding: const EdgeInsets.only(bottom: 8),
                            child: Card(
                              margin: EdgeInsets.zero,
                              child: ListTile(
                                contentPadding: const EdgeInsets.symmetric(
                                  horizontal: 12,
                                ),
                                visualDensity: VisualDensity.compact,
                                leading: Icon(
                                  game.accessMode == 'INVITE_CODE'
                                      ? Icons.key_outlined
                                      : Icons.group_outlined,
                                  color: Theme.of(context).colorScheme.primary,
                                ),
                                title: Text(
                                  game.name,
                                  maxLines: 2,
                                  overflow: TextOverflow.ellipsis,
                                  style: Theme.of(context).textTheme.titleSmall,
                                ),
                                subtitle: Text(
                                  game.invitationPending
                                      ? l.privateInvitationPending
                                      : l.sessionStatus(game.state),
                                ),
                                trailing: const Icon(Icons.chevron_right),
                                onTap: () => _open(game),
                              ),
                            ),
                          ),
                        )
                        .toList(),
                  );
                },
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class PrivateGameScreen extends ConsumerStatefulWidget {
  const PrivateGameScreen({super.key, required this.roomId});
  final int roomId;
  @override
  ConsumerState<PrivateGameScreen> createState() => _PrivateGameScreenState();
}

class _PrivateGameScreenState extends ConsumerState<PrivateGameScreen> {
  late Future<Map<String, dynamic>> _future;
  Future<Map<String, dynamic>>? _detailsRequest;
  Timer? _refreshTimer;
  ModalRoute<dynamic>? _route;
  bool _busy = false;
  bool _liveGameOpened = false;
  bool _liveGameNavigationPending = false;
  GameSession? _pendingLiveGame;

  @override
  void initState() {
    super.initState();
    _future = _loadDetails();
    _refreshTimer = Timer.periodic(const Duration(seconds: 5), (_) {
      if (mounted && !_busy) _reload();
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final route = ModalRoute.of(context);
    if (identical(route, _route)) return;
    _route?.secondaryAnimation?.removeStatusListener(
      _handleRouteAnimationStatus,
    );
    _route = route;
    _route?.secondaryAnimation?.addStatusListener(_handleRouteAnimationStatus);
  }

  void _handleRouteAnimationStatus(AnimationStatus status) {
    if (status == AnimationStatus.dismissed) {
      _tryOpenPendingLiveGame();
    }
  }

  Future<Map<String, dynamic>> _loadDetails() async {
    final inFlight = _detailsRequest;
    if (inFlight != null) return inFlight;

    final request = ref
        .read(communityRepositoryProvider)
        .details(widget.roomId);
    _detailsRequest = request;
    try {
      return await request;
    } finally {
      if (identical(_detailsRequest, request)) _detailsRequest = null;
    }
  }

  void _reload() {
    if (!mounted || _detailsRequest != null) return;
    setState(() {
      _future = _loadDetails();
    });
  }

  @override
  void dispose() {
    _refreshTimer?.cancel();
    _route?.secondaryAnimation?.removeStatusListener(
      _handleRouteAnimationStatus,
    );
    super.dispose();
  }

  Future<void> _purchaseTickets(GameSession session) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await buySessionTickets(
        context,
        ref,
        session,
        openGameAfterPurchase: false,
      );
      if (mounted) _reload();
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _openLiveGame(GameSession session) async {
    _liveGameOpened = true;
    _pendingLiveGame = null;
    _refreshTimer?.cancel();
    _refreshTimer = null;
    await Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (_) => SessionDetailScreen(session: session),
      ),
    );
    if (mounted) _reload();
  }

  void _openLiveGameWhenStarted(GameSession session) {
    if (_liveGameOpened) return;
    _pendingLiveGame = session;
    _tryOpenPendingLiveGame();
  }

  void _tryOpenPendingLiveGame() {
    if (_liveGameOpened ||
        _liveGameNavigationPending ||
        _busy ||
        _route?.isCurrent != true ||
        _pendingLiveGame == null) {
      return;
    }
    _liveGameNavigationPending = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _liveGameNavigationPending = false;
      final session = _pendingLiveGame;
      if (_liveGameOpened ||
          _busy ||
          _route?.isCurrent != true ||
          session == null) {
        return;
      }
      unawaited(_openLiveGame(session));
    });
  }

  Future<void> _action(String action) async {
    final l = AppLocalizations.of(context)!;
    if (action == 'cancel') {
      final confirmed = await showDialog<bool>(
        context: context,
        builder: (c) => AlertDialog(
          title: Text(l.privateCancel),
          content: Text(l.privateCancelWarning),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(c, false),
              child: Text(l.communityBack),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(c, true),
              child: Text(l.communityContinue),
            ),
          ],
        ),
      );
      if (confirmed != true || !mounted) return;
    }
    setState(() => _busy = true);
    try {
      await ref.read(communityRepositoryProvider).manage(widget.roomId, action);
      if (!mounted) return;
      if (mounted) _reload();
    } catch (error) {
      if (mounted) _showSafeError(context, error, l);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _manageInvitations(String gameName) async {
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      backgroundColor: Colors.transparent,
      builder: (_) => FractionallySizedBox(
        heightFactor: 0.94,
        child: ClipRRect(
          borderRadius: const BorderRadius.vertical(
            top: Radius.circular(PlayerRadii.sheet),
          ),
          child: PrivateGameInvitationsScreen(
            roomId: widget.roomId,
            gameName: gameName,
            isBottomSheet: true,
          ),
        ),
      ),
    );
    if (mounted) _reload();
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    final purchasesEnabled = ref
        .watch(appConfigProvider)
        .playerTicketPurchasesEnabled;
    return Scaffold(
      appBar: AppBar(
        title: Text(l.homePrivateGame),
        actions: [
          CommunityInfoButton(
            title: l.homePrivateGame,
            body: '${l.privateStartHelp}\n\n${l.privateRulesFixed}',
          ),
          IconButton(
            key: const ValueKey('private-game-refresh'),
            onPressed: _reload,
            icon: const Icon(Icons.refresh),
            tooltip: l.refresh,
          ),
        ],
      ),
      body: ResponsiveContent(
        child: FutureBuilder<Map<String, dynamic>>(
          future: _future,
          builder: (context, snapshot) {
            if (snapshot.hasError) {
              return _ErrorMessage(
                message:
                    userFacingApiError(snapshot.error, l) ?? l.errorGeneric,
                onRetry: _reload,
              );
            }
            if (!snapshot.hasData) {
              return const Center(child: CircularProgressIndicator());
            }
            final data = snapshot.data!;
            final game = PrivateGame.fromJson(
              Map<String, dynamic>.from(data['game'] as Map),
            );
            final session = GameSession.fromJson(
              Map<String, dynamic>.from(data['session'] as Map),
            );
            final invitees = (data['invitees'] as List? ?? const [])
                .map(
                  (item) => PrivateGameInviteeStatus.fromJson(
                    Map<String, dynamic>.from(item as Map),
                  ),
                )
                .toList();
            final sessionStatus = session.state.toUpperCase();
            final myTicketCount = (data['myTicketCount'] as num? ?? 0).toInt();
            final ticketedPlayerCount =
                (data['ticketedPlayerCount'] as num? ?? 0).toInt();
            final canOpenLiveGame = const {
              'STARTED',
              'DRAWING',
              'PAUSED',
            }.contains(sessionStatus);
            final isCompletedGame =
                sessionStatus == 'CLOSED' || sessionStatus == 'SETTLED';
            final shouldRefresh =
                sessionStatus == 'OPEN' ||
                (canOpenLiveGame && !_liveGameOpened);
            if (!shouldRefresh) {
              _refreshTimer?.cancel();
              _refreshTimer = null;
            }
            if (isCompletedGame || sessionStatus == 'CANCELLED') {
              _pendingLiveGame = null;
            }
            final canBuyTickets =
                game.open &&
                sessionStatus == 'OPEN' &&
                session.availableSeats > 0;
            if (canOpenLiveGame) _openLiveGameWhenStarted(session);
            final scheduledStart = game.scheduledStartAt;
            final isStarted =
                session.startedAt != null ||
                const {
                  'STARTED',
                  'DRAWING',
                  'PAUSED',
                  'CLOSED',
                  'SETTLED',
                }.contains(sessionStatus);

            return RefreshIndicator(
              onRefresh: () async {
                _reload();
                try {
                  await _future;
                } catch (_) {
                  // The full-screen error state provides the retry action.
                }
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
                          game.name,
                          key: const ValueKey('private-game-name'),
                          style: Theme.of(context).textTheme.headlineSmall,
                        ),
                        const SizedBox(height: 8),
                        Wrap(
                          spacing: PlayerSpacing.xs,
                          runSpacing: PlayerSpacing.xs,
                          children: [
                            Chip(
                              avatar: const Icon(Icons.lock_outline, size: 16),
                              label: Text(l.privateLabel),
                            ),
                            Chip(label: Text(l.sessionStatus(session.state))),
                          ],
                        ),
                        const Divider(height: 24),
                        _PrivateGameDetail(
                          label: l.roomPriceLabel,
                          value: formatCurrencyAmount(
                            session.ticketPrice,
                            session.currency,
                            Localizations.localeOf(context).toLanguageTag(),
                          ),
                        ),
                        if (game.startMode.toUpperCase() == 'SCHEDULED' &&
                            scheduledStart != null)
                          _PrivateGameDetail(
                            label: l.sessionSchedule,
                            value: EthiopianDateTime.deviceDateTime(
                              scheduledStart,
                              languageCode: Localizations.localeOf(
                                context,
                              ).languageCode,
                            ),
                          ),
                        if (session.configuredPatterns.isNotEmpty)
                          _PrivateGameDetail(
                            label: l.gamePatterns,
                            value: session.configuredPatterns
                                .map((pattern) => pattern.replaceAll('_', ' '))
                                .join(', '),
                          ),
                        if (isStarted && session.configuredPrizes.isNotEmpty)
                          _PrivateGameDetail(
                            label: l.prizeLabel,
                            value: session.configuredPrizes
                                .map(
                                  (prize) =>
                                      '${prize.prizeType.replaceAll('_', ' ')} ${formatCurrencyAmount(prize.amount, session.currency, Localizations.localeOf(context).toLanguageTag())}',
                                )
                                .join(' · '),
                          ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 16),
                  if (game.host) ...[
                    SectionCard(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            l.privatePlayersAndInvitations,
                            style: Theme.of(context).textTheme.titleMedium,
                          ),
                          const SizedBox(height: 8),
                          Text(
                            '${l.privateAcceptedInvitations}: ${invitees.where((player) => player.status == 'ACCEPTED').length}',
                          ),
                          Text(
                            '${l.privatePendingInvitations}: ${invitees.where((player) => player.status == 'INVITED').length}',
                          ),
                          if (sessionStatus == 'OPEN' &&
                              game.startMode.toUpperCase() == 'MANUAL' &&
                              ticketedPlayerCount >= 2)
                            Padding(
                              padding: const EdgeInsets.only(top: 8),
                              child: Text(
                                l.privateReadyToStart,
                                style: TextStyle(
                                  color: Theme.of(context).colorScheme.primary,
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                            ),
                          if (game.open) ...[
                            const SizedBox(height: 12),
                            OutlinedButton.icon(
                              key: const ValueKey('private-manage-invitations'),
                              onPressed: () => _manageInvitations(game.name),
                              icon: const Icon(Icons.group_add_outlined),
                              label: Text(l.privateManageInvitations),
                            ),
                          ],
                        ],
                      ),
                    ),
                    const SizedBox(height: 16),
                  ],
                  if (sessionStatus == 'OPEN')
                    SizedBox(
                      width: double.infinity,
                      child: FilledButton.icon(
                        key: ValueKey('private-buy-tickets-${session.id}'),
                        onPressed: !canBuyTickets || !purchasesEnabled || _busy
                            ? null
                            : () => _purchaseTickets(session),
                        icon: const Icon(Icons.confirmation_number_outlined),
                        label: Text(
                          myTicketCount > 0
                              ? l.buyMoreTicketsButton
                              : l.buyTicketsButton,
                        ),
                      ),
                    ),
                  if (canOpenLiveGame) ...[
                    const SizedBox(height: 8),
                    SizedBox(
                      width: double.infinity,
                      child: FilledButton.icon(
                        key: ValueKey('private-live-game-${session.id}'),
                        onPressed: _busy ? null : () => _openLiveGame(session),
                        icon: const Icon(Icons.sports_esports_outlined),
                        label: Text(l.liveGameTitle),
                      ),
                    ),
                  ],
                  if (isCompletedGame) ...[
                    const SizedBox(height: 8),
                    SizedBox(
                      width: double.infinity,
                      child: FilledButton.icon(
                        key: ValueKey('private-game-results-${session.id}'),
                        onPressed: _busy ? null : () => _openLiveGame(session),
                        icon: const Icon(Icons.emoji_events_outlined),
                        label: Text(l.gameResultsTitle),
                      ),
                    ),
                  ],
                  if (game.host && game.open) ...[
                    const SizedBox(height: 16),
                    Wrap(
                      spacing: 8,
                      runSpacing: 4,
                      children: [
                        FilledButton.icon(
                          onPressed: _busy || ticketedPlayerCount < 2
                              ? null
                              : () => _action('start'),
                          icon: const Icon(Icons.play_arrow),
                          label: Text(l.privateStart),
                        ),
                        TextButton(
                          onPressed: _busy ? null : () => _action('cancel'),
                          child: Text(l.privateCancel),
                        ),
                      ],
                    ),
                  ],
                  if (game.host &&
                      game.open &&
                      sessionStatus == 'OPEN' &&
                      ticketedPlayerCount < 2)
                    Padding(
                      padding: const EdgeInsets.only(top: PlayerSpacing.xs),
                      child: Text(
                        l.privateNeedPlayersToStart,
                        style: Theme.of(context).textTheme.bodySmall,
                      ),
                    ),
                  if (!canBuyTickets &&
                      sessionStatus == 'OPEN' &&
                      !purchasesEnabled)
                    Padding(
                      padding: const EdgeInsets.only(top: 8),
                      child: Text(l.ticketPurchaseDisabledBody),
                    ),
                  if (_busy) const LinearProgressIndicator(),
                ],
              ),
            );
          },
        ),
      ),
    );
  }
}

class _PrivateGameDetail extends StatelessWidget {
  const _PrivateGameDetail({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(top: 8),
    child: Text('$label: $value'),
  );
}

void _showSafeError(
  BuildContext context,
  Object error,
  AppLocalizations localizations,
) {
  final message = userFacingApiError(error, localizations);
  if (message == null) return;
  ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(message)));
}

class _ErrorMessage extends StatelessWidget {
  const _ErrorMessage({required this.message, required this.onRetry});
  final String message;
  final VoidCallback onRetry;
  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.all(16),
    child: Column(
      children: [
        Text(message),
        TextButton(
          onPressed: onRetry,
          child: Text(AppLocalizations.of(context)!.retry),
        ),
      ],
    ),
  );
}

class _JoinGameDialog extends ConsumerStatefulWidget {
  const _JoinGameDialog();
  @override
  ConsumerState<_JoinGameDialog> createState() => _JoinGameDialogState();
}

class _JoinGameDialogState extends ConsumerState<_JoinGameDialog> {
  final _code = TextEditingController();
  String _key = const Uuid().v4();
  bool _busy = false;
  String? _error;
  @override
  void dispose() {
    _code.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    final l = AppLocalizations.of(context)!;
    if (_code.text.trim().isEmpty) {
      setState(() => _error = l.requiredField);
      return;
    }
    if (_busy) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final game = await ref
          .read(communityRepositoryProvider)
          .join(_code.text.trim(), _key);
      if (mounted) Navigator.pop(context, game);
    } catch (error) {
      if (mounted) {
        final message = userFacingApiError(
          error,
          AppLocalizations.of(context)!,
        );
        if (message != null) setState(() => _error = message);
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return PopScope(
      canPop: !_busy,
      child: AlertDialog(
        scrollable: true,
        title: Text(l.privateJoin),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            TextField(
              autofocus: true,
              controller: _code,
              textCapitalization: TextCapitalization.characters,
              maxLength: 24,
              enabled: !_busy,
              textInputAction: TextInputAction.done,
              onSubmitted: (_) => _submit(),
              onChanged: (_) {
                _key = const Uuid().v4();
                if (_error != null) setState(() => _error = null);
              },
              decoration: InputDecoration(
                labelText: l.privateCode,
                helperText: l.privateCodeHelp,
                errorText: _error,
                counterText: '',
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: _busy ? null : () => Navigator.pop(context),
            child: Text(l.communityBack),
          ),
          ValueListenableBuilder<TextEditingValue>(
            valueListenable: _code,
            builder: (context, value, _) => FilledButton(
              onPressed: _busy || value.text.trim().isEmpty ? null : _submit,
              child: Text(_busy ? l.loading : l.privateJoin),
            ),
          ),
        ],
      ),
    );
  }
}

class CreatePrivateGameScreen extends ConsumerStatefulWidget {
  const CreatePrivateGameScreen({super.key});

  @override
  ConsumerState<CreatePrivateGameScreen> createState() =>
      _CreatePrivateGameScreenState();
}

class _CreatePrivateGameScreenState
    extends ConsumerState<CreatePrivateGameScreen> {
  final _name = TextEditingController();
  final _ticketPrice = TextEditingController(text: '10.00');
  late Future<PrivateGamePolicy> _policy;
  List<PrivateInvitee> _selectedInvitees = [];
  int _capacity = 20;
  int _ticketsPerPlayer = 5;
  int _minutes = 10;
  String _pattern = 'FULL_HOUSE';
  String _startMode = 'MANUAL';
  String _accessMode = 'INVITE_CODE';
  bool _busy = false;
  String? _error;
  String _key = const Uuid().v4();
  DateTime? _fixedStart;

  @override
  void initState() {
    super.initState();
    final repository = ref.read(communityRepositoryProvider);
    _policy = repository.privateGamePolicy();
  }

  @override
  void dispose() {
    _name.dispose();
    _ticketPrice.dispose();
    super.dispose();
  }

  void _changed() {
    _key = const Uuid().v4();
    _fixedStart = null;
  }

  Future<void> _chooseInvitees() async {
    final selected = await showModalBottomSheet<List<PrivateInvitee>>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      backgroundColor: Colors.transparent,
      builder: (_) => FractionallySizedBox(
        heightFactor: 0.94,
        child: ClipRRect(
          borderRadius: const BorderRadius.vertical(
            top: Radius.circular(PlayerRadii.sheet),
          ),
          child: PrivateGameInviteePickerScreen(
            initialSelected: _selectedInvitees,
            isBottomSheet: true,
          ),
        ),
      ),
    );
    if (!mounted || selected == null) return;
    setState(() {
      _selectedInvitees = selected;
      _changed();
      _error = null;
    });
  }

  String? _validationMessage(AppLocalizations l, PrivateGamePolicy policy) {
    final priceMinor = parseAmountMinorUnits(_ticketPrice.text.trim());
    if (_name.text.trim().isEmpty) return l.requiredField;
    if (priceMinor == null ||
        priceMinor <= BigInt.zero ||
        !RegExp(r'^\d+(\.\d{1,2})?$').hasMatch(_ticketPrice.text.trim())) {
      return l.privateInvalidTicketPrice;
    }
    if (_accessMode == 'SELECTED_PLAYERS' && _selectedInvitees.isEmpty) {
      return l.privateInviteesRequired;
    }
    if (_selectedInvitees.length > _capacity - 1) {
      return l.privateInviteesExceedCapacity;
    }
    final minimumTicketPriceMinor = parseAmountMinorUnits(
      policy.minimumTicketPrice,
    );
    if (minimumTicketPriceMinor == null) {
      return l.privateInvalidTicketPrice;
    }
    final minimum = formatCurrencyAmount(
      policy.minimumTicketPrice,
      null,
      Localizations.localeOf(context).toLanguageTag(),
      minimumFractionDigits: 2,
    );
    if (priceMinor < minimumTicketPriceMinor) {
      return l.privateTicketPriceTooLow(minimum);
    }
    final minimumFeeMinor = parseAmountMinorUnits(policy.minimumPlatformFee);
    final minimumSalesMinor = priceMinor * BigInt.from(2);
    final percentagePrizeMinor = percentageOfMinorUnits(
      minimumSalesMinor,
      policy.winnerPayoutPercentage,
    );
    final oneTicketPrizeMinor = percentageOfMinorUnits(
      priceMinor,
      policy.winnerPayoutPercentage,
    );
    if (minimumFeeMinor == null ||
        percentagePrizeMinor == null ||
        oneTicketPrizeMinor == null) {
      return l.privateInvalidTicketPrice;
    }
    final availableAfterFeeMinor = minimumSalesMinor - minimumFeeMinor;
    final estimateMinor = availableAfterFeeMinor < percentagePrizeMinor
        ? availableAfterFeeMinor
        : percentagePrizeMinor;
    if (estimateMinor < BigInt.from(2) || oneTicketPrizeMinor < BigInt.one) {
      return l.privateTicketPriceTooLow(minimum);
    }
    return null;
  }

  Future<void> _submit(PrivateGamePolicy policy) async {
    final l = AppLocalizations.of(context)!;
    final validationMessage = _validationMessage(l, policy);
    if (validationMessage != null) {
      setState(() => _error = validationMessage);
      return;
    }
    if (_busy) return;
    if (_startMode == 'SCHEDULED') {
      _fixedStart ??= DateTime.now().add(Duration(minutes: _minutes));
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final result = await ref
          .read(communityRepositoryProvider)
          .create(
            name: _name.text.trim(),
            ticketPrice: _ticketPrice.text.trim(),
            sessionCapacity: _capacity,
            maxTicketsPerPlayer: _ticketsPerPlayer,
            winningPattern: _pattern,
            startMode: _startMode,
            scheduledStartAt: _fixedStart,
            accessMode: _accessMode,
            invitedPlayerPhoneNumbers: _accessMode == 'SELECTED_PLAYERS'
                ? _selectedInvitees
                      .map((invitee) => invitee.normalizedPhone)
                      .toList(growable: false)
                : const [],
            key: _key,
          );
      if (mounted) Navigator.pop(context, result);
    } catch (error) {
      if (mounted) {
        final strings = AppLocalizations.of(context)!;
        setState(
          () => _error = _isTicketPriceTooLow(error)
              ? strings.privateTicketPriceTooLow(
                  formatCurrencyAmount(
                    policy.minimumTicketPrice,
                    null,
                    Localizations.localeOf(context).toLanguageTag(),
                    minimumFractionDigits: 2,
                  ),
                )
              : userFacingApiError(error, strings) ?? strings.errorGeneric,
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _showPatternPreview() {
    showDialog<void>(
      context: context,
      builder: (dialogContext) => Dialog(
        key: const ValueKey('private-pattern-preview-dialog'),
        child: Padding(
          padding: const EdgeInsets.all(12),
          child: AspectRatio(
            aspectRatio: 1,
            child: _PrivatePatternPreviewGrid(pattern: _pattern),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return PopScope(
      canPop: !_busy,
      child: Scaffold(
        appBar: AppBar(title: Text(l.privateCreateTitle)),
        body: ResponsiveContent(
          maxWidth: 720,
          child: FutureBuilder<PrivateGamePolicy>(
            future: _policy,
            builder: (context, snapshot) {
              if (snapshot.hasError) {
                return Center(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(
                        userFacingApiError(snapshot.error, l) ??
                            l.lobbyLoadError,
                      ),
                      TextButton(
                        onPressed: () {
                          setState(() {
                            _policy = ref
                                .read(communityRepositoryProvider)
                                .privateGamePolicy();
                          });
                        },
                        child: Text(l.retry),
                      ),
                    ],
                  ),
                );
              }
              if (!snapshot.hasData) {
                return const Center(child: CircularProgressIndicator());
              }
              return ListView(
                padding: const EdgeInsets.all(PlayerSpacing.lg),
                children: [
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(PlayerSpacing.md),
                      child: TextField(
                        controller: _name,
                        maxLength: 80,
                        enabled: !_busy,
                        textCapitalization: TextCapitalization.sentences,
                        textInputAction: TextInputAction.done,
                        onChanged: (_) {
                          setState(() {
                            _changed();
                            _error = null;
                          });
                        },
                        decoration: InputDecoration(
                          hintText: l.privateName,
                          counterText: '',
                          errorText:
                              _error == l.requiredField &&
                                  _name.text.trim().isEmpty
                              ? l.requiredField
                              : null,
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.md),
                  _PrivateGameSection(
                    title: l.privateSectionAccess,
                    icon: Icons.lock_outline,
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            Expanded(
                              child: _PrivateAccessOption(
                                key: const ValueKey('private-access-code'),
                                icon: Icons.key_outlined,
                                label: l.privateInvitationAccess,
                                selected: _accessMode == 'INVITE_CODE',
                                onTap: _busy
                                    ? null
                                    : () => setState(() {
                                        _accessMode = 'INVITE_CODE';
                                        _changed();
                                        _error = null;
                                      }),
                              ),
                            ),
                            const SizedBox(width: 8),
                            Expanded(
                              child: _PrivateAccessOption(
                                key: const ValueKey('private-access-selected'),
                                icon: Icons.group_outlined,
                                label: l.privateInvitedPlayersOnly,
                                selected: _accessMode == 'SELECTED_PLAYERS',
                                onTap: _busy
                                    ? null
                                    : () => setState(() {
                                        _accessMode = 'SELECTED_PLAYERS';
                                        _changed();
                                        _error = null;
                                      }),
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: PlayerSpacing.xs),
                        Text(
                          _accessMode == 'INVITE_CODE'
                              ? l.privateInvitationAccessHelp
                              : l.privateInvitedPlayersOnlyHelp,
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                        if (_accessMode == 'SELECTED_PLAYERS') ...[
                          const SizedBox(height: PlayerSpacing.sm),
                          OutlinedButton.icon(
                            key: const ValueKey('private-choose-invitees'),
                            onPressed: _busy ? null : _chooseInvitees,
                            icon: const Icon(Icons.person_add_alt_1_outlined),
                            label: Text(
                              _selectedInvitees.isEmpty
                                  ? l.privateInvitePlayersSection
                                  : '${l.privateInvitePlayersSection} (${_selectedInvitees.length})',
                            ),
                            style: OutlinedButton.styleFrom(
                              minimumSize: const Size.fromHeight(44),
                            ),
                          ),
                          if (_selectedInvitees.isNotEmpty) ...[
                            const SizedBox(height: PlayerSpacing.xs),
                            Text(
                              l.privateSelectedPlayersCount(
                                _selectedInvitees.length,
                              ),
                              style: Theme.of(context).textTheme.bodySmall,
                            ),
                          ],
                        ],
                      ],
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.md),
                  _PrivateGameSection(
                    title: l.privateSectionSettings,
                    icon: Icons.tune,
                    showTitle: false,
                    child: LayoutBuilder(
                      builder: (context, constraints) {
                        final fieldWidth =
                            (constraints.maxWidth - PlayerSpacing.sm) / 2;
                        return Wrap(
                          spacing: PlayerSpacing.sm,
                          runSpacing: PlayerSpacing.sm,
                          children: [
                            SizedBox(
                              width: fieldWidth,
                              child: TextField(
                                controller: _ticketPrice,
                                enabled: !_busy,
                                keyboardType:
                                    const TextInputType.numberWithOptions(
                                      decimal: true,
                                    ),
                                inputFormatters: [
                                  FilteringTextInputFormatter.allow(
                                    RegExp(r'[0-9.]'),
                                  ),
                                ],
                                onChanged: (_) => setState(() {
                                  _changed();
                                  _error = null;
                                }),
                                decoration: InputDecoration(
                                  labelText: l.privateTicketPrice,
                                  suffixText: 'ETB',
                                ),
                              ),
                            ),
                            SizedBox(
                              width: fieldWidth,
                              child: DropdownButtonFormField<int>(
                                initialValue: _capacity,
                                isExpanded: true,
                                decoration: InputDecoration(
                                  labelText: l.privateMaximumPlayers,
                                ),
                                items: [2, 5, 10, 20, 30, 50]
                                    .map(
                                      (count) => DropdownMenuItem(
                                        value: count,
                                        child: Text('$count'),
                                      ),
                                    )
                                    .toList(),
                                onChanged: _busy
                                    ? null
                                    : (value) => setState(() {
                                        if (value == null) return;
                                        _capacity = value;
                                        _changed();
                                      }),
                              ),
                            ),
                            SizedBox(
                              width: fieldWidth,
                              child: DropdownButtonFormField<int>(
                                initialValue: _ticketsPerPlayer,
                                isExpanded: true,
                                decoration: InputDecoration(
                                  labelText: l.privateTicketsPerPlayer,
                                ),
                                items: [1, 2, 3, 5, 10, 20, 50]
                                    .map(
                                      (count) => DropdownMenuItem(
                                        value: count,
                                        child: Text('$count'),
                                      ),
                                    )
                                    .toList(),
                                onChanged: _busy
                                    ? null
                                    : (value) => setState(() {
                                        if (value == null) return;
                                        _ticketsPerPlayer = value;
                                        _changed();
                                      }),
                              ),
                            ),
                            SizedBox(
                              width: fieldWidth,
                              child: DropdownButtonFormField<String>(
                                key: const ValueKey('private-winning-pattern'),
                                initialValue: _pattern,
                                isExpanded: true,
                                decoration: InputDecoration(
                                  labelText: l.privateWinningPatterns,
                                ),
                                items: _privateWinningPatternOptions
                                    .map(
                                      (pattern) => DropdownMenuItem(
                                        value: pattern,
                                        child: Text(
                                          _privatePatternLabel(l, pattern),
                                        ),
                                      ),
                                    )
                                    .toList(),
                                onChanged: _busy
                                    ? null
                                    : (value) => setState(() {
                                        if (value == null) return;
                                        _pattern = value;
                                        _changed();
                                      }),
                              ),
                            ),
                            TextButton.icon(
                              key: const ValueKey('preview-winning-pattern'),
                              onPressed: _busy ? null : _showPatternPreview,
                              icon: const Icon(Icons.visibility_outlined),
                              label: Text(l.privatePatternPreviewButton),
                            ),
                          ],
                        );
                      },
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.md),
                  _PrivateGameSection(
                    title: l.privateSectionStart,
                    icon: Icons.schedule,
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Wrap(
                          spacing: PlayerSpacing.xs,
                          runSpacing: PlayerSpacing.xs,
                          children: [
                            ChoiceChip(
                              avatar: const Icon(Icons.touch_app_outlined),
                              label: Text(l.privateManualStartMode),
                              selected: _startMode == 'MANUAL',
                              onSelected: _busy
                                  ? null
                                  : (_) => setState(() {
                                      _startMode = 'MANUAL';
                                      _changed();
                                    }),
                            ),
                            ChoiceChip(
                              avatar: const Icon(Icons.schedule_outlined),
                              label: Text(l.privateScheduledStartMode),
                              selected: _startMode == 'SCHEDULED',
                              onSelected: _busy
                                  ? null
                                  : (_) => setState(() {
                                      _startMode = 'SCHEDULED';
                                      _changed();
                                    }),
                            ),
                          ],
                        ),
                        const SizedBox(height: PlayerSpacing.xs),
                        Text(
                          _startMode == 'MANUAL'
                              ? l.privateManualStartHelp
                              : l.privateScheduleHelp,
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                        if (_startMode == 'SCHEDULED') ...[
                          const SizedBox(height: PlayerSpacing.sm),
                          DropdownButtonFormField<int>(
                            initialValue: _minutes,
                            decoration: InputDecoration(
                              labelText: l.privateStartsIn,
                            ),
                            items: [5, 10, 15, 30, 60]
                                .map(
                                  (minutes) => DropdownMenuItem(
                                    value: minutes,
                                    child: Text(
                                      '$minutes ${l.communityMinutes}',
                                    ),
                                  ),
                                )
                                .toList(),
                            onChanged: _busy
                                ? null
                                : (value) => setState(() {
                                    if (value == null) return;
                                    _minutes = value;
                                    _changed();
                                  }),
                          ),
                        ],
                      ],
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.md),
                  _PrivateGameSection(
                    title: l.privateConfigurationSummary,
                    icon: Icons.receipt_long_outlined,
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          l.privateConfigurationSummaryText(
                            _ticketPrice.text.trim().isEmpty
                                ? '0'
                                : _ticketPrice.text.trim(),
                            _capacity * _ticketsPerPlayer,
                            _ticketsPerPlayer,
                          ),
                        ),
                        const SizedBox(height: PlayerSpacing.xs),
                        Text(
                          _accessMode == 'INVITE_CODE'
                              ? l.privateInvitationAccess
                              : l.privateInvitedPlayersOnly,
                          style: Theme.of(context).textTheme.bodySmall
                              ?.copyWith(fontWeight: FontWeight.w700),
                        ),
                        const SizedBox(height: PlayerSpacing.sm),
                        Text(
                          l.privatePayoutPolicySummary,
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                      ],
                    ),
                  ),
                  if (_error != null) ...[
                    const SizedBox(height: PlayerSpacing.md),
                    Text(
                      _error!,
                      style: TextStyle(
                        color: Theme.of(context).colorScheme.error,
                      ),
                    ),
                  ],
                ],
              );
            },
          ),
        ),
        bottomNavigationBar: SafeArea(
          child: Padding(
            padding: const EdgeInsets.all(PlayerSpacing.lg),
            child: FutureBuilder<PrivateGamePolicy>(
              future: _policy,
              builder: (context, snapshot) => SizedBox(
                height: 52,
                width: double.infinity,
                child: FilledButton.icon(
                  onPressed: _busy || !snapshot.hasData
                      ? null
                      : () => _submit(snapshot.data!),
                  icon: _busy
                      ? const SizedBox.square(
                          dimension: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.add),
                  label: Text(_busy ? l.loading : l.privateCreate),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

bool _isTicketPriceTooLow(Object error) =>
    error is ApiError && error.code == 'PRIVATE_GAME_TICKET_PRICE_TOO_LOW';

class _PrivateGameSection extends StatelessWidget {
  const _PrivateGameSection({
    required this.title,
    required this.icon,
    required this.child,
    this.showTitle = true,
  });

  final String title;
  final IconData icon;
  final Widget child;
  final bool showTitle;

  @override
  Widget build(BuildContext context) => Card(
    shape: RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(PlayerRadii.card - 3),
      side: BorderSide(color: Theme.of(context).colorScheme.outlineVariant),
    ),
    child: Padding(
      padding: const EdgeInsets.all(PlayerSpacing.md),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (showTitle) ...[
            Row(
              children: [
                Icon(
                  icon,
                  size: 20,
                  color: Theme.of(context).colorScheme.primary,
                ),
                const SizedBox(width: PlayerSpacing.sm),
                Expanded(
                  child: Text(
                    title,
                    style: Theme.of(context).textTheme.titleSmall,
                  ),
                ),
              ],
            ),
            const SizedBox(height: PlayerSpacing.xs),
          ],
          child,
        ],
      ),
    ),
  );
}

String _privatePatternLabel(AppLocalizations l, String pattern) =>
    switch (pattern) {
      'LINE' => l.patternLine,
      'TWO_LINES' => l.patternTwoLines,
      'FOUR_CORNERS' => l.patternFourCorners,
      'FULL_HOUSE' => l.patternFullHouse,
      'X_SHAPE' => l.patternXShape,
      'T_SHAPE' => l.patternTShape,
      'L_SHAPE' => l.patternLShape,
      'OUTER_FRAME' => l.patternOuterFrame,
      'POSTAGE_STAMP' => l.patternPostageStamp,
      'HORIZONTAL_LINE' => l.patternHorizontalLine,
      'VERTICAL_LINE' => l.patternVerticalLine,
      'DIAGONAL_LINES' => l.patternDiagonalLines,
      'BIG_H' => l.patternBigH,
      'BIG_U' => l.patternBigU,
      'BIG_Z' => l.patternBigZ,
      'SMALL_X' => l.patternSmallX,
      'SMALL_T' => l.patternSmallT,
      'SMALL_CROSS' => l.patternSmallCross,
      'SQUARE' => l.patternSquare,
      'RECTANGLE' => l.patternRectangle,
      'HALF_HOUSE' => l.patternHalfHouse,
      'NON_CROSSING_LINES' => l.patternNonCrossingLines,
      'LINE_TOUCHING_FREE' => l.patternLineTouchingFree,
      'LINE_NOT_TOUCHING_FREE' => l.patternLineNotTouchingFree,
      'CORNER_BALLS' => l.patternCornerBalls,
      _ => pattern,
    };

const _privatePatternPreviewRows = <String, List<String>>{
  'LINE': ['.....', '.....', '#####', '.....', '.....'],
  'TWO_LINES': ['#####', '.....', '.....', '.....', '#####'],
  'FOUR_CORNERS': ['#...#', '.....', '.....', '.....', '#...#'],
  'FULL_HOUSE': ['#####', '#####', '#####', '#####', '#####'],
  'X_SHAPE': ['#...#', '.#.#.', '..#..', '.#.#.', '#...#'],
  'T_SHAPE': ['#####', '..#..', '..#..', '..#..', '..#..'],
  'L_SHAPE': ['#....', '#....', '#....', '#....', '#####'],
  'OUTER_FRAME': ['#####', '#...#', '#...#', '#...#', '#####'],
  'POSTAGE_STAMP': ['##...', '##...', '.....', '.....', '.....'],
  'HORIZONTAL_LINE': ['.....', '.....', '#####', '.....', '.....'],
  'VERTICAL_LINE': ['..#..', '..#..', '..#..', '..#..', '..#..'],
  'DIAGONAL_LINES': ['#...#', '.#.#.', '..#..', '.#.#.', '#...#'],
  'BIG_H': ['#...#', '#...#', '#####', '#...#', '#...#'],
  'BIG_U': ['#...#', '#...#', '#...#', '#...#', '#####'],
  'BIG_Z': ['#####', '...#.', '..#..', '.#...', '#####'],
  'SMALL_X': ['.....', '.#.#.', '..#..', '.#.#.', '.....'],
  'SMALL_T': ['.....', '.###.', '..#..', '..#..', '.....'],
  'SMALL_CROSS': ['.....', '..#..', '.###.', '..#..', '.....'],
  'SQUARE': ['.....', '.###.', '.###.', '.###.', '.....'],
  'RECTANGLE': ['.....', '.###.', '.###.', '.....', '.....'],
  'HALF_HOUSE': ['#####', '#####', '.....', '.....', '.....'],
  'NON_CROSSING_LINES': ['#####', '.....', '.....', '.....', '#####'],
  'LINE_TOUCHING_FREE': ['.....', '.....', '#####', '.....', '.....'],
  'LINE_NOT_TOUCHING_FREE': ['#####', '.....', '.....', '.....', '.....'],
  'CORNER_BALLS': ['#...#', '.....', '.....', '.....', '#...#'],
};

Set<int> _privatePatternPreviewCells(String pattern) {
  final rows = _privatePatternPreviewRows[pattern];
  if (rows == null) return const {};
  return {
    for (var index = 0; index < 25; index++)
      if (rows[index ~/ 5][index % 5] == '#') index,
  };
}

class _PrivatePatternPreviewGrid extends StatelessWidget {
  const _PrivatePatternPreviewGrid({required this.pattern});

  final String pattern;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final colors = Theme.of(context).colorScheme;
    final markedCells = _privatePatternPreviewCells(pattern);
    return Semantics(
      key: const ValueKey('private-pattern-preview-semantics'),
      container: true,
      label: localizations.privatePatternPreviewSemantics(
        _privatePatternLabel(localizations, pattern),
      ),
      child: ExcludeSemantics(
        child: GridView.builder(
          key: const ValueKey('private-pattern-preview-grid'),
          physics: const NeverScrollableScrollPhysics(),
          itemCount: 25,
          gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
            crossAxisCount: 5,
            crossAxisSpacing: 4,
            mainAxisSpacing: 4,
          ),
          itemBuilder: (context, index) {
            final marked = markedCells.contains(index);
            final freeCenter = index == 12;
            return Container(
              key: ValueKey('private-pattern-preview-cell-$index'),
              alignment: Alignment.center,
              decoration: BoxDecoration(
                color: marked ? colors.primary : colors.surfaceContainerHighest,
                borderRadius: BorderRadius.circular(8),
                border: Border.all(color: colors.outlineVariant),
              ),
              child: freeCenter
                  ? Icon(
                      Icons.star_rounded,
                      key: const ValueKey(
                        'private-pattern-preview-free-center',
                      ),
                      color: marked
                          ? colors.onPrimary
                          : colors.onSurfaceVariant,
                    )
                  : null,
            );
          },
        ),
      ),
    );
  }
}

class _PrivateAccessOption extends StatelessWidget {
  const _PrivateAccessOption({
    super.key,
    required this.icon,
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final bool selected;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final foreground = selected ? colors.primary : colors.onSurfaceVariant;
    return Material(
      color: selected ? BingoGamePalette.lilac : colors.surface,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(PlayerRadii.control),
        side: BorderSide(
          color: selected
              ? colors.primary.withValues(alpha: .24)
              : colors.outlineVariant,
        ),
      ),
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onTap,
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                Icon(icon, size: 18, color: foreground),
                const SizedBox(width: 6),
                Flexible(
                  child: Text(
                    label,
                    textAlign: TextAlign.center,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: foreground,
                      fontSize: 12,
                      fontWeight: FontWeight.w700,
                      height: 1.15,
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
