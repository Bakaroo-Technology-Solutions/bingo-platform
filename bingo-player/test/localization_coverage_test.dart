import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

void main() {
  test('Player ARB locales keep key parity and translate money flows', () {
    final english =
        jsonDecode(File('lib/l10n/app_en.arb').readAsStringSync())
            as Map<String, dynamic>;
    for (final locale in ['am', 'ti']) {
      final translated =
          jsonDecode(File('lib/l10n/app_$locale.arb').readAsStringSync())
              as Map<String, dynamic>;
      final englishKeys = english.keys.where((key) => !key.startsWith('@'));
      expect(translated.keys.toSet(), containsAll(englishKeys), reason: locale);
      for (final key in englishKeys.where(
        (key) => RegExp(
          r'deposit|withdraw|wallet|transfer|balance|payment|refund',
          caseSensitive: false,
        ).hasMatch(key),
      )) {
        expect(translated[key], isNot(english[key]), reason: '$locale.$key');
      }
      if (locale == 'ti') {
        // Product names and established game tokens intentionally remain shared.
        const sharedEnglishTerms = {
          'appTitle',
          'freeCenterLabel',
          'celebrationBingo',
        };
        for (final key in englishKeys.where(
          (key) =>
              RegExp(
                r'support|rules|withdraw',
                caseSensitive: false,
              ).hasMatch(key) &&
              !sharedEnglishTerms.contains(key),
        )) {
          expect(translated[key], isNot(english[key]), reason: 'ti.$key');
        }
      }
    }
  });
}
