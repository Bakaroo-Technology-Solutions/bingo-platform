class MaskedPhoneNumber {
  const MaskedPhoneNumber({
    required this.visiblePrefix,
    required this.maskedPortion,
    required this.visibleSuffix,
  });

  final String visiblePrefix;
  final String maskedPortion;
  final String visibleSuffix;

  String get canonical => '$visiblePrefix$maskedPortion$visibleSuffix';

  bool isConsistentWith(String normalizedFullNumber) =>
      normalizedFullNumber.startsWith(visiblePrefix) &&
      normalizedFullNumber.endsWith(visibleSuffix) &&
      normalizedFullNumber.length >=
          visiblePrefix.length + maskedPortion.length + visibleSuffix.length;

  static MaskedPhoneNumber? tryParse(String value) {
    final compact = value.replaceAll(RegExp(r'[\s+().\-]'), '');
    final match = RegExp(
      r'^([0-9]{2,6})([*xX•]{1,12})([0-9]{2,6})$',
    ).firstMatch(compact);
    if (match == null) return null;
    return MaskedPhoneNumber(
      visiblePrefix: match.group(1)!,
      maskedPortion: match.group(2)!,
      visibleSuffix: match.group(3)!,
    );
  }
}

class ParsedTelebirrDeposit {
  const ParsedTelebirrDeposit({
    this.amount,
    this.transactionReference,
    this.recipientAccountSuffix,
    this.recipientMaskedPhone,
    this.transactionTimestamp,
  });

  final String? amount;
  final String? transactionReference;
  final String? recipientAccountSuffix;
  final MaskedPhoneNumber? recipientMaskedPhone;
  final DateTime? transactionTimestamp;

  bool get hasAnyDetails => amount != null || transactionReference != null;
  bool get isComplete => amount != null && transactionReference != null;
}

ParsedTelebirrDeposit parseOutgoingTelebirrDepositSms(String message) {
  const amountPattern = r'([0-9][0-9,]*(?:\.[0-9]{1,2})?)';
  final transfer = RegExp(
    '\\bYou\\s+have\\s+transferred\\s+ETB\\s+$amountPattern\\s+to\\b',
    caseSensitive: false,
  ).firstMatch(message);
  final rawAmount = transfer?.group(1);
  final amount = rawAmount != null && _isValidProviderAmount(rawAmount)
      ? rawAmount.replaceAll(',', '')
      : null;

  final referenceMatch = RegExp(
    r'^\s*Your\s+transaction\s+number\s+is\s*[:=]?\s*([^\r\n]+?)\s*$',
    caseSensitive: false,
    multiLine: true,
  ).firstMatch(message);
  final rawReference = referenceMatch?.group(1)?.trim();
  final reference = rawReference
      ?.replaceFirst(RegExp(r'[.,;:]\s*$'), '')
      .trim();

  final recipientMatch = RegExp(
    r'\bYou\s+have\s+transferred\s+ETB\b[\s\S]*?\bto\b[\s\S]*?\(\s*([^()\r\n]{3,40})\s*\)\s*on\s+(\d{2}/\d{2}/\d{4}\s+\d{2}:\d{2}:\d{2})\b',
    caseSensitive: false,
  ).firstMatch(message);
  final recipient = recipientMatch?.group(1)?.trim();
  final maskedPhone = recipient == null
      ? null
      : MaskedPhoneNumber.tryParse(recipient);
  final recipientDigits = recipient?.replaceAll(RegExp(r'[^0-9]'), '');
  final recipientAccountSuffix =
      recipient != null &&
          RegExp(r'^[+0-9*xX().\s\-•]+$').hasMatch(recipient) &&
          recipientDigits != null &&
          recipientDigits.length >= 4
      ? recipientDigits.substring(recipientDigits.length - 4)
      : null;

  return ParsedTelebirrDeposit(
    amount: amount,
    transactionReference: reference == null || reference.isEmpty
        ? null
        : reference,
    recipientAccountSuffix: recipientAccountSuffix,
    recipientMaskedPhone: maskedPhone,
    transactionTimestamp: _providerTimestampToUtc(recipientMatch?.group(2)),
  );
}

bool _isValidProviderAmount(String value) => RegExp(
  r'^(?:[0-9]+|[1-9][0-9]{0,2}(?:,[0-9]{3})+)(?:\.[0-9]{1,2})?$',
).hasMatch(value);

DateTime? _providerTimestampToUtc(String? value) {
  if (value == null) return null;
  final match = RegExp(
    r'^(\d{2})/(\d{2})/(\d{4})\s+(\d{2}):(\d{2}):(\d{2})$',
  ).firstMatch(value);
  if (match == null) return null;

  final day = int.parse(match.group(1)!);
  final month = int.parse(match.group(2)!);
  final year = int.parse(match.group(3)!);
  final hour = int.parse(match.group(4)!);
  final minute = int.parse(match.group(5)!);
  final second = int.parse(match.group(6)!);
  final providerLocalTime = DateTime.utc(
    year,
    month,
    day,
    hour,
    minute,
    second,
  );
  if (providerLocalTime.year != year ||
      providerLocalTime.month != month ||
      providerLocalTime.day != day ||
      providerLocalTime.hour != hour ||
      providerLocalTime.minute != minute ||
      providerLocalTime.second != second) {
    return null;
  }
  return providerLocalTime.subtract(const Duration(hours: 3));
}
