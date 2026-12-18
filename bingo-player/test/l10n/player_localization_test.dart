import 'dart:convert';
import 'dart:io';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/localization/player_localization_delegates.dart';
import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test(
    'Amharic and Tigrinya catalogs match English and contain no empty text',
    () {
      final english =
          jsonDecode(File('lib/l10n/app_en.arb').readAsStringSync())
              as Map<String, dynamic>;
      final englishMessageKeys = english.keys
          .where((key) => !key.startsWith('@'))
          .toSet();

      for (final locale in ['am', 'ti']) {
        final catalog =
            jsonDecode(File('lib/l10n/app_$locale.arb').readAsStringSync())
                as Map<String, dynamic>;
        final messageKeys = catalog.keys
            .where((key) => !key.startsWith('@'))
            .toSet();

        expect(messageKeys, equals(englishMessageKeys), reason: locale);
        for (final key in messageKeys) {
          expect(catalog[key], isA<String>(), reason: '$locale.$key');
          expect(
            (catalog[key] as String).trim(),
            isNotEmpty,
            reason: '$locale.$key',
          );
        }
      }
    },
  );

  test('Amharic and Tigrinya keep English interpolation variables', () {
    final english =
        jsonDecode(File('lib/l10n/app_en.arb').readAsStringSync())
            as Map<String, dynamic>;
    final placeholderPattern = RegExp(r'\{([A-Za-z][A-Za-z0-9_]*)');
    Set<String> placeholders(String value) => placeholderPattern
        .allMatches(value)
        .map((match) => match.group(1)!)
        .toSet();

    for (final locale in ['am', 'ti']) {
      final catalog =
          jsonDecode(File('lib/l10n/app_$locale.arb').readAsStringSync())
              as Map<String, dynamic>;
      for (final key in english.keys.where((key) => !key.startsWith('@'))) {
        expect(
          placeholders(catalog[key] as String),
          equals(placeholders(english[key] as String)),
          reason: '$locale.$key',
        );
      }
    }
  });

  test('wallet and claim labels are translated in Amharic', () async {
    final english = await AppLocalizations.delegate.load(const Locale('en'));
    final amharic = await AppLocalizations.delegate.load(const Locale('am'));

    final translatedLabels = [
      (english.walletTransactionsTab, amharic.walletTransactionsTab),
      (english.walletDepositsTab, amharic.walletDepositsTab),
      (english.walletTransfersTab, amharic.walletTransfersTab),
      (english.availableBalanceLabel, amharic.availableBalanceLabel),
      (english.promotionalBalanceLabel, amharic.promotionalBalanceLabel),
      (
        english.promotionalBalanceRestrictionHelp,
        amharic.promotionalBalanceRestrictionHelp,
      ),
      (english.currentBalance, amharic.currentBalance),
      (english.sendMoneyTitle, amharic.sendMoneyTitle),
      (english.recipientPhoneLabel, amharic.recipientPhoneLabel),
      (english.lookupRecipient, amharic.lookupRecipient),
      (english.sendTransfer, amharic.sendTransfer),
      (english.recipientPreviewTitle, amharic.recipientPreviewTitle),
      (english.drawSnapshotLabel, amharic.drawSnapshotLabel),
      (english.calledNumbersLabel, amharic.calledNumbersLabel),
      (english.serverValidationLabel, amharic.serverValidationLabel),
      (english.reviewNoteLabel, amharic.reviewNoteLabel),
    ];

    for (final (englishLabel, amharicLabel) in translatedLabels) {
      expect(amharicLabel, isNotEmpty);
      expect(amharicLabel, isNot(englishLabel));
    }
  });

  test(
    'Tigrinya is available with localized language and lobby labels',
    () async {
      final tigrinya = await AppLocalizations.delegate.load(const Locale('ti'));

      expect(tigrinya.languageTigrinya, 'ትግርኛ');
      expect(tigrinya.homeLobby, 'ኣዳራሽ');
      expect(tigrinya.profileLanguagePreferenceDescription, contains('ትግርኛ'));
    },
  );

  testWidgets('Tigrinya framework controls expose localized labels', (
    tester,
  ) async {
    late Locale resolvedLocale;
    late MaterialLocalizations material;
    late CupertinoLocalizations cupertino;
    late WidgetsLocalizations widgets;
    await tester.pumpWidget(
      MaterialApp(
        locale: const Locale('ti'),
        localizationsDelegates: playerLocalizationDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Builder(
          builder: (context) {
            resolvedLocale = Localizations.localeOf(context);
            material = MaterialLocalizations.of(context);
            cupertino = CupertinoLocalizations.of(context);
            widgets = WidgetsLocalizations.of(context);
            return const SizedBox.shrink();
          },
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(resolvedLocale, const Locale('ti'));
    expect(material.cancelButtonLabel, 'ሰርዝ');
    expect(material.searchFieldLabel, 'ድለ');
    expect(cupertino.todayLabel, 'ሎሚ');
    expect(widgets.reorderItemUp, 'ናብ ላዕሊ ኣንቀሳቕስ');
  });

  test(
    'Tigrinya purchase recovery messages retain all dynamic values',
    () async {
      final english = await AppLocalizations.delegate.load(const Locale('en'));
      final tigrinya = await AppLocalizations.delegate.load(const Locale('ti'));
      final summary = tigrinya.purchaseOutcomeSummary(
        2,
        3,
        'T-11, T-12',
        1,
        '40.00',
        'ETB',
      );

      expect(summary, contains('T-11, T-12'));
      expect(summary, contains('40.00'));
      expect(summary, contains('ETB'));
      expect(
        summary,
        isNot(
          english.purchaseOutcomeSummary(2, 3, 'T-11, T-12', 1, '40.00', 'ETB'),
        ),
      );
      expect(
        tigrinya.purchaseUnknownOutcome,
        isNot(english.purchaseUnknownOutcome),
      );
      expect(
        tigrinya.depositAmountLimitChanged,
        isNot(english.depositAmountLimitChanged),
      );
      expect(
        tigrinya.depositAmountAboveMaximum,
        isNot(english.depositAmountAboveMaximum),
      );
    },
  );
}
