import 'community_info_button.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/features/community/data/community_repository.dart';
import 'package:bingo_player/src/features/community/domain/community_models.dart';
import 'package:bingo_player/src/features/lobby/data/lobby_repository.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:bingo_player/src/features/lobby/presentation/lobby_screen.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:uuid/uuid.dart';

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
  bool _busy = false;
  @override
  void initState() {
    super.initState();
    _future = ref.read(communityRepositoryProvider).details(widget.roomId);
  }

  void _reload() {
    setState(() {
      _future = ref.read(communityRepositoryProvider).details(widget.roomId);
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
            return ListView(
              padding: const EdgeInsets.all(16),
              children: [
                Text(game.name, style: Theme.of(context).textTheme.titleMedium),
                const SizedBox(height: 8),
                Text('${game.memberCount}/${game.capacity} · ${game.state}'),
                const SizedBox(height: 8),
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(12),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '${l.roomPriceLabel}: ${session.ticketPrice} ${session.currency}',
                        ),
                        Text(
                          '${l.gamePatterns}: ${session.configuredPatterns.join(', ')}',
                        ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 16),
                FilledButton(
                  onPressed: () async {
                    await Navigator.push<void>(
                      context,
                      MaterialPageRoute(
                        builder: (_) => RoomDetailsScreen(roomId: game.roomId),
                      ),
                    );
                    if (mounted) _reload();
                  },
                  child: Text(l.privateOpenRoom),
                ),
                if (game.host && game.open) ...[
                  const SizedBox(height: 8),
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
                if (_busy) const LinearProgressIndicator(),
              ],
            );
          },
        ),
      ),
    );
  }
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
                DateTime.parse(expiry),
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
  late Future<List<BingoRoom>> _rooms;
  int? _template;
  int _minutes = 10;
  bool _busy = false;
  String? _error;
  String _key = const Uuid().v4();
  DateTime? _fixedStart;
  @override
  void initState() {
    super.initState();
    _rooms = ref.read(lobbyRepositoryProvider).getRooms();
  }

  @override
  void dispose() {
    _name.dispose();
    super.dispose();
  }

  void _changed() {
    _key = const Uuid().v4();
    _fixedStart = null;
  }

  Future<void> _submit() async {
    final l = AppLocalizations.of(context)!;
    if (_template == null || _name.text.trim().isEmpty) {
      setState(() => _error = l.requiredField);
      return;
    }
    if (_busy) return;
    _fixedStart ??= DateTime.now().add(Duration(minutes: _minutes));
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final result = await ref
          .read(communityRepositoryProvider)
          .create(_template!, _name.text.trim(), _fixedStart!, _key);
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

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return PopScope(
      canPop: !_busy,
      child: Scaffold(
        appBar: AppBar(title: Text(l.privateCreateTitle)),
        body: ResponsiveContent(
          maxWidth: 720,
          child: FutureBuilder<List<BingoRoom>>(
            future: _rooms,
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
                            _rooms = ref
                                .read(lobbyRepositoryProvider)
                                .getRooms();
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
              final rooms = snapshot.data!;
              if (rooms.isEmpty) {
                return Center(child: Text(l.lobbyEmptyTitle));
              }
              BingoRoom? selectedRoom;
              for (final room in rooms) {
                if (room.id == _template) {
                  selectedRoom = room;
                  break;
                }
              }
              final room = selectedRoom;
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
                      onSubmitted: (_) => _submit(),
                      onChanged: (_) {
                        _changed();
                        if (_error != null) setState(() => _error = null);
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
                    child: ListTile(
                      contentPadding: EdgeInsets.zero,
                      leading: Icon(
                        Icons.key_outlined,
                        color: Theme.of(context).colorScheme.primary,
                      ),
                      title: Text(l.privateInvitationAccess),
                      trailing: Icon(
                        Icons.check_circle,
                        color: Theme.of(context).colorScheme.primary,
                      ),
                      dense: true,
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.md),
                  _PrivateGameSection(
                    title: l.privateSectionSettings,
                    icon: Icons.tune,
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        DropdownButtonFormField<int>(
                          initialValue: _template,
                          isExpanded: true,
                          decoration: InputDecoration(
                            labelText: l.privateTemplate,
                            helperText: l.privateTemplateHelp,
                            errorText:
                                _error == l.requiredField && _template == null
                                ? l.requiredField
                                : null,
                          ),
                          items: rooms
                              .map(
                                (room) => DropdownMenuItem(
                                  value: room.id,
                                  child: Text(
                                    room.name,
                                    overflow: TextOverflow.ellipsis,
                                  ),
                                ),
                              )
                              .toList(),
                          onChanged: _busy
                              ? null
                              : (value) => setState(() {
                                  _template = value;
                                  _changed();
                                }),
                        ),
                        if (room != null) ...[
                          const SizedBox(height: PlayerSpacing.md),
                          Text(
                            l.privateRulesFromRoom,
                            style: Theme.of(context).textTheme.labelMedium
                                ?.copyWith(
                                  color: Theme.of(
                                    context,
                                  ).colorScheme.onSurfaceVariant,
                                ),
                          ),
                          const SizedBox(height: PlayerSpacing.sm),
                          LayoutBuilder(
                            builder: (context, constraints) {
                              final width =
                                  (constraints.maxWidth - PlayerSpacing.sm) / 2;
                              final patterns = room.configuredPatterns
                                  .map(
                                    (pattern) =>
                                        _privatePatternLabel(l, pattern),
                                  )
                                  .join(', ');
                              return Wrap(
                                spacing: PlayerSpacing.sm,
                                runSpacing: PlayerSpacing.sm,
                                children: [
                                  SizedBox(
                                    width: width,
                                    child: _PrivateRuleValue(
                                      label: l.privateTicketPrice,
                                      value:
                                          '${room.ticketPrice} ${room.currency}',
                                    ),
                                  ),
                                  SizedBox(
                                    width: width,
                                    child: _PrivateRuleValue(
                                      label: l.privateMaximumPlayers,
                                      value:
                                          '${room.sessionCapacity.clamp(0, 50)}',
                                    ),
                                  ),
                                  SizedBox(
                                    width: width,
                                    child: _PrivateRuleValue(
                                      label: l.privateTicketsPerPlayer,
                                      value: '${room.maxTicketsPerPlayer}',
                                    ),
                                  ),
                                  SizedBox(
                                    width: width,
                                    child: _PrivateRuleValue(
                                      label: l.privateWinningPatterns,
                                      value: patterns.isEmpty
                                          ? l.ticketPatternsUnavailable
                                          : patterns,
                                    ),
                                  ),
                                ],
                              );
                            },
                          ),
                        ],
                      ],
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.md),
                  _PrivateGameSection(
                    title: l.privateSectionStart,
                    icon: Icons.schedule,
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        ListTile(
                          contentPadding: EdgeInsets.zero,
                          leading: Icon(
                            Icons.event_available,
                            color: Theme.of(context).colorScheme.primary,
                          ),
                          title: Text(l.privateScheduledStartMode),
                          dense: true,
                        ),
                        DropdownButtonFormField<int>(
                          initialValue: _minutes,
                          decoration: InputDecoration(
                            labelText: l.privateStartsIn,
                          ),
                          items: [5, 10, 15, 30, 60]
                              .map(
                                (minutes) => DropdownMenuItem(
                                  value: minutes,
                                  child: Text('$minutes ${l.communityMinutes}'),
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
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.md),
                  _PrivateAdvancedSettings(room: room),
                  if (_error != null && _error != l.requiredField) ...[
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
            child: ValueListenableBuilder<TextEditingValue>(
              valueListenable: _name,
              builder: (context, value, _) => SizedBox(
                height: 52,
                width: double.infinity,
                child: FilledButton.icon(
                  onPressed:
                      _busy || _template == null || value.text.trim().isEmpty
                      ? null
                      : _submit,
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

class _PrivateRuleValue extends StatelessWidget {
  const _PrivateRuleValue({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Container(
      constraints: const BoxConstraints(minHeight: 72),
      padding: const EdgeInsets.all(PlayerSpacing.md),
      decoration: BoxDecoration(
        color: colors.surfaceContainerLow,
        borderRadius: BorderRadius.circular(PlayerRadii.control),
        border: Border.all(color: colors.outlineVariant),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: Theme.of(context).textTheme.bodySmall),
          const SizedBox(height: PlayerSpacing.xs),
          Text(value, style: Theme.of(context).textTheme.titleSmall),
        ],
      ),
    );
  }
}

class _PrivateAdvancedSettings extends StatelessWidget {
  const _PrivateAdvancedSettings({required this.room});

  final BingoRoom? room;

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    final colors = Theme.of(context).colorScheme;
    return Card(
      child: ExpansionTile(
        leading: Icon(Icons.settings_outlined, color: colors.primary),
        title: Text(l.privateSectionAdvanced),
        childrenPadding: const EdgeInsets.fromLTRB(
          PlayerSpacing.lg,
          0,
          PlayerSpacing.lg,
          PlayerSpacing.lg,
        ),
        children: [
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: Text(
              l.privatePrizeDetails,
              style: Theme.of(context).textTheme.labelLarge,
            ),
          ),
          if (room == null || room!.configuredPrizes.isEmpty)
            Padding(
              padding: const EdgeInsets.only(top: PlayerSpacing.sm),
              child: Text(l.privatePrizesUnavailable),
            )
          else
            ...room!.configuredPrizes.map(
              (prize) => ListTile(
                contentPadding: EdgeInsets.zero,
                dense: true,
                title: Text(_privatePatternLabel(l, prize.prizeType)),
                trailing: Text(
                  '${prize.amount} ${room!.currency}',
                  style: Theme.of(context).textTheme.titleSmall,
                ),
              ),
            ),
        ],
      ),
    );
  }
}

String _privatePatternLabel(AppLocalizations l, String pattern) =>
    switch (pattern) {
      'LINE' => l.patternLine,
      'TWO_LINES' => l.patternTwoLines,
      'FULL_HOUSE' => l.patternFullHouse,
      'FOUR_CORNERS' => l.patternFourCorners,
      'POSTAGE_STAMP' => l.patternPostageStamp,
      'X_SHAPE' => l.patternXShape,
      'T_SHAPE' => l.patternTShape,
      'L_SHAPE' => l.patternLShape,
      'OUTER_FRAME' => l.patternOuterFrame,
      _ => pattern.replaceAll('_', ' '),
    };
