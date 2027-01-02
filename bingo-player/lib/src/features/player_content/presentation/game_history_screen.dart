import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/player_content/data/player_content_api.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:bingo_player/src/features/game/data/game_api_provider.dart';
import 'package:bingo_player/src/features/lobby/data/lobby_repository.dart';
import 'package:bingo_player/src/features/game/presentation/session_detail_screen.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/game/presentation/win_claim_status.dart';
import 'package:bingo_player/src/core/widgets/app_status_view.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:bingo_player/l10n/app_localizations.dart';

class GameHistoryScreen extends ConsumerStatefulWidget {
  const GameHistoryScreen({super.key, this.initialDeepLink});
  final String? initialDeepLink;

  @override
  ConsumerState<GameHistoryScreen> createState() => _GameHistoryScreenState();
}

class _GameHistoryScreenState extends ConsumerState<GameHistoryScreen> {
  bool _initialDeepLinkHandled = false;
  late Future<
    ({
      List<PlayerGameHistoryItem> entries,
      List<WinClaimRecord> claims,
      List<PlayerPrizeEntitlement> entitlements,
    })
  >
  _history;

  @override
  void initState() {
    super.initState();
    _history = _loadHistoryAndClaims();
  }

  void _retryHistory() {
    setState(() {
      _history = _loadHistoryAndClaims();
    });
  }

