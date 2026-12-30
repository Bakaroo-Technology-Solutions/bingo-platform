import 'package:bingo_player/src/core/date_time/api_instant.dart';
import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/features/community/data/community_repository.dart';
import 'package:bingo_player/src/features/community/domain/community_models.dart';
import 'package:bingo_player/src/features/community/presentation/private_pattern_preview.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:share_plus/share_plus.dart';

class PrivateGameInviteePickerScreen extends ConsumerStatefulWidget {
  const PrivateGameInviteePickerScreen({
    super.key,
    required this.initialSelected,
    this.isBottomSheet = false,
  });

  final List<PrivateInvitee> initialSelected;
  final bool isBottomSheet;

  @override
  ConsumerState<PrivateGameInviteePickerScreen> createState() =>
      _PrivateGameInviteePickerScreenState();
}

class _PrivateGameInviteePickerScreenState
    extends ConsumerState<PrivateGameInviteePickerScreen> {
  late Future<List<PrivateInviteGroup>> _groups;
  final _phones = TextEditingController();
  final Map<int, PrivateInvitee> _players = {};
  final Set<int> _manuallySelectedIds = {};
  final Set<int> _selectedGroupIds = {};
  final Map<int, Set<int>> _groupPlayerIds = {};
  List<String> _notFound = [];
  List<String> _cannotInvite = [];
  bool _searching = false;
  bool _savingGroup = false;
  String? _error;

  Set<int> get _selectedPlayerIds => {
    ..._manuallySelectedIds,
    for (final groupId in _selectedGroupIds) ...?_groupPlayerIds[groupId],
  };

  List<String> get _enteredPhones => _phones.text
      .split(RegExp(r'[\n,;]+'))
      .map((phone) => phone.trim())
      .where((phone) => phone.isNotEmpty)
      .toList();

  @override
  void initState() {
    super.initState();
    _groups = ref.read(communityRepositoryProvider).privateInviteGroups();
    for (final invitee in widget.initialSelected) {
      _players[invitee.playerId] = invitee;
      _manuallySelectedIds.add(invitee.playerId);
    }
  }

  @override
  void dispose() {
    _phones.dispose();
    super.dispose();
  }

  Future<void> _search() async {
    if (_enteredPhones.isEmpty || _searching) return;
    final l = AppLocalizations.of(context)!;
    setState(() {
      _searching = true;
      _error = null;
    });
    try {
      final result = await ref
          .read(communityRepositoryProvider)
          .searchInvitees(_enteredPhones);
      if (!mounted) return;
      setState(() {
        for (final invitee in result.found) {
          _players[invitee.playerId] = invitee;
        }
        _notFound = result.notFound;
        _cannotInvite = result.cannotInvite;
      });
    } catch (error) {
      if (mounted) {
        setState(() => _error = userFacingApiError(error, l) ?? l.errorGeneric);
      }
    } finally {
      if (mounted) setState(() => _searching = false);
    }
  }

  void _toggleGroup(PrivateInviteGroup group, bool? selected) {
    setState(() {
      if (selected == true) {
        _selectedGroupIds.add(group.id);
        _groupPlayerIds[group.id] = group.members
            .map((member) => member.playerId)
            .toSet();
        for (final member in group.members) {
          _players[member.playerId] = member;
        }
      } else {
        _selectedGroupIds.remove(group.id);
        _groupPlayerIds.remove(group.id);
      }
    });
  }

  Future<void> _saveGroup() async {
    final selectedIds = _selectedPlayerIds;
    if (selectedIds.isEmpty || _savingGroup) return;
    final l = AppLocalizations.of(context)!;
    var groupName = '';
    final name = await showDialog<String>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(l.privateInviteSaveGroup),
        content: TextField(
          key: const ValueKey('private-invite-group-name'),
          maxLength: 80,
          textCapitalization: TextCapitalization.words,
          onChanged: (value) => groupName = value,
          decoration: InputDecoration(labelText: l.privateInviteGroupName),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext),
            child: Text(l.communityBack),
          ),
          FilledButton(
            onPressed: () {
              final value = groupName.trim();
              if (value.isNotEmpty) Navigator.pop(dialogContext, value);
            },
            child: Text(l.privateInviteGroupCreate),
          ),
        ],
      ),
    );
    if (!mounted || name == null) return;
    setState(() {
      _savingGroup = true;
      _error = null;
    });
    try {
      await ref
          .read(communityRepositoryProvider)
          .createPrivateInviteGroup(
            name: name,
            playerIds: selectedIds.toList(),
          );
      if (!mounted) return;
      setState(() {
        _groups = ref.read(communityRepositoryProvider).privateInviteGroups();
      });
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(l.privateInviteGroupSaved)));
    } catch (error) {
      if (mounted) {
        setState(() => _error = userFacingApiError(error, l) ?? l.errorGeneric);
      }
    } finally {
      if (mounted) setState(() => _savingGroup = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(
        automaticallyImplyLeading: !widget.isBottomSheet,
        title: Text(l.privateInvitePlayersSection),
        actions: widget.isBottomSheet
            ? [
                IconButton(
                  key: const ValueKey('private-picker-dismiss'),
                  tooltip: l.communityBack,
                  onPressed: () => Navigator.pop(context),
                  icon: const Icon(Icons.close),
                ),
              ]
            : null,
      ),
      body: ResponsiveContent(
        child: ListView(
          padding: const EdgeInsets.all(PlayerSpacing.lg),
          children: [
            SectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  TextField(
                    key: const ValueKey('private-invite-picker-phones'),
                    controller: _phones,
                    enabled: !_searching && !_savingGroup,
                    keyboardType: TextInputType.phone,
                    minLines: 1,
                    maxLines: 3,
                    onChanged: (_) => setState(() {
                      _notFound = [];
                      _cannotInvite = [];
                    }),
                    decoration: InputDecoration(
                      labelText: l.privateInviteeNumbers,
                      helperText: l.privateInviteeNumbersHelp,
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.sm),
                  SizedBox(
                    width: double.infinity,
                    child: FilledButton.icon(
                      key: const ValueKey('private-picker-search'),
                      onPressed: _enteredPhones.isEmpty || _searching
                          ? null
                          : _search,
                      icon: _searching
                          ? const SizedBox.square(
                              dimension: 18,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : const Icon(Icons.search),
                      label: Text(l.privateInviteSearch),
                    ),
                  ),
                  FutureBuilder<List<PrivateInviteGroup>>(
                    future: _groups,
                    builder: (context, snapshot) {
                      if (snapshot.hasError) {
                        return TextButton(
                          onPressed: () => setState(
                            () => _groups = ref
                                .read(communityRepositoryProvider)
                                .privateInviteGroups(),
                          ),
                          child: Text(l.retry),
                        );
                      }
                      if (!snapshot.hasData) {
                        return const Padding(
                          padding: EdgeInsets.only(top: PlayerSpacing.sm),
                          child: LinearProgressIndicator(),
                        );
                      }
                      final groups = snapshot.data!;
                      if (groups.isEmpty) {
                        return Padding(
                          padding: const EdgeInsets.only(top: PlayerSpacing.sm),
                          child: Text(l.privateInviteNoGroups),
                        );
                      }
                      return ExpansionTile(
                        key: const ValueKey('private-picker-groups'),
                        tilePadding: EdgeInsets.zero,
                        title: Text(l.privateInviteGroups),
                        children: groups
                            .map(
                              (group) => CheckboxListTile(
                                key: ValueKey(
                                  'private-picker-group-${group.id}',
                                ),
                                contentPadding: EdgeInsets.zero,
                                value: _selectedGroupIds.contains(group.id),
                                title: Text(group.name),
                                subtitle: Text(
                                  '${group.members.length} ${l.privateGroupMembers}',
                                ),
                                onChanged: (selected) =>
                                    _toggleGroup(group, selected),
                              ),
                            )
                            .toList(),
                      );
                    },
                  ),
                  if (_notFound.isNotEmpty) ...[
                    const SizedBox(height: PlayerSpacing.sm),
                    Text(
                      l.privateInviteNotFound,
                      style: TextStyle(
                        color: Theme.of(context).colorScheme.error,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    Text(_notFound.join(', ')),
                  ],
                  if (_cannotInvite.isNotEmpty) ...[
                    const SizedBox(height: PlayerSpacing.sm),
                    Text(
                      l.privateInviteCannotInviteSelf,
                      style: TextStyle(
                        color: Theme.of(context).colorScheme.error,
                      ),
                    ),
                    Text(_cannotInvite.join(', ')),
                  ],
                  if (_players.isNotEmpty) ...[
                    const SizedBox(height: PlayerSpacing.md),
                    Text(
                      l.privateInviteesFound,
                      style: Theme.of(context).textTheme.titleSmall,
                    ),
                    ..._players.values.map(
                      (invitee) => CheckboxListTile(
                        key: ValueKey(
                          'private-picker-player-${invitee.playerId}',
                        ),
                        contentPadding: EdgeInsets.zero,
                        value: _selectedPlayerIds.contains(invitee.playerId),
                        title: Text(invitee.normalizedPhone),
                        onChanged: (selected) => setState(() {
                          if (selected == true) {
                            _manuallySelectedIds.add(invitee.playerId);
                          } else {
                            _manuallySelectedIds.remove(invitee.playerId);
                          }
                        }),
                      ),
                    ),
                    OutlinedButton.icon(
                      key: const ValueKey('private-picker-save-group'),
                      onPressed: _selectedPlayerIds.isEmpty || _savingGroup
                          ? null
                          : _saveGroup,
                      icon: const Icon(Icons.group_add_outlined),
                      label: Text(l.privateInviteSaveGroup),
                    ),
                  ],
                  if (_error != null) ...[
                    const SizedBox(height: PlayerSpacing.sm),
                    Text(
                      _error!,
                      style: TextStyle(
                        color: Theme.of(context).colorScheme.error,
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ],
        ),
      ),
      bottomNavigationBar: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(PlayerSpacing.lg),
          child: SizedBox(
            width: double.infinity,
            child: FilledButton(
              key: const ValueKey('private-picker-done'),
              onPressed: _savingGroup
                  ? null
                  : () => Navigator.pop(
                      context,
                      _selectedPlayerIds
                          .map((id) => _players[id]!)
                          .toList(growable: false),
                    ),
              child: Text(l.privateUseSelectedPlayers),
            ),
          ),
        ),
      ),
    );
  }
}

class PrivateGameInvitationsScreen extends ConsumerStatefulWidget {
  const PrivateGameInvitationsScreen({
    super.key,
    required this.roomId,
    required this.gameName,
    this.isBottomSheet = false,
    this.initialCode,
    this.expiresAt,
  });

  final int roomId;
  final String gameName;
  final bool isBottomSheet;
  final String? initialCode;
  final String? expiresAt;

  @override
  ConsumerState<PrivateGameInvitationsScreen> createState() =>
      _PrivateGameInvitationsScreenState();
}

class _PrivateGameInvitationsScreenState
    extends ConsumerState<PrivateGameInvitationsScreen> {
  late Future<List<PrivateInviteGroup>> _groups;
  late Future<PrivateGameInvitees> _invitees;
  late String? _code = widget.initialCode;
  late String? _expiresAt = widget.expiresAt;
  final _phones = TextEditingController();
  List<PrivateInvitee> _found = [];
  final Set<int> _manuallySelectedIds = {};
  final Set<int> _selectedGroupIds = {};
  final Map<int, Set<int>> _groupMemberIds = {};
  List<String> _notFound = [];
  List<String> _cannotInvite = [];
  bool _searching = false;
  bool _savingGroup = false;
  bool _sending = false;
  bool _generatingCode = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    final repository = ref.read(communityRepositoryProvider);
    _groups = repository.privateInviteGroups();
    _invitees = repository.invitees(widget.roomId);
  }

  @override
  void dispose() {
    _phones.dispose();
    super.dispose();
  }

  List<String> get _enteredPhones => _phones.text
      .split(RegExp(r'[\n,;]+'))
      .map((phone) => phone.trim())
      .where((phone) => phone.isNotEmpty)
      .toList();

  Set<int> get _selectedPlayerIds => {
    ..._manuallySelectedIds,
    for (final groupId in _selectedGroupIds) ...?_groupMemberIds[groupId],
  };

  Future<void> _search() async {
    final l = AppLocalizations.of(context)!;
    final phones = _enteredPhones;
    if (phones.isEmpty || _searching || _sending) return;
    setState(() {
      _searching = true;
      _error = null;
    });
    try {
      final result = await ref
          .read(communityRepositoryProvider)
          .searchInvitees(phones);
      if (!mounted) return;
      setState(() {
        _found = {
          for (final invitee in _found) invitee.playerId: invitee,
          for (final invitee in result.found) invitee.playerId: invitee,
        }.values.toList();
        _notFound = result.notFound;
        _cannotInvite = result.cannotInvite;
      });
    } catch (error) {
      if (mounted) {
        setState(() => _error = userFacingApiError(error, l) ?? l.errorGeneric);
      }
    } finally {
      if (mounted) setState(() => _searching = false);
    }
  }

  void _toggleGroup(PrivateInviteGroup group, bool? selected) {
    setState(() {
      if (selected == true) {
        _selectedGroupIds.add(group.id);
        _groupMemberIds[group.id] = group.members
            .map((member) => member.playerId)
            .toSet();
        _found = {
          for (final invitee in _found) invitee.playerId: invitee,
          for (final invitee in group.members) invitee.playerId: invitee,
        }.values.toList();
      } else {
        _selectedGroupIds.remove(group.id);
        _groupMemberIds.remove(group.id);
      }
    });
  }

  Future<void> _saveGroup() async {
    final l = AppLocalizations.of(context)!;
    final selectedPlayerIds = _selectedPlayerIds;
    if (selectedPlayerIds.isEmpty || _savingGroup || _sending) return;
    var groupName = '';
    final name = await showDialog<String>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(l.privateInviteSaveGroup),
        content: TextField(
          key: const ValueKey('private-invite-group-name'),
          maxLength: 80,
          textCapitalization: TextCapitalization.words,
          onChanged: (value) => groupName = value,
          decoration: InputDecoration(labelText: l.privateInviteGroupName),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext),
            child: Text(l.communityBack),
          ),
          FilledButton(
            onPressed: () {
              final value = groupName.trim();
              if (value.isNotEmpty) Navigator.pop(dialogContext, value);
            },
            child: Text(l.privateInviteGroupCreate),
          ),
        ],
      ),
    );
    if (!mounted || name == null) return;
    setState(() {
      _savingGroup = true;
      _error = null;
    });
    try {
      await ref
          .read(communityRepositoryProvider)
          .createPrivateInviteGroup(
            name: name,
            playerIds: selectedPlayerIds.toList(),
          );
      if (!mounted) return;
      setState(() {
        _groups = ref.read(communityRepositoryProvider).privateInviteGroups();
      });
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(l.privateInviteGroupSaved)));
    } catch (error) {
      if (mounted) {
        setState(() => _error = userFacingApiError(error, l) ?? l.errorGeneric);
      }
    } finally {
      if (mounted) setState(() => _savingGroup = false);
    }
  }

  Future<void> _sendInvitations() async {
    final selectedPlayerIds = _selectedPlayerIds;
    if (selectedPlayerIds.isEmpty || _sending) return;
    final l = AppLocalizations.of(context)!;
    setState(() {
      _sending = true;
      _error = null;
    });
    try {
      final response = await ref
          .read(communityRepositoryProvider)
          .invitePlayers(widget.roomId, selectedPlayerIds.toList());
      if (!mounted) return;
      setState(() {
        _invitees = Future.value(response);
        _manuallySelectedIds.clear();
        _selectedGroupIds.clear();
        _groupMemberIds.clear();
      });
    } catch (error) {
      if (mounted) {
        setState(() => _error = userFacingApiError(error, l) ?? l.errorGeneric);
      }
    } finally {
      if (mounted) setState(() => _sending = false);
    }
  }

  Future<void> _generateCode() async {
    if (_generatingCode) return;
    final l = AppLocalizations.of(context)!;
    if (_code != null) {
      final confirmed = await showDialog<bool>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          title: Text(l.privateRotateInviteCode),
          content: Text(l.privateRotateWarning),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: Text(l.communityBack),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(dialogContext, true),
              child: Text(l.communityContinue),
            ),
          ],
        ),
      );
      if (!mounted || confirmed != true) return;
    }
    setState(() {
      _generatingCode = true;
      _error = null;
    });
    try {
      final result = await ref
          .read(communityRepositoryProvider)
          .manage(widget.roomId, 'invite');
      if (!mounted) return;
      setState(() {
        _code = result['code'] as String?;
        _expiresAt = result['expiresAt'] as String?;
      });
    } catch (error) {
      if (mounted) {
        setState(() => _error = userFacingApiError(error, l) ?? l.errorGeneric);
      }
    } finally {
      if (mounted) setState(() => _generatingCode = false);
    }
  }

  Future<void> _shareCode() async {
    final code = _code;
    if (code == null) return;
    final l = AppLocalizations.of(context)!;
    try {
      await SharePlus.instance.share(
        ShareParams(
          title: widget.gameName,
          text: '${widget.gameName}\n${l.privateCode}: $code',
        ),
      );
    } catch (error) {
      if (mounted) _showInvitationError(context, error, l);
    }
  }

  Future<void> _copyCode() async {
    final code = _code;
    if (code == null) return;
    final l = AppLocalizations.of(context)!;
    await Clipboard.setData(ClipboardData(text: code));
    if (mounted) {
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(l.communityCopied)));
    }
  }

  String _statusLabel(AppLocalizations l, String status) => switch (status) {
    'ACCEPTED' => l.privateInvitationAccepted,
    'DECLINED' => l.privateInvitationDeclined,
    _ => l.privateInvitationPending,
  };

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(
        automaticallyImplyLeading: !widget.isBottomSheet,
        title: Text(
          widget.isBottomSheet
              ? l.privateInvitePlayersSection
              : l.privateManageInvitations,
        ),
        actions: widget.isBottomSheet
            ? [
                IconButton(
                  key: const ValueKey('private-invite-dismiss'),
                  tooltip: l.communityBack,
                  onPressed: () => Navigator.pop(context),
                  icon: const Icon(Icons.close),
                ),
              ]
            : null,
      ),
      body: ResponsiveContent(
        child: ListView(
          padding: const EdgeInsets.all(PlayerSpacing.lg),
          children: [
            SectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    l.privateInvitationCodeTitle,
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                  const SizedBox(height: PlayerSpacing.xs),
                  Text(l.privateInviteHelp),
                  if (_code != null) ...[
                    const SizedBox(height: PlayerSpacing.md),
                    Center(
                      child: SelectableText(
                        _code!,
                        style: Theme.of(context).textTheme.headlineMedium
                            ?.copyWith(
                              fontWeight: FontWeight.w800,
                              letterSpacing: 3,
                            ),
                      ),
                    ),
                    if (_expiresAt != null)
                      Text(
                        '${l.privateInvitationExpires}: ${EthiopianDateTime.deviceDateTime(parseApiInstant(_expiresAt!), languageCode: Localizations.localeOf(context).languageCode)}',
                      ),
                    const SizedBox(height: PlayerSpacing.sm),
                    Wrap(
                      spacing: PlayerSpacing.sm,
                      children: [
                        OutlinedButton.icon(
                          onPressed: _copyCode,
                          icon: const Icon(Icons.copy),
                          label: Text(l.communityCopy),
                        ),
                        FilledButton.icon(
                          onPressed: _shareCode,
                          icon: const Icon(Icons.share_outlined),
                          label: Text(l.privateShareInvite),
                        ),
                      ],
                    ),
                  ] else
                    Padding(
                      padding: const EdgeInsets.only(top: PlayerSpacing.sm),
                      child: FilledButton.icon(
                        onPressed: _generatingCode ? null : _generateCode,
                        icon: const Icon(Icons.add_link),
                        label: Text(l.privateCreateInviteCode),
                      ),
                    ),
                  if (_code != null)
                    Align(
                      alignment: AlignmentDirectional.centerStart,
                      child: TextButton.icon(
                        onPressed: _generatingCode ? null : _generateCode,
                        icon: const Icon(Icons.refresh),
                        label: Text(l.privateRotateInviteCode),
                      ),
                    ),
                ],
              ),
            ),
            const SizedBox(height: PlayerSpacing.md),
            SectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    l.privateInvitePlayersSection,
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                  const SizedBox(height: PlayerSpacing.xs),
                  TextField(
                    key: const ValueKey('private-invite-phones'),
                    controller: _phones,
                    enabled: !_searching && !_sending,
                    keyboardType: TextInputType.phone,
                    minLines: 1,
                    maxLines: 3,
                    onChanged: (_) => setState(() {
                      _notFound = [];
                      _cannotInvite = [];
                    }),
                    decoration: InputDecoration(
                      labelText: l.privateInviteeNumbers,
                      helperText: l.privateInviteeNumbersHelp,
                    ),
                  ),
                  const SizedBox(height: PlayerSpacing.sm),
                  SizedBox(
                    width: double.infinity,
                    child: FilledButton.icon(
                      key: const ValueKey('private-search-invitees'),
                      onPressed: _enteredPhones.isEmpty || _searching
                          ? null
                          : _search,
                      icon: _searching
                          ? const SizedBox.square(
                              dimension: 18,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : const Icon(Icons.search),
                      label: Text(l.privateInviteSearch),
                    ),
                  ),
                  FutureBuilder<List<PrivateInviteGroup>>(
                    future: _groups,
                    builder: (context, snapshot) {
                      if (snapshot.hasError) {
                        return TextButton(
                          onPressed: () => setState(
                            () => _groups = ref
                                .read(communityRepositoryProvider)
                                .privateInviteGroups(),
                          ),
                          child: Text(l.retry),
                        );
                      }
                      if (!snapshot.hasData) {
                        return const Padding(
                          padding: EdgeInsets.only(top: PlayerSpacing.sm),
                          child: LinearProgressIndicator(),
                        );
                      }
                      final groups = snapshot.data!;
                      if (groups.isEmpty) {
                        return Padding(
                          padding: const EdgeInsets.only(top: PlayerSpacing.sm),
                          child: Text(l.privateInviteNoGroups),
                        );
                      }
                      return ExpansionTile(
                        key: const ValueKey('private-invite-group-list'),
                        tilePadding: EdgeInsets.zero,
                        title: Text(l.privateInviteGroups),
                        children: groups
                            .map(
                              (group) => CheckboxListTile(
                                key: ValueKey(
                                  'private-invite-group-${group.id}',
                                ),
                                contentPadding: EdgeInsets.zero,
                                value: _selectedGroupIds.contains(group.id),
                                title: Text(group.name),
                                subtitle: Text(
                                  '${group.members.length} ${l.privateGroupMembers}',
                                ),
                                onChanged: (selected) =>
                                    _toggleGroup(group, selected),
                              ),
                            )
                            .toList(),
                      );
                    },
                  ),
                  if (_notFound.isNotEmpty) ...[
                    const SizedBox(height: PlayerSpacing.sm),
                    Text(
                      l.privateInviteNotFound,
                      style: TextStyle(
                        color: Theme.of(context).colorScheme.error,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    Text(_notFound.join(', ')),
                  ],
                  if (_cannotInvite.isNotEmpty) ...[
                    const SizedBox(height: PlayerSpacing.sm),
                    Text(
                      l.privateInviteCannotInviteSelf,
                      style: TextStyle(
                        color: Theme.of(context).colorScheme.error,
                      ),
                    ),
                    Text(_cannotInvite.join(', ')),
                  ],
                  if (_found.isNotEmpty) ...[
                    const SizedBox(height: PlayerSpacing.md),
                    Text(
                      l.privateInviteesFound,
                      style: Theme.of(context).textTheme.titleSmall,
                    ),
                    ..._found.map(
                      (invitee) => CheckboxListTile(
                        key: ValueKey(
                          'private-invite-player-${invitee.playerId}',
                        ),
                        contentPadding: EdgeInsets.zero,
                        value: _selectedPlayerIds.contains(invitee.playerId),
                        title: Text(invitee.normalizedPhone),
                        onChanged: _sending
                            ? null
                            : (checked) => setState(() {
                                if (checked == true) {
                                  _manuallySelectedIds.add(invitee.playerId);
                                } else {
                                  _manuallySelectedIds.remove(invitee.playerId);
                                }
                              }),
                      ),
                    ),
                    Wrap(
                      spacing: PlayerSpacing.sm,
                      children: [
                        OutlinedButton.icon(
                          key: const ValueKey('private-save-invite-group'),
                          onPressed: _selectedPlayerIds.isEmpty || _savingGroup
                              ? null
                              : _saveGroup,
                          icon: const Icon(Icons.group_add_outlined),
                          label: Text(l.privateInviteSaveGroup),
                        ),
                        FilledButton.icon(
                          key: const ValueKey('private-send-invitations'),
                          onPressed: _selectedPlayerIds.isEmpty || _sending
                              ? null
                              : _sendInvitations,
                          icon: const Icon(Icons.send_outlined),
                          label: Text(l.privateSendInvitations),
                        ),
                      ],
                    ),
                  ],
                ],
              ),
            ),
            const SizedBox(height: PlayerSpacing.md),
            SectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    l.privatePlayersAndInvitations,
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                  const SizedBox(height: PlayerSpacing.sm),
                  FutureBuilder<PrivateGameInvitees>(
                    future: _invitees,
                    builder: (context, snapshot) {
                      if (snapshot.hasError) {
                        return TextButton(
                          onPressed: () => setState(
                            () => _invitees = ref
                                .read(communityRepositoryProvider)
                                .invitees(widget.roomId),
                          ),
                          child: Text(l.retry),
                        );
                      }
                      if (!snapshot.hasData) {
                        return const Center(child: CircularProgressIndicator());
                      }
                      final players = snapshot.data!.players;
                      if (players.isEmpty) return Text(l.privateNoInvitations);
                      return Column(
                        children: players
                            .map(
                              (player) => ListTile(
                                contentPadding: EdgeInsets.zero,
                                title: Text(player.displayName),
                                subtitle: Text(player.normalizedPhone),
                                trailing: Chip(
                                  label: Text(_statusLabel(l, player.status)),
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
            if (_error != null) ...[
              const SizedBox(height: PlayerSpacing.sm),
              Text(
                _error!,
                style: TextStyle(color: Theme.of(context).colorScheme.error),
              ),
            ],
            if (_generatingCode || _sending) ...[
              const SizedBox(height: PlayerSpacing.sm),
              const LinearProgressIndicator(),
            ],
          ],
        ),
      ),
      bottomNavigationBar: widget.isBottomSheet
          ? SafeArea(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(
                  PlayerSpacing.lg,
                  PlayerSpacing.sm,
                  PlayerSpacing.lg,
                  PlayerSpacing.md,
                ),
                child: SizedBox(
                  width: double.infinity,
                  child: OutlinedButton(
                    key: const ValueKey('private-invite-done'),
                    onPressed: () => Navigator.pop(context),
                    child: Text(l.communityBack),
                  ),
                ),
              ),
            )
          : null,
    );
  }
}

