import 'package:bingo_player/src/core/date_time/api_instant.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('parses explicit UTC and offsets as instants', () {
    expect(
      parseApiInstant('2026-12-10T22:08:00Z').toUtc(),
      DateTime.utc(2026, 12, 10, 22, 8),
    );
    expect(
      parseApiInstant('2026-12-10T17:08:00-05:00').toUtc(),
      DateTime.utc(2026, 12, 10, 22, 8),
    );
  });

  test('interprets legacy offset-free API Instant values as UTC', () {
    expect(
      parseApiInstant('2026-12-10T22:08:00').toUtc(),
      DateTime.utc(2026, 12, 10, 22, 8),
    );
    expect(tryParseApiInstant('not-a-date'), isNull);
  });
}
