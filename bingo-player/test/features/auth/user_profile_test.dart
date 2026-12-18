import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('profile parsing tolerates omitted optional metadata safely', () {
    final profile = UserProfile.fromJson({
      'id': 178,
      'displayName': 'QA player',
      'phoneNumber': '251930300001',
    });

    expect(profile.id, 178);
    expect(profile.roles, isEmpty);
    expect(profile.status, isEmpty);
    expect(profile.createdAt.millisecondsSinceEpoch, 0);
    expect(profile.updatedAt.millisecondsSinceEpoch, 0);
    expect(profile.toPersistedJson(), isNot(contains('password')));
    expect(profile.toPersistedJson(), isNot(contains('token')));
  });

  test('profile exposes the referral code returned by the server', () {
    final profile = UserProfile.fromJson({
      'id': 178,
      'displayName': 'QA player',
      'phoneNumber': '251930300001',
      'referralCode': 'B123456789ABC',
    });

    expect(profile.referralCode, 'B123456789ABC');
    expect(profile.toJson()['referralCode'], 'B123456789ABC');
  });

  test(
    'profile parses boolean preferences from JSON boolean and numeric forms',
    () {
      for (final value in [false, 0, 'false', '0']) {
        expect(
          UserProfile.fromJson({
            'autoMarkCalledNumbers': value,
          }).autoMarkCalledNumbers,
          isFalse,
          reason: '$value should disable auto marking',
        );
      }
      for (final value in [true, 1, 'true', '1']) {
        expect(
          UserProfile.fromJson({
            'autoMarkCalledNumbers': value,
          }).autoMarkCalledNumbers,
          isTrue,
          reason: '$value should enable auto marking',
        );
      }
      expect(
        UserProfile.fromJson({
          'autoMarkCalledNumbers': 'unknown',
        }).autoMarkCalledNumbers,
        isTrue,
      );
    },
  );
}
