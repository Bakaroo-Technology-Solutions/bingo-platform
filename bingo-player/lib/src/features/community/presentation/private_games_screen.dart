import 'dart:async';

import 'community_info_button.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/core/date_time/api_instant.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/features/community/data/community_repository.dart';
import 'package:bingo_player/src/features/community/domain/community_models.dart';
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
  const PrivateGamesScreen({super.key});
  @override
  ConsumerState<PrivateGamesScreen> createState() => _PrivateGamesScreenState();
}

class _PrivateGamesScreenState extends ConsumerState<PrivateGamesScreen> {
  late Future<List<PrivateGame>> _future;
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
    try {
      final invite = await ref
          .read(communityRepositoryProvider)
          .manage(game.roomId, 'invite');
      if (mounted) {
        await _showInvite(
          context,
          invite['code'] as String,
          invite['expiresAt'] as String?,
        );
      }
    } catch (error) {
      if (mounted) {
        _showSafeError(context, error, AppLocalizations.of(context)!);
      }
    }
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
                                  game.host
                                      ? Icons.workspace_premium
                                      : Icons.lock_outline,
                                ),
                                title: Text(
                                  game.name,
                                  maxLines: 2,
                                  overflow: TextOverflow.ellipsis,
                                  style: Theme.of(context).textTheme.titleSmall,
                                ),
                                subtitle: Text(
                                  '${game.memberCount}/${game.capacity} · ${game.state}',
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
  Timer? _refreshTimer;
  bool _busy = false;
  bool _liveGameOpened = false;

  @override
  void initState() {
    super.initState();
    _future = ref.read(communityRepositoryProvider).details(widget.roomId);
    _refreshTimer = Timer.periodic(const Duration(seconds: 5), (_) {
      if (mounted && !_busy) _reload();
    });
  }

  void _reload() {
    if (!mounted) return;
    setState(() {
      _future = ref.read(communityRepositoryProvider).details(widget.roomId);
    });
  }

  @override
  void dispose() {
    _refreshTimer?.cancel();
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
    await Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (_) => SessionDetailScreen(session: session),
      ),
    );
    if (mounted) _reload();
  }

  void _openLiveGameWhenStarted(GameSession session) {
    if (_liveGameOpened) return;
    _liveGameOpened = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) unawaited(_openLiveGame(session));
    });
  }

  Future<void> _action(String action) async {
    final l = AppLocalizations.of(context)!;
    if (action == 'cancel' || action == 'invite') {
      final confirmed = await showDialog<bool>(
        context: context,
        builder: (c) => AlertDialog(
          title: Text(action == 'invite' ? l.privateInvite : l.privateCancel),
          content: Text(
            action == 'invite'
                ? l.privateRotateWarning
                : l.privateCancelWarning,
          ),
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
      final result = await ref
          .read(communityRepositoryProvider)
          .manage(widget.roomId, action);
      if (!mounted) return;
      if (action == 'invite') {
        setState(() => _busy = false);
        await _showInvite(
          context,
          result['code'] as String,
          result['expiresAt'] as String?,
        );
      }
      if (mounted) _reload();
    } catch (error) {
      if (mounted) _showSafeError(context, error, l);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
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
            final sessionStatus = session.state.toUpperCase();
            if (sessionStatus != 'OPEN') {
              _refreshTimer?.cancel();
              _refreshTimer = null;
            }
            final canBuyTickets =
                game.open &&
                sessionStatus == 'OPEN' &&
                session.availableSeats > 0;
            final canOpenLiveGame = const {
              'STARTED',
              'DRAWING',
              'PAUSED',
            }.contains(sessionStatus);
            if (canOpenLiveGame) _openLiveGameWhenStarted(session);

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
                          spacing: 8,
                          runSpacing: 8,
                          children: [
                            Chip(label: Text(l.sessionStatus(session.state))),
                            Chip(
                              avatar: const Icon(Icons.people_outline),
                              label: Text(
                                '${game.memberCount}/${game.capacity}',
                              ),
                            ),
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
                        _PrivateGameDetail(
                          label: l.availableSeatsLabel,
                          value: session.availableSeats.toString(),
                        ),
                        _PrivateGameDetail(
                          label: l.sessionSchedule,
                          value: EthiopianDateTime.deviceDateTime(
                            session.scheduledStartAt,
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
                        if (session.configuredPrizes.isNotEmpty)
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
                  if (sessionStatus == 'OPEN')
                    SizedBox(
                      width: double.infinity,
                      child: FilledButton.icon(
                        key: ValueKey('private-buy-tickets-${session.id}'),
                        onPressed: !canBuyTickets || !purchasesEnabled || _busy
                            ? null
                            : () => _purchaseTickets(session),
                        icon: const Icon(Icons.confirmation_number_outlined),
                        label: Text(l.buyTicketsButton),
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
                  if (game.host && game.open) ...[
                    const SizedBox(height: 16),
                    Wrap(
                      spacing: 8,
                      runSpacing: 4,
                      children: [
                        OutlinedButton.icon(
                          onPressed: _busy ? null : () => _action('invite'),
                          icon: const Icon(Icons.share_outlined),
                          label: Text(l.privateInvite),
                        ),
                        FilledButton.icon(
                          onPressed: _busy ? null : () => _action('start'),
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

Future<void> _showInvite(BuildContext context, String code, String? expiry) {
  final l = AppLocalizations.of(context)!;
  return showDialog<void>(
    context: context,
    builder: (c) => AlertDialog(
      title: Text(l.privateInvite),
      content: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SelectableText(
            code,
            style: const TextStyle(
              fontSize: 25,
              fontWeight: FontWeight.bold,
              letterSpacing: 2,
            ),
          ),
          const SizedBox(height: 12),
          Text(l.privateInviteHelp),
          if (expiry != null)
            Text(
              EthiopianDateTime.dateTime(
                parseApiInstant(expiry),
                languageCode: Localizations.localeOf(context).languageCode,
              ),
            ),
        ],
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(c),
          child: Text(l.communityBack),
        ),
        FilledButton.icon(
          onPressed: () async {
            await Clipboard.setData(ClipboardData(text: code));
            if (c.mounted) {
              ScaffoldMessenger.of(
                c,
              ).showSnackBar(SnackBar(content: Text(l.communityCopied)));
            }
          },
          icon: const Icon(Icons.copy),
          label: Text(l.communityCopy),
        ),
      ],
    ),
  );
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
              decoration: InputDecoration(labelText: l.privateCode),
            ),
            if (_error != null && _error != l.requiredField) Text(_error!),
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
  final _invitedPlayers = TextEditingController();
  late Future<PrivateGamePolicy> _policy;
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
    _policy = ref.read(communityRepositoryProvider).privateGamePolicy();
  }

  @override
  void dispose() {
    _name.dispose();
    _ticketPrice.dispose();
    _invitedPlayers.dispose();
    super.dispose();
  }

  void _changed() {
    _key = const Uuid().v4();
    _fixedStart = null;
  }

  List<String> _inviteePhones() => _invitedPlayers.text
      .split(RegExp(r'[\n,;]+'))
      .map((phone) => phone.trim())
      .where((phone) => phone.isNotEmpty)
      .toList();

  String? _validationMessage(AppLocalizations l, PrivateGamePolicy policy) {
    final price = double.tryParse(_ticketPrice.text.trim());
    if (_name.text.trim().isEmpty) return l.requiredField;
    if (price == null ||
        !price.isFinite ||
        price <= 0 ||
        !RegExp(r'^\d+(\.\d{1,2})?$').hasMatch(_ticketPrice.text.trim())) {
      return l.privateInvalidTicketPrice;
    }
    if (_accessMode == 'SELECTED_PLAYERS') {
      final invitees = _inviteePhones();
      if (invitees.isEmpty) return l.privateInviteesRequired;
      if (invitees.length > _capacity - 1) {
        return l.privateInviteesExceedCapacity;
      }
    }
    final minimumSales = price * 2;
    final availableAfterFee = minimumSales - policy.minimumPlatformFee;
    final percentagePrize = minimumSales * policy.winnerPayoutPercentage / 100;
    final estimate = availableAfterFee < percentagePrize
        ? availableAfterFee
        : percentagePrize;
    if (estimate < 0.02 || price * policy.winnerPayoutPercentage / 100 < 0.01) {
      return l.privateTicketPriceTooLow;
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
            ticketPrice: double.parse(_ticketPrice.text.trim()),
            sessionCapacity: _capacity,
            maxTicketsPerPlayer: _ticketsPerPlayer,
            winningPattern: _pattern,
            startMode: _startMode,
            scheduledStartAt: _fixedStart,
            accessMode: _accessMode,
            invitedPlayerPhoneNumbers: _accessMode == 'SELECTED_PLAYERS'
                ? _inviteePhones()
                : const [],
            key: _key,
          );
      if (mounted) Navigator.pop(context, result);
    } catch (error) {
      if (mounted) {
        final strings = AppLocalizations.of(context)!;
        setState(
          () => _error =
              userFacingApiError(error, strings) ?? strings.errorGeneric,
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
              final policy = snapshot.data!;
              return ListView(
                padding: const EdgeInsets.all(PlayerSpacing.lg),
                children: [
                  _PrivateGameSection(
                    title: l.privateSectionDetails,
                    icon: Icons.edit_note,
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
                        labelText: l.privateName,
                        errorText:
                            _error == l.requiredField &&
                                _name.text.trim().isEmpty
                            ? l.requiredField
                            : null,
                      ),
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.md),
                  _PrivateGameSection(
                    title: l.privateSectionAccess,
                    icon: Icons.lock_outline,
                    child: RadioGroup<String>(
                      groupValue: _accessMode,
                      onChanged: (value) {
                        if (value == null || _busy) return;
                        setState(() {
                          _accessMode = value;
                          _changed();
                        });
                      },
                      child: Column(
                        children: [
                          RadioListTile<String>(
                            value: 'INVITE_CODE',
                            contentPadding: EdgeInsets.zero,
                            title: Text(l.privateInvitationAccess),
                            subtitle: Text(l.privateInvitationAccessHelp),
                          ),
                          RadioListTile<String>(
                            value: 'SELECTED_PLAYERS',
                            contentPadding: EdgeInsets.zero,
                            title: Text(l.privateInvitedPlayersOnly),
                            subtitle: Text(l.privateInvitedPlayersOnlyHelp),
                          ),
                          if (_accessMode == 'SELECTED_PLAYERS')
                            TextField(
                              controller: _invitedPlayers,
                              enabled: !_busy,
                              minLines: 2,
                              maxLines: 4,
                              keyboardType: TextInputType.phone,
                              onChanged: (_) => setState(() {
                                _changed();
                                _error = null;
                              }),
                              decoration: InputDecoration(
                                labelText: l.privateInviteeNumbers,
                                helperText: l.privateInviteeNumbersHelp,
                              ),
                            ),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.md),
                  _PrivateGameSection(
                    title: l.privateSectionSettings,
                    icon: Icons.tune,
                    child: Column(
                      children: [
                        TextField(
                          controller: _ticketPrice,
                          enabled: !_busy,
                          keyboardType: const TextInputType.numberWithOptions(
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
                        const SizedBox(height: PlayerSpacing.md),
                        DropdownButtonFormField<int>(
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
                        const SizedBox(height: PlayerSpacing.md),
                        DropdownButtonFormField<int>(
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
                        const SizedBox(height: PlayerSpacing.md),
                        DropdownButtonFormField<String>(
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
                                  child: Text(_privatePatternLabel(l, pattern)),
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
                        Align(
                          alignment: AlignmentDirectional.centerStart,
                          child: TextButton.icon(
                            key: const ValueKey('preview-winning-pattern'),
                            onPressed: _busy ? null : _showPatternPreview,
                            icon: const Icon(Icons.visibility_outlined),
                            label: Text(l.privatePatternPreviewButton),
                          ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.md),
                  _PrivateGameSection(
                    title: l.privateSectionStart,
                    icon: Icons.schedule,
                    child: RadioGroup<String>(
                      groupValue: _startMode,
                      onChanged: (value) {
                        if (value == null || _busy) return;
                        setState(() {
                          _startMode = value;
                          _changed();
                        });
                      },
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          RadioListTile<String>(
                            value: 'MANUAL',
                            contentPadding: EdgeInsets.zero,
                            title: Text(l.privateManualStartMode),
                            subtitle: Text(l.privateManualStartHelp),
                          ),
                          RadioListTile<String>(
                            value: 'SCHEDULED',
                            contentPadding: EdgeInsets.zero,
                            title: Text(l.privateScheduledStartMode),
                          ),
                          if (_startMode == 'SCHEDULED') ...[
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
                            const SizedBox(height: PlayerSpacing.sm),
                            Text(
                              l.privateScheduleHelp,
                              style: Theme.of(context).textTheme.bodySmall,
                            ),
                          ],
                        ],
                      ),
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
                            _capacity,
                            _ticketsPerPlayer,
                          ),
                        ),
                        const SizedBox(height: PlayerSpacing.sm),
                        Text(
                          l.privatePayoutPolicySummary(
                            policy.winnerPayoutPercentage.toStringAsFixed(2),
                            policy.minimumPlatformFee.toStringAsFixed(2),
                          ),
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

class _PrivateGameSection extends StatelessWidget {
  const _PrivateGameSection({
    required this.title,
    required this.icon,
    required this.child,
  });

  final String title;
  final IconData icon;
  final Widget child;

  @override
  Widget build(BuildContext context) => Card(
    child: Padding(
      padding: const EdgeInsets.all(PlayerSpacing.lg),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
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
          const SizedBox(height: PlayerSpacing.md),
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
  'BIG_Z': ['#####', '....#', '...#.', '..#..', '#####'],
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
