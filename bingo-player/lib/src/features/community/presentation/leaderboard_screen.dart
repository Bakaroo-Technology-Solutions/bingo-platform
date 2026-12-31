import 'community_info_button.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/features/community/data/community_repository.dart';
import 'package:bingo_player/src/features/community/domain/community_models.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

class LeaderboardScreen extends ConsumerStatefulWidget {
  const LeaderboardScreen({super.key});
  @override
  ConsumerState<LeaderboardScreen> createState() => _LeaderboardScreenState();
}

class _LeaderboardScreenState extends ConsumerState<LeaderboardScreen> {
  late Future<Ranking> _future;
  String _period = 'WEEKLY';
  int _page = 0;
  @override
  void initState() {
    super.initState();
    _future = ref.read(communityRepositoryProvider).leaderboard(_period, _page);
  }

  void _reload() {
    setState(() {
      _future = ref
          .read(communityRepositoryProvider)
          .leaderboard(_period, _page);
    });
  }

  Future<void> _profile(Ranking ranking) async {
    final changed = await showDialog<bool>(
      context: context,
      builder: (_) =>
          _PublicProfileDialog(alias: ranking.alias, visible: ranking.visible),
    );
    if (mounted && changed == true) {
      _page = 0;
      _reload();
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(
        title: Text(l.homeLeaderboard),
        actions: [
          CommunityInfoButton(
            title: l.homeLeaderboard,
            body: l.leaderboardRules,
          ),
          IconButton(
            onPressed: _reload,
            tooltip: l.refresh,
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: ResponsiveContent(
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
              child: DropdownButtonFormField<String>(
                isExpanded: true,
                itemHeight: null,
                initialValue: _period,
                decoration: InputDecoration(
                  labelText: l.leaderboardPeriod,
                  isDense: true,
                  contentPadding: const EdgeInsets.symmetric(
                    horizontal: 12,
                    vertical: 10,
                  ),
                ),
                items: [
                  DropdownMenuItem(
                    value: 'DAILY',
                    child: Text(l.leaderboardDaily),
                  ),
                  DropdownMenuItem(
                    value: 'WEEKLY',
                    child: Text(l.leaderboardWeekly),
                  ),
                  DropdownMenuItem(
                    value: 'ALL_TIME',
                    child: Text(l.leaderboardAllTime),
                  ),
                ],
                onChanged: (v) {
                  if (v != null) {
                    _period = v;
                    _page = 0;
                    _reload();
                  }
                },
              ),
            ),
            Expanded(
              child: FutureBuilder<Ranking>(
                future: _future,
                builder: (context, snapshot) {
                  if (snapshot.hasError) {
                    return Center(
                      child: Column(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Text(
                            userFacingApiError(snapshot.error, l) ??
                                l.errorGeneric,
                          ),
                          TextButton(onPressed: _reload, child: Text(l.retry)),
                        ],
                      ),
                    );
                  }
                  if (snapshot.connectionState != ConnectionState.done ||
                      !snapshot.hasData) {
                    return const Center(child: CircularProgressIndicator());
                  }
                  final data = snapshot.data!;
                  return RefreshIndicator(
                    onRefresh: () async {
                      _reload();
                      try {
                        await _future;
                      } catch (_) {
                        // The FutureBuilder shows the load error and retry.
                      }
                    },
                    child: ListView(
                      physics: const AlwaysScrollableScrollPhysics(),
                      padding: const EdgeInsets.all(16),
                      children: [
                        Card(
                          margin: EdgeInsets.zero,
                          child: Padding(
                            padding: const EdgeInsets.symmetric(
                              horizontal: 16,
                              vertical: 14,
                            ),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Wrap(
                                  spacing: 16,
                                  runSpacing: 4,
                                  children: [
                                    Text(
                                      '${data.myPoints} ${l.communityPoints}',
                                      style: Theme.of(context)
                                          .textTheme
                                          .titleLarge
                                          ?.copyWith(
                                            color: Theme.of(
                                              context,
                                            ).colorScheme.primary,
                                          ),
                                    ),
                                    Text(
                                      '${l.leaderboardYourRank}: ${data.myRank ?? '—'}',
                                      style: Theme.of(
                                        context,
                                      ).textTheme.bodyMedium,
                                    ),
                                  ],
                                ),
                                Row(
                                  children: [
                                    Tooltip(
                                      message: data.visible
                                          ? l.leaderboardVisible
                                          : l.leaderboardHidden,
                                      child: Icon(
                                        data.visible
                                            ? Icons.visibility_outlined
                                            : Icons.visibility_off_outlined,
                                        size: 18,
                                      ),
                                    ),
                                    const SizedBox(width: 4),
                                    Flexible(
                                      child: TextButton(
                                        onPressed: () => _profile(data),
                                        child: Text(l.leaderboardProfile),
                                      ),
                                    ),
                                  ],
                                ),
                              ],
                            ),
                          ),
                        ),
                        if (data.entries.isEmpty)
                          Card(
                            margin: EdgeInsets.zero,
                            child: Padding(
                              padding: const EdgeInsets.fromLTRB(
                                20,
                                24,
                                20,
                                20,
                              ),
                              child: Column(
                                children: [
                                  Container(
                                    width: 64,
                                    height: 64,
                                    decoration: BoxDecoration(
                                      color: BingoGamePalette.lilac,
                                      borderRadius: BorderRadius.circular(21),
                                    ),
                                    child: Icon(
                                      Icons.leaderboard_rounded,
                                      size: 32,
                                      color: Theme.of(
                                        context,
                                      ).colorScheme.primary,
                                    ),
                                  ),
                                  const SizedBox(height: 12),
                                  Text(
                                    l.leaderboardEmpty,
                                    textAlign: TextAlign.center,
                                    style: Theme.of(context)
                                        .textTheme
                                        .bodyMedium
                                        ?.copyWith(
                                          color: Theme.of(
                                            context,
                                          ).colorScheme.onSurfaceVariant,
                                        ),
                                  ),
                                ],
                              ),
                            ),
                          ),
                        const SizedBox(height: 12),
                        for (final row in data.entries)
                          Card(
                            key: ValueKey('ranking-${row.alias}'),
                            margin: const EdgeInsets.only(bottom: 6),
                            color: row.me
                                ? Theme.of(context).colorScheme.primaryContainer
                                : null,
                            child: ListTile(
                              contentPadding: const EdgeInsets.symmetric(
                                horizontal: 12,
                              ),
                              visualDensity: VisualDensity.compact,
                              leading: SizedBox(
                                width: 32,
                                child: Center(
                                  child: Text(
                                    '${row.rank}',
                                    style: Theme.of(
                                      context,
                                    ).textTheme.titleSmall,
                                  ),
                                ),
                              ),
                              title: Text(
                                row.alias,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: Theme.of(context).textTheme.titleSmall,
                              ),
                              subtitle: row.me
                                  ? Text(
                                      l.leaderboardYou,
                                      style: Theme.of(
                                        context,
                                      ).textTheme.labelSmall,
                                    )
                                  : null,
                              trailing: Text(
                                '${row.points} ${l.communityPoints}',
                                style: Theme.of(context).textTheme.labelLarge,
                              ),
                            ),
                          ),
                        Wrap(
                          alignment: WrapAlignment.spaceBetween,
                          crossAxisAlignment: WrapCrossAlignment.center,
                          spacing: 16,
                          children: [
                            TextButton(
                              onPressed: _page == 0
                                  ? null
                                  : () {
                                      _page--;
                                      _reload();
                                    },
                              child: Text(l.previous),
                            ),
                            Text('${_page + 1}'),
                            TextButton(
                              onPressed:
                                  (_page + 1) * data.size >= data.totalPlayers
                                  ? null
                                  : () {
                                      _page++;
                                      _reload();
                                    },
                              child: Text(l.next),
                            ),
                          ],
                        ),
                      ],
                    ),
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _PublicProfileDialog extends ConsumerStatefulWidget {
  const _PublicProfileDialog({required this.alias, required this.visible});
  final String? alias;
  final bool visible;
  @override
  ConsumerState<_PublicProfileDialog> createState() =>
      _PublicProfileDialogState();
}

class _PublicProfileDialogState extends ConsumerState<_PublicProfileDialog> {
  late final TextEditingController _alias;
  late bool _visible;
  bool _busy = false;
  String? _error;
  @override
  void initState() {
    super.initState();
    _alias = TextEditingController(text: widget.alias ?? '');
    _visible = widget.visible;
  }

  @override
  void dispose() {
    _alias.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (_busy) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final value = _alias.text.trim();
      await ref
          .read(communityRepositoryProvider)
          .saveProfile(value.isEmpty ? null : value, _visible);
      if (mounted) Navigator.pop(context, true);
    } catch (error) {
      if (mounted) {
        final l = AppLocalizations.of(context)!;
        setState(() => _error = userFacingApiError(error, l) ?? l.errorGeneric);
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return AlertDialog(
      title: Text(l.leaderboardProfile),
      content: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(l.leaderboardPrivacy),
            const SizedBox(height: 12),
            TextField(
              controller: _alias,
              enabled: !_busy,
              maxLength: 24,
              decoration: InputDecoration(labelText: l.leaderboardAlias),
              onChanged: (_) {
                if (_error != null) setState(() => _error = null);
              },
            ),
            SwitchListTile(
              contentPadding: EdgeInsets.zero,
              title: Text(l.leaderboardOptIn),
              value: _visible,
              onChanged: _busy
                  ? null
                  : (v) => setState(() {
                      _visible = v;
                      _error = null;
                    }),
            ),
            if (_error != null) Text(_error!),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: _busy ? null : () => Navigator.pop(context),
          child: Text(l.communityBack),
        ),
        FilledButton(
          onPressed: _busy ? null : _save,
          child: Text(_busy ? l.loading : l.communitySave),
        ),
      ],
    );
  }
}
