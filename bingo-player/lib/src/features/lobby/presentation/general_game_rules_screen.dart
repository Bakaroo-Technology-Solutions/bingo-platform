import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:flutter/material.dart';

class GeneralGameRulesScreen extends StatelessWidget {
  const GeneralGameRulesScreen({super.key});

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(title: Text(localizations.generalGameRulesTitle)),
      body: ResponsiveContent(
        child: ListView(
          key: const ValueKey('general-game-rules-scroll'),
          physics: const AlwaysScrollableScrollPhysics(),
          padding: const EdgeInsets.all(16),
          children: const [_GeneralGameRulesContent()],
        ),
      ),
    );
  }
}

class _GeneralGameRulesContent extends StatelessWidget {
  const _GeneralGameRulesContent();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final localizations = AppLocalizations.of(context)!;
    return SectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            localizations.generalGameRulesEligibilityHeading,
            style: theme.textTheme.titleLarge,
          ),
          const SizedBox(height: 12),
          Text(localizations.generalGameRulesEligibilityText),
          const Divider(height: 32),
          Text(
            localizations.generalGameRulesHowToPlayHeading,
            style: theme.textTheme.titleLarge,
          ),
          const SizedBox(height: 8),
          _RuleBullet(localizations.generalGameRulesPurchaseTickets),
          _RuleBullet(localizations.generalGameRulesTicketGrid),
          _RuleBullet(localizations.generalGameRulesDrawnNumbers),
          _RuleBullet(localizations.generalGameRulesAutomaticMarking),
          _RuleBullet(localizations.generalGameRulesWinningPattern),
          const Divider(height: 32),
          Text(
            localizations.generalGameRulesGameSpecificHeading,
            style: theme.textTheme.titleLarge,
          ),
          const SizedBox(height: 8),
          _RuleBullet(
            localizations.generalGameRulesGameDetailsBeforeRegistration,
          ),
          _RuleBullet(localizations.generalGameRulesTicketsCannotChange),
          const Divider(height: 32),
          Text(
            localizations.generalGameRulesWinningAndPrizesHeading,
            style: theme.textTheme.titleLarge,
          ),
          const SizedBox(height: 8),
          _RuleBullet(localizations.generalGameRulesAutomaticVerification),
          _RuleBullet(localizations.generalGameRulesGameContinuation),
          _RuleBullet(localizations.generalGameRulesPrizePoolBeforeGame),
          _RuleBullet(localizations.generalGameRulesPrizeShared),
          const SizedBox(height: 4),
          Container(
            width: double.infinity,
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: theme.colorScheme.secondaryContainer,
              borderRadius: BorderRadius.circular(12),
            ),
            child: Text.rich(
              TextSpan(
                style: theme.textTheme.bodyMedium,
                children: [
                  TextSpan(
                    text: '${localizations.generalGameRulesExampleLabel} ',
                    style: theme.textTheme.bodyMedium?.copyWith(
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  TextSpan(text: localizations.generalGameRulesPrizeExample),
                ],
              ),
            ),
          ),
          const Divider(height: 32),
          Text(
            localizations.generalGameRulesConnectionInterruptionsHeading,
            style: theme.textTheme.titleLarge,
          ),
          const SizedBox(height: 8),
          _RuleBullet(
            localizations.generalGameRulesConnectionInterruptionsText,
          ),
          const Divider(height: 32),
          Text(
            localizations.generalGameRulesDelaysAndCancellationsHeading,
            style: theme.textTheme.titleLarge,
          ),
          const SizedBox(height: 8),
          _RuleBullet(localizations.generalGameRulesDelayOrCancelText),
          _RuleBullet(localizations.generalGameRulesRefundText),
          const Divider(height: 32),
          Text(
            localizations.generalGameRulesSupportHeading,
            style: theme.textTheme.titleLarge,
          ),
          const SizedBox(height: 8),
          Text(localizations.generalGameRulesSupportText),
        ],
      ),
    );
  }
}

class _RuleBullet extends StatelessWidget {
  const _RuleBullet(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Padding(
            padding: EdgeInsets.only(top: 7, right: 10),
            child: Icon(Icons.circle, size: 6),
          ),
          Expanded(child: Text(text)),
        ],
      ),
    );
  }
}
