import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('groups and pads currency amounts for the requested locale', () {
    expect(formatCurrencyAmount('12345.6', 'ETB', 'en_US'), '12,345.6 ETB');
    expect(formatCurrencyAmount(12345.6, 'ETB', 'de_DE'), '12.345,6 ETB');
    expect(formatCurrencyAmount('12345.00', 'ETB', 'en_US'), '12,345 ETB');
    expect(formatCurrencyAmount('0.01', 'ETB', 'en_US'), '0.01 ETB');
  });

  test('returns an unavailable marker for missing or invalid values', () {
    expect(formatCurrencyAmount(null, 'ETB', 'en_US'), '—');
    expect(formatCurrencyAmount('not-an-amount', 'ETB', 'en_US'), '—');
  });

  test(
    'preserves large decimal strings and rejects excess fractional precision',
    () {
      expect(
        formatCurrencyAmount('99999999999999999.99', 'ETB', 'en_US'),
        '99,999,999,999,999,999.99 ETB',
      );
      expect(formatCurrencyAmount('0.001', 'ETB', 'en_US'), '—');
      expect(parseAmountMinorUnits('0.01'), BigInt.one);
      expect(minorUnitsToAmount(BigInt.from(501)), '5.01');
      expect(percentageOfMinorUnits(BigInt.from(501), '50'), BigInt.from(251));
    },
  );
}
