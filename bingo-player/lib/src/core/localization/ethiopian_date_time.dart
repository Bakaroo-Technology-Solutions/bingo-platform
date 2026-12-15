/// Presentation helpers for API instants. Keep DateTime/ISO-8601 for transport,
/// comparisons and durations.
abstract final class EthiopianDateTime {
  static String preferredCalendar = 'AUTO';

  static bool usesEthiopianCalendar(String languageCode) =>
      preferredCalendar == 'ETHIOPIAN' ||
      (preferredCalendar == 'AUTO' &&
          (languageCode == 'am' || languageCode == 'ti'));
  static const _englishMonths = [
    'Meskerem',
    'Tikimt',
    'Hidar',
    'Tahsas',
    'Tir',
    'Yekatit',
    'Megabit',
    'Miazia',
    'Ginbot',
    'Sene',
    'Hamle',
    'Nehase',
    'Pagume',
  ];
  static const _amharicMonths = [
    'መስከረም',
    'ጥቅምት',
    'ኅዳር',
    'ታኅሣሥ',
    'ጥር',
    'የካቲት',
    'መጋቢት',
    'ሚያዝያ',
    'ግንቦት',
    'ሰኔ',
    'ሐምሌ',
    'ነሐሴ',
    'ጳጉሜ',
  ];
  static const _tigrinyaMonths = [
    'መስከረም',
    'ጥቅምቲ',
    'ሕዳር',
    'ታሕሳስ',
    'ጥሪ',
    'ለካቲት',
    'መጋቢት',
    'ሚያዝያ',
    'ግንቦት',
    'ሰነ',
    'ሓምለ',
    'ነሓሰ',
    'ጳጉሜን',
  ];
  static const _gregorianEnglishMonths = [
    'Jan',
    'Feb',
    'Mar',
    'Apr',
    'May',
    'Jun',
    'Jul',
    'Aug',
    'Sep',
    'Oct',
    'Nov',
    'Dec',
  ];
  static const _gregorianAmharicMonths = [
    'ጃንዩወሪ',
    'ፌብሩወሪ',
    'ማርች',
    'ኤፕሪል',
    'ሜይ',
    'ጁን',
    'ጁላይ',
    'ኦገስት',
    'ሴፕቴምበር',
    'ኦክቶበር',
    'ኖቬምበር',
    'ዲሴምበር',
  ];
  static const _gregorianTigrinyaMonths = [
    'ጃንዩወሪ',
    'ፌብሩወሪ',
    'ማርች',
    'ኤፕሪል',
    'ሜይ',
    'ጁን',
    'ጁላይ',
    'ኦገስት',
    'ሴፕቴምበር',
    'ኦክቶበር',
    'ኖቬምበር',
    'ዲሴምበር',
  ];

  // A UTC-backed wall-clock value prevents the device timezone from affecting
  // the calendar date or hour. This value is for formatting only.
  static DateTime _ethiopiaWallTime(DateTime instant) =>
      instant.toUtc().add(const Duration(hours: 3));

  /// Julian-day conversion by Beyene/Kudlek, including leap-day Pagume 6.
  /// Reference: https://www.geez.org/Calendars/
  static ({int year, int month, int day}) calendarDate(DateTime instant) {
    final wall = _ethiopiaWallTime(instant);
    final julianDay =
        DateTime.utc(
          wall.year,
          wall.month,
          wall.day,
        ).difference(DateTime.utc(1970)).inDays +
        2440588;
    final days = julianDay - 1723856;
    final remainder = days % 1461;
    final dayOfYear = remainder % 365 + 365 * (remainder ~/ 1460);
    return (
      year: 4 * (days ~/ 1461) + remainder ~/ 365 - remainder ~/ 1460,
      month: dayOfYear ~/ 30 + 1,
      day: dayOfYear % 30 + 1,
    );
  }

  static String date(DateTime instant, {String languageCode = 'en'}) {
    final local = instant.toLocal();
    return _dateForCalendarDay(
      local.year,
      local.month,
      local.day,
      languageCode: languageCode,
    );
  }

  static String _dateForCalendarDay(
    int year,
    int month,
    int day, {
    required String languageCode,
  }) {
    if (!usesEthiopianCalendar(languageCode)) {
      final months = switch (languageCode) {
        'am' => _gregorianAmharicMonths,
        'ti' => _gregorianTigrinyaMonths,
        _ => _gregorianEnglishMonths,
      };
      return '$day ${months[month - 1]} $year';
    }
    final value = calendarDate(DateTime.utc(year, month, day, 12));
    final months = switch (languageCode) {
      'am' => _amharicMonths,
      'ti' => _tigrinyaMonths,
      _ => _englishMonths,
    };
    final era = languageCode == 'en' ? 'E.C.' : 'ዓ.ም.';
    return '${value.day} ${months[value.month - 1]} ${value.year} $era';
  }

  static String time(DateTime instant, {String languageCode = 'en'}) {
    final wall = _ethiopiaWallTime(instant);
    final hour = (wall.hour + 6) % 12;
    final daytime = wall.hour >= 6 && wall.hour < 18;
    final period = switch (languageCode) {
      'am' => daytime ? 'ቀን' : 'ሌሊት',
      'ti' => daytime ? 'መዓልቲ' : 'ለይቲ',
      _ => daytime ? 'daytime' : 'nighttime',
    };
    return '${hour == 0 ? 12 : hour}:${wall.minute.toString().padLeft(2, '0')} $period';
  }

  static String dateTime(DateTime instant, {String languageCode = 'en'}) =>
      deviceDateTime(instant, languageCode: languageCode);

  static String deviceDateTime(
    DateTime instant, {
    String languageCode = 'en',
    DateTime Function(DateTime)? localize,
    String Function(DateTime)? zoneName,
    Duration Function(DateTime)? zoneOffset,
  }) {
    final local = (localize ?? (value) => value.toLocal())(instant);
    final hour = local.hour % 12 == 0 ? 12 : local.hour % 12;
    final period = local.hour < 12 ? 'AM' : 'PM';
    final zone = (zoneName ?? (value) => value.timeZoneName)(local).trim();
    final offset = (zoneOffset ?? (value) => value.timeZoneOffset)(local);
    final displayZone = zone.isNotEmpty && !zone.contains(RegExp(r'\s'))
        ? zone
        : _gmtOffset(offset);
    return '${_dateForCalendarDay(local.year, local.month, local.day, languageCode: languageCode)} · '
        '$hour:${local.minute.toString().padLeft(2, '0')} $period'
        ' $displayZone';
  }

  static String _gmtOffset(Duration offset) {
    final minutes = offset.inMinutes;
    final sign = minutes < 0 ? '-' : '+';
    final absolute = minutes.abs();
    final hours = absolute ~/ 60;
    final remainder = absolute % 60;
    return 'GMT$sign$hours${remainder == 0 ? '' : ':${remainder.toString().padLeft(2, '0')}'}';
  }
}
