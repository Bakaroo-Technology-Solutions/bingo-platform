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
