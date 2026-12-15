import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('groups and pads currency amounts for the requested locale', () {
    expect(formatCurrencyAmount('12345.6', 'ETB', 'en_US'), '12,345.6 ETB');
    expect(formatCurrencyAmount(12345.6, 'ETB', 'de_DE'), '12.345,6 ETB');
  });

  test('returns an unavailable marker for missing or invalid values', () {
    expect(formatCurrencyAmount(null, 'ETB', 'en_US'), '—');
    expect(formatCurrencyAmount('not-an-amount', 'ETB', 'en_US'), '—');
  });
}
