import 'package:bingo_player/src/features/wallet/domain/telebirr_deposit_sms_parser.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test(
    'extracts only amount, reference, recipient suffix and transaction time',
    () {
      const message = '''
Dear Sender Name
You have transferred ETB 2,500.50 to Sunset Bingo
(0911223344) on 15/04/2026 12:30:00.
Your transaction number is TBR-123-ABC.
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
      final parsed = parseOutgoingTelebirrDepositSms('''
Dear TEST SENDER
You have transferred ETB 1,000.00 to TEST RECIPIENT
(2519****1388) on 21/12/2026 12:19:08.
Your transaction number is TEST000001.
The service fee is  ETB 3.48 and  15% VAT on the
service fee is ETB 0.52.
Your current E-Money Account  balance is ETB 33,269.32.
Thank you for using telebirr
Ethio telecom
''');

      expect(parsed.amount, '1000.00');
      expect(parsed.transactionReference, 'TEST000001');
      expect(parsed.recipientAccountSuffix, '1388');
      expect(parsed.recipientMaskedPhone?.canonical, '2519****1388');
      expect(parsed.transactionTimestamp, DateTime.utc(2026, 12, 21, 9, 19, 8));
    },
  );

  test('paired synthetic outgoing message extracts transfer fields only', () {
    final parsed = parseOutgoingTelebirrDepositSms('''
Dear TEST SENDER
You have transferred ETB 150.00 to TEST RECIPIENT
(2519****8787) on 20/12/2026 18:58:54.
Your transaction number is TEST000001.
The service fee is ETB 1.74 and 15% VAT on the service fee is ETB 0.26.
Your current E-Money Account balance is ETB 212.83.
Thank you for using telebirr
Ethio telecom
''');

    expect(parsed.amount, '150.00');
    expect(parsed.transactionReference, 'TEST000001');
    expect(parsed.recipientPhoneMasked?.canonical, '2519****8787');
    expect(parsed.recipientAccountSuffix, '8787');
    expect(parsed.transactionTimestamp, DateTime.utc(2026, 12, 20, 15, 58, 54));
  });

  test(
    'accepts a missing receipt link and flexible spacing with lowercase names',
    () {
      final parsed = parseOutgoingTelebirrDepositSms('''
dear test sender
You have transferred ETB 100,000.50 to test recipient(2519 **** 2426) on
20/12/2026 18:10:49.
Your transaction number is TEST-REFERENCE-123456789.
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
      '21/12/2026 12:19:08.\nYour transaction number is TEST-1.',
    );
    final malformedDate = parseOutgoingTelebirrDepositSms(
      'You have transferred ETB 150.00 to Recipient (2519****2426) on '
      '31/02/2026 12:19:08.\nYour transaction number is TEST-2.',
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
You have transferred ETB 18.25 to Sunset Bingo (••••1234) on 31/02/2026 12:30:00.
Your transaction number is TBR-123.
''');

      expect(parsed.amount, '18.25');
      expect(parsed.transactionReference, 'TBR-123');
      expect(parsed.recipientAccountSuffix, '1234');
      expect(parsed.transactionTimestamp, isNull);
    },
  );
}
