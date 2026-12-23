import 'dart:io';

import 'package:bingo_player/src/features/wallet/domain/telebirr_deposit_sms_parser.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  late String pg01Incoming;
  late String pg01Outgoing;
  late String pg09NoReceipt;
  setUpAll(() {
    pg01Incoming = File(
      '../test-fixtures/telebirr/pg-01-incoming.txt',
    ).readAsStringSync().trimRight();
    pg01Outgoing = File(
      '../test-fixtures/telebirr/pg-01-outgoing.txt',
    ).readAsStringSync().trimRight();
    pg09NoReceipt = File(
      '../test-fixtures/telebirr/pg-09-outgoing-no-receipt.txt',
    ).readAsStringSync().trimRight();
  });
  test('uses the shared Ethiopia provider timezone contract', () {
    expect(telebirrProviderTimeZone, 'Africa/Addis_Ababa');
    expect(telebirrProviderUtcOffset, const Duration(hours: 3));
  });

  test('matches shared PG-09 phone, reference, amount and time vectors', () {
    final vectors =
        File('../test-fixtures/telebirr/pg-09-validation-vectors.tsv')
            .readAsLinesSync()
            .where((line) => line.isNotEmpty && !line.startsWith('#'));
    for (final line in vectors) {
      final parts = line.split('|');
      final type = parts[0];
      final input = parts[1];
      final expected = parts[2];
      final result = parts[3];
      switch (type) {
        case 'PHONE':
          expect(
            normalizeEthiopianPhoneNumber(input),
            result == 'INVALID' ? isNull : expected,
            reason: line,
          );
        case 'MASK':
          final titleName = result
              .toLowerCase()
              .split('_')
              .map((part) => '${part[0].toUpperCase()}${part.substring(1)}')
              .join();
          final enumName =
              '${titleName[0].toLowerCase()}${titleName.substring(1)}';
          expect(
            MaskedPhoneNumber.validate(
              input.isEmpty ? null : input,
              expected,
            ).name,
            enumName,
            reason: line,
          );
        case 'REFERENCE':
          expect(canonicalTelebirrReference(input), expected, reason: line);
        case 'AMOUNT':
          expect(
            normalizeTelebirrAmount(input),
            result == 'INVALID' ? isNull : expected,
            reason: line,
          );
        case 'TIME':
          final actual = parseTelebirrProviderTimestampToUtc(input);
          expect(actual == null, result == 'INVALID', reason: line);
          if (actual != null) {
            expect(actual.toUtc(), DateTime.parse(expected).toUtc(), reason: line);
          }
      }
    }
  });

  test(
    'extracts only amount, reference, recipient suffix and transaction time',
    () {
      const message = '''
Dear Sender Name
You have transferred ETB 2,500.50 to Sunset Bingo
(0911223344) on 15/04/2026 12:30:00. Your transaction number is TBR-123-ABC.
The service fee is ETB 5.00 and 15% VAT on the service fee is ETB 0.75.
Your current E-Money Account balance is ETB 10,000.00.
To download your payment information please click this link : https://example.invalid/receipt

Thank you for using telebirr
Ethio telecom
''';

      final parsed = parseOutgoingTelebirrDepositSms(message);

      expect(parsed.amount, '2500.50');
      expect(parsed.transactionReference, 'TBR-123-ABC');
      expect(parsed.recipientAccountSuffix, '3344');
      expect(parsed.transactionTimestamp, DateTime.utc(2026, 4, 15, 9, 30));
      expect(parsed.toString(), isNot(contains('10,000.00')));
      expect(parsed.toString(), isNot(contains('receipt')));
      expect(parsed.toString(), isNot(contains('0911223344')));
    },
  );

  test('returns partial fields without preventing manual completion', () {
    final parsed = parseOutgoingTelebirrDepositSms(
      'You have transferred ETB 18.25 to Sunset Bingo.',
    );

    expect(parsed.amount, '18.25');
    expect(parsed.transactionReference, isNull);
    expect(parsed.hasAnyDetails, isTrue);
    expect(parsed.isComplete, isFalse);
  });

  test(
    'parses actual outgoing format and ignores fee, VAT, balance and receipt',
    () {
      final parsed = parseOutgoingTelebirrDepositSms(pg01Outgoing);

      expect(parsed.amount, '1000.00');
      expect(parsed.transactionReference, 'TEST000001');
      expect(parsed.normalizedTransactionReference, 'TEST000001');
      expect(parsed.isComplete, isTrue);
      expect(parsed.recipientAccountSuffix, '1388');
      expect(parsed.recipientMaskedPhone?.canonical, '2519****1388');
      expect(parsed.transactionTimestamp, DateTime.utc(2026, 12, 21, 9, 19, 8));
      expect(
        parseOutgoingTelebirrDepositSms(pg01Incoming).hasAnyDetails,
        isFalse,
      );
    },
  );

  test('rejects conflicting transaction amounts and references', () {
    final outgoing = pg01Outgoing;
    expect(
      parseOutgoingTelebirrDepositSms(
        '$outgoing You have transferred ETB 2.00 to OTHER (2519****0000) on 21/12/2026 12:19:08.',
      ).hasAnyDetails,
      isFalse,
    );
    expect(
      parseOutgoingTelebirrDepositSms(
        '$outgoing Your transaction number is OTHER000002.',
      ).hasAnyDetails,
      isFalse,
    );
  });

  test('uses shared malformed and unsupported SMS fixtures safely', () {
    final noReceipt = parseOutgoingTelebirrDepositSms(pg09NoReceipt);
    expect(noReceipt.amount, '1000.00');
    expect(noReceipt.transactionReference, 'TEST000001');
    expect(noReceipt.isComplete, isTrue);

    final multiReference = File(
      '../test-fixtures/telebirr/pg-09-multiple-references.txt',
    ).readAsStringSync();
    expect(
      parseOutgoingTelebirrDepositSms(multiReference).hasAnyDetails,
      isFalse,
    );

    final malformedDate = File(
      '../test-fixtures/telebirr/pg-09-malformed-date.txt',
    ).readAsStringSync();
    expect(parseOutgoingTelebirrDepositSms(malformedDate).isComplete, isFalse);

    final unsupported = File(
      '../test-fixtures/telebirr/pg-09-unsupported.txt',
    ).readAsStringSync();
    expect(parseOutgoingTelebirrDepositSms(unsupported).hasAnyDetails, isFalse);
  });

  test(
    'fails safely for overlong messages and supports a missing receipt URL',
    () {
      expect(
        parseOutgoingTelebirrDepositSms(
          String.fromCharCodes(List.filled(4097, 120)),
        ).hasAnyDetails,
        isFalse,
      );
      final withoutReceipt = pg01Outgoing.replaceAll(
        RegExp(r'To download your payment information[\s\S]*?(?=\n\nThank)'),
        '',
      );
      final parsed = parseOutgoingTelebirrDepositSms(withoutReceipt);
      expect(parsed.amount, '1000.00');
      expect(parsed.transactionReference, 'TEST000001');
    },
  );

  test('paired synthetic outgoing message extracts transfer fields only', () {
    final parsed = parseOutgoingTelebirrDepositSms('''
Dear TEST SENDER
You have transferred ETB 150.00 to TEST RECIPIENT
(2519****8787) on 20/12/2026 18:58:54. Your transaction number is TEST000001.
The service fee is ETB 1.74 and 15% VAT on the service fee is ETB 0.26.
Your current E-Money Account balance is ETB 212.83.
Thank you for using telebirr
Ethio telecom
''');

    expect(parsed.amount, '150.00');
    expect(parsed.transactionReference, 'TEST000001');
    expect(parsed.recipientMaskedPhone?.canonical, '2519****8787');
    expect(parsed.recipientAccountSuffix, '8787');
    expect(parsed.transactionTimestamp, DateTime.utc(2026, 12, 20, 15, 58, 54));
  });

  test(
    'accepts a missing receipt link and flexible spacing with lowercase names',
    () {
      final parsed = parseOutgoingTelebirrDepositSms('''
dear test sender
You have transferred ETB 100,000.50 to test recipient(2519 **** 2426) on
20/12/2026 18:10:49. Your transaction number is TEST-REFERENCE-123456789.
Thank you for using telebirr
Ethio telecom
''');

      expect(parsed.amount, '100000.50');
      expect(parsed.transactionReference, 'TEST-REFERENCE-123456789');
      expect(parsed.recipientMaskedPhone?.canonical, '2519****2426');
      expect(parsed.recipientAccountSuffix, '2426');
      expect(
        parsed.transactionTimestamp,
        DateTime.utc(2026, 12, 20, 15, 10, 49),
      );
    },
  );

  test('rejects invalid thousands grouping and strictly invalid dates', () {
    final malformedAmount = parseOutgoingTelebirrDepositSms(
      'You have transferred ETB 12,34.00 to Recipient (2519****2426) on '
      '21/12/2026 12:19:08. Your transaction number is TEST-1.',
    );
    final malformedDate = parseOutgoingTelebirrDepositSms(
      'You have transferred ETB 150.00 to Recipient (2519****2426) on '
      '31/02/2026 12:19:08. Your transaction number is TEST-2.',
    );

    expect(malformedAmount.amount, isNull);
    expect(malformedDate.amount, '150.00');
    expect(malformedDate.transactionTimestamp, isNull);
  });

  test(
    'masked phone consistency checks visible digits without reconstructing the mask',
    () {
      final masked = MaskedPhoneNumber.tryParse('2519****2426');

      expect(masked, isNotNull);
      expect(masked!.visiblePrefix, '2519');
      expect(masked.maskedPortion, '****');
      expect(masked.visibleSuffix, '2426');
      expect(masked.isConsistentWith('251912342426'), isTrue);
      expect(masked.isConsistentWith('251912342427'), isFalse);
      expect(masked.canonical, '2519****2426');
      expect(MaskedPhoneNumber.tryParse('2519**'), isNull);
    },
  );

  test('does not parse an incoming or unrelated payment notification', () {
    final parsed = parseOutgoingTelebirrDepositSms(
      'You have received ETB 18.25 from a sender. Transaction number: ABC-123.',
    );

    expect(parsed.hasAnyDetails, isFalse);
  });

  test(
    'ignores malformed optional recipient and transaction timestamp metadata',
    () {
      final parsed = parseOutgoingTelebirrDepositSms('''
You have transferred ETB 18.25 to Sunset Bingo (••••1234) on 31/02/2026 12:30:00. Your transaction number is TBR-123.
''');

      expect(parsed.amount, '18.25');
      expect(parsed.transactionReference, 'TBR-123');
      expect(parsed.recipientAccountSuffix, isNull);
      expect(parsed.transactionTimestamp, isNull);
    },
  );
}
