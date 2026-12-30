import 'package:intl/intl.dart';

BigInt? parseAmountMinorUnits(Object? amount, {int scale = 2}) {
  if (amount is! String && amount is! num) return null;
  final text = amount.toString().trim();
  final match = RegExp(r'^(-?)(\d+)(?:\.(\d+))?$').firstMatch(text);
  if (match == null) return null;
  final fraction = match.group(3) ?? '';
  if (fraction.length > scale) return null;
  final magnitude =
      BigInt.parse(match.group(2)!) * BigInt.from(10).pow(scale) +
      BigInt.parse(
        fraction.padRight(scale, '0').isEmpty
            ? '0'
            : fraction.padRight(scale, '0'),
      );
  return match.group(1) == '-' ? -magnitude : magnitude;
}

String minorUnitsToAmount(BigInt minorUnits, {int scale = 2}) {
  final negative = minorUnits.isNegative;
  final magnitude = minorUnits.abs();
  final divisor = BigInt.from(10).pow(scale);
  final fraction = (magnitude % divisor).toString().padLeft(scale, '0');
  return '${negative ? '-' : ''}${magnitude ~/ divisor}${scale == 0 ? '' : '.$fraction'}';
}

BigInt? percentageOfMinorUnits(BigInt amountMinorUnits, Object? percentage) {
  final percentageMinorUnits = parseAmountMinorUnits(percentage);
  if (percentageMinorUnits == null) return null;
  final numerator = amountMinorUnits * percentageMinorUnits;
  return (numerator + BigInt.from(5000)) ~/ BigInt.from(10000);
}

BigInt? prorateMinorUnits(
  BigInt amountMinorUnits,
  int numerator,
  int denominator,
) {
  if (numerator < 0 || denominator <= 0) return null;
  final product = amountMinorUnits * BigInt.from(numerator);
  final divisor = BigInt.from(denominator);
  return (product + divisor ~/ BigInt.from(2)) ~/ divisor;
}

String formatCurrencyAmount(
  Object? amount,
  String? currency,
  String localeName, {
  String unavailable = '—',
  int? minimumFractionDigits,
  int maximumFractionDigits = 2,
}) {
  if (amount is! String && amount is! num) return unavailable;
  final text = amount.toString().trim();
  final match = RegExp(r'^(-?)(\d+)(?:\.(\d+))?$').firstMatch(text);
  if (match == null) return unavailable;
  final inputFraction = match.group(3) ?? '';
  if (inputFraction.length > maximumFractionDigits) return unavailable;

  final locale = localeName.replaceAll('-', '_');
  final formatter = NumberFormat.decimalPattern(locale);
  final integer = match.group(2)!;
  final groups = <String>[];
  for (var end = integer.length; end > 0; end -= 3) {
    final start = (end - 3).clamp(0, end);
    groups.insert(0, integer.substring(start, end));
  }
  final normalizedFraction = inputFraction.replaceFirst(RegExp(r'0+$'), '');
  final minimumDigits = (minimumFractionDigits ?? 0)
      .clamp(0, maximumFractionDigits)
      .toInt();
  final fraction = normalizedFraction.padRight(minimumDigits, '0');
  final localizedInteger = groups
      .map(
        (group) => group.replaceAllMapped(
          RegExp(r'\d'),
          (digit) => String.fromCharCode(
            formatter.localeZero + int.parse(digit.group(0)!),
          ),
        ),
      )
      .join(formatter.symbols.GROUP_SEP);
  final localizedFraction = fraction.replaceAllMapped(
    RegExp(r'\d'),
    (digit) =>
        String.fromCharCode(formatter.localeZero + int.parse(digit.group(0)!)),
  );
  final sign = match.group(1) == '-' ? formatter.symbols.MINUS_SIGN : '';
  final formattedAmount =
      '$sign$localizedInteger'
      '${fraction.isEmpty ? '' : '${formatter.symbols.DECIMAL_SEP}$localizedFraction'}';
  final code = currency?.trim();
  return code == null || code.isEmpty
      ? formattedAmount
      : '$formattedAmount $code';
}
