class ParsedTelebirrDeposit {
  const ParsedTelebirrDeposit({
    this.amount,
    this.transactionReference,
    this.recipientAccountSuffix,
    this.transactionTimestamp,
  });

  final String? amount;
  final String? transactionReference;
  final String? recipientAccountSuffix;
  final DateTime? transactionTimestamp;

  bool get hasAnyDetails => amount != null || transactionReference != null;
  bool get isComplete => amount != null && transactionReference != null;
}

ParsedTelebirrDeposit parseOutgoingTelebirrDepositSms(String message) {
  final amountMatch = RegExp(
    r'\bYou\s+have\s+transferred\s+ETB\s+([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s+to\b',
    caseSensitive: false,
  ).firstMatch(message);
  final referenceMatch = RegExp(
    r'\bYour\s+transaction\s+number\s+is\s+([^\r\n]+)',
    caseSensitive: false,
  ).firstMatch(message);
  final rawReference = referenceMatch?.group(1)?.trim();
  final reference = rawReference?.replaceFirst(RegExp(r'\.\s*$'), '').trim();
  final recipientMatch = RegExp(
    r'\bYou\s+have\s+transferred\s+ETB\b[^\r\n]*(?:\r?\n\s*)?\(([^()\r\n]{3,40})\)\s+on\s+(\d{2}/\d{2}/\d{4}\s+\d{2}:\d{2}:\d{2})\b',
    caseSensitive: false,
  ).firstMatch(message);
  final recipient = recipientMatch?.group(1)?.trim();
  final recipientDigits = recipient?.replaceAll(RegExp(r'[^0-9]'), '');
  final recipientAccountSuffix =
      recipient != null &&
          RegExp(r'^[+0-9*xX().\s\-•]+$').hasMatch(recipient) &&
          recipientDigits != null &&
          recipientDigits.length >= 4
      ? recipientDigits.substring(recipientDigits.length - 4)
      : null;

  return ParsedTelebirrDeposit(
    amount: amountMatch?.group(1)?.replaceAll(',', ''),
    transactionReference: reference == null || reference.isEmpty
        ? null
        : reference,
    recipientAccountSuffix: recipientAccountSuffix,
    transactionTimestamp: _providerTimestampToUtc(recipientMatch?.group(2)),
  );
}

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