  Future<void> _openGame(PlayerGameHistoryItem entry) async {
    final l = AppLocalizations.of(context)!;
    try {
      final session = await ref
          .read(lobbyRepositoryProvider)
          .getSession(entry.sessionId);
      if (!mounted) return;
      await Navigator.of(context).push<void>(
        MaterialPageRoute<void>(
          builder: (_) => SessionDetailScreen(session: session),
        ),
      );
    } catch (_) {
      if (!mounted) return;
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(l.errorGeneric)));
    }
  }

  Future<void> _openSession(int sessionId) async {
    final l = AppLocalizations.of(context)!;
    try {
      final session = await ref
          .read(lobbyRepositoryProvider)
          .getSession(sessionId);
      if (!mounted) return;
      await Navigator.of(context).push<void>(
        MaterialPageRoute<void>(
          builder: (_) => SessionDetailScreen(session: session),
        ),
      );
    } catch (_) {
      if (!mounted) return;
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(l.errorGeneric)));
    }
  }

  void _openInitialDeepLink(
    List<PlayerGameHistoryItem> entries,
    List<WinClaimRecord> claims,
  ) {
    if (_initialDeepLinkHandled || widget.initialDeepLink == null) return;
    _initialDeepLinkHandled = true;
    final segments = Uri.tryParse(widget.initialDeepLink!)?.pathSegments ?? [];
    if (segments.length < 2) return;
    final id = int.tryParse(segments.last);
    if (id == null) return;
    switch (segments[0]) {
      case 'games':
        if (segments.length >= 3 &&
            (segments[1] == 'history' || segments[1] == 'sessions')) {
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (mounted) _openSession(id);
          });
        }
        return;
      case 'tickets':
        final entry = entries.where((item) => item.ticketId == id).firstOrNull;
        if (entry != null) {
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (mounted) _openGame(entry);
          });
        }
        return;
      case 'claims':
        final claim = claims.where((item) => item.id == id).firstOrNull;
        if (claim != null) {
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (mounted) _openSession(claim.sessionId);
          });
        }
        return;
    }
  }

  Future<
    ({
      List<PlayerGameHistoryItem> entries,
      List<WinClaimRecord> claims,
      List<PlayerPrizeEntitlement> entitlements,
    })
  >
  _loadHistoryAndClaims() {
    final historyApi = ref.read(playerContentApiProvider);
    final gameApi = ref.read(gameApiProvider);
    final entriesFuture = _loadAllPages(historyApi.getGameHistory);
    final claimsFuture = _loadAllPages(gameApi.getMyWinClaims);
    return _buildHistoryResult(entriesFuture, claimsFuture, historyApi);
  }

  Future<
    ({
      List<PlayerGameHistoryItem> entries,
      List<WinClaimRecord> claims,
      List<PlayerPrizeEntitlement> entitlements,
    })
  >
  _buildHistoryResult(
    Future<List<PlayerGameHistoryItem>> entriesFuture,
    Future<List<WinClaimRecord>> claimsFuture,
    PlayerContentApi historyApi,
  ) async {
    final entries = await entriesFuture;
    final claims = await claimsFuture;
    if (!mounted) {
      return (
        entries: entries,
        claims: claims,
        entitlements: <PlayerPrizeEntitlement>[],
      );
    }
    final entitlements = await _loadAllPages(historyApi.getPrizeEntitlements);
    return (entries: entries, claims: claims, entitlements: entitlements);
  }

  Future<List<T>> _loadAllPages<T>(
    Future<PageResult<T>> Function({required int page, required int size})
    loadPage,
  ) {
    if (!mounted) return Future<List<T>>.value(<T>[]);
    return _collectPages(loadPage(page: 0, size: 100), loadPage);
  }

  Future<List<T>> _collectPages<T>(
    Future<PageResult<T>> currentPage,
    Future<PageResult<T>> Function({required int page, required int size})
    loadPage,
  ) async {
    final items = <T>[];
    var page = 0;
    while (true) {
      final result = await currentPage;
      if (!mounted) return items;
      items.addAll(result.content);
      if (result.last || result.content.isEmpty) break;
      page++;
      // Starting a page request only after the preceding one completes keeps
      // pagination bounded and makes disposal prevent any further network IO.
      if (!mounted) return items;
      currentPage = loadPage(page: page, size: 100);
    }
    return items;
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: Text(AppLocalizations.of(context)!.gameHistoryTitle)),
    body: FutureBuilder(
      future: _history,
      builder: (context, snapshot) {
        if (snapshot.connectionState == ConnectionState.waiting) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          final localizations = AppLocalizations.of(context)!;
          return AppStatusView(
            title: localizations.gameHistoryTitle,
            message:
                userFacingApiError(snapshot.error, localizations) ??
                localizations.gameHistoryLoadError,
            actionLabel: localizations.retry,
            onAction: _retryHistory,
          );
        }
        final data = snapshot.data;
        final l = AppLocalizations.of(context)!;
        final entries = data?.entries ?? const <PlayerGameHistoryItem>[];
        final claims = data?.claims ?? const <WinClaimRecord>[];
        final entitlements =
            data?.entitlements ?? const <PlayerPrizeEntitlement>[];
        _openInitialDeepLink(entries, claims);
        if (entries.isEmpty && claims.isEmpty && entitlements.isEmpty) {
          return Center(
            child: Text(AppLocalizations.of(context)!.gameHistoryEmpty),
          );
        }
        final activeGames = <int, List<PlayerGameHistoryItem>>{};
        final historyEntries = <PlayerGameHistoryItem>[];
        for (final entry in entries) {
          if (const {
            'OPEN',
            'STARTED',
            'DRAWING',
          }.contains(entry.sessionState.toUpperCase())) {
            activeGames.putIfAbsent(entry.sessionId, () => []).add(entry);
          } else {
            historyEntries.add(entry);
          }
        }
        final wonSessions = claims
            .where((claim) => claim.serverValidationPassed)
            .map((claim) => claim.sessionId)
            .toSet();
        final winningsMinor = claims
            .where((claim) => claim.prizeStatus == 'SETTLED')
            .fold<BigInt>(
              BigInt.zero,
              (sum, claim) =>
                  sum +
                  (parseAmountMinorUnits(claim.prizeAmount) ?? BigInt.zero),
            );
        final winnings = minorUnitsToAmount(winningsMinor);
        final currency = claims
            .where((claim) => claim.prizeCurrency?.isNotEmpty == true)
            .map((claim) => claim.prizeCurrency!)
            .firstOrNull;
        final completedGames = historyEntries
            .map((entry) => entry.sessionId)
            .toSet();
        return ListView(
          padding: const EdgeInsets.all(16),
          children: [
            Card(
              key: const ValueKey('player-game-statistics'),
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      l.playerStatisticsTitle,
                      style: Theme.of(context).textTheme.titleMedium,
                    ),
                    const SizedBox(height: 12),
                    Wrap(
                      spacing: 20,
                      runSpacing: 12,
                      children: [
                        _StatValue(
                          label: l.gamesPlayed,
                          value: '${completedGames.length}',
                        ),
                        _StatValue(
                          label: l.ticketsPlayed,
                          value: '${historyEntries.length}',
                        ),
                        _StatValue(
                          label: l.winningGames,
                          value: '${wonSessions.length}',
                        ),
                        _StatValue(
                          label: l.prizesWon,
                          value: formatCurrencyAmount(
                            winnings,
                            currency,
                            Localizations.localeOf(context).toLanguageTag(),
                            minimumFractionDigits: 2,
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ),
            if (activeGames.isNotEmpty) ...[
              const SizedBox(height: 16),
              Text(
                l.myActiveGamesTitle,
                style: Theme.of(context).textTheme.titleMedium,
              ),
              const SizedBox(height: 8),
              for (final gameEntries in activeGames.values) ...[
                Card(
                  child: ListTile(
                    leading: const CircleAvatar(
                      child: Icon(Icons.sports_esports_outlined),
                    ),
                    title: Text(
                      gameEntries.first.sessionName.isEmpty
                          ? gameEntries.first.roomName
                          : gameEntries.first.sessionName,
                    ),
                    subtitle: Text(
                      '${gameEntries.first.roomName}\n'
                      '${l.sessionStatusLabel}: '
                      '${_localizedSessionState(l, gameEntries.first.sessionState)} · '
                      '${l.ticketCountLabel}: ${gameEntries.length}',
                    ),
                    isThreeLine: true,
                    trailing: const Icon(Icons.chevron_right_rounded),
                    onTap: () => _openGame(gameEntries.first),
                  ),
                ),
                const SizedBox(height: 8),
              ],
            ],
            if (claims.isNotEmpty) ...[
              const SizedBox(height: 16),
              Text(
                l.myPrizeClaims,
                style: Theme.of(context).textTheme.titleMedium,
              ),
              const SizedBox(height: 8),
              for (final claim in claims)
                Card(
                  child: ListTile(
                    leading: Icon(
                      claim.prizeStatus == 'SETTLED'
                          ? Icons.check_circle_outline
                          : Icons.emoji_events_outlined,
                    ),
                    title: Text(
                      '${claim.claimedPattern} · ${formatCurrencyAmount(claim.prizeAmount, claim.prizeCurrency, Localizations.localeOf(context).toLanguageTag(), minimumFractionDigits: 2)}',
                    ),
                    subtitle: Text(
                      [
                        l.claimStatus(localizedWinClaimStatus(l, claim)),
                        if (!claim.prizeCreditEnabled &&
                            (claim.status == 'PENDING_REVIEW' ||
                                claim.prizeStatus == 'PENDING'))
                          l.prizeCreditSuspended,
                        l.claimNextAction(
                          (claim.nextAction ?? 'NO_ACTION')
                              .replaceAll('_', ' ')
                              .toLowerCase(),
                        ),
                      ].join('\n'),
                    ),
                    isThreeLine: true,
                  ),
                ),
            ],
            if (entitlements.isNotEmpty) ...[
              const SizedBox(height: 16),
              Text(
                l.myPrizeEntitlements,
                style: Theme.of(context).textTheme.titleMedium,
              ),
              const SizedBox(height: 8),
              for (final prize in entitlements)
                Card(
                  child: ListTile(
                    leading: Icon(
                      prize.status == 'SETTLED'
                          ? Icons.check_circle_outline
                          : (prize.status == 'VOID' ||
                                prize.claimStatus == 'EXPIRED')
                          ? Icons.block_outlined
                          : Icons.emoji_events_outlined,
                    ),
                    title: Text(
                      '${prize.prizeType} · ${formatCurrencyAmount(prize.amount, prize.currency, Localizations.localeOf(context).toLanguageTag(), minimumFractionDigits: 2)}',
                    ),
                    subtitle: Text(
                      '${prize.sessionName} · ${prize.ticketCode}\n${_localizedPrizeStatus(l, prize)}',
                    ),
                    isThreeLine: false,
                  ),
                ),
            ],
            for (final entry in historyEntries)
              Card(
                child: ListTile(
                  leading: const CircleAvatar(
                    child: Icon(Icons.sports_esports_outlined),
                  ),
                  title: Text(
                    entry.sessionName.isEmpty
                        ? entry.roomName
                        : entry.sessionName,
                  ),
                  subtitle: Text(
                    '${entry.roomName} · ${entry.ticketCode}\n${EthiopianDateTime.date(entry.purchasedAt, languageCode: Localizations.localeOf(context).languageCode)}',
                  ),
                  isThreeLine: true,
                  trailing: const Icon(Icons.chevron_right_rounded),
                  onTap: () => _openGame(entry),
                ),
              ),
          ],
        );
      },
    ),
  );
}

String _localizedSessionState(AppLocalizations localizations, String state) =>
    switch (state.toUpperCase()) {
      'OPEN' => localizations.upcomingGamesTab,
      'STARTED' || 'DRAWING' => localizations.liveGamesTab,
      _ => state,
    };

String _localizedPrizeStatus(
  AppLocalizations localizations,
  PlayerPrizeEntitlement prize,
) => switch (prize.claimStatus == 'EXPIRED' ? 'EXPIRED' : prize.status) {
  'PENDING' => localizations.statusPending,
  'SETTLED' => localizations.prizePaid,
  'EXPIRED' => localizations.prizeExpired,
  'VOID' => localizations.prizeVoid,
  _ => prize.status,
};

class _StatValue extends StatelessWidget {
  const _StatValue({required this.label, required this.value});
  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => SizedBox(
    width: 130,
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(value, style: Theme.of(context).textTheme.titleLarge),
        Text(label, style: Theme.of(context).textTheme.bodySmall),
      ],
    ),
  );
}
