import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('loads conservative defaults and keeps public game reminders explicit', () {
    final preferences = PlayerNotificationPreferences.fromJson({
      'pushEnabled': false,
      'timezone': 'Africa/Addis_Ababa',
      'quietHoursEnabled': false,
      'frequencyLimitHours': 0,
      'publicGamePushEnabled': false,
      'emailSupported': false,
      'categories': [
        {'key': 'FINANCIAL', 'pushEnabled': false, 'emailEnabled': false},
        {'key': 'PUBLIC_GAME_ANNOUNCEMENTS', 'pushEnabled': false, 'emailEnabled': false},
      ],
    });

    expect(preferences.pushEnabled, isFalse);
    expect(preferences.categories['FINANCIAL'], isFalse);
    expect(preferences.categories['PUBLIC_GAME_ANNOUNCEMENTS'], isFalse);
    expect(preferences.emailSupported, isFalse);
    expect(preferences.timezone, 'Africa/Addis_Ababa');
  });

  test('serializes explicit per-category choices without live game preferences', () {
    final preferences = PlayerNotificationPreferences.fromJson({
      'pushEnabled': true,
      'timezone': 'America/New_York',
      'quietHoursEnabled': true,
      'quietStart': '22:00:00',
      'quietEnd': '07:00:00',
      'frequencyLimitHours': 4,
      'publicGamePushEnabled': false,
      'emailSupported': false,
      'categories': [
        {'key': 'FINANCIAL', 'pushEnabled': true},
        {'key': 'PUBLIC_GAME_ANNOUNCEMENTS', 'pushEnabled': false},
      ],
    });

    final json = preferences.toJson();
    expect(json['timezone'], 'America/New_York');
    expect(json['frequencyLimitHours'], 4);
    final categories = json['categories'] as List<Map<String, dynamic>>;
    expect(categories.any((entry) => entry['key'] == 'FINANCIAL' && entry['pushEnabled'] == true), isTrue);
    expect(categories.any((entry) => entry['key'] == 'PUBLIC_GAME_ANNOUNCEMENTS' && entry['pushEnabled'] == false), isTrue);
    expect(json.containsKey('everyNumberCall'), isFalse);
    expect(json.containsKey('winningAlerts'), isFalse);
  });
}
