import 'community_info_button.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/features/community/data/community_repository.dart';
import 'package:bingo_player/src/features/community/domain/community_models.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:uuid/uuid.dart';

class DailyChallengesScreen extends ConsumerStatefulWidget {
  const DailyChallengesScreen({super.key});
  @override
  ConsumerState<DailyChallengesScreen> createState() =>
      _DailyChallengesScreenState();
}

class _DailyChallengesScreenState extends ConsumerState<DailyChallengesScreen> {
  late Future<DailyProgress> _future;
  final _keys = <String, String>{};
  String? _busy;
  @override
  void initState() {
    super.initState();
    _future = ref.read(communityRepositoryProvider).daily();
  }

  void _reload() {
    setState(() {
      _future = ref.read(communityRepositoryProvider).daily();
    });
  }

  Future<void> _claim(DailyChallenge challenge, String day) async {
    if (_busy != null) return;
    setState(() => _busy = challenge.code);
    try {
      final key = _keys.putIfAbsent(
        '$day/${challenge.code}',
        () => const Uuid().v4(),
      );
      await ref
          .read(communityRepositoryProvider)
          .claim(challenge.code, day, key);
      if (mounted) _reload();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              userFacingApiError(e, AppLocalizations.of(context)!) ??
                  AppLocalizations.of(context)!.errorGeneric,
            ),
          ),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(
        title: Text(l.homeDailyChallenge),
        actions: [
          CommunityInfoButton(
            title: l.homeDailyChallenge,
            body:
                '${l.challengeRules}\n\n${l.challengeFinish}\n${l.challengeFinishBody}\n\n${l.challengeExplore}\n${l.challengeExploreBody}\n\n${l.challengeBingo}\n${l.challengeBingoBody}',
          ),
          IconButton(
            onPressed: _reload,
            tooltip: l.refresh,
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: ResponsiveContent(
        child: FutureBuilder<DailyProgress>(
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
                    TextButton(onPressed: _reload, child: Text(l.retry)),
                  ],
                ),
              );
            }
            if (snapshot.connectionState == ConnectionState.waiting ||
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
                  // The FutureBuilder presents the load error and retry action.
                }
              },
              child: ListView(
                physics: const AlwaysScrollableScrollPhysics(),
                padding: const EdgeInsets.all(16),
                children: [
                  Container(
                    margin: const EdgeInsets.only(bottom: 12),
                    padding: const EdgeInsets.all(16),
                    decoration: BoxDecoration(
                      color: Theme.of(context).brightness == Brightness.dark
                          ? const Color(0xFF302645)
                          : BingoGamePalette.plum,
                      borderRadius: BorderRadius.circular(20),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '${data.totalPoints} ${l.communityPoints}',
                          style: Theme.of(context).textTheme.headlineSmall
                              ?.copyWith(color: Colors.white),
                        ),
                        const SizedBox(height: 5),
                        Text(
                          '${l.challengeResets}: ${EthiopianDateTime.dateTime(data.resetsAt, languageCode: Localizations.localeOf(context).languageCode)} (${data.timezone}, UTC+3)',
                          style: Theme.of(context).textTheme.bodySmall
                              ?.copyWith(color: Colors.white70),
                        ),
                      ],
                    ),
                  ),
                  for (final challenge in data.challenges)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Card(
                        key: ValueKey('challenge-${challenge.code}'),
                        margin: EdgeInsets.zero,
                        child: Padding(
                          padding: const EdgeInsets.all(15),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Wrap(
                                alignment: WrapAlignment.spaceBetween,
                                spacing: 12,
                                runSpacing: 8,
                                children: [
                                  Text(
                                    switch (challenge.code) {
                                      'FINISH_GAME' => l.challengeFinish,
                                      'EXPLORE_ROOMS' => l.challengeExplore,
                                      _ => l.challengeBingo,
                                    },
                                    style: Theme.of(
                                      context,
                                    ).textTheme.titleSmall,
                                  ),
                                  DecoratedBox(
                                    decoration: BoxDecoration(
                                      color: Theme.of(
                                        context,
                                      ).colorScheme.secondaryContainer,
                                      borderRadius: BorderRadius.circular(10),
                                    ),
                                    child: Padding(
                                      padding: const EdgeInsets.symmetric(
                                        horizontal: 8,
                                        vertical: 6,
                                      ),
                                      child: Text(
                                        '+${challenge.points} ${l.communityPoints}',
                                        style: TextStyle(
                                          color: Theme.of(
                                            context,
                                          ).colorScheme.onSecondaryContainer,
                                          fontWeight: FontWeight.w700,
                                        ),
                                      ),
                                    ),
                                  ),
                                ],
                              ),
                              const SizedBox(height: 8),
                              LinearProgressIndicator(
                                value: challenge.target == 0
                                    ? 0
                                    : (challenge.progress / challenge.target)
                                          .clamp(0.0, 1.0),
                              ),
                              const SizedBox(height: 8),
                              Wrap(
                                alignment: WrapAlignment.spaceBetween,
                                crossAxisAlignment: WrapCrossAlignment.center,
                                spacing: 12,
                                runSpacing: 4,
                                children: [
                                  Text(
                                    '${challenge.progress}/${challenge.target}',
                                    style: Theme.of(
                                      context,
                                    ).textTheme.bodySmall,
                                  ),
                                  challenge.claimed
                                      ? Chip(
                                          avatar: const Icon(
                                            Icons.check,
                                            size: 18,
                                          ),
                                          label: Text(l.challengeClaimed),
                                        )
                                      : FilledButton(
                                          onPressed:
                                              _busy != null ||
                                                  !challenge.completed
                                              ? null
                                              : () => _claim(
                                                  challenge,
                                                  data.businessDate,
                                                ),
                                          child: Text(
                                            _busy == challenge.code
                                                ? l.loading
                                                : l.challengeClaim,
                                          ),
                                        ),
                                ],
                              ),
                            ],
                          ),
                        ),
                      ),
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