class PrivateGameInvitationScreen extends ConsumerStatefulWidget {
  const PrivateGameInvitationScreen({super.key, required this.roomId});

  final int roomId;

  @override
  ConsumerState<PrivateGameInvitationScreen> createState() =>
      _PrivateGameInvitationScreenState();
}

class _PrivateGameInvitationScreenState
    extends ConsumerState<PrivateGameInvitationScreen> {
  late Future<PrivateGameInvitationDetails> _future;
  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _future = ref
        .read(communityRepositoryProvider)
        .invitationDetails(widget.roomId);
  }

  Future<void> _respond({required bool accept}) async {
    if (_busy) return;
    final l = AppLocalizations.of(context)!;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      if (accept) {
        await ref
            .read(communityRepositoryProvider)
            .acceptInvitation(widget.roomId);
        if (mounted) Navigator.pop(context, true);
      } else {
        await ref
            .read(communityRepositoryProvider)
            .declineInvitation(widget.roomId);
        if (mounted) Navigator.pop(context, false);
      }
    } catch (error) {
      if (mounted) {
        setState(() => _error = userFacingApiError(error, l) ?? l.errorGeneric);
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(title: Text(l.privateGameInvitationTitle)),
      body: ResponsiveContent(
        child: FutureBuilder<PrivateGameInvitationDetails>(
          future: _future,
          builder: (context, snapshot) {
            if (snapshot.hasError) {
              return Center(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(
                      userFacingApiError(snapshot.error, l) ?? l.errorGeneric,
                    ),
                    TextButton(
                      onPressed: () => setState(
                        () => _future = ref
                            .read(communityRepositoryProvider)
                            .invitationDetails(widget.roomId),
                      ),
                      child: Text(l.retry),
                    ),
                  ],
                ),
              );
            }
            if (!snapshot.hasData) {
              return const Center(child: CircularProgressIndicator());
            }
            final invitation = snapshot.data!;
            final game = invitation.game;
            return ListView(
              padding: const EdgeInsets.fromLTRB(
                PlayerSpacing.lg,
                PlayerSpacing.lg,
                PlayerSpacing.lg,
                PlayerSpacing.md,
              ),
              children: [
                SectionCard(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Container(
                            width: 56,
                            height: 56,
                            decoration: BoxDecoration(
                              color: Theme.of(
                                context,
                              ).colorScheme.primaryContainer,
                              borderRadius: BorderRadius.circular(16),
                            ),
                            child: Icon(
                              Icons.lock_outline_rounded,
                              color: Theme.of(context).colorScheme.primary,
                              size: 28,
                            ),
                          ),
                          const SizedBox(width: PlayerSpacing.md),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  game.name,
                                  style: Theme.of(context)
                                      .textTheme
                                      .headlineMedium
                                      ?.copyWith(fontWeight: FontWeight.w700),
                                ),
                                const SizedBox(height: PlayerSpacing.xs),
                                Text(
                                  l.privateInvitationFrom(
                                    invitation.hostDisplayName,
                                  ),
                                  style: Theme.of(context).textTheme.bodyLarge
                                      ?.copyWith(
                                        color: Theme.of(
                                          context,
                                        ).colorScheme.onSurfaceVariant,
                                      ),
                                ),
                              ],
                            ),
                          ),
                        ],
                      ),
                      const Divider(height: 36),
                      _InvitationDetailRow(
                        label: l.roomPriceLabel,
                        value: formatCurrencyAmount(
                          invitation.ticketPrice,
                          invitation.currency,
                          Localizations.localeOf(context).toLanguageTag(),
                          minimumFractionDigits: 2,
                        ),
                        prominent: true,
                      ),
                      const SizedBox(height: PlayerSpacing.md),
                      _InvitationDetailRow(
                        label: l.privateMaximumPlayers,
                        value: '${game.capacity}',
                      ),
                      const SizedBox(height: PlayerSpacing.md),
                      _InvitationDetailRow(
                        label: l.privateTicketsPerPlayer,
                        value: '${invitation.maxTicketsPerPlayer}',
                      ),
                      if (game.startMode.toUpperCase() == 'SCHEDULED' &&
                          game.scheduledStartAt != null) ...[
                        const SizedBox(height: PlayerSpacing.md),
                        _InvitationDetailRow(
                          label: l.sessionSchedule,
                          value: EthiopianDateTime.deviceDateTime(
                            game.scheduledStartAt!,
                            languageCode: Localizations.localeOf(
                              context,
                            ).languageCode,
                          ),
                        ),
                      ],
                      const Divider(height: 36),
                      if (invitation.winningPatterns.isNotEmpty)
                        LayoutBuilder(
                          builder: (context, constraints) {
                            final patterns = invitation.winningPatterns;
                            return Wrap(
                              spacing: PlayerSpacing.lg,
                              runSpacing: PlayerSpacing.md,
                              crossAxisAlignment: WrapCrossAlignment.center,
                              children: [
                                SizedBox(
                                  width: constraints.maxWidth > 320 ? 130 : 100,
                                  child: Text(
                                    l.winningPatternLabel,
                                    style: Theme.of(
                                      context,
                                    ).textTheme.titleMedium,
                                  ),
                                ),
                                for (final pattern in patterns)
                                  Row(
                                    mainAxisSize: MainAxisSize.min,
                                    children: [
                                      PrivatePatternPreviewGrid(
                                        pattern: pattern,
                                      ),
                                      const SizedBox(width: PlayerSpacing.sm),
                                      SizedBox(
                                        width: 120,
                                        child: Text(
                                          privatePatternLabel(l, pattern),
                                          style: Theme.of(
                                            context,
                                          ).textTheme.titleMedium,
                                        ),
                                      ),
                                    ],
                                  ),
                              ],
                            );
                          },
                        ),
                    ],
                  ),
                ),
                const SizedBox(height: PlayerSpacing.sm),
                Padding(
                  padding: const EdgeInsets.symmetric(
                    horizontal: PlayerSpacing.xs,
                  ),
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Icon(
                        Icons.info_outline_rounded,
                        size: 20,
                        color: Theme.of(context).colorScheme.onSurfaceVariant,
                      ),
                      const SizedBox(width: PlayerSpacing.sm),
                      Expanded(
                        child: Text(
                          l.privateInvitationInstructions,
                          style: Theme.of(context).textTheme.bodyLarge
                              ?.copyWith(
                                color: Theme.of(
                                  context,
                                ).colorScheme.onSurfaceVariant,
                              ),
                        ),
                      ),
                    ],
                  ),
                ),
                if (_error != null) ...[
                  const SizedBox(height: PlayerSpacing.sm),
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
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 760),
            child: Row(
              children: [
                Expanded(
                  child: OutlinedButton(
                    onPressed: _busy ? null : () => _respond(accept: false),
                    child: Text(l.privateDeclineInvitation),
                  ),
                ),
                const SizedBox(width: PlayerSpacing.sm),
                Expanded(
                  child: FilledButton(
                    onPressed: _busy ? null : () => _respond(accept: true),
                    child: Text(_busy ? l.loading : l.privateAcceptInvitation),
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

class _InvitationDetailRow extends StatelessWidget {
  const _InvitationDetailRow({
    required this.label,
    required this.value,
    this.prominent = false,
  });

  final String label;
  final String value;
  final bool prominent;

  @override
  Widget build(BuildContext context) {
    final textTheme = Theme.of(context).textTheme;
    return Row(
      crossAxisAlignment: CrossAxisAlignment.center,
      children: [
        Expanded(
          child: Text(
            label,
            style: textTheme.bodyLarge?.copyWith(
              color: Theme.of(context).colorScheme.onSurfaceVariant,
            ),
          ),
        ),
        const SizedBox(width: PlayerSpacing.sm),
        Flexible(
          child: Text(
            value,
            textAlign: TextAlign.end,
            style: prominent
                ? textTheme.headlineSmall?.copyWith(fontWeight: FontWeight.w700)
                : textTheme.titleMedium?.copyWith(fontWeight: FontWeight.w600),
          ),
        ),
      ],
    );
  }
}

void _showInvitationError(
  BuildContext context,
  Object error,
  AppLocalizations localizations,
) {
  final message = userFacingApiError(error, localizations);
  if (message != null) {
    ScaffoldMessenger.of(
      context,
    ).showSnackBar(SnackBar(content: Text(message)));
  }
}
