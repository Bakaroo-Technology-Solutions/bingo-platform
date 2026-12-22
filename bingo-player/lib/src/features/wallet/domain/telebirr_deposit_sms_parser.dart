/// Provider transaction timestamps use Africa/Addis_Ababa (UTC+03:00).
/// This IANA zone has no daylight-saving transition; persistence is UTC.
const telebirrProviderTimeZone = 'Africa/Addis_Ababa';
const telebirrProviderUtcOffset = Duration(hours: 3);

enum PayerPhoneValidationResult {
  fullNumberMatch,
  maskedNumberConsistent,
  numberMismatch,
  numberUnavailable,
  invalidMaskedNumber,
}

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
      normalizedFullNumber.length == 12 &&
      normalizedFullNumber.startsWith(visiblePrefix) &&
      normalizedFullNumber.endsWith(visibleSuffix);

  static MaskedPhoneNumber? tryParse(String value) {
    if (value.length > 40) return null;
    final compact = value.replaceAll(RegExp(r'[\s+().-]'), '');
    final match = RegExp(
      r'^(251[79][0-9]{0,4})([*xX•]{1,8})([0-9]{2,6})$',
    ).firstMatch(compact);
    if (match == null || match.group(1)!.length + match.group(3)!.length >= 12)
      return null;
    return MaskedPhoneNumber(
      visiblePrefix: match.group(1)!,
      maskedPortion: match.group(2)!,
      visibleSuffix: match.group(3)!,
    );
  }

  static PayerPhoneValidationResult validate(
    String? supplied,
    String? expected,
  ) {
    if (supplied == null ||
        supplied.trim().isEmpty ||
        expected == null ||
        expected.trim().isEmpty) {
      return PayerPhoneValidationResult.numberUnavailable;
    }
    final normalizedExpected = normalizeEthiopianPhoneNumber(expected);
    if (normalizedExpected == null)
      return PayerPhoneValidationResult.numberMismatch;
    if (!supplied.contains(RegExp(r'[*xX•]'))) {
      final normalizedSupplied = normalizeEthiopianPhoneNumber(supplied);
      return normalizedSupplied == normalizedExpected
          ? PayerPhoneValidationResult.fullNumberMatch
          : PayerPhoneValidationResult.numberMismatch;
    }
    final masked = tryParse(supplied);
    if (masked == null) return PayerPhoneValidationResult.invalidMaskedNumber;
    return masked.isConsistentWith(normalizedExpected)
        ? PayerPhoneValidationResult.maskedNumberConsistent
        : PayerPhoneValidationResult.numberMismatch;
  }
}

/// Canonical stored form across Flutter, Android and Spring: 251 + 9 digits.
String? normalizeEthiopianPhoneNumber(String raw) {
  if (raw.length > 40) return null;
  var digits = raw.trim().replaceAll(RegExp(r'[\s().-]'), '');
  if (digits.startsWith('+')) digits = digits.substring(1);
  if (RegExp(r'^0[79][0-9]{8}$').hasMatch(digits)) {
    digits = '251${digits.substring(1)}';
  } else if (RegExp(r'^[79][0-9]{8}$').hasMatch(digits)) {
    digits = '251$digits';
  } else if (digits.startsWith('00251')) {
    digits = digits.substring(2);
  }
  return RegExp(r'^251[79][0-9]{8}$').hasMatch(digits) ? digits : null;
}

/// Existing provider identity normalization: ASCII alphanumerics, upper case.
String canonicalTelebirrReference(String reference) =>
    reference.trim().toUpperCase().replaceAll(RegExp(r'[^A-Z0-9]'), '');

class ParsedTelebirrDeposit {
  const ParsedTelebirrDeposit({
    this.amount,
    this.transactionReference,
    this.recipientAccountSuffix,
    this.recipientMaskedPhone,
    this.transactionTimestamp,
    this.isOutgoingTransfer = false,
  });

  final String? amount;
  final String? transactionReference;
  final String? recipientAccountSuffix;
  final MaskedPhoneNumber? recipientMaskedPhone;
  final DateTime? transactionTimestamp;
  final bool isOutgoingTransfer;

  String? get normalizedTransactionReference => transactionReference == null
      ? null
      : canonicalTelebirrReference(transactionReference!);

  bool get hasAnyDetails => amount != null || transactionReference != null;
  bool get isComplete =>
      isOutgoingTransfer && amount != null && transactionReference != null;
}

