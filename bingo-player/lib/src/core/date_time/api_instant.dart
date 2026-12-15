/// Parses API values whose contract is an ISO-8601 instant (Java Instant).
/// Explicit `Z` and numeric offsets are preserved; legacy offset-free values
/// are interpreted as UTC as required by that API contract.
DateTime parseApiInstant(String value) =>
    DateTime.parse(_withUtcWhenMissing(value));

DateTime? tryParseApiInstant(String value) {
  try {
    return parseApiInstant(value);
  } on FormatException {
    return null;
  }
}

String _withUtcWhenMissing(String value) {
  final isDateTime = RegExp(r'^\d{4}-\d{2}-\d{2}T').hasMatch(value);
  final hasZone = RegExp(
    r'(?:Z|[+-]\d{2}:?\d{2})$',
    caseSensitive: false,
  ).hasMatch(value);
  return isDateTime && !hasZone ? '${value}Z' : value;
}
