import 'package:intl/intl.dart';

String formatCurrencyAmount(
  Object? amount,
  String? currency,
  String localeName, {
  String unavailable = '—',
  int? minimumFractionDigits,
  int maximumFractionDigits = 2,
}) {
  final value = switch (amount) {
    num number => number,
    String text => num.tryParse(text.trim()),
    _ => null,
  };
  if (value == null) return unavailable;

  final inputFractionDigits = amount is String && amount.contains('.')
      ? amount.trim().split('.').last.length
      : 0;
  final formatter = NumberFormat.decimalPattern(localeName.replaceAll('-', '_'))
    ..minimumFractionDigits = (minimumFractionDigits ?? inputFractionDigits)
        .clamp(0, maximumFractionDigits)
        .toInt()
    ..maximumFractionDigits = maximumFractionDigits;
  final formattedAmount = formatter.format(value);
  final code = currency?.trim();
  return code == null || code.isEmpty
      ? formattedAmount
      : '$formattedAmount $code';
}