ParsedTelebirrDeposit parseOutgoingTelebirrDepositSms(String message) {
  if (message.length > 4096) return const ParsedTelebirrDeposit();
  if (RegExp(
    r'\bYou\s+have\s+received\s+ETB\b',
    caseSensitive: false,
  ).hasMatch(message)) {
    return const ParsedTelebirrDeposit();
  }

  const amountPattern = r'([0-9][0-9,]*(?:\.[0-9]{1,2})?)';
  final transfers = RegExp(
    '\\bYou\\s+have\\s+transferred\\s+ETB\\s+$amountPattern\\s+to\\b',
    caseSensitive: false,
  ).allMatches(message).toList();
  final transferMarkers = RegExp(
    r'\bYou\s+have\s+transferred\s+ETB\b',
    caseSensitive: false,
  ).allMatches(message).length;
  if (transfers.length != 1 || transferMarkers != 1) {
    return const ParsedTelebirrDeposit();
  }
  final rawAmount = transfers.single.group(1);
  final amount = rawAmount == null ? null : normalizeTelebirrAmount(rawAmount);

  final referenceMatches = RegExp(
    r'\bYour\s+transaction\s+number\s+is\s*[:=]?\s*([A-Za-z0-9][\x21-\x7E]{0,119})',
    caseSensitive: false,
  ).allMatches(message).toList();
  final referenceMarkers = RegExp(
    r'\bYour\s+transaction\s+number\s+is\b',
    caseSensitive: false,
  ).allMatches(message).length;
  if (referenceMatches.length > 1 ||
      referenceMarkers != referenceMatches.length ||
      (referenceMatches.isNotEmpty &&
          referenceMatches.single.start < transfers.single.end)) {
    return const ParsedTelebirrDeposit();
  }
  final extractedReference = referenceMatches.singleOrNull?.group(1);
  final reference = extractedReference?.replaceFirst(
    RegExp(r'[^A-Za-z0-9]+$'),
    '',
  );
  final recipientMatch = RegExp(
    r'\bYou\s+have\s+transferred\s+ETB\b[\s\S]*?\bto\b[\s\S]*?\(\s*([^()\r\n]{3,40})\s*\)\s*on\s+(\d{2}/\d{2}/\d{4}\s+\d{2}:\d{2}:\d{2})\b',
    caseSensitive: false,
  ).firstMatch(message);
  final recipient = recipientMatch?.group(1)?.trim();
  final masked = recipient == null
      ? null
      : MaskedPhoneNumber.tryParse(recipient);
  final normalizedRecipient = recipient == null
      ? null
      : normalizeEthiopianPhoneNumber(recipient);
  final suffix =
      masked?.visibleSuffix ??
      (normalizedRecipient == null ? null : normalizedRecipient.substring(8));
  final timestamp = parseTelebirrProviderTimestampToUtc(
    recipientMatch?.group(2),
  );
  final safeReference =
      reference != null &&
          reference.length <= 120 &&
          canonicalTelebirrReference(reference).isNotEmpty
      ? reference
      : null;
  final complete =
      amount != null &&
      safeReference != null &&
      suffix != null &&
      timestamp != null;

  return ParsedTelebirrDeposit(
    amount: amount,
    transactionReference: safeReference,
    recipientAccountSuffix: suffix,
    recipientMaskedPhone: masked,
    transactionTimestamp: timestamp,
    isOutgoingTransfer: complete,
  );
}

String? normalizeTelebirrAmount(String value) {
  if (value.length > 32) return null;
  if (!RegExp(
    r'^(?:[0-9]+|[1-9][0-9]{0,2}(?:,[0-9]{3})+)(?:\.[0-9]{1,2})?$',
  ).hasMatch(value))
    return null;
  final parts = value.replaceAll(',', '').split('.');
  final integerPart = parts.first.replaceFirst(RegExp(r'^0+(?=[0-9])'), '');
  final fraction = parts.length == 1 ? '' : parts.last;
  if (integerPart.length > 17 ||
      !value.replaceAll(RegExp(r'[^0-9]'), '').contains(RegExp(r'[1-9]'))) {
    return null;
  }
  return '$integerPart.${fraction.padRight(2, '0')}';
}

DateTime? parseTelebirrProviderTimestampToUtc(String? value) {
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
  final local = DateTime.utc(year, month, day, hour, minute, second);
  if (local.year != year ||
      local.month != month ||
      local.day != day ||
      local.hour != hour ||
      local.minute != minute ||
      local.second != second)
    return null;
  return local.subtract(telebirrProviderUtcOffset);
}
