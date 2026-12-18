import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  setUp(() => EthiopianDateTime.preferredCalendar = 'ETHIOPIAN');

  group('Ethiopian calendar', () {
    test('New Year and leap-year Pagume boundaries', () {
      expect(EthiopianDateTime.calendarDate(DateTime.utc(2023, 9, 11)), (
        year: 2015,
        month: 13,
        day: 6,
      ));
      expect(EthiopianDateTime.calendarDate(DateTime.utc(2023, 9, 12)), (
        year: 2016,
        month: 1,
        day: 1,
      ));
      expect(EthiopianDateTime.calendarDate(DateTime.utc(2024, 9, 10)), (
        year: 2016,
        month: 13,
        day: 5,
      ));
      expect(EthiopianDateTime.calendarDate(DateTime.utc(2024, 9, 11)), (
        year: 2017,
        month: 1,
        day: 1,
      ));
    });

    test('every month boundary including Gregorian February 29', () {
      final start = DateTime.utc(2023, 9, 12);
      for (var month = 1; month <= 13; month++) {
        expect(
          EthiopianDateTime.calendarDate(
            start.add(Duration(days: (month - 1) * 30)),
          ),
          (year: 2016, month: month, day: 1),
        );
      }
      expect(EthiopianDateTime.calendarDate(DateTime.utc(2024, 2, 29)), (
        year: 2016,
        month: 6,
        day: 21,
      ));
    });

    test(
      'date rolls over at Ethiopian midnight, independent of input offset',
      () {
        expect(
          EthiopianDateTime.calendarDate(
            DateTime.parse('2024-09-10T20:59:00Z'),
          ),
          (year: 2016, month: 13, day: 5),
        );
        expect(
          EthiopianDateTime.calendarDate(
            DateTime.parse('2024-09-10T21:00:00Z'),
          ),
          (year: 2017, month: 1, day: 1),
        );
        expect(
          EthiopianDateTime.calendarDate(
            DateTime.parse('2024-09-11T00:00:00+03:00'),
          ),
          (year: 2017, month: 1, day: 1),
        );
      },
    );

    test('Amharic month and era', () {
      expect(
        EthiopianDateTime.date(
          DateTime.utc(2024, 9, 11, 12),
          languageCode: 'am',
        ),
        '1 መስከረም 2017 ዓ.ም.',
      );
    });

    test('Tigrinya month and era', () {
      expect(
        EthiopianDateTime.date(
          DateTime.utc(2024, 9, 11, 12),
          languageCode: 'ti',
        ),
        '1 መስከረም 2017 ዓ.ም.',
      );
    });

    test(
      'honors explicit Gregorian and language-based automatic preferences',
      () {
        EthiopianDateTime.preferredCalendar = 'GREGORIAN';
        expect(
          EthiopianDateTime.date(DateTime.utc(2024, 9, 11, 12)),
          '11 Sep 2024',
        );
        EthiopianDateTime.preferredCalendar = 'AUTO';
        expect(
          EthiopianDateTime.date(
            DateTime.utc(2024, 9, 11, 12),
            languageCode: 'am',
          ),
          '1 መስከረም 2017 ዓ.ም.',
        );
        expect(
          EthiopianDateTime.date(
            DateTime.utc(2024, 9, 11, 12),
            languageCode: 'en',
          ),
          '11 Sep 2024',
        );
      },
    );
  });

  group('Ethiopian clock', () {
    test('sunrise, daytime, sunset and midnight', () {
      final cases = <int, String>{
        3: '12:05 daytime',
        4: '1:05 daytime',
        9: '6:05 daytime',
        14: '11:05 daytime',
        15: '12:05 nighttime',
        16: '1:05 nighttime',
        21: '6:05 nighttime',
        2: '11:05 nighttime',
      };
      for (final entry in cases.entries) {
        expect(
          EthiopianDateTime.time(DateTime.utc(2024, 9, 11, entry.key, 5)),
          entry.value,
        );
      }
    });

    test('Amharic periods and combined formatting', () {
      expect(
        EthiopianDateTime.dateTime(
          DateTime.utc(2024, 9, 11, 4, 30),
          languageCode: 'am',
        ),
        contains('AM'),
      );
      expect(
        EthiopianDateTime.time(
          DateTime.utc(2024, 9, 11, 16, 30),
          languageCode: 'am',
        ),
        '1:30 ሌሊት',
      );
    });

    test('Tigrinya periods', () {
      expect(
        EthiopianDateTime.time(
          DateTime.utc(2024, 9, 11, 4, 30),
          languageCode: 'ti',
        ),
        '1:30 መዓልቲ',
      );
      expect(
        EthiopianDateTime.time(
          DateTime.utc(2024, 9, 11, 16, 30),
          languageCode: 'ti',
        ),
        '1:30 ለይቲ',
      );
    });
  });

  group('Device-local clock', () {
    test(
      'formats winter and summer instants with deterministic device zones',
      () {
        EthiopianDateTime.preferredCalendar = 'GREGORIAN';
        String format(
          DateTime instant,
          DateTime local,
          String zone,
          int offset,
        ) => EthiopianDateTime.deviceDateTime(
          instant,
          languageCode: 'en',
          localize: (_) => local,
          zoneName: (_) => zone,
          zoneOffset: (_) => Duration(hours: offset),
        );
        expect(
          format(
            DateTime.utc(2026, 12, 10, 22, 8),
            DateTime(2026, 12, 10, 17, 8),
            'EST',
            -5,
          ),
          '10 Dec 2026 · 5:08 PM EST',
        );
        expect(
          format(
            DateTime.utc(2026, 7, 10, 22, 8),
            DateTime(2026, 7, 10, 18, 8),
            'EDT',
            -4,
          ),
          '10 Jul 2026 · 6:08 PM EDT',
        );
      },
    );

    test('handles Addis next-day rollover and timezone offset fallback', () {
      EthiopianDateTime.preferredCalendar = 'GREGORIAN';
      final instant = DateTime.utc(2026, 12, 10, 22, 8);
      final addis = EthiopianDateTime.deviceDateTime(
        instant,
        languageCode: 'en',
        localize: (_) => DateTime(2026, 12, 11, 1, 8),
        zoneName: (_) => 'EAT',
        zoneOffset: (_) => const Duration(hours: 3),
      );
      final fallback = EthiopianDateTime.deviceDateTime(
        instant,
        languageCode: 'en',
        localize: (_) => DateTime(2026, 12, 11, 1, 8),
        zoneName: (_) => 'East Africa Time',
        zoneOffset: (_) => const Duration(hours: 3),
      );
      expect(addis, '11 Dec 2026 · 1:08 AM EAT');
      expect(fallback, '11 Dec 2026 · 1:08 AM GMT+3');

      EthiopianDateTime.preferredCalendar = 'ETHIOPIAN';
      expect(
        EthiopianDateTime.deviceDateTime(
          instant,
          languageCode: 'en',
          localize: (_) => DateTime(2026, 12, 11, 1, 8),
          zoneName: (_) => 'EAT',
        ),
        '2 Tahsas 2019 E.C. · 1:08 AM EAT',
      );
    });

    test('shows midnight and noon with AM and PM', () {
      EthiopianDateTime.preferredCalendar = 'GREGORIAN';
      String format(int hour) => EthiopianDateTime.deviceDateTime(
        DateTime.utc(2026, 12, 10),
        languageCode: 'en',
        localize: (_) => DateTime(2026, 12, 10, hour),
        zoneName: (_) => 'UTC',
      );
      expect(format(0), '10 Dec 2026 · 12:00 AM UTC');
      expect(format(12), '10 Dec 2026 · 12:00 PM UTC');
    });
  });
}
