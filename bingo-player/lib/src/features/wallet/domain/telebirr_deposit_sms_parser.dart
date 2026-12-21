class ParsedTelebirrDeposit {
  const ParsedTelebirrDeposit({this.amount, this.transactionReference});

  final String? amount;
  final String? transactionReference;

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

  return ParsedTelebirrDeposit(
    amount: amountMatch?.group(1)?.replaceAll(',', ''),
    transactionReference: reference == null || reference.isEmpty
        ? null
        : reference,
  );
}
